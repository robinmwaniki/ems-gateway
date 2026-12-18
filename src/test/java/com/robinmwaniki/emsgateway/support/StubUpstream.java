package com.robinmwaniki.emsgateway.support;

import java.util.concurrent.atomic.AtomicInteger;

import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

/**
 * Small in-process HTTP upstream for gateway integration tests.
 * It binds to an ephemeral loopback port and exposes the received request URI
 * in a response header so route rewriting can be asserted without external services.
 */
public final class StubUpstream implements AutoCloseable {

    private final AtomicInteger responseStatus;
    private final AtomicInteger requestCount;
    private final DisposableServer server;

    private StubUpstream(AtomicInteger responseStatus, AtomicInteger requestCount, DisposableServer server) {
        this.responseStatus = responseStatus;
        this.requestCount = requestCount;
        this.server = server;
    }

    public static StubUpstream start(String name) {
        return start(name, 200);
    }

    public static StubUpstream start(String name, int initialStatus) {
        AtomicInteger status = new AtomicInteger(initialStatus);
        AtomicInteger requestCount = new AtomicInteger();
        DisposableServer server = HttpServer.create()
                .host("127.0.0.1")
                .port(0)
                .handle((request, response) -> {
                    requestCount.incrementAndGet();
                    return request.receive().aggregate().asString().defaultIfEmpty("")
                            .then(response
                                    .status(status.get())
                                    .header("Content-Type", "application/json")
                                    .header("X-Stub-Upstream", name)
                                    .header("X-Stub-Upstream-Uri", request.uri())
                                    .header("X-Stub-Authorization-Present",
                                            request.requestHeaders().contains("Authorization") ? "true" : "false")
                                    .headers(headers -> {
                                        String authenticatedUser = request.requestHeaders().get("X-Authenticated-User");
                                        String forwardedUser = request.requestHeaders().get("X-Forwarded-User");
                                        if (authenticatedUser != null) {
                                            headers.add("X-Stub-Authenticated-User", authenticatedUser);
                                        }
                                        if (forwardedUser != null) {
                                            headers.add("X-Stub-Forwarded-User", forwardedUser);
                                        }
                                    })
                                    .sendString(Mono.just("{\"upstream\":\"" + name + "\"}"))
                                    .then());
                })
                .bindNow();
        return new StubUpstream(status, requestCount, server);
    }

    public void setResponseStatus(int status) {
        responseStatus.set(status);
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.port();
    }

    public int requestCount() {
        return requestCount.get();
    }

    @Override
    public void close() {
        server.disposeNow();
    }
}
