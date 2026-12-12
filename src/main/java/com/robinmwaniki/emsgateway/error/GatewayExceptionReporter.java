package com.robinmwaniki.emsgateway.error;

/**
 * Reports selected server-side gateway failures to the configured error monitor.
 */
public interface GatewayExceptionReporter {

    /**
     * Reports a failure without attaching request headers, body, or user context.
     */
    void capture(Throwable failure);
}
