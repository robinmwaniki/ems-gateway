package com.robinmwaniki.emsgateway.filter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicBoolean;

import com.robinmwaniki.emsgateway.error.GatewayErrorResponseWriter;
import tools.jackson.databind.json.JsonMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

class RequestBodySizeLimitFilterTest {

    private RequestBodySizeLimitFilter filter;

    @BeforeEach
    void setUp() {
        filter = new RequestBodySizeLimitFilter(
                new GatewayErrorResponseWriter(JsonMapper.builder().build()), 4, 4);
    }

    @Test
    void rejectsDeclaredContentLengthBeforeForwarding() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("http://localhost/api/employees")
                        .header("Content-Length", "5")
                        .build());

        filter.filter(exchange, forwarded -> {
            throw new AssertionError("Oversized request must not be forwarded");
        }).block();

        assertThat(exchange.getResponse().getStatusCode())
                .isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        assertThat(exchange.getResponse().getBodyAsString().block())
                .contains("\"errorCode\":\"REQUEST_TOO_LARGE\"")
                .contains("exceeds the allowed size");
    }

    @Test
    void rejectsChunkedBodyWhenStreamedBytesExceedLimit() {
        DefaultDataBufferFactory factory = new DefaultDataBufferFactory();
        Flux<DataBuffer> body = Flux.just(
                factory.wrap(new byte[] {1, 2, 3}),
                factory.wrap(new byte[] {4, 5}));
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("http://localhost/api/employees").body(body));

        AtomicBoolean forwarded = new AtomicBoolean();
        filter.filter(exchange, request -> {
            forwarded.set(true);
            return request.getRequest().getBody().then();
        }).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        assertThat(exchange.getResponse().getBodyAsString().block())
                .contains("\\\"errorCode\\\":\\\"REQUEST_TOO_LARGE\\\"");
        assertThat(forwarded).isFalse();
    }

    @Test
    void acceptsBodyAtTheConfiguredLimit() {
        DefaultDataBufferFactory factory = new DefaultDataBufferFactory();
        Flux<DataBuffer> body = Flux.just(factory.wrap(new byte[] {1, 2, 3, 4}));
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("http://localhost/finance/transactions").body(body));

        filter.filter(exchange, forwarded -> forwarded.getRequest().getBody().then()).block();

        assertThat(exchange.getResponse().getStatusCode()).isNull();
    }

    @Test
    void doesNotApplyApiLimitsToFrontendRequests() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("http://localhost/upload")
                        .header("Content-Length", "100")
                        .build());

        filter.filter(exchange, forwarded -> Mono.empty()).block();

        assertThat(exchange.getResponse().getStatusCode()).isNull();
    }
}
