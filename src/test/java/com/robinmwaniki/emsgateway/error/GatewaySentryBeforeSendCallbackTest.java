package com.robinmwaniki.emsgateway.error;

import static org.assertj.core.api.Assertions.assertThat;

import io.sentry.Request;
import io.sentry.SentryEvent;
import io.sentry.SentryOptions;
import io.sentry.protocol.User;
import org.junit.jupiter.api.Test;

class GatewaySentryBeforeSendCallbackTest {

    private final GatewaySentryBeforeSendCallback callback = new GatewaySentryBeforeSendCallback();

    @Test
    void removesRequestAndUserContextBeforeSendingEvent() {
        SentryEvent event = new SentryEvent();
        Request request = new Request();
        request.setUrl("https://gateway.example/api/employees?token=secret");
        request.setData("{\"password\":\"secret\"}");
        request.setCookies("session=secret");
        request.setHeaders(java.util.Map.of("Authorization", "Bearer secret"));
        event.setRequest(request);
        event.setUser(new User());

        SentryEvent sanitized = callback.execute(event, new SentryOptions().getSerializer().serialize(new SentryEvent()) == null
                ? null : new io.sentry.Hint());

        assertThat(sanitized.getRequest()).isNull();
        assertThat(sanitized.getUser()).isNull();
    }
}
