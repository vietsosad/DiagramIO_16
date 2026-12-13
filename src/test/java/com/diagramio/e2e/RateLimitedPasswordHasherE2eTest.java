package com.diagramio.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/** HTTP test for the optional shared BCrypt budget, including equal responses for known and unknown accounts. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "diagramio.rate-limit.credentials-per-ip.capacity=1000000",
        "diagramio.rate-limit.refresh-per-ip.capacity=1000000",
        "diagramio.auth.hashing.rate-limit-enabled=true",
        "diagramio.auth.hashing.rate-limit-capacity=1",
        "diagramio.auth.hashing.rate-limit-period=1h"})
class RateLimitedPasswordHasherE2eTest extends E2eTestBase {

    @Test
    void exhaustedHashBudgetReturnsSameServiceUnavailableForKnownAndUnknownEmail() {
        String username = "hashcap" + uniq();
        String email = username + "@e2e.test";
        assertStatus(register(username, email, PASSWORD), 201); // consumes the only BCrypt token

        Res known = login(email, PASSWORD);
        Res unknown = login("missing-" + uniq() + "@e2e.test", PASSWORD);

        assertStatus(known, 503);
        assertStatus(unknown, 503);
        assertThat(known.header("Retry-After")).isEqualTo("3600");
        assertThat(unknown.header("Retry-After")).isEqualTo("3600");
        assertThat(known.json().path("message").asText()).isEqualTo(unknown.json().path("message").asText());
    }
}
