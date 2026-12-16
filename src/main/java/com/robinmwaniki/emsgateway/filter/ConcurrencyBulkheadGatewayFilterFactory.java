package com.robinmwaniki.emsgateway.filter;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;

import com.robinmwaniki.emsgateway.error.GatewayErrorResponseWriter;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.factory.AbstractGatewayFilterFactory;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import reactor.core.publisher.Mono;

/**
 * Non-blocking, route-scoped concurrency limit. Requests beyond the configured
 * capacity are rejected immediately; no request thread waits for a permit.
 */
@Component
public class ConcurrencyBulkheadGatewayFilterFactory
        extends AbstractGatewayFilterFactory<ConcurrencyBulkheadGatewayFilterFactory.Config> {

    private static final String REJECTION_CODE = "UPSTREAM_CAPACITY_EXCEEDED";

    private final GatewayErrorResponseWriter errors;
    private final MeterRegistry meterRegistry;
    private final ConcurrentMap<String, BulkheadState> states = new ConcurrentHashMap<>();

    public ConcurrencyBulkheadGatewayFilterFactory(
            GatewayErrorResponseWriter errors,
            MeterRegistry meterRegistry) {
        super(Config.class);
        this.errors = errors;
        this.meterRegistry = meterRegistry;
    }

    @Override
    public GatewayFilter apply(Config config) {
        if (config.getMaxConcurrentRequests() < 1) {
            throw new IllegalArgumentException("maxConcurrentRequests must be greater than zero");
        }

        return (exchange, chain) -> {
            Route route = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR);
            String routeId = route == null ? "unknown" : route.getId();
            BulkheadState state = states.computeIfAbsent(
                    routeId, ignored -> registerState(routeId, config.getMaxConcurrentRequests()));

            if (!state.semaphore.tryAcquire()) {
                state.rejected.increment();
                return errors.write(exchange, HttpStatus.SERVICE_UNAVAILABLE,
                        REJECTION_CODE, "The upstream is currently at capacity. Retry later.");
            }

            state.active.incrementAndGet();
            return Mono.defer(() -> chain.filter(exchange))
                    .doFinally(signal -> {
                        state.active.decrementAndGet();
                        state.semaphore.release();
                    });
        };
    }

    private BulkheadState registerState(String routeId, int capacity) {
        BulkheadState state = new BulkheadState(capacity,
                Counter.builder("ems.gateway.bulkhead.rejected")
                        .description("Requests rejected because an upstream concurrency limit was reached")
                        .tag("route", routeId)
                        .register(meterRegistry));

        Gauge.builder("ems.gateway.bulkhead.active", state.active, AtomicInteger::get)
                .description("Currently active requests admitted by the route bulkhead")
                .tag("route", routeId)
                .register(meterRegistry);
        Gauge.builder("ems.gateway.bulkhead.capacity", state, BulkheadState::capacity)
                .description("Configured concurrent request capacity for the route")
                .tag("route", routeId)
                .register(meterRegistry);
        return state;
    }

    private static final class BulkheadState {
        private final Semaphore semaphore;
        private final AtomicInteger active = new AtomicInteger();
        private final Counter rejected;

        private BulkheadState(int capacity, Counter rejected) {
            this.semaphore = new Semaphore(capacity, true);
            this.rejected = rejected;
        }

        private int capacity() {
            return semaphore.availablePermits() + active.get();
        }
    }

    public static class Config {
        private int maxConcurrentRequests = 50;

        public int getMaxConcurrentRequests() {
            return maxConcurrentRequests;
        }

        public void setMaxConcurrentRequests(int maxConcurrentRequests) {
            this.maxConcurrentRequests = maxConcurrentRequests;
        }
    }
}
