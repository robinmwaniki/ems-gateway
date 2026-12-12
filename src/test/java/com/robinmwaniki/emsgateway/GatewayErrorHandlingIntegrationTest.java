package com.robinmwaniki.emsgateway;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

/** Verifies the externally visible gateway error contract. */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "EMS_API_URL=http://localhost:1")
@AutoConfigureWebTestClient
class GatewayErrorHandlingIntegrationTest {

    @Autowired
    private WebTestClient webTestClient;

    @Test
    void unauthenticatedApiRequestReturnsStandardJsonAndRequestId() {
        webTestClient.get()
                .uri("/api/employees")
                .header("X-Request-Id", "request-12345")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().contentTypeCompatibleWith("application/json")
                .expectHeader().valueEquals("X-Request-Id", "request-12345")
                .expectBody()
                .jsonPath("$.status").isEqualTo(401)
                .jsonPath("$.errorCode").isEqualTo("UNAUTHENTICATED")
                .jsonPath("$.message").isEqualTo("Authentication is required.")
                .jsonPath("$.path").isEqualTo("/api/employees")
                .jsonPath("$.requestId").isEqualTo("request-12345");
    }

    @Test
    void malformedBearerTokenReturnsStandardUnauthorizedResponse() {
        webTestClient.get()
                .uri("/api/employees")
                .headers(headers -> headers.setBearerAuth("not-a-jwt"))
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().contentTypeCompatibleWith("application/json")
                .expectBody()
                .jsonPath("$.errorCode").isEqualTo("UNAUTHENTICATED")
                .jsonPath("$.status").isEqualTo(401);
    }
}