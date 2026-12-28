package com.example.person.security;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.List;
import java.util.Set;

@Validated
@ConfigurationProperties(prefix = "app.security")
public record SecurityProperties(
        @NotBlank String issuer,
        @NotBlank String audience,
        @NotBlank @Size(min = 32, message = "must be at least 32 characters (JWT_SECRET)") String jwtSecret,
        @NotNull Duration tokenTtl,
        @Positive int maxFailedAttempts,
        @NotNull Duration failedAttemptsWindow,
        @NotEmpty List<@Valid Client> clients) {

    private static final Set<String> PLACEHOLDERS =
            Set.of("change-me", "changeme", "secret", "password", "person-secret");

    @AssertTrue(message = "app.security.jwt-secret must not be a placeholder value")
    boolean isJwtSecretNotPlaceholder() {
        return jwtSecret == null || PLACEHOLDERS.stream().noneMatch(jwtSecret.toLowerCase()::contains);
    }

    /** An OAuth2 client allowed to use the client_credentials grant. */
    public record Client(
            @NotBlank String id,
            @NotBlank @Size(min = 16, message = "must be at least 16 characters (API_CLIENT_SECRET)") String secret,
            @NotEmpty List<String> scopes) {}
}
