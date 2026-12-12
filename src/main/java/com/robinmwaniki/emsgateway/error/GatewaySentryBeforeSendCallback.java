package com.robinmwaniki.emsgateway.error;

import io.sentry.Hint;
import io.sentry.SentryEvent;
import io.sentry.SentryOptions;
import org.springframework.stereotype.Component;

/**
 * Removes request and user context before an event leaves the gateway.
 *
 * <p>Gateway errors are actionable from the exception and server-side stack
 * trace. Request headers, cookies, body, URL, query parameters and user identity
 * are deliberately not exported to the monitoring provider.
 */
@Component
public class GatewaySentryBeforeSendCallback implements SentryOptions.BeforeSendCallback {

    @Override
    public SentryEvent execute(SentryEvent event, Hint hint) {
        event.setRequest(null);
        event.setUser(null);
        return event;
    }
}
