package com.robinmwaniki.emsgateway.filter;

import java.util.Optional;

import com.robinmwaniki.emsgateway.error.GatewayErrorResponseWriter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Enforces bounded request bodies before proxying API and Finance traffic.
 * Bodies are buffered only up to the configured limit so an oversized
 * streaming request cannot partially reach an upstream service.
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
        if (apiMaxBytes < 1 || financeMaxBytes < 1
                || apiMaxBytes > Integer.MAX_VALUE || financeMaxBytes > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Request body limits must be between 1 and "
                    + Integer.MAX_VALUE + " bytes");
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

        return DataBufferUtils.join(exchange.getRequest().getBody(), (int) limit)
                .map(buffer -> {
                    try {
                        byte[] bytes = new byte[buffer.readableByteCount()];
                        buffer.read(bytes);
                        return Optional.of(bytes);
                    } finally {
                        DataBufferUtils.release(buffer);
                    }
                })
                .defaultIfEmpty(Optional.empty())
                .flatMap(body -> {
                    if (body.isEmpty()) {
                        return chain.filter(exchange);
                    }
                    ServerHttpRequest decoratedRequest = requestWithBufferedBody(
                            exchange.getRequest(), body.orElseThrow(), exchange.getResponse().bufferFactory());
                    return chain.filter(exchange.mutate().request(decoratedRequest).build());
                })
                .onErrorResume(DataBufferLimitException.class, ignored -> reject(exchange));
    }

    private ServerHttpRequest requestWithBufferedBody(
            ServerHttpRequest request, byte[] body, DataBufferFactory bufferFactory) {
        HttpHeaders headers = new HttpHeaders();
        headers.putAll(request.getHeaders());
        headers.remove(HttpHeaders.TRANSFER_ENCODING);
        headers.setContentLength(body.length);

        return new ServerHttpRequestDecorator(request) {
            @Override
            public HttpHeaders getHeaders() {
                return headers;
            }

            @Override
            public Flux<DataBuffer> getBody() {
                return Flux.defer(() -> Flux.just(
                        bufferFactory.wrap(body)));
            }
        };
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
