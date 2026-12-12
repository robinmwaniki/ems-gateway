package com.robinmwaniki.emsgateway;

import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.springSecurity;

import java.time.Duration;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

/**
 * Exercises the configured gateway HTTP-client response timeout for API and
 * Finance routes against a deterministic local upstream. No external service
 * or identity provider is used.
 */
@SpringBootTest(properties = "spring.cloud.gateway.server.webflux.httpclient.response-timeout=150ms")
class GatewayTimeoutIntegrationTest {

    private static final DisposableServer SLOW_UPSTREAM = HttpServer.create()
            .host("127.0.0.1")
            .port(0)
            .route(routes -> routes.get("/api/**", (request, response) -> response
                    .status(HttpStatus.OK.value())
                    .sendString(Mono.delay(Duration.ofSeconds(2)).thenReturn("late response"))
                    .then())
                    .get("/reports/**", (request, response) -> response
                            .status(HttpStatus.OK.value())
                            .sendString(Mono.delay(Duration.ofSeconds(2)).thenReturn("late response"))
                            .then()))
            .bindNow();

    @Autowired
    private ApplicationContext context;

    private WebTestClient webTestClient;

    @DynamicPropertySource
    static void upstreamProperties(DynamicPropertyRegistry registry) {
        registry.add("EMS_API_URL", () -> "http://127.0.0.1:" + SLOW_UPSTREAM.port());
        registry.add("FINANCE_URL", () -> "http://127.0.0.1:" + SLOW_UPSTREAM.port());
    }

    @BeforeEach
    void setUp() {
        webTestClient = WebTestClient.bindToApplicationContext(context)
                .apply(springSecurity())
                .configureClient()
                .build();
    }

    @AfterAll
    static void stopUpstream() {
        SLOW_UPSTREAM.disposeNow();
    }

    @Test
    void convertsAnUpstreamResponseTimeoutIntoTheStandardGatewayTimeoutContract() {
        assertGatewayTimeout("/api/employees", "api-timeout-regression-123");
    }

    @Test
    void convertsAFinanceUpstreamResponseTimeoutIntoTheStandardGatewayTimeoutContract() {
        assertGatewayTimeout("/finance/reports/summary", "finance-timeout-regression-123");
    }

    private void assertGatewayTimeout(String path, String requestId) {
        webTestClient.mutateWith(mockJwt())
                .get()
                .uri(path)
                .header("X-Request-Id", requestId)
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.GATEWAY_TIMEOUT)
                .expectHeader().contentTypeCompatibleWith("application/json")
                .expectHeader().valueEquals("X-Request-Id", requestId)
                .expectBody()
                .jsonPath("$.status").isEqualTo(504)
                .jsonPath("$.errorCode").isEqualTo("UPSTREAM_TIMEOUT")
                .jsonPath("$.message").isEqualTo("The upstream service did not respond in time.")
                .jsonPath("$.path").isEqualTo(path);
    }
}
