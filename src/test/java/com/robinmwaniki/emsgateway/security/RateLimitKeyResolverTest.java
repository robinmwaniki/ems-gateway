package com.robinmwaniki.emsgateway.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import java.net.InetSocketAddress;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.authentication.TestingAuthenticationToken;

import reactor.core.publisher.Mono;

class RateLimitKeyResolverTest {

    private final RateLimitKeyResolver resolver = new RateLimitKeyResolver();

    @Test
    void isolatesAuthenticatedUsersByPrincipalName() {
        var authentication = new TestingAuthenticationToken(
                "employee-123", "not-a-real-password", "ROLE_EMPLOYEE");
        var exchange = MockServerWebExchange.builder(
                MockServerHttpRequest.get("/api/employees")
                        .remoteAddress(new InetSocketAddress("192.0.2.10", 12345)))
                .principal(Mono.just(authentication))
                .build();

        assertThat(resolver.resolve(exchange).block()).isEqualTo("user:employee-123");
    }

    @Test
    void usesSocketPeerAddressWhenNoAuthenticatedPrincipalExists() throws Exception {
        var address = new InetSocketAddress(InetAddress.getByName("192.0.2.20"), 12345);
        var exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/public").remoteAddress(address));

        assertThat(resolver.resolve(exchange).block()).isEqualTo("ip:192.0.2.20");
    }

    @Test
    void failsClosedWhenClientAddressCannotBeDetermined() {
        var exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/public"));

        assertThatThrownBy(() -> resolver.resolve(exchange).block())
                .hasMessageContaining("Cannot safely resolve a client address");
    }
}
