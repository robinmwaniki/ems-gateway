package com.robinmwaniki.emsgateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

/** Verifies the externally visible gateway error contract. */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"EMS_API_URL=http://localhost:1", "gateway.request.max-body-size=8B"})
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
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectHeader().valueEquals("X-Request-Id", "request-12345")
                .expectBody()
                .jsonPath("$.status").isEqualTo(401)
                .jsonPath("$.errorCode").isEqualTo("UNAUTHENTICATED")
                .jsonPath("$.message").isEqualTo("Authentication is required.")
                .jsonPath("$.path").isEqualTo("/api/employees")
                .jsonPath("$.requestId").isEqualTo("request-12345");
    }

    @Test
    void oversizedRequestBodyReturnsStandardPayloadTooLargeResponse() {
        webTestClient.post()
                .uri("/api/employees")
                .contentType(MediaType.TEXT_PLAIN)
                .bodyValue("123456789")
                .exchange()
                .expectStatus().isEqualTo(413)
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.status").isEqualTo(413)
                .jsonPath("$.errorCode").isEqualTo("REQUEST_TOO_LARGE")
                .jsonPath("$.message").isEqualTo("The request body exceeds the maximum allowed size.");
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