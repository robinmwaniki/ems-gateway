package com.robinmwaniki.emsgateway;

import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Security-boundary regression tests. These exercise the running reactive
 * gateway, including its global CORS filter, without requiring Keycloak or
 * downstream applications.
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
    void financeRequestsAreBlockedUntilACompatibleAuthenticationContractExists() {
        webTestClient.get()
                .uri("/finance/reports/summary")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void validKeycloakTokenStillCannotAccessTheUnintegratedFinanceRoute() {
        webTestClient.mutateWith(mockJwt())
                .get()
                .uri("/finance/reports/summary")
                .exchange()
                .expectStatus().isForbidden();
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
    void financePreflightIsBlockedUntilACompatibleAuthenticationContractExists() {
        webTestClient.method(HttpMethod.OPTIONS)
                .uri("/finance/reports/summary")
                .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void corsPreflightFromUnconfiguredOriginIsRejected() {
        webTestClient.method(HttpMethod.OPTIONS)
                .uri("/api/employees")
                .header(HttpHeaders.ORIGIN, "https://untrusted.example")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .exchange()
                .expectStatus().isForbidden()
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
    }

    @Test
    void corsPreflightDoesNotAllowUnconfiguredRequestHeaders() {
        webTestClient.method(HttpMethod.OPTIONS)
                .uri("/api/employees")
                .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "X-User-Roles")
                .exchange()
                .expectStatus().isForbidden()
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS);
    }
}
