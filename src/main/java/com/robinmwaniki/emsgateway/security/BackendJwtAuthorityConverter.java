package com.robinmwaniki.emsgateway.security;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Maps the backend-issued top-level roles and permissions claims to authorities.
 * These claims are used only after the gateway has validated the HMAC signature;
 * the backend independently reloads permissions from PostgreSQL on each request.
 */
public final class BackendJwtAuthorityConverter {

    private BackendJwtAuthorityConverter() {
    }

    public static List<GrantedAuthority> extractAuthorities(Jwt jwt) {
        Set<String> authorities = new LinkedHashSet<>();
        addStringClaims(authorities, jwt.getClaim("roles"), true);
        addStringClaims(authorities, jwt.getClaim("permissions"), false);

        return authorities.stream()
                .map(SimpleGrantedAuthority::new)
                .map(GrantedAuthority.class::cast)
                .toList();
    }

    private static void addStringClaims(Set<String> authorities, Object claim, boolean roles) {
        if (!(claim instanceof Collection<?> values)) {
            return;
        }

        for (Object value : values) {
            if (!(value instanceof String text) || text.isBlank()) {
                continue;
            }
            if (roles && text.startsWith("ROLE_")) {
                authorities.add(text);
            } else if (!roles && text.matches("[a-z][a-z0-9-]*(\\.[a-z][a-z0-9-]*)+")) {
                authorities.add(text);
            }
        }
    }
}
