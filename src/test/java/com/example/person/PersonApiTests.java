package com.example.person;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.SecretKey;
import java.time.Instant;
import java.util.List;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PersonApiTests {

    private static final String PERSON = """
            {"firstName":"Ada","lastName":"Lovelace","email":"%s","city":"London"}""";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired SecretKey signingKey;

    private MockHttpServletRequestBuilder tokenRequest(String id, String secret) {
        return post("/oauth2/token").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("grant_type", "client_credentials")
                .param("client_id", id).param("client_secret", secret);
    }

    private String bearer(String id, String secret) throws Exception {
        var body = mvc.perform(tokenRequest(id, secret)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + mapper.readTree(body).get("access_token").asText();
    }

    private String forged(String issuer, List<String> audience, Instant exp) {
        var encoder = new NimbusJwtEncoder(new ImmutableSecret<>(signingKey));
        var builder = JwtClaimsSet.builder().issuer(issuer).subject("x").issuedAt(Instant.now().minusSeconds(120))
                .claim("scope", "persons.read persons.write");
        if (audience != null) builder.audience(audience);
        if (exp != null) builder.expiresAt(exp);
        return "Bearer " + encoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), builder.build())).getTokenValue();
    }

    @Test
    void endpointsRequireAuthentication() throws Exception {
        mvc.perform(get("/api/v1/persons")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/persons").header("Authorization", "Bearer garbage"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void invalidTokensAreRejected() throws Exception {
        Instant future = Instant.now().plusSeconds(600);
        for (String token : List.of(
                forged("http://person-api", List.of("person-api"), Instant.now().minusSeconds(60)), // expired
                forged("http://evil", List.of("person-api"), future),                                 // wrong issuer
                forged("http://person-api", List.of("other-api"), future),                            // wrong audience
                forged("http://person-api", null, future),                                            // no audience
                forged("http://person-api", List.of("person-api"), null))) {                          // no exp
            mvc.perform(get("/api/v1/persons").header("Authorization", token)).andExpect(status().isUnauthorized());
        }
        mvc.perform(get("/api/v1/persons").header("Authorization",
                forged("http://person-api", List.of("person-api"), future))).andExpect(status().isOk());
    }

    @Test
    void readOnlyScopeCannotWrite() throws Exception {
        String reader = bearer("reader", "reader-client-secret-1234");
        mvc.perform(get("/api/v1/persons").header("Authorization", reader)).andExpect(status().isOk());
        mvc.perform(post("/api/v1/persons").header("Authorization", reader)
                        .contentType(MediaType.APPLICATION_JSON).content(PERSON.formatted("ro@example.com")))
                .andExpect(status().isForbidden());
    }

    @Test
    void tokenEndpointRules() throws Exception {
        mvc.perform(tokenRequest("person-client", "test-client-secret-1234").param("scope", "admin"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("invalid_scope"));
        mvc.perform(post("/oauth2/token?client_secret=test-client-secret-1234")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "client_credentials").param("client_id", "person-client"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/oauth2/token").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "client_credentials").param("client_id", "person-client")
                        .param("client_secret", ""))
                .andExpect(status().isUnauthorized()).andExpect(header().exists("WWW-Authenticate"));
        mvc.perform(post("/oauth2/token").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "password"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void bruteForceIsRateLimited() throws Exception {
        String ip = "203.0.113.7";
        for (int i = 0; i < 5; i++) {
            mvc.perform(tokenRequest("person-client", "wrong-" + i).with(r -> { r.setRemoteAddr(ip); return r; }))
                    .andExpect(status().isUnauthorized());
        }
        // even the right secret is refused from that address now; other addresses are unaffected
        mvc.perform(tokenRequest("person-client", "test-client-secret-1234").with(r -> { r.setRemoteAddr(ip); return r; }))
                .andExpect(status().isTooManyRequests());
        mvc.perform(tokenRequest("person-client", "test-client-secret-1234")).andExpect(status().isOk());
    }

    @Test
    void crudWithJwt() throws Exception {
        String jwt = bearer("person-client", "test-client-secret-1234");

        var created = mvc.perform(post("/api/v1/persons").header("Authorization", jwt)
                        .contentType(MediaType.APPLICATION_JSON).content(PERSON.formatted("Ada@Example.com")))
                .andExpect(status().isCreated()).andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.email").value("ada@example.com"))
                .andReturn().getResponse().getContentAsString();
        long id = mapper.readTree(created).get("id").asLong();

        // duplicate (case-insensitive) -> 409, without echoing the email
        mvc.perform(post("/api/v1/persons").header("Authorization", jwt)
                        .contentType(MediaType.APPLICATION_JSON).content(PERSON.formatted("ADA@example.com")))
                .andExpect(status().isConflict());

        mvc.perform(get("/api/v1/persons/" + id).header("Authorization", jwt))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value("ada@example.com"));
        mvc.perform(get("/api/v1/persons").header("Authorization", jwt))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.page.totalElements").value(1));

        mvc.perform(put("/api/v1/persons/" + id).header("Authorization", jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(PERSON.formatted("ada@example.com").replace("London", "Paris")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.city").value("Paris"));

        // stale version -> 409
        mvc.perform(put("/api/v1/persons/" + id).header("Authorization", jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(PERSON.formatted("ada@example.com").replace("}", ",\"version\":99}")))
                .andExpect(status().isConflict());

        mvc.perform(delete("/api/v1/persons/" + id).header("Authorization", jwt)).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/persons/" + id).header("Authorization", jwt)).andExpect(status().isNotFound());
    }

    @Test
    void validationErrorsNameTheFieldAndOversizedInputIsRejected() throws Exception {
        String jwt = bearer("person-client", "test-client-secret-1234");
        mvc.perform(post("/api/v1/persons").header("Authorization", jwt)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"firstName\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field=='firstName')]").exists())
                .andExpect(jsonPath("$.errors[?(@.field=='email')]").exists());
        mvc.perform(post("/api/v1/persons").header("Authorization", jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(PERSON.formatted("long@example.com").replace("Ada", "A".repeat(300))))
                .andExpect(status().isBadRequest());
    }
}
