package com.healthplus.gateway;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.Map;

/** Returned when a downstream circuit breaker is open or the call times out. */
@RestController
class FallbackController {

    @RequestMapping("/fallback")
    Mono<ResponseEntity<Map<String, Object>>> fallback() {
        return Mono.just(ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                "success", false,
                "error", Map.of("code", "SERVICE_UNAVAILABLE", "message", "Service temporarily unavailable"))));
    }
}
