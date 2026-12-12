package com.robinmwaniki.emsgateway;

import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.springSecurity;

import java.io.IOException;
import java.net.ServerSocket;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Verifies that an unreachable API upstream becomes the stable 503 contract.
 * A locally reserved-then-released port makes the failure deterministic and
 * avoids requiring an external service.
 */
@SpringBootTest
class GatewayConnectionFailureIntegrationTest {

    private static final int UNAVAILABLE_PORT = findUnusedPort();

    @Autowired
    private ApplicationContext context;

    private WebTestClient webTestClient;

    @DynamicPropertySource
    static void upstreamProperties(DynamicPropertyRegistry registry) {
        registry.add("EMS_API_URL", () -> "http://127.0.0.1:" + UNAVAILABLE_PORT);
    }

    @BeforeEach
    void setUp() {
        webTestClient = WebTestClient.bindToApplicationContext(context)
                .apply(springSecurity())
                .configureClient()
                .build();
    }

    @Test
    void convertsAnUpstreamConnectionFailureIntoTheStandardUnavailableContract() {
        webTestClient.mutateWith(mockJwt())
                .get()
                .uri("/api/employees")
                .header("X-Request-Id", "connection-failure-regression-123")
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.SERVICE_UNAVAILABLE)
                .expectHeader().contentTypeCompatibleWith("application/json")
                .expectHeader().valueEquals("X-Request-Id", "connection-failure-regression-123")
                .expectBody()
                .jsonPath("$.status").isEqualTo(503)
                .jsonPath("$.errorCode").isEqualTo("UPSTREAM_UNAVAILABLE")
                .jsonPath("$.message").isEqualTo("A required upstream service is unavailable.")
                .jsonPath("$.path").isEqualTo("/api/employees");
    }

    private static int findUnusedPort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            socket.setReuseAddress(false);
            return socket.getLocalPort();
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
