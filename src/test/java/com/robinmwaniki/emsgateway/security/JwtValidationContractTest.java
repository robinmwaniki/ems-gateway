package com.robinmwaniki.emsgateway.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;

/**
 * Cryptographic regression tests for the gateway's bearer-token contract.
 * The test uses an ephemeral RSA key pair and does not contact Keycloak.
 */
class JwtValidationContractTest {

    private static final String ISSUER = "https://identity.example.test/realms/ems";
    private static final String AUDIENCE = "ems-api";

    private RSAPrivateKey privateKey;
    private NimbusReactiveJwtDecoder decoder;

    @BeforeEach
    void setUp() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();

        privateKey = (RSAPrivateKey) keyPair.getPrivate();
        RSAPublicKey publicKey = (RSAPublicKey) keyPair.getPublic();

        decoder = NimbusReactiveJwtDecoder.withPublicKey(publicKey).build();
        OAuth2TokenValidator<Jwt> audienceValidator = jwt ->
                jwt.getAudience().contains(AUDIENCE)
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(
                                new org.springframework.security.oauth2.core.OAuth2Error(
                                        "invalid_token", "Required audience is missing", null));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(ISSUER), audienceValidator));
    }

    @Test
    void acceptsValidRsaSignedTokenWithExpectedIssuerAndAudience() throws Exception {
        Jwt jwt = decoder.decode(token(ISSUER, List.of(AUDIENCE), privateKey)).block();

        assertThat(jwt.getIssuer().toString()).isEqualTo(ISSUER);
        assertThat(jwt.getAudience()).containsExactly(AUDIENCE);
    }

    @Test
    void rejectsTokenSignedByDifferentKey() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        RSAPrivateKey otherPrivateKey =
                (RSAPrivateKey) generator.generateKeyPair().getPrivate();

        assertThatThrownBy(() -> decoder.decode(token(ISSUER, List.of(AUDIENCE), otherPrivateKey)).block())
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsTokenFromUnexpectedIssuer() throws Exception {
        assertThatThrownBy(() -> decoder.decode(
                token("https://attacker.example.test/realms/ems", List.of(AUDIENCE), privateKey)).block())
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsTokenWithoutGatewayAudience() throws Exception {
        assertThatThrownBy(() -> decoder.decode(token(ISSUER, List.of("another-api"), privateKey)).block())
                .isInstanceOf(JwtException.class);
    }

    private String token(String issuer, List<String> audience, RSAPrivateKey signingKey)
            throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(issuer)
                .subject("test-user")
                .audience(audience)
                .issueTime(Date.from(now))
                .notBeforeTime(Date.from(now.minusSeconds(1)))
                .expirationTime(Date.from(now.plusSeconds(300)))
                .build();

        SignedJWT signed = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("ephemeral-test-key").build(),
                claims);
        signed.sign(new RSASSASigner(signingKey));
        return signed.serialize();
    }
}
