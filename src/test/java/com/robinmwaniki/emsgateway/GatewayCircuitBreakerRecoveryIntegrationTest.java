package com.robinmwaniki.emsgateway;

import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.springSecurity;

import com.robinmwaniki.emsgateway.support.StubUpstream;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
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

/**
 * Exercises the configured API circuit breaker through the real gateway filter
 * and a controllable local upstream. Small thresholds are isolated to this test
 * context; production breaker thresholds and wait durations remain unchanged.
 */
@SpringBootTest
class GatewayCircuitBreakerRecoveryIntegrationTest {

    private static final StubUpstream API_UPSTREAM = StubUpstream.start("api", 500);

    @Autowired
    private ApplicationContext context;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    private WebTestClient webTestClient;

    @DynamicPropertySource
    static void circuitBreakerProperties(DynamicPropertyRegistry registry) {
        registry.add("EMS_API_URL", API_UPSTREAM::baseUrl);
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> "6379");
        registry.add("GATEWAY_CIRCUIT_BREAKER_WINDOW_SIZE", () -> "2");
        registry.add("GATEWAY_CIRCUIT_BREAKER_MINIMUM_CALLS", () -> "2");
        registry.add("GATEWAY_CIRCUIT_BREAKER_FAILURE_RATE", () -> "50");
        // Keep the breaker open long enough for deterministic assertions. The test
        // explicitly advances it to HALF_OPEN after the stub recovers.
        registry.add("GATEWAY_CIRCUIT_BREAKER_OPEN_WAIT", () -> "1m");
        registry.add("GATEWAY_CIRCUIT_BREAKER_HALF_OPEN_CALLS", () -> "1");
    }

    @BeforeEach
    void setUp() {
        API_UPSTREAM.setResponseStatus(500);
        webTestClient = WebTestClient.bindToApplicationContext(context)
                .apply(springSecurity())
                .configureClient()
                .build();
    }

    @AfterAll
    static void stopUpstream() {
        API_UPSTREAM.close();
    }

    @Test
    void opensOnRepeatedUpstreamServerErrorsAndClosesAfterSuccessfulHalfOpenProbe() {
        request().expectStatus().isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        request().expectStatus().isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);

        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker("emsApiCircuitBreaker");
        org.assertj.core.api.Assertions.assertThat(circuitBreaker.getState())
                .as("two configured upstream 5xx responses should open the API circuit breaker")
                .isEqualTo(CircuitBreaker.State.OPEN);

        request()
                .expectStatus().isEqualTo(HttpStatus.SERVICE_UNAVAILABLE)
                .expectBody()
                .jsonPath("$.errorCode").isEqualTo("UPSTREAM_UNAVAILABLE");

        API_UPSTREAM.setResponseStatus(200);
        circuitBreaker.transitionToHalfOpenState();

        org.assertj.core.api.Assertions.assertThat(circuitBreaker.getState())
                .as("the recovered upstream should be probed in HALF_OPEN state")
                .isEqualTo(CircuitBreaker.State.HALF_OPEN);

        request()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Stub-Upstream", "api");

        org.assertj.core.api.Assertions.assertThat(circuitBreaker.getState())
                .as("a successful half-open probe should close the circuit")
                .isEqualTo(CircuitBreaker.State.CLOSED);

        request()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Stub-Upstream", "api");
    }

    private WebTestClient.ResponseSpec request() {
        return webTestClient.mutateWith(mockJwt())
                .get()
                .uri("/api/employees")
                .exchange();
    }
}
