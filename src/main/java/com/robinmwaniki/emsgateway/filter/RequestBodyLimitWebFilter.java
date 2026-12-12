package com.robinmwaniki.emsgateway.filter;

import java.util.concurrent.atomic.AtomicLong;

import com.robinmwaniki.emsgateway.error.GatewayErrorResponseWriter;
import com.robinmwaniki.emsgateway.error.PayloadTooLargeException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Enforces a bounded request-body size without aggregating the body in memory.
 *
 * <p>The Content-Length check rejects oversized fixed-length requests before
 * consuming the body. Chunked and streaming requests are counted as buffers
 * arrive, and an over-limit buffer is released before the request is rejected.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 5)
public class RequestBodyLimitWebFilter implements WebFilter {

    private final GatewayErrorResponseWriter errorWriter;
    private final long maximumBytes;

    public RequestBodyLimitWebFilter(
            GatewayErrorResponseWriter errorWriter,
            @Value("${gateway.request.max-body-size:10MB}") DataSize maximumBodySize) {
        if (maximumBodySize == null || maximumBodySize.toBytes() <= 0) {
            throw new IllegalArgumentException("gateway.request.max-body-size must be greater than zero");
        }
        this.errorWriter = errorWriter;
        this.maximumBytes = maximumBodySize.toBytes();
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        long contentLength = exchange.getRequest().getHeaders().getContentLength();
        if (contentLength > maximumBytes) {
            return reject(exchange);
        }

        var limitedRequest = new ServerHttpRequestDecorator(exchange.getRequest()) {
            @Override
            public Flux<DataBuffer> getBody() {
                AtomicLong receivedBytes = new AtomicLong();
                return super.getBody().handle((buffer, sink) -> {
                    long total = receivedBytes.addAndGet(buffer.readableByteCount());
                    if (total > maximumBytes) {
                        DataBufferUtils.release(buffer);
                        sink.error(new PayloadTooLargeException(maximumBytes));
                    } else {
                        sink.next(buffer);
                    }
                });
            }
        };

        return chain.filter(exchange.mutate().request(limitedRequest).build());
    }

    private Mono<Void> reject(ServerWebExchange exchange) {
        return errorWriter.write(exchange, HttpStatus.PAYLOAD_TOO_LARGE,
                "REQUEST_TOO_LARGE", "The request body exceeds the maximum allowed size.");
    }
}
