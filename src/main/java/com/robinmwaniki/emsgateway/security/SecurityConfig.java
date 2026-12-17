package com.robinmwaniki.emsgateway.security;

import com.robinmwaniki.emsgateway.error.GatewayErrorResponseWriter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverter;
import org.springframework.security.web.server.SecurityWebFilterChain;

import reactor.core.publisher.Flux;

@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    @Bean
    SecurityWebFilterChain securityWebFilterChain(
            ServerHttpSecurity http,
            GatewayErrorResponseWriter errors) {
        http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .exceptionHandling(exceptionHandling -> exceptionHandling
                        .authenticationEntryPoint((exchange, exception) ->
                                errors.write(exchange, HttpStatus.UNAUTHORIZED,
                                        "UNAUTHENTICATED", "Authentication is required."))
                        .accessDeniedHandler((exchange, exception) ->
                                errors.write(exchange, HttpStatus.FORBIDDEN,
                                        "FORBIDDEN", "You are not allowed to access this resource.")))
                .authorizeExchange(exchanges -> exchanges
                        .pathMatchers("/finance/**").denyAll()
                        // The current Finance application uses Laravel sessions, not the gateway JWT contract.
                        .pathMatchers("/finance/**").denyAll()
                        .pathMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        // Prometheus contains operational data; require a valid bearer token.
                        .pathMatchers("/actuator/prometheus").authenticated()
                        .pathMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        .pathMatchers("/api/**").authenticated()
                        .anyExchange().permitAll())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .authenticationEntryPoint((exchange, exception) ->
                                errors.write(exchange, HttpStatus.UNAUTHORIZED,
                                        "UNAUTHENTICATED", "Authentication is required."))
                        .accessDeniedHandler((exchange, exception) ->
                                errors.write(exchange, HttpStatus.FORBIDDEN,
                                        "FORBIDDEN", "You are not allowed to access this resource."))
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())));

        return http.build();
    }

    private ReactiveJwtAuthenticationConverter jwtAuthenticationConverter() {
        ReactiveJwtAuthenticationConverter converter = new ReactiveJwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(
                jwt -> Flux.fromIterable(KeycloakRoleConverter.extractRoles(jwt)));
        return converter;
    }
}
