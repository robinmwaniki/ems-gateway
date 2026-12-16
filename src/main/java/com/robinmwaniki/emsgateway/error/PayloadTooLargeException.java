package com.robinmwaniki.emsgateway.error;

/**
 * Signals that a streamed request body exceeded the gateway's configured limit.
 */
public class PayloadTooLargeException extends RuntimeException {

    public PayloadTooLargeException() {
        super("Request body exceeded the configured gateway limit.");
    }
}
