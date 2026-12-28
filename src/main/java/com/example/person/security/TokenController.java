package com.example.person.security;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

/**
 * Minimal OAuth2 authorization server endpoint supporting the client_credentials grant.
 * Issues signed JWT access tokens that the resource server (this same app) validates.
 * For production prefer Spring Authorization Server or an external IdP with asymmetric keys.
 */
@RestController
public class TokenController {
    private static final Logger log = LoggerFactory.getLogger(TokenController.class);

    private final JwtEncoder encoder;
    private final SecurityProperties props;
    private final FailedAttemptLimiter limiter;

    public TokenController(JwtEncoder encoder, SecurityProperties props, FailedAttemptLimiter limiter) {
        this.encoder = encoder;
        this.props = props;
        this.limiter = limiter;
    }

    @PostMapping(value = "/oauth2/token", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<Map<String, Object>> token(
            HttpServletRequest request,
            @RequestParam("grant_type") String grantType,
            @RequestParam(value = "scope", required = false) String scope,
            @RequestParam(value = "client_id", required = false) String formClientId,
            @RequestParam(value = "client_secret", required = false) String formClientSecret,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {

        String remote = request.getRemoteAddr();
        if (limiter.isBlocked(remote)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header(HttpHeaders.RETRY_AFTER, String.valueOf(props.failedAttemptsWindow().toSeconds()))
                    .body(Map.of("error", "too_many_requests"));
        }

        // RFC 6749 2.3.1 / 3.2: credentials and parameters belong in the POST body, never in the URL.
        if (request.getQueryString() != null) {
            return error(HttpStatus.BAD_REQUEST, "invalid_request");
        }

        if (!"client_credentials".equals(grantType)) {
            return error(HttpStatus.BAD_REQUEST, "unsupported_grant_type");
        }

        String clientId = formClientId;
        String clientSecret = formClientSecret;
        if (authorization != null && authorization.regionMatches(true, 0, "Basic ", 0, 6)) {
            String[] parts;
            try {
                parts = new String(Base64.getDecoder().decode(authorization.substring(6).trim()),
                        StandardCharsets.UTF_8).split(":", 2);
            } catch (IllegalArgumentException e) {
                return invalidClient(remote, null);
            }
            if (parts.length != 2) {
                return invalidClient(remote, null);
            }
            clientId = parts[0];
            clientSecret = parts[1];
        }

        var client = authenticate(clientId, clientSecret);
        if (client.isEmpty()) {
            return invalidClient(remote, clientId);
        }

        List<String> allowed = client.get().scopes();
        List<String> granted = (scope == null || scope.isBlank())
                ? allowed
                : Arrays.stream(scope.trim().split("\\s+")).toList();
        if (!allowed.containsAll(granted)) {
            log.warn("Token request rejected, invalid scope {} for client {}", sanitize(granted.toString()), clientId);
            return error(HttpStatus.BAD_REQUEST, "invalid_scope");
        }

        limiter.reset(remote);
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(props.issuer())
                .audience(List.of(props.audience()))
                .subject(clientId)
                .issuedAt(now)
                .expiresAt(now.plus(props.tokenTtl()))
                .id(UUID.randomUUID().toString())
                .claim("scope", String.join(" ", granted))
                .build();
        String jwt = encoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();

        log.info("Issued access token to client {} with scopes {}", clientId, granted);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("access_token", jwt);
        body.put("token_type", "Bearer");
        body.put("expires_in", props.tokenTtl().toSeconds());
        body.put("scope", String.join(" ", granted));
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store").body(body);
    }

    private ResponseEntity<Map<String, Object>> invalidClient(String remote, String clientId) {
        limiter.recordFailure(remote);
        log.warn("Token request rejected, invalid credentials for client {}", sanitize(clientId));
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.WWW_AUTHENTICATE, "Basic realm=\"oauth2\"")
                .body(Map.of("error", "invalid_client"));
    }

    private Optional<SecurityProperties.Client> authenticate(String id, String secret) {
        if (id == null || secret == null || secret.isEmpty()) return Optional.empty();
        return props.clients().stream()
                .filter(c -> c.id().equals(id))
                .filter(c -> MessageDigest.isEqual(
                        c.secret().getBytes(StandardCharsets.UTF_8), secret.getBytes(StandardCharsets.UTF_8)))
                .findFirst();
    }

    /** Strips control characters (log forging) and caps the length of untrusted values written to logs. */
    static String sanitize(String value) {
        if (value == null) return "<none>";
        String clean = value.replaceAll("\\p{Cntrl}", "_");
        return clean.length() > 64 ? clean.substring(0, 64) + "..." : clean;
    }

    private static ResponseEntity<Map<String, Object>> error(HttpStatus status, String code) {
        return ResponseEntity.status(status).body(Map.of("error", code));
    }
}
