package com.robinmwaniki.emsgateway.security;

import java.net.InetSocketAddress;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import reactor.core.publisher.Mono;

/**
 * Uses the authenticated subject for per-user quotas and the socket peer
 * address for unauthenticated requests. Forwarded headers are deliberately
 * ignored so clients cannot choose their own rate-limit identity.
 */
@Component("principalOrClientKeyResolver")
public class RateLimitKeyResolver implements KeyResolver {

    @Override
    public Mono<String> resolve(org.springframework.web.server.ServerWebExchange exchange) {
        return exchange.getPrincipal()
                .cast(Authentication.class)
                .filter(Authentication::isAuthenticated)
                .filter(authentication -> !(authentication instanceof AnonymousAuthenticationToken))
                .map(Authentication::getName)
                .filter(name -> name != null && !name.isBlank())
                .map(name -> "user:" + name)
                .switchIfEmpty(Mono.defer(() -> clientAddressKey(exchange)));
    }

    private Mono<String> clientAddressKey(org.springframework.web.server.ServerWebExchange exchange) {
        InetSocketAddress remoteAddress = exchange.getRequest().getRemoteAddress();
        if (remoteAddress == null || remoteAddress.getAddress() == null) {
            return Mono.error(new IllegalStateException(
                    "Cannot safely resolve a client address for gateway rate limiting."));
        }
        return Mono.just("ip:" + remoteAddress.getAddress().getHostAddress());
    }
}
