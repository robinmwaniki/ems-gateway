package com.robinmwaniki.emsgateway;

import static org.springframework.test.web.reactive.server.WebTestClient.ResponseSpec;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Security-boundary regression tests. These exercise the real reactive filter
 * chain without requiring a live Keycloak server or downstream application.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
class GatewaySecurityIntegrationTest {

    @Autowired
    private WebTestClient webTestClient;

    @Test
    void apiRequestsRequireBearerAuthentication() {
        webTestClient.get()
                .uri("/api/employees")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void malformedBearerTokenIsRejectedWithoutCallingAnUpstream() {
        webTestClient.get()
                .uri("/api/employees")
                .headers(headers -> headers.setBearerAuth("not-a-jwt"))
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void healthEndpointRemainsPublic() {
        webTestClient.get()
                .uri("/actuator/health")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("UP");
    }

    @Test
    void corsPreflightForApiIsPermittedWithoutBearerToken() {
        webTestClient.method(HttpMethod.OPTIONS)
                .uri("/api/employees")
                .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN,
                        "http://localhost:5173");
    }

    @Test
    void nonApiFrontendRequestsRemainPublic() {
        webTestClient.get()
                .uri("/login")
                .accept(MediaType.TEXT_HTML)
                .exchange()
                .expectStatus().isNotFound();
    }
}
