package com.robinmwaniki.emsgateway.filter;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;

import reactor.core.publisher.Mono;

class GatewayBoundaryHeadersFilterTest {

    private final GatewayBoundaryHeadersFilter filter = new GatewayBoundaryHeadersFilter();

    @Test
    void removesClientSuppliedForwardingAndIdentityHeaders() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://localhost/api/employees")
                        .header("X-Forwarded-For", "203.0.113.10")
                        .header("Forwarded", "for=203.0.113.10")
                        .header("X-User-Id", "administrator")
                        .header("X-User-Roles", "ROLE_ADMIN")
                        .header("Authorization", "Bearer safe-test-token")
                        .build());

        filter.filter(exchange, forwarded -> {
            assertThat(forwarded.getRequest().getHeaders()).doesNotContainKey("X-Forwarded-For");
            assertThat(forwarded.getRequest().getHeaders()).doesNotContainKey("Forwarded");
            assertThat(forwarded.getRequest().getHeaders()).doesNotContainKey("X-User-Id");
            assertThat(forwarded.getRequest().getHeaders()).doesNotContainKey("X-User-Roles");
            assertThat(forwarded.getRequest().getHeaders()).containsKey("Authorization");
            return Mono.empty();
        }).block();
    }

    @Test
    void addsDefensiveResponseHeadersWithoutOverwritingExistingValues() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://localhost/api/employees").build());
        exchange.getResponse().getHeaders().set("X-Frame-Options", "SAMEORIGIN");

        filter.filter(exchange, forwarded -> Mono.empty()).block();

        assertThat(exchange.getResponse().getHeaders().getFirst("X-Content-Type-Options"))
                .isEqualTo("nosniff");
        assertThat(exchange.getResponse().getHeaders().getFirst("X-Frame-Options"))
                .isEqualTo("SAMEORIGIN");
        assertThat(exchange.getResponse().getHeaders().getFirst("Referrer-Policy"))
                .isEqualTo("no-referrer");
    }

    @Test
    void addsHstsOnlyForHttpsRequests() {
        MockServerWebExchange http = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://localhost/api/employees").build());
        MockServerWebExchange https = MockServerWebExchange.from(
                MockServerHttpRequest.get("https://localhost/api/employees").build());

        filter.filter(http, forwarded -> Mono.empty()).block();
        filter.filter(https, forwarded -> Mono.empty()).block();

        assertThat(http.getResponse().getHeaders()).doesNotContainKey("Strict-Transport-Security");
        assertThat(https.getResponse().getHeaders().getFirst("Strict-Transport-Security"))
                .contains("max-age=31536000");
    }
}
