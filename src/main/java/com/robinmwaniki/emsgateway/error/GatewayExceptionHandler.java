package com.robinmwaniki.emsgateway.error;

import java.net.ConnectException;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.concurrent.TimeoutException;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;

import io.netty.handler.timeout.ReadTimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.cloud.gateway.support.ServiceUnavailableException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;

import reactor.core.Exceptions;
import reactor.core.publisher.Mono;

/**
 * Converts uncaught reactive gateway failures into the public error contract.
 * Authentication and authorization failures are handled by the security chain.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GatewayExceptionHandler implements WebExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GatewayExceptionHandler.class);

    private final GatewayErrorResponseWriter writer;
    private final GatewayExceptionReporter reporter;

    public GatewayExceptionHandler(
            GatewayErrorResponseWriter writer,
            GatewayExceptionReporter reporter) {
        this.writer = writer;
        this.reporter = reporter;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable failure) {
        Throwable cause = Exceptions.unwrap(failure);

        if (exchange.getResponse().isCommitted()) {
            return Mono.error(failure);
        }

        // Spring Cloud Gateway's CircuitBreaker filter emits this exception when
        // the breaker is OPEN; it is distinct from Resilience4j's direct
        // CallNotPermittedException and must retain the public 503 contract.
        if (hasCause(failure, ServiceUnavailableException.class)
                || hasCause(failure, CallNotPermittedException.class)) {
            return writer.write(exchange, HttpStatus.SERVICE_UNAVAILABLE,
                    "UPSTREAM_UNAVAILABLE", "A required upstream service is temporarily unavailable.");
        }
        if (hasCause(failure, PayloadTooLargeException.class)) {
            return writer.write(exchange, HttpStatus.PAYLOAD_TOO_LARGE,
                    "REQUEST_TOO_LARGE", "The request body exceeds the allowed size.");
        }
        if (hasTimeoutCause(failure)) {
            report(cause);
            return writer.write(exchange, HttpStatus.GATEWAY_TIMEOUT,
                    "UPSTREAM_TIMEOUT", "The upstream service did not respond in time.");
        }
        if (hasCause(failure, ConnectException.class)
                || hasCause(failure, UnknownHostException.class)) {
            report(cause);
            return writer.write(exchange, HttpStatus.SERVICE_UNAVAILABLE,
                    "UPSTREAM_UNAVAILABLE", "A required upstream service is unavailable.");
        }
        ResponseStatusException responseStatus = findCause(failure, ResponseStatusException.class);
        if (responseStatus != null) {
            HttpStatus status = HttpStatus.resolve(responseStatus.getStatusCode().value());
            if (status != null && status.is4xxClientError()) {
                return writer.write(exchange, responseStatus.getStatusCode(),
                        "REQUEST_REJECTED", safeClientMessage(status));
            }
            if (status == HttpStatus.BAD_GATEWAY
                    || status == HttpStatus.SERVICE_UNAVAILABLE
                    || status == HttpStatus.GATEWAY_TIMEOUT) {
                report(cause);
                return writer.write(exchange, responseStatus.getStatusCode(),
                        "UPSTREAM_FAILURE", safeUpstreamMessage(status));
            }
        }

        log.error("Unhandled gateway failure type={}", failure.getClass().getName(), failure);
        report(cause);
        return writer.write(exchange, HttpStatus.INTERNAL_SERVER_ERROR,
                "GATEWAY_ERROR", "An unexpected gateway error occurred.");
    }

    private boolean hasCause(Throwable failure, Class<? extends Throwable> type) {
        return findCause(failure, type) != null;
    }

    private <T extends Throwable> T findCause(Throwable failure, Class<T> type) {
        Throwable current = Exceptions.unwrap(failure);
        while (current != null) {
            if (type.isInstance(current)) {
                return type.cast(current);
            }
            Throwable next = current.getCause();
            if (next == current) {
                break;
            }
            current = next;
        }
        return null;
    }

    private boolean hasTimeoutCause(Throwable failure) {
        Throwable current = Exceptions.unwrap(failure);
        while (current != null) {
            if (current instanceof TimeoutException || current instanceof ReadTimeoutException
                    || current.getClass().getSimpleName().toLowerCase(Locale.ROOT).contains("timeout")) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private void report(Throwable failure) {
        reporter.capture(failure);
    }

    private String safeUpstreamMessage(HttpStatus status) {
        return switch (status) {
            case BAD_GATEWAY -> "The upstream service returned an invalid response.";
            case SERVICE_UNAVAILABLE -> "A required upstream service is unavailable.";
            case GATEWAY_TIMEOUT -> "The upstream service did not respond in time.";
            default -> "The upstream service failed.";
        };
    }

    private String safeClientMessage(HttpStatus status) {
        return switch (status) {
            case NOT_FOUND -> "The requested resource was not found.";
            case METHOD_NOT_ALLOWED -> "The requested method is not supported.";
            case BAD_REQUEST -> "The request could not be processed.";
            default -> "The request was rejected.";
        };
    }
}
