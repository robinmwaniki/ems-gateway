package com.robinmwaniki.emsgateway.filter;

import java.util.concurrent.atomic.AtomicLong;

import com.robinmwaniki.emsgateway.error.GatewayErrorResponseWriter;
import com.robinmwaniki.emsgateway.error.PayloadTooLargeException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Enforces bounded request bodies on proxied API routes without aggregating them
 * in memory. Content-Length is rejected before reading; streaming/chunked bodies
 * are counted as buffers arrive.
 */
@Component
public class RequestBodySizeLimitFilter implements GlobalFilter, Ordered {

    private final GatewayErrorResponseWriter errors;
    private final long apiMaxBytes;
    private final long financeMaxBytes;

    public RequestBodySizeLimitFilter(
            GatewayErrorResponseWriter errors,
            @Value("${gateway.request-limits.api-max-bytes:10485760}") long apiMaxBytes,
            @Value("${gateway.request-limits.finance-max-bytes:10485760}") long financeMaxBytes) {
        if (apiMaxBytes < 1 || financeMaxBytes < 1) {
            throw new IllegalArgumentException("Request body limits must be greater than zero");
        }
        this.errors = errors;
        this.apiMaxBytes = apiMaxBytes;
        this.financeMaxBytes = financeMaxBytes;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getURI().getRawPath();
        long limit = limitFor(path);
        if (limit < 1) {
            return chain.filter(exchange);
        }

        long contentLength = exchange.getRequest().getHeaders().getContentLength();
        if (contentLength > limit) {
            return reject(exchange);
        }

        AtomicLong receivedBytes = new AtomicLong();
        ServerHttpRequest decoratedRequest = new ServerHttpRequestDecorator(exchange.getRequest()) {
            @Override
            public Flux<DataBuffer> getBody() {
                return super.getBody()
                        .<DataBuffer>handle((buffer, sink) -> {
                            long currentBytes = receivedBytes.addAndGet(buffer.readableByteCount());
                            if (currentBytes > limit) {
                                DataBufferUtils.release(buffer);
                                sink.error(new PayloadTooLargeException());
                            } else {
                                sink.next(buffer);
                            }
                        })
                        .doOnDiscard(DataBuffer.class, DataBufferUtils::release);
            }
        };

        return chain.filter(exchange.mutate().request(decoratedRequest).build());
    }

    private long limitFor(String path) {
        if (path.equals("/api") || path.startsWith("/api/")) {
            return apiMaxBytes;
        }
        if (path.equals("/finance") || path.startsWith("/finance/")) {
            return financeMaxBytes;
        }
        return -1;
    }

    private Mono<Void> reject(ServerWebExchange exchange) {
        return errors.write(exchange, HttpStatus.PAYLOAD_TOO_LARGE,
                "REQUEST_TOO_LARGE", "The request body exceeds the allowed size.");
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }
}
