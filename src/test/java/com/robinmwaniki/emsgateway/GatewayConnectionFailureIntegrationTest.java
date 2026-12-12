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
 * Verifies that unreachable API and Finance upstreams become the stable 503
 * contract. Locally reserved-then-released ports make the failures deterministic
 * and avoid requiring external services.
 */
@SpringBootTest
class GatewayConnectionFailureIntegrationTest {

    private static final int UNAVAILABLE_API_PORT = findUnusedPort();
    private static final int UNAVAILABLE_FINANCE_PORT = findUnusedPort();

    @Autowired
    private ApplicationContext context;

    private WebTestClient webTestClient;

    @DynamicPropertySource
    static void upstreamProperties(DynamicPropertyRegistry registry) {
        registry.add("EMS_API_URL", () -> "http://127.0.0.1:" + UNAVAILABLE_API_PORT);
        registry.add("FINANCE_URL", () -> "http://127.0.0.1:" + UNAVAILABLE_FINANCE_PORT);
    }

    @BeforeEach
    void setUp() {
        webTestClient = WebTestClient.bindToApplicationContext(context)
                .apply(springSecurity())
                .configureClient()
                .build();
    }

    @Test
    void convertsAnApiUpstreamConnectionFailureIntoTheStandardUnavailableContract() {
        assertUnavailable("/api/employees", "api-connection-failure-regression-123");
    }

    @Test
    void convertsAFinanceUpstreamConnectionFailureIntoTheStandardUnavailableContract() {
        assertUnavailable("/finance/reports/summary",
                "finance-connection-failure-regression-123");
    }

    private void assertUnavailable(String path, String requestId) {
        webTestClient.mutateWith(mockJwt())
                .get()
                .uri(path)
                .header("X-Request-Id", requestId)
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.SERVICE_UNAVAILABLE)
                .expectHeader().contentTypeCompatibleWith("application/json")
                .expectHeader().valueEquals("X-Request-Id", requestId)
                .expectBody()
                .jsonPath("$.status").isEqualTo(503)
                .jsonPath("$.errorCode").isEqualTo("UPSTREAM_UNAVAILABLE")
                .jsonPath("$.message").isEqualTo("A required upstream service is unavailable.")
                .jsonPath("$.path").isEqualTo(path);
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
