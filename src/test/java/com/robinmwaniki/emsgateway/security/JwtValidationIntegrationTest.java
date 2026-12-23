package com.robinmwaniki.emsgateway.security;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.robinmwaniki.emsgateway.support.StubUpstream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;

/**
 * Verifies the configured gateway decoder against the same HS256 contract
 * issued by the EMS backend. No Keycloak or live downstream service is used.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
class JwtValidationIntegrationTest {

    private static final String ISSUER = "employee-management-system";
    private static final String AUDIENCE = "ems-api";
    private static final String TEST_SECRET =
            "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWYwMTIzNDU2Nzg5YWJjZGVm";
    private static final byte[] SIGNING_KEY = Base64.getDecoder().decode(TEST_SECRET);
    private static final StubUpstream API_UPSTREAM = StubUpstream.start("api");
    private static final StubUpstream FINANCE_UPSTREAM = StubUpstream.start("finance");

    @Autowired
    private WebTestClient webTestClient;

    @DynamicPropertySource
    static void securityProperties(DynamicPropertyRegistry registry) {
        registry.add("JWT_SECRET", () -> TEST_SECRET);
        registry.add("JWT_ISSUER", () -> ISSUER);
        registry.add("JWT_AUDIENCE", () -> AUDIENCE);
        registry.add("EMS_API_URL", API_UPSTREAM::baseUrl);
        registry.add("FINANCE_URL", FINANCE_UPSTREAM::baseUrl);
        registry.add("EMS_API_MAX_REQUEST_BODY_BYTES", () -> "4");
    }

    @AfterAll
    static void stopLocalServers() {
        API_UPSTREAM.close();
        FINANCE_UPSTREAM.close();
    }

    @Test
    void acceptsBackendHs256TokenWithExpectedIssuerAudienceAndSubject() throws Exception {
        webTestClient.get()
                .uri("/api/employees")
                .headers(headers -> headers.setBearerAuth(
                        bearerToken(ISSUER, AUDIENCE, "gateway-integration-user", Instant.now().plusSeconds(300), SIGNING_KEY)))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Stub-Upstream", "api");
    }

    @Test
    void acceptsValidBackendTokenForFinanceRoute() throws Exception {
        webTestClient.get()
                .uri("/finance/reports/summary")
                .headers(headers -> headers.setBearerAuth(
                        bearerToken(ISSUER, AUDIENCE, "finance-integration-user", Instant.now().plusSeconds(300), SIGNING_KEY)))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Stub-Upstream", "finance");
    }

    @Test
    void stripsClientSuppliedIdentityHeadersAndForwardsOriginalBearerToken() throws Exception {
        webTestClient.get()
                .uri("/api/employees")
                .headers(headers -> {
                    headers.setBearerAuth(bearerToken(
                            ISSUER, AUDIENCE, "trusted-token-subject",
                            Instant.now().plusSeconds(300), SIGNING_KEY));
                    headers.add("X-Authenticated-User", "forged-admin");
                    headers.add("X-Forwarded-User", "forged-admin");
                    headers.add("X-User-Role", "ROLE_ADMIN");
                    headers.add("Remote-User", "forged-admin");
                })
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Stub-Authorization-Present", "true")
                .expectHeader().doesNotExist("X-Stub-Authenticated-User")
                .expectHeader().doesNotExist("X-Stub-Forwarded-User")
                .expectHeader().doesNotExist("X-Stub-User-Role")
                .expectHeader().doesNotExist("X-Stub-Remote-User");
    }

    @Test
    void rejectsTokenUsingHmacAlgorithmOtherThanHs256() throws Exception {
        webTestClient.get()
                .uri("/api/employees")
                .headers(headers -> headers.setBearerAuth(
                        bearerToken(ISSUER, AUDIENCE, "wrong-algorithm",
                                Instant.now().plusSeconds(300), JWSAlgorithm.HS384, SIGNING_KEY)))
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void rejectsTokenSignedByAnUntrustedKey() throws Exception {
        byte[] otherKey = "different-test-key-with-at-least-32-bytes".getBytes(StandardCharsets.UTF_8);
        webTestClient.get()
                .uri("/api/employees")
                .headers(headers -> headers.setBearerAuth(
                        bearerToken(ISSUER, AUDIENCE, "untrusted-user", Instant.now().plusSeconds(300), otherKey)))
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void rejectsTokenWithUnexpectedIssuer() throws Exception {
        webTestClient.get()
                .uri("/api/employees")
                .headers(headers -> headers.setBearerAuth(
                        bearerToken("https://attacker.example.test", AUDIENCE, "attacker", Instant.now().plusSeconds(300), SIGNING_KEY)))
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void rejectsTokenWithoutExpectedAudience() throws Exception {
        webTestClient.get()
                .uri("/api/employees")
                .headers(headers -> headers.setBearerAuth(
                        bearerToken(ISSUER, "another-api", "wrong-audience", Instant.now().plusSeconds(300), SIGNING_KEY)))
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void rejectsTokenWithoutAudienceClaim() throws Exception {
        webTestClient.get()
                .uri("/api/employees")
                .headers(headers -> headers.setBearerAuth(
                        bearerToken(ISSUER, null, "missing-audience", Instant.now().plusSeconds(300), SIGNING_KEY)))
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void rejectsExpiredToken() throws Exception {
        webTestClient.get()
                .uri("/api/employees")
                .headers(headers -> headers.setBearerAuth(
                        bearerToken(ISSUER, AUDIENCE, "expired-user", Instant.now().minusSeconds(60), SIGNING_KEY)))
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void rejectsTokenWithoutSubject() throws Exception {
        webTestClient.get()
                .uri("/api/employees")
                .headers(headers -> headers.setBearerAuth(
                        bearerToken(ISSUER, AUDIENCE, null, Instant.now().plusSeconds(300), SIGNING_KEY)))
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void rejectsChunkedApiBodyOverLimitWithoutForwarding() throws Exception {
        int forwardedRequestsBefore = API_UPSTREAM.requestCount();

        webTestClient.post()
                .uri("/api/employees")
                .headers(headers -> headers.setBearerAuth(
                        bearerToken(ISSUER, AUDIENCE, "body-limit-user", Instant.now().plusSeconds(300), SIGNING_KEY)))
                .contentType(org.springframework.http.MediaType.TEXT_PLAIN)
                .body(BodyInserters.fromPublisher(Flux.just("123", "456"), String.class))
                .exchange()
                .expectStatus().isEqualTo(413)
                .expectHeader().contentTypeCompatibleWith(org.springframework.http.MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.status").isEqualTo(413)
                .jsonPath("$.errorCode").isEqualTo("REQUEST_TOO_LARGE")
                .jsonPath("$.message").isEqualTo("The request body exceeds the allowed size.")
                .jsonPath("$.path").isEqualTo("/api/employees");

        org.assertj.core.api.Assertions.assertThat(API_UPSTREAM.requestCount())
                .isEqualTo(forwardedRequestsBefore);
    }

    private static String bearerToken(
            String issuer,
            String audience,
            String subject,
            Instant expiresAt,
            byte[] signingKey) {
        return bearerToken(issuer, audience, subject, expiresAt, JWSAlgorithm.HS256, signingKey);
    }

    private static String bearerToken(
            String issuer,
            String audience,
            String subject,
            Instant expiresAt,
            JWSAlgorithm algorithm,
            byte[] signingKey) {
        try {
            Instant now = Instant.now();
            JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                    .issuer(issuer)
                    .issueTime(Date.from(now))
                    .notBeforeTime(Date.from(now.minusSeconds(1)))
                    .expirationTime(Date.from(expiresAt));
            if (subject != null) {
                claims.subject(subject);
            }
            if (audience != null) {
                claims.claim("aud", audience);
            }

            SignedJWT signed = new SignedJWT(
                    new JWSHeader.Builder(algorithm).build(),
                    claims.build());
            signed.sign(new MACSigner(signingKey));
            return signed.serialize();
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to create test bearer token.", exception);
        }
    }
}
