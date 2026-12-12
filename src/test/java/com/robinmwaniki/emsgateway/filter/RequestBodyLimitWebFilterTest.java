package com.robinmwaniki.emsgateway.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.robinmwaniki.emsgateway.error.GatewayErrorResponseWriter;
import com.robinmwaniki.emsgateway.error.PayloadTooLargeException;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.util.unit.DataSize;

import java.util.concurrent.atomic.AtomicInteger;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

class RequestBodyLimitWebFilterTest {

    private final GatewayErrorResponseWriter writer = mock(GatewayErrorResponseWriter.class);
    private final RequestBodyLimitWebFilter filter =
            new RequestBodyLimitWebFilter(writer, DataSize.ofBytes(5));

    @Test
    void rejectsOversizedContentLengthBeforeReadingBody() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/upload")
                        .header("Content-Length", "6")
                        .build());
        when(writer.write(any(), eq(HttpStatus.PAYLOAD_TOO_LARGE),
                eq("REQUEST_TOO_LARGE"), anyString())).thenReturn(Mono.empty());

        filter.filter(exchange, ignored -> Mono.error(
                new AssertionError("An oversized fixed-length request must not reach the chain"))).block();

        verify(writer).write(eq(exchange), eq(HttpStatus.PAYLOAD_TOO_LARGE),
                eq("REQUEST_TOO_LARGE"),
                eq("The request body exceeds the maximum allowed size."));
    }

    @Test
    void rejectsStreamingBodyWhenCumulativeBytesExceedLimit() {
        DataBuffer oversized = DefaultDataBufferFactory.sharedInstance.wrap(new byte[6]);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/upload").body(Flux.just(oversized)));

        assertThatThrownBy(() -> filter.filter(exchange,
                forwarded -> forwarded.getRequest().getBody().then()).block())
                .isInstanceOf(PayloadTooLargeException.class);
    }

    @Test
    void allowsStreamingBodyAtTheConfiguredLimit() {
        DataBuffer accepted = DefaultDataBufferFactory.sharedInstance.wrap(new byte[5]);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/upload").body(Flux.just(accepted)));
        AtomicInteger received = new AtomicInteger();

        filter.filter(exchange, forwarded -> forwarded.getRequest().getBody()
                .doOnNext(buffer -> received.addAndGet(buffer.readableByteCount()))
                .then()).block();

        assertThat(received).hasValue(5);
    }
}
