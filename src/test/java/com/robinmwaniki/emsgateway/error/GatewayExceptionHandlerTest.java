package com.robinmwaniki.emsgateway.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.net.ConnectException;
import java.util.concurrent.TimeoutException;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.netty.handler.timeout.ReadTimeoutException;

import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ResponseStatusException;

/** Unit tests for safe gateway error mapping and selective exception reporting. */
class GatewayExceptionHandlerTest {

    private GatewayExceptionReporter reporter;
    private GatewayExceptionHandler handler;

    @BeforeEach
    void setUp() {
        reporter = mock(GatewayExceptionReporter.class);
        handler = new GatewayExceptionHandler(
                new GatewayErrorResponseWriter(JsonMapper.builder().build()), reporter);
    }

    @Test
    void mapsConnectionFailuresToServiceUnavailableAndReportsThem() {
        MockServerWebExchange exchange = exchange();
        ConnectException failure = new ConnectException("private-upstream-host");

        handler.handle(exchange, failure).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(exchange.getResponse().getHeaders().getFirst("X-Request-Id")).isNotBlank();
        verify(reporter).capture(failure);
    }

    @Test
    void mapsAnOpenCircuitToSafeServiceUnavailableWithoutReportingExpectedRejection() {
        MockServerWebExchange exchange = exchange();
        CallNotPermittedException failure = CallNotPermittedException
                .createCallNotPermittedException(CircuitBreaker.ofDefaults("emsApiCircuitBreaker"));

        handler.handle(exchange, failure).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        String body = exchange.getResponse().getBodyAsString().block();
        assertThat(body)
                .contains("\\"status\\":503")
                .contains("\\"errorCode\\":\\"UPSTREAM_UNAVAILABLE\\"")
                .contains("A required upstream service is temporarily unavailable.")
                .contains("\\"path\\":\\"/api/employees\\"")
                .doesNotContain("emsApiCircuitBreaker");
        assertThat(exchange.getResponse().getHeaders().getFirst("X-Request-Id"))
                .isEqualTo("request-12345");
        verify(reporter, never()).capture(failure);
    }

    @Test
    void mapsTimeoutsToGatewayTimeoutAndReportsThem() {
        MockServerWebExchange exchange = exchange();
        TimeoutException failure = new TimeoutException("private timeout detail");

        handler.handle(exchange, failure).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.GATEWAY_TIMEOUT);
        String body = exchange.getResponse().getBodyAsString().block();
        assertThat(body)
                .contains("\"status\":504")
                .contains("\"errorCode\":\"UPSTREAM_TIMEOUT\"")
                .contains("\"path\":\"/api/employees\"")
                .doesNotContain("private timeout detail");
        verify(reporter).capture(failure);
    }

    @Test
    void mapsNettyReadTimeoutsToGatewayTimeout() {
        MockServerWebExchange exchange = exchange();
        ReadTimeoutException failure = ReadTimeoutException.INSTANCE;

        handler.handle(exchange, failure).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.GATEWAY_TIMEOUT);
        assertThat(exchange.getResponse().getBodyAsString().block())
                .contains("UPSTREAM_TIMEOUT");
        verify(reporter).capture(failure);
    }

    @Test
    void mapsNotFoundToSafeClientErrorWithoutReportingExpectedClientErrors() {
        MockServerWebExchange exchange = exchange();
        ResponseStatusException failure = new ResponseStatusException(
                HttpStatus.NOT_FOUND, "internal route configuration");

        handler.handle(exchange, failure).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        String body = exchange.getResponse().getBodyAsString().block();
        assertThat(body)
                .contains("\"status\":404")
                .contains("\"errorCode\":\"REQUEST_REJECTED\"")
                .contains("The requested resource was not found.")
                .doesNotContain("internal route configuration");
        verify(reporter, never()).capture(failure);
    }

    @Test
    void reportsUpstreamGatewayFailuresButKeepsHostDetailsOutOfResponse() {
        MockServerWebExchange exchange = exchange();
        ResponseStatusException failure = new ResponseStatusException(
                HttpStatus.BAD_GATEWAY, "private-upstream.internal:8080");

        handler.handle(exchange, failure).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(exchange.getResponse().getBodyAsString().block())
                .contains("\"errorCode\":\"UPSTREAM_FAILURE\"")
                .contains("The upstream service returned an invalid response.")
                .doesNotContain("private-upstream.internal");
        verify(reporter).capture(failure);
    }

    @Test
    void doesNotReportOversizedClientRequests() {
        MockServerWebExchange exchange = exchange();
        PayloadTooLargeException failure = new PayloadTooLargeException();

        handler.handle(exchange, failure).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        verify(reporter, never()).capture(failure);
    }

    @Test
    void reportsUnexpectedServerFailuresWithoutLeakingDetailsToClient() {
        MockServerWebExchange exchange = exchange();
        IllegalStateException failure = new IllegalStateException("secret configuration value");

        handler.handle(exchange, failure).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(exchange.getResponse().getBodyAsString().block())
                .doesNotContain("secret configuration value")
                .contains("\"errorCode\":\"GATEWAY_ERROR\"");
        verify(reporter).capture(failure);
    }

    private MockServerWebExchange exchange() {
        return MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/employees")
                        .header("X-Request-Id", "request-12345")
                        .build());
    }
}
