package com.robinmwaniki.emsgateway.security;

import java.time.Instant;
import java.util.Date;
import java.util.List;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.robinmwaniki.emsgateway.support.StubUpstream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.reactive.function.BodyInserters;
import reactor.core.publisher.Flux;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

/**
 * Verifies the application's configured reactive resource-server decoder,
 * not a separately constructed decoder. The JWKS endpoint and upstreams
 * are local ephemeral servers, so no live Keycloak or backend is required.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
class JwtValidationIntegrationTest {

    private static final String ISSUER = "https://identity.example.test/realms/ems";
    private static final String AUDIENCE = "ems-api";
    private static final RSAKey SIGNING_KEY = generateKey();
    private static final StubUpstream API_UPSTREAM = StubUpstream.start("api");
    private static final StubUpstream FINANCE_UPSTREAM = StubUpstream.start("finance");
    private static final DisposableServer JWKS_SERVER = HttpServer.create()
            .host("127.0.0.1")
            .port(0)
            .route(routes -> routes.get("/jwks", (request, response) -> response
                    .status(200)
                    .header("Content-Type", "application/json")
                    .sendString(Mono.just(new JWKSet(SIGNING_KEY.toPublicJWK()).toString()))
                    .then()))
            .bindNow();

    @Autowired
    private WebTestClient webTestClient;

    @DynamicPropertySource
    static void securityProperties(DynamicPropertyRegistry registry) {
        registry.add("KEYCLOAK_ISSUER_URI", () -> ISSUER);
        registry.add("KEYCLOAK_JWK_SET_URI", () -> "http://127.0.0.1:" + JWKS_SERVER.port() + "/jwks");
        registry.add("EMS_API_URL", API_UPSTREAM::baseUrl);
        registry.add("FINANCE_URL", FINANCE_UPSTREAM::baseUrl);
        registry.add("EMS_API_MAX_REQUEST_BODY_BYTES", () -> "4");
    }

    @AfterAll
    static void stopLocalServers() {
        JWKS_SERVER.disposeNow();
        API_UPSTREAM.close();
        FINANCE_UPSTREAM.close();
    }

    @Test
    void acceptsTokenSignedByTrustedKeyWithExpectedIssuerAndAudience() throws Exception {
        webTestClient.get()
                .uri("/api/employees")
                .headers(headers -> headers.setBearerAuth(bearerToken(ISSUER, List.of(AUDIENCE), SIGNING_KEY)))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Stub-Upstream", "api");
    }

    @Test
    void rejectsChunkedApiBodyOverLimitWithStandard413WithoutForwarding() throws Exception {
        int forwardedRequestsBefore = API_UPSTREAM.requestCount();

        webTestClient.post()
                .uri("/api/employees")
                .headers(headers -> headers.setBearerAuth(
                        bearerToken(ISSUER, List.of(AUDIENCE), SIGNING_KEY)))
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

    @Test
    void acceptsValidBearerTokenForFinanceRoute() throws Exception {
        webTestClient.get()
                .uri("/finance/reports/summary")
                .headers(headers -> headers.setBearerAuth(bearerToken(ISSUER, List.of(AUDIENCE), SIGNING_KEY)))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Stub-Upstream", "finance");
    }

    @Test
    void rejectsFinanceTokenSignedByAnUntrustedKey() throws Exception {
        RSAKey untrustedKey = new RSAKeyGenerator(2048).keyID(SIGNING_KEY.getKeyID()).generate();

        webTestClient.get()
                .uri("/finance/reports/summary")
                .headers(headers -> headers.setBearerAuth(bearerToken(ISSUER, List.of(AUDIENCE), untrustedKey)))
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void rejectsFinanceTokenWithUnexpectedIssuer() throws Exception {
        webTestClient.get()
                .uri("/finance/reports/summary")
                .headers(headers -> headers.setBearerAuth(bearerToken(
                        "https://attacker.example.test/realms/ems", List.of(AUDIENCE), SIGNING_KEY)))
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void rejectsFinanceTokenWithoutTheGatewayAudience() throws Exception {
        webTestClient.get()
                .uri("/finance/reports/summary")
                .headers(headers -> headers.setBearerAuth(bearerToken(ISSUER, List.of("another-api"), SIGNING_KEY)))
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void rejectsTokenSignedByAnUntrustedKey() throws Exception {
        RSAKey untrustedKey = new RSAKeyGenerator(2048).keyID(SIGNING_KEY.getKeyID()).generate();

        webTestClient.get()
                .uri("/api/employees")
                .headers(headers -> headers.setBearerAuth(bearerToken(ISSUER, List.of(AUDIENCE), untrustedKey)))
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void rejectsTokenWithUnexpectedIssuer() throws Exception {
        webTestClient.get()
                .uri("/api/employees")
                .headers(headers -> headers.setBearerAuth(bearerToken(
                        "https://attacker.example.test/realms/ems", List.of(AUDIENCE), SIGNING_KEY)))
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void rejectsTokenWithoutTheGatewayAudience() throws Exception {
        webTestClient.get()
                .uri("/api/employees")
                .headers(headers -> headers.setBearerAuth(bearerToken(ISSUER, List.of("another-api"), SIGNING_KEY)))
                .exchange()
                .expectStatus().isUnauthorized();
    }

    private static RSAKey generateKey() {
        try {
            return new RSAKeyGenerator(2048).keyID("gateway-integration-test-key").generate();
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to generate test signing key", exception);
        }
    }

    private static String bearerToken(String issuer, List<String> audience, RSAKey signingKey) {
        try {
            return token(issuer, audience, signingKey);
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to create test bearer token", exception);
        }
    }

    private static String token(String issuer, List<String> audience, RSAKey signingKey) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(issuer)
                .subject("gateway-integration-user")
                .audience(audience)
                .issueTime(Date.from(now))
                .notBeforeTime(Date.from(now.minusSeconds(1)))
                .expirationTime(Date.from(now.plusSeconds(300)))
                .build();

        SignedJWT signed = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build(),
                claims);
        signed.sign(new RSASSASigner(signingKey.toPrivateKey()));
        return signed.serialize();
    }
}
