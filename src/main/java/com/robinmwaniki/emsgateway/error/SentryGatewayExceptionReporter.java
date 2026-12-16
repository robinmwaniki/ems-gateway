package com.robinmwaniki.emsgateway.error;

import io.sentry.Sentry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Optional Sentry adapter. The SDK is a no-op when no DSN is configured.
 */
@Component
public class SentryGatewayExceptionReporter implements GatewayExceptionReporter {

    private static final Logger log = LoggerFactory.getLogger(SentryGatewayExceptionReporter.class);

    @Override
    public void capture(Throwable failure) {
        try {
            Sentry.captureException(failure);
        } catch (RuntimeException reportingFailure) {
            // Monitoring must never prevent the gateway from returning its error response.
            log.warn("Unable to report gateway exception to Sentry");
        }
    }
}
