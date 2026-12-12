package com.robinmwaniki.emsgateway.support;

import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

/**
 * Small in-process HTTP upstream for gateway integration tests.
 * It binds to an ephemeral loopback port and exposes the received request URI
 * in a response header so route rewriting can be asserted without external services.
 */
public final class StubUpstream implements AutoCloseable {

    private final String name;
    private final DisposableServer server;

    private StubUpstream(String name, DisposableServer server) {
        this.name = name;
        this.server = server;
    }

    public static StubUpstream start(String name) {
        DisposableServer server = HttpServer.create()
                .host("127.0.0.1")
                .port(0)
                .handle((request, response) -> response
                        .status(200)
                        .header("Content-Type", "application/json")
                        .header("X-Stub-Upstream", name)
                        .header("X-Stub-Upstream-Uri", request.uri())
                        .sendString(Mono.just("{\"upstream\":\"" + name + "\"}"))
                        .then())
                .bindNow();
        return new StubUpstream(name, server);
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.port();
    }

    @Override
    public void close() {
        server.disposeNow();
    }
}
