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
    void mapsTimeoutsToGatewayTimeout() {
        MockServerWebExchange exchange = exchange();

        handler.handle(exchange, new TimeoutException("upstream timed out")).block();

        assertThat(exchange.getResponse().getStatusCode())
                .isEqualTo(HttpStatus.GATEWAY_TIMEOUT);
    }

    @Test
    void hidesUnexpectedExceptionDetails() {
        MockServerWebExchange exchange = exchange();

        handler.handle(exchange, new IllegalStateException("secret configuration value")).block();

        assertThat(exchange.getResponse().getStatusCode())
                .isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    private MockServerWebExchange exchange() {
        return MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/employees").build());
    }
}