package com.robinmwaniki.emsgateway.error;

/**
 * Signals that an incoming request body exceeded the configured gateway limit.
 */
public final class PayloadTooLargeException extends RuntimeException {

    public PayloadTooLargeException(long maximumBytes) {
        super("Request body exceeds the configured limit of " + maximumBytes + " bytes.");
    }
}
