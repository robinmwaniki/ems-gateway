package com.robinmwaniki.emsgateway;

import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.springSecurity;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Confirms that a Redis outage does not silently disable the gateway quota.
 * This context deliberately points Redis at a closed local port.
 */
@SpringBootTest(properties = {
        "EMS_API_URL=http://localhost:1",
        "spring.data.redis.host=127.0.0.1",
        "spring.data.redis.port=1"
})
class GatewayRateLimiterRedisOutageTest {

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
    void rejectsAuthenticatedApiRequestsWhenRedisIsUnavailable() {
        client.mutateWith(mockJwt())
                .get().uri("/api/employees")
                .exchange()
                .expectStatus().isEqualTo(503);
    }
}
