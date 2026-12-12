package com.robinmwaniki.emsgateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.springSecurity;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Exercises the real Redis-backed route filter. CI supplies an isolated Redis
 * service; the upstream is deliberately unavailable so successful quota
 * admission is distinguishable from a 429 rejection without a live backend.
 */
@SpringBootTest(properties = {
        "EMS_API_URL=http://localhost:1",
        "GATEWAY_API_RATE_LIMIT_REPLENISH_RATE=1",
        "GATEWAY_API_RATE_LIMIT_BURST_CAPACITY=1"
})
class GatewayRateLimitingIntegrationTest {

    @Autowired
    private ApplicationContext context;

    private WebTestClient client;

    @BeforeEach
    void setUp() {
        client = WebTestClient.bindToApplicationContext(context)
                .apply(springSecurity())
                .configureClient()
                .build();
    }

    @Test
    void enforcesBurstLimitAndKeepsAuthenticatedUsersInSeparateBuckets() {
        String firstUser = "rate-limit-a-" + UUID.randomUUID();
        String secondUser = "rate-limit-b-" + UUID.randomUUID();

        int firstRequest = requestAs(firstUser);
        int secondRequest = requestAs(firstUser);
        int otherUserRequest = requestAs(secondUser);

        assertThat(firstRequest).isNotEqualTo(429);
        assertThat(secondRequest).isEqualTo(429);
        assertThat(otherUserRequest).isNotEqualTo(429);
    }

    private int requestAs(String subject) {
        return client.mutateWith(mockJwt().jwt(jwt -> jwt.subject(subject)))
                .get().uri("/api/employees")
                .exchange()
                .returnResult(String.class)
                .getStatus()
                .value();
    }
}
