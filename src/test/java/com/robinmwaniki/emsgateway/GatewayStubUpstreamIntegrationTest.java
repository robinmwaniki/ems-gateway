package com.robinmwaniki.emsgateway;

import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;

import com.robinmwaniki.emsgateway.support.StubUpstream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.test.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Exercises real gateway proxying against deterministic in-process upstreams.
 * Redis is supplied by the existing CI service because route rate limiting is
 * part of the production request path.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
class GatewayStubUpstreamIntegrationTest {

    private static final StubUpstream API_UPSTREAM = StubUpstream.start("api");
    private static final StubUpstream FINANCE_UPSTREAM = StubUpstream.start("finance");

    @Autowired
    private WebTestClient webTestClient;

    @DynamicPropertySource
    static void upstreamProperties(DynamicPropertyRegistry registry) {
        registry.add("EMS_API_URL", API_UPSTREAM::baseUrl);
        registry.add("FINANCE_URL", FINANCE_UPSTREAM::baseUrl);
    }

    @AfterAll
    static void stopUpstreams() {
        API_UPSTREAM.close();
        FINANCE_UPSTREAM.close();
    }

    @Test
    void apiRouteForwardsTheOriginalPathAndQuery() {
        webTestClient.mutateWith(mockJwt())
                .get()
                .uri("/api/employees?page=0")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Stub-Upstream", "api")
                .expectHeader().valueEquals("X-Stub-Upstream-Uri", "/api/employees?page=0")
                .expectBody()
                .jsonPath("$.upstream").isEqualTo("api");
    }

    @Test
    void financeRouteStripsOnlyItsGatewayPrefixAndPreservesTheQuery() {
        webTestClient.get()
                .uri("/finance/reports/summary?period=month")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Stub-Upstream", "finance")
                .expectHeader().valueEquals("X-Stub-Upstream-Uri", "/reports/summary?period=month")
                .expectBody()
                .jsonPath("$.upstream").isEqualTo("finance");
    }
}
