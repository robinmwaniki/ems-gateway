package com.robinmwaniki.emsgateway.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

class BackendJwtAuthorityConverterTest {

    private Jwt jwtWith(Map<String, Object> claims) {
        Jwt.Builder builder = Jwt.withTokenValue("token")
                .header("alg", "HS256")
                .claim("sub", "user-1");
        claims.forEach(builder::claim);
        return builder.build();
    }

    @Test
    void mapsBackendRolesAndFineGrainedPermissions() {
        Jwt jwt = jwtWith(Map.of(
                "roles", List.of("ROLE_ADMIN", "ROLE_HR_MANAGER"),
                "permissions", List.of("employee.read", "payroll.generate")));

        assertThat(BackendJwtAuthorityConverter.extractAuthorities(jwt))
                .extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder(
                        "ROLE_ADMIN",
                        "ROLE_HR_MANAGER",
                        "employee.read",
                        "payroll.generate");
    }

    @Test
    void ignoresMalformedOrUnexpectedClaimValues() {
        Jwt jwt = jwtWith(Map.of(
                "roles", Arrays.asList("ROLE_EMPLOYEE", "ADMIN", 42),
                "permissions", Arrays.asList("employee.read", "ROLE_ADMIN", "not-a-permission", 7)));

        assertThat(BackendJwtAuthorityConverter.extractAuthorities(jwt))
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_EMPLOYEE", "employee.read");
    }

    @Test
    void returnsNoAuthoritiesWhenRoleAndPermissionClaimsAreAbsent() {
        assertThat(BackendJwtAuthorityConverter.extractAuthorities(jwtWith(Map.of()))).isEmpty();
    }

    @Test
    void rejectsStringInsteadOfArrayClaimsByReturningNoAuthorities() {
        Jwt jwt = jwtWith(Map.of(
                "roles", "ROLE_ADMIN",
                "permissions", "employee.read"));

        assertThat(BackendJwtAuthorityConverter.extractAuthorities(jwt)).isEmpty();
    }
}
