package com.healthplus.gateway.config;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

import java.security.Principal;
import java.util.Objects;

@Configuration
public class RateLimitConfig {

    /** Rate-limit per authenticated user, falling back to client IP for anonymous calls. */
    @Bean
    KeyResolver userOrIpKeyResolver() {
        return exchange -> exchange.getPrincipal()
                .map(Principal::getName)
                .switchIfEmpty(Mono.fromSupplier(() -> {
                    var forwarded = exchange.getRequest().getHeaders().getFirst("X-Forwarded-For");
                    if (forwarded != null && !forwarded.isBlank()) {
                        return "ip:" + forwarded.split(",")[0].trim();
                    }
                    var remote = exchange.getRequest().getRemoteAddress();
                    return "ip:" + (remote == null ? "unknown" : Objects.toString(remote.getAddress()));
                }));
    }
}
