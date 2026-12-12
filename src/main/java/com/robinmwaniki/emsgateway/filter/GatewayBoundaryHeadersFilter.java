package com.robinmwaniki.emsgateway.filter;

import java.util.List;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

/**
 * Establishes a small set of trusted HTTP boundary rules before routing.
 *
 * <p>Forwarding and identity headers supplied by clients are removed. A trusted
 * ingress may add forwarding metadata after this boundary; the gateway itself
 * does not use client-provided values to establish the original client address.
 */
@Component
public class GatewayBoundaryHeadersFilter implements GlobalFilter, Ordered {

    private static final List<String> UNTRUSTED_HEADERS = List.of(
            "Forwarded",
            "X-Forwarded-For",
            "X-Forwarded-Host",
            "X-Forwarded-Port",
            "X-Forwarded-Proto",
            "X-Forwarded-Prefix",
            "X-Real-IP",
            "X-User-Id",
            "X-User-Roles",
            "X-Authenticated-User");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerWebExchange sanitized = exchange.mutate()
                .request(request -> request.headers(headers ->
                        UNTRUSTED_HEADERS.forEach(headers::remove)))
                .build();

        HttpHeaders responseHeaders = sanitized.getResponse().getHeaders();
        responseHeaders.setIfAbsent("X-Content-Type-Options", "nosniff");
        responseHeaders.setIfAbsent("X-Frame-Options", "DENY");
        responseHeaders.setIfAbsent("Referrer-Policy", "no-referrer");
        responseHeaders.setIfAbsent("Permissions-Policy",
                "camera=(), microphone=(), geolocation=()");
        responseHeaders.setIfAbsent("Cache-Control", "no-store");

        if (sanitized.getRequest().getURI().getScheme().equalsIgnoreCase("https")) {
            responseHeaders.setIfAbsent("Strict-Transport-Security",
                    "max-age=31536000; includeSubDomains");
        }

        return chain.filter(sanitized);
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 20;
    }
}
