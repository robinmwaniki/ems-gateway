package com.robinmwaniki.emsgateway.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;

import com.robinmwaniki.emsgateway.error.GatewayErrorResponseWriter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import reactor.core.Disposable;
import reactor.core.publisher.Mono;

class ConcurrencyBulkheadGatewayFilterFactoryTest {

    private final GatewayErrorResponseWriter errors = mock(GatewayErrorResponseWriter.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    @Test
    void rejectsExcessConcurrencyAndReleasesPermitWhenRequestTerminates() {
        var factory = new ConcurrencyBulkheadGatewayFilterFactory(errors, meters);
        var config = new ConcurrencyBulkheadGatewayFilterFactory.Config();
        config.setMaxConcurrentRequests(1);
        GatewayFilter filter = factory.apply(config);

        var firstExchange = exchange();
        var rejectedExchange = exchange();
        var recoveredExchange = exchange();

        when(errors.write(eq(rejectedExchange), eq(HttpStatus.SERVICE_UNAVAILABLE),
                eq("UPSTREAM_CAPACITY_EXCEEDED"), anyString()))
                .thenAnswer(invocation -> {
                    rejectedExchange.getResponse().setStatusCode(HttpStatus.SERVICE_UNAVAILABLE);
                    return rejectedExchange.getResponse().setComplete();
                });

        GatewayFilterChain heldOpen = ignored -> Mono.never();
        Mono<Void> firstRequest = filter.filter(firstExchange, heldOpen);
        Disposable subscription = firstRequest.subscribe();

        filter.filter(rejectedExchange, ignored -> Mono.empty()).block();
        assertThat(rejectedExchange.getResponse().getStatusCode())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(meters.get("ems.gateway.bulkhead.rejected").counter().count()).isEqualTo(1);
        assertThat(meters.get("ems.gateway.bulkhead.active").gauge().value()).isEqualTo(1);

        subscription.dispose();
        filter.filter(recoveredExchange, ignored -> Mono.empty()).block();

        assertThat(meters.get("ems.gateway.bulkhead.active").gauge().value()).isZero();
    }

    @Test
    void releasesPermitWhenUpstreamFails() {
        var factory = new ConcurrencyBulkheadGatewayFilterFactory(errors, meters);
        var config = new ConcurrencyBulkheadGatewayFilterFactory.Config();
        config.setMaxConcurrentRequests(1);
        GatewayFilter filter = factory.apply(config);

        assertThatThrownBy(() -> filter.filter(exchange(),
                ignored -> Mono.error(new IllegalStateException("upstream failed"))).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("upstream failed");

        assertThat(meters.get("ems.gateway.bulkhead.active").gauge().value()).isZero();

        filter.filter(exchange(), ignored -> Mono.empty()).block();
        assertThat(meters.get("ems.gateway.bulkhead.active").gauge().value()).isZero();
    }

    @Test
    void keepsConcurrencyBoundedDuringAOneHundredRequestBurst() {
        var factory = new ConcurrencyBulkheadGatewayFilterFactory(errors, meters);
        var config = new ConcurrencyBulkheadGatewayFilterFactory.Config();
        config.setMaxConcurrentRequests(4);
        GatewayFilter filter = factory.apply(config);

        when(errors.write(any(ServerWebExchange.class), eq(HttpStatus.SERVICE_UNAVAILABLE),
                eq("UPSTREAM_CAPACITY_EXCEEDED"), anyString()))
                .thenAnswer(invocation -> {
                    ServerWebExchange rejected = invocation.getArgument(0);
                    rejected.getResponse().setStatusCode(HttpStatus.SERVICE_UNAVAILABLE);
                    return rejected.getResponse().setComplete();
                });

        List<Disposable> requests = new ArrayList<>();
        List<MockServerWebExchange> exchanges = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            MockServerWebExchange request = exchange();
            exchanges.add(request);
            requests.add(filter.filter(request, ignored -> Mono.never()).subscribe());
        }

        assertThat(meters.get("ems.gateway.bulkhead.active").gauge().value()).isEqualTo(4);
        assertThat(meters.get("ems.gateway.bulkhead.rejected").counter().count()).isEqualTo(96);
        assertThat(exchanges.stream()
                .filter(request -> request.getResponse().getStatusCode() == HttpStatus.SERVICE_UNAVAILABLE))
                .hasSize(96);

        requests.forEach(Disposable::dispose);
        assertThat(meters.get("ems.gateway.bulkhead.active").gauge().value()).isZero();
    }

    @Test
    void rejectsInvalidCapacityConfiguration() {
        var factory = new ConcurrencyBulkheadGatewayFilterFactory(errors, meters);
        var config = new ConcurrencyBulkheadGatewayFilterFactory.Config();
        config.setMaxConcurrentRequests(0);

        assertThatThrownBy(() -> factory.apply(config))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("greater than zero");
    }

    private MockServerWebExchange exchange() {
        return MockServerWebExchange.from(MockServerHttpRequest.get("/api/employees"));
    }
}
