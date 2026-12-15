package com.healthplus.gateway;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.search.Search;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Admin website "System" page: health and key metrics of every service, collected by the gateway from each
 * service's actuator (reachable only inside the VNet on Azure). /api/admin/** is limited to ADMIN and OPERATOR
 * by {@link com.healthplus.gateway.config.SecurityConfig}.
 */
@RestController
class SystemController {

    private static final Duration TIMEOUT = Duration.ofSeconds(3);
    private static final ParameterizedTypeReference<Map<String, Object>> JSON = new ParameterizedTypeReference<>() {
    };

    private final WebClient client;
    private final MeterRegistry registry;
    private final Map<String, String> services = new LinkedHashMap<>();

    SystemController(
            WebClient.Builder builder,
            MeterRegistry registry,
            @Value("${AUTH_SERVICE_URL:http://localhost:8081}") String auth,
            @Value("${USER_SERVICE_URL:http://localhost:8082}") String users,
            @Value("${TRANSLATION_SERVICE_URL:http://localhost:8083}") String translation,
            @Value("${NOTICE_SERVICE_URL:http://localhost:8084}") String notices,
            @Value("${SHOP_SERVICE_URL:http://localhost:8085}") String shop) {
        this.client = builder.build();
        this.registry = registry;
        services.put("auth-service", auth);
        services.put("user-service", users);
        services.put("translation-service", translation);
        services.put("notice-service", notices);
        services.put("shop-service", shop);
    }

    @GetMapping("/api/admin/system/health")
    Mono<Map<String, Object>> health() {
        return Flux.fromIterable(services.entrySet())
                .flatMapSequential(e -> probe(e.getKey(), e.getValue()))
                .collectList()
                .map(list -> {
                    var all = new java.util.ArrayList<Map<String, Object>>();
                    all.add(self());
                    all.addAll(list);
                    return Map.of("success", true, "data", Map.of("checkedAt", Instant.now().toString(), "services", all));
                });
    }

    private Mono<Map<String, Object>> probe(String name, String baseUrl) {
        long started = System.nanoTime();
        Mono<String> status = client.get().uri(baseUrl + "/actuator/health").retrieve().bodyToMono(JSON)
                .map(b -> String.valueOf(b.getOrDefault("status", "UNKNOWN")))
                // A DOWN service answers 503 with a body; any other failure means it is not reachable.
                .onErrorResume(org.springframework.web.reactive.function.client.WebClientResponseException.class, ex -> Mono.just("DOWN"))
                .timeout(TIMEOUT)
                .onErrorReturn("UNREACHABLE");
        return status.flatMap(s -> {
            long latencyMs = (System.nanoTime() - started) / 1_000_000;
            var row = new LinkedHashMap<String, Object>();
            row.put("name", name);
            row.put("status", s);
            row.put("latencyMs", latencyMs);
            if (s.equals("UNREACHABLE")) return Mono.just(row);
            return Mono.zip(
                    metric(baseUrl, "process.cpu.usage", null, "VALUE"),
                    metric(baseUrl, "jvm.memory.used", "area:heap", "VALUE"),
                    metric(baseUrl, "jvm.memory.max", "area:heap", "VALUE"),
                    metric(baseUrl, "jvm.threads.live", null, "VALUE"),
                    metric(baseUrl, "hikaricp.connections.active", null, "VALUE"),
                    metric(baseUrl, "hikaricp.connections.max", null, "VALUE"),
                    metric(baseUrl, "http.server.requests", null, "COUNT"),
                    metric(baseUrl, "http.server.requests", null, "TOTAL_TIME")
            ).zipWith(Mono.zip(
                    metric(baseUrl, "http.server.requests", null, "MAX"),
                    metric(baseUrl, "process.uptime", null, "VALUE"),
                    metric(baseUrl, "http.server.requests", "outcome:SERVER_ERROR", "COUNT"))
            ).map(t -> {
                var m = t.getT1();
                var n = t.getT2();
                row.put("cpu", m.getT1());
                row.put("heapUsedMb", mb(m.getT2()));
                row.put("heapMaxMb", mb(m.getT3()));
                row.put("threads", m.getT4());
                row.put("dbActive", m.getT5());
                row.put("dbMax", m.getT6());
                row.put("requests", m.getT7());
                row.put("avgMs", m.getT7() > 0 ? m.getT8() * 1000 / m.getT7() : 0.0);
                row.put("maxMs", n.getT1() * 1000);
                row.put("uptimeS", n.getT2());
                row.put("serverErrors", n.getT3());
                return row;
            });
        });
    }

    /** One statistic of an actuator metric; -1 when the service has no such metric (e.g. no database). */
    private Mono<Double> metric(String baseUrl, String name, String tag, String statistic) {
        String uri = baseUrl + "/actuator/metrics/" + name + (tag == null ? "" : "?tag=" + tag);
        return client.get().uri(uri).retrieve().bodyToMono(JSON)
                .map(b -> {
                    @SuppressWarnings("unchecked")
                    var measurements = (List<Map<String, Object>>) b.getOrDefault("measurements", List.of());
                    return measurements.stream()
                            .filter(x -> statistic.equals(x.get("statistic")))
                            .map(x -> ((Number) x.get("value")).doubleValue())
                            .findFirst().orElse(-1.0);
                })
                .timeout(TIMEOUT)
                .onErrorReturn(-1.0);
    }

    /** The gateway itself, from its own registry. */
    private Map<String, Object> self() {
        var row = new LinkedHashMap<String, Object>();
        row.put("name", "gateway");
        row.put("status", "UP");
        row.put("latencyMs", 0);
        row.put("cpu", gauge("process.cpu.usage"));
        row.put("heapUsedMb", mb(sum("jvm.memory.used", "area", "heap")));
        row.put("heapMaxMb", mb(sum("jvm.memory.max", "area", "heap")));
        row.put("threads", gauge("jvm.threads.live"));
        row.put("dbActive", -1.0);
        row.put("dbMax", -1.0);
        var timers = Search.in(registry).name("http.server.requests").timers();
        long count = timers.stream().mapToLong(t -> t.count()).sum();
        double total = timers.stream().mapToDouble(t -> t.totalTime(java.util.concurrent.TimeUnit.MILLISECONDS)).sum();
        row.put("requests", (double) count);
        row.put("avgMs", count > 0 ? total / count : 0.0);
        row.put("maxMs", timers.stream().mapToDouble(t -> t.max(java.util.concurrent.TimeUnit.MILLISECONDS)).max().orElse(0));
        row.put("uptimeS", ManagementFactory.getRuntimeMXBean().getUptime() / 1000.0);
        row.put("serverErrors", (double) timers.stream().filter(t -> "SERVER_ERROR".equals(t.getId().getTag("outcome"))).mapToLong(t -> t.count()).sum());
        return row;
    }

    private double gauge(String name) {
        var g = registry.find(name).gauge();
        return g == null ? -1 : g.value();
    }

    private double sum(String name, String tag, String value) {
        return registry.find(name).tag(tag, value).gauges().stream().mapToDouble(g -> g.value()).sum();
    }

    private static double mb(double bytes) {
        return bytes < 0 ? -1 : Math.round(bytes / 1024 / 1024 * 10) / 10.0;
    }
}
