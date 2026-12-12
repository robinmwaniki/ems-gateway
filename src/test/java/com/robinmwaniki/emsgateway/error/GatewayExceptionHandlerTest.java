package com.robinmwaniki.emsgateway.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.ConnectException;
import java.util.concurrent.TimeoutException;

import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ResponseStatusException;

/** Unit tests for mapping infrastructure failures to safe gateway responses. */
class GatewayExceptionHandlerTest {

    private GatewayExceptionHandler handler;

    @BeforeEach
    void setUp() {
        handler = new GatewayExceptionHandler(
                new GatewayErrorResponseWriter(JsonMapper.builder().build()));
    }

    @Test
    void mapsConnectionFailuresToServiceUnavailable() {
        MockServerWebExchange exchange = exchange();

        handler.handle(exchange, new ConnectException("private-upstream-host")).block();

        assertThat(exchange.getResponse().getStatusCode())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(exchange.getResponse().getHeaders().getFirst("X-Request-Id"))
                .isNotBlank();
    }

    @Test
    void mapsTimeoutsToGatewayTimeoutWithStableErrorBody() {
        MockServerWebExchange exchange = exchange();

        handler.handle(exchange, new TimeoutException("private timeout detail")).block();

        assertThat(exchange.getResponse().getStatusCode())
                .isEqualTo(HttpStatus.GATEWAY_TIMEOUT);
        String body = exchange.getResponse().getBodyAsString().block();
        assertThat(body)
                .contains("\"status\":504")
                .contains("\"errorCode\":\"UPSTREAM_TIMEOUT\"")
                .contains("\"path\":\"/api/employees\"")
                .doesNotContain("private timeout detail");
    }

    @Test
    void mapsNotFoundStatusToSafeClientErrorWithoutLeakingReason() {
        MockServerWebExchange exchange = exchange();

        handler.handle(exchange, new ResponseStatusException(
                HttpStatus.NOT_FOUND, "internal route configuration")).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        String body = exchange.getResponse().getBodyAsString().block();
        assertThat(body)
                .contains("\"status\":404")
                .contains("\"errorCode\":\"REQUEST_REJECTED\"")
                .contains("The requested resource was not found.")
                .doesNotContain("internal route configuration");
    }

    @Test
    void mapsBadGatewayStatusToSafeUpstreamErrorWithoutLeakingHost() {
        MockServerWebExchange exchange = exchange();

        handler.handle(exchange, new ResponseStatusException(
                HttpStatus.BAD_GATEWAY, "private-upstream.internal:8080")).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        String body = exchange.getResponse().getBodyAsString().block();
        assertThat(body)
                .contains("\"status\":502")
                .contains("\"errorCode\":\"UPSTREAM_FAILURE\"")
                .contains("The upstream service returned an invalid response.")
                .doesNotContain("private-upstream.internal");
    }

    @Test
    void mapsOversizedRequestBodiesToPayloadTooLarge() {
        MockServerWebExchange exchange = exchange();

        handler.handle(exchange, new PayloadTooLargeException()).block();

        assertThat(exchange.getResponse().getStatusCode())
                .isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        assertThat(exchange.getResponse().getBodyAsString().block())
                .contains("\\"errorCode\\":\\"REQUEST_TOO_LARGE\\"")
                .contains("exceeds the allowed size");
    }

    @Test
    void hidesUnexpectedExceptionDetails() {
        MockServerWebExchange exchange = exchange();

        handler.handle(exchange, new IllegalStateException("secret configuration value")).block();

        assertThat(exchange.getResponse().getStatusCode())
                .isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(exchange.getResponse().getBodyAsString().block())
                .doesNotContain("secret configuration value")
                .contains("\"errorCode\":\"GATEWAY_ERROR\"");
    }

    private MockServerWebExchange exchange() {
        return MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/employees")
                        .header("X-Request-Id", "request-12345")
                        .build());
    }
}
