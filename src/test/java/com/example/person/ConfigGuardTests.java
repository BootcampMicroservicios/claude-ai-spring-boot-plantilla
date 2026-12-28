package com.example.person;

import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.WebApplicationType;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The app must refuse to start with missing or placeholder secrets. */
class ConfigGuardTests {

    private void start(String... props) {
        new SpringApplicationBuilder(PersonApiApplication.class).web(WebApplicationType.NONE)
                .properties(props).properties("app.loki.url=http://localhost:1/unused").run().close();
    }

    @Test
    void failsWithoutSecrets() {
        assertThatThrownBy(() -> start("JWT_SECRET=", "API_CLIENT_SECRET=")).isInstanceOf(Exception.class);
    }

    @Test
    void failsWithPlaceholderJwtSecret() {
        assertThatThrownBy(() -> start("app.security.jwt-secret=change-me-change-me-change-me-change-me",
                "app.security.clients[0].secret=a-long-enough-client-secret"))
                .isInstanceOf(Exception.class);
    }
}
