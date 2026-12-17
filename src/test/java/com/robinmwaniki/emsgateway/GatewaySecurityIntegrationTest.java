package com.robinmwaniki.emsgateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Security-boundary regression tests against the running gateway, including
 * its configured CORS filter, without requiring Keycloak or downstream apps.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewaySecurityIntegrationTest {

    @Value("${local.server.port}")
    private int port;

    private WebTestClient client() {
        return WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .build();
    }

    @Test
    void apiRequestsRequireBearerAuthentication() {
        client().get().uri("/api/employees")
                .exchange().expectStatus().isUnauthorized();
    }

    @Test
    void financeRequestsAreBlockedUntilACompatibleAuthenticationContractExists() {
        client().get().uri("/finance/reports/summary")
                .exchange().expectStatus().isUnauthorized();
    }

    @Test
    void malformedBearerTokenIsRejectedWithoutCallingAnUpstream() {
        client().get().uri("/api/employees")
                .headers(headers -> headers.setBearerAuth("not-a-jwt"))
                .exchange().expectStatus().isUnauthorized();
    }

    @Test
    void healthEndpointRemainsPublic() {
        client().get().uri("/actuator/health")
                .exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("UP");
    }

    @Test
    void corsPreflightForApiIsPermittedWithoutBearerToken() {
        client().method(HttpMethod.OPTIONS).uri("/api/employees")
                .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .exchange().expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN,
                        "http://localhost:5173");
    }

    @Test
    void financePreflightIsBlockedUntilACompatibleAuthenticationContractExists() {
        client().method(HttpMethod.OPTIONS).uri("/finance/reports/summary")
                .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .exchange().expectStatus().isUnauthorized();
    }

    @Test
    void corsPreflightFromUnconfiguredOriginIsRejected() {
        client().method(HttpMethod.OPTIONS).uri("/api/employees")
                .header(HttpHeaders.ORIGIN, "https://untrusted.example")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .exchange().expectStatus().isForbidden()
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
    }

    @Test
    void corsPreflightDoesNotAllowUnconfiguredRequestHeaders() {
        client().method(HttpMethod.OPTIONS).uri("/api/employees")
                .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "X-User-Roles")
                .exchange().expectStatus().isForbidden()
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS);
    }
}
