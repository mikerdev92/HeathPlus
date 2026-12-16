package com.healthplus.gateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.config.GlobalCorsProperties;
import org.springframework.security.config.Customizer;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.web.server.SecurityWebFilterChain;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

/**
 * Validates JWTs issued by auth-service at the edge. Downstream services receive the
 * caller's identity via headers added by {@link com.healthplus.gateway.filter.UserContextFilter}.
 */
@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    @Bean
    SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http) {
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                // CORS headers on every answer, 401/403 included: without them the browser hides the 401 from the
                // admin website, which then cannot refresh its token (it sees only a network error).
                .cors(Customizer.withDefaults())
                .authorizeExchange(ex -> ex
                        .pathMatchers(HttpMethod.OPTIONS).permitAll()
                        .pathMatchers("/api/auth/**", "/actuator/health/**", "/actuator/info").permitAll()
                        // Product pictures: image loaders fetch them without a token.
                        .pathMatchers(HttpMethod.GET, "/api/shop/media/**").permitAll()
                        .pathMatchers("/api/admin/**").hasAnyAuthority("ROLE_ADMIN", "ROLE_OPERATOR")
                        .anyExchange().authenticated())
                .oauth2ResourceServer(o -> o.jwt(jwt -> jwt.jwtAuthenticationConverter(new RolesJwtConverter())))
                .build();
    }

    /** The gateway's own CORS settings (spring.cloud.gateway.globalcors), for the security filter chain too. */
    @Bean
    CorsConfigurationSource corsConfigurationSource(GlobalCorsProperties cors) {
        var source = new UrlBasedCorsConfigurationSource();
        cors.getCorsConfigurations().forEach(source::registerCorsConfiguration);
        return source;
    }

    @Bean
    ReactiveJwtDecoder jwtDecoder(@Value("${healthplus.jwt.secret}") String secret) {
        var key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        return NimbusReactiveJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
    }
}
