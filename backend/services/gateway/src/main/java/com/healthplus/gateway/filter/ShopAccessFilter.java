package com.healthplus.gateway.filter;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

/**
 * Decides once, for every service, which shop an /api/shop call acts on and whether the caller may make it.
 *
 * <p>It asks staff-service (the owner of staff, roles and the permission rules) with the caller, the app's X-Shop-Id
 * (set while a staff member is on their role page), the method and the path, and passes the answer on as trusted
 * headers: X-Acting-Shop-Id, X-Acting-Shop-Status, X-Acting-Permissions (absent for the shop's owner) and
 * X-Maintenance. A refusal (403 NOT_STAFF / PERMISSION_DENIED / SHOP_CLOSED) is answered here, so no service sees a
 * call it should not. Clients cannot send these headers: they are always stripped first.
 */
@Component
public class ShopAccessFilter implements GlobalFilter, Ordered {

    static final String SHOP_REQUEST = "X-Shop-Id";
    static final String SHOP_ID = "X-Acting-Shop-Id";
    static final String SHOP_STATUS = "X-Acting-Shop-Status";
    static final String PERMISSIONS = "X-Acting-Permissions";
    static final String MAINTENANCE = "X-Maintenance";
    private static final String PREFIX = "/api/shop";
    /** About the user themself (the store, their notifications, their roles, their consignor page) or public. */
    private static final List<String> OPEN = List.of("/store", "/notifications", "/me/roles", "/consignor", "/media");

    private final WebClient staff;

    public ShopAccessFilter(WebClient.Builder builder, @Value("${healthplus.services.staff-service:http://localhost:8086}") String staffUrl) {
        this.staff = builder.baseUrl(staffUrl).build();
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        var stripped = exchange.mutate().request(r -> r.headers(h -> {
            h.remove(SHOP_ID);
            h.remove(SHOP_STATUS);
            h.remove(PERMISSIONS);
            h.remove(MAINTENANCE);
        })).build();
        var request = stripped.getRequest();
        String path = request.getPath().pathWithinApplication().value();
        if (!path.equals(PREFIX) && !path.startsWith(PREFIX + "/")) return chain.filter(stripped);
        String sub = path.substring(PREFIX.length());
        if (OPEN.stream().anyMatch(o -> sub.equals(o) || sub.startsWith(o + "/"))) return chain.filter(stripped);
        String method = request.getMethodValue();
        if ("OPTIONS".equals(method)) return chain.filter(stripped);
        String userId = request.getHeaders().getFirst(UserContextFilter.USER_ID);
        if (userId == null || userId.isBlank()) return chain.filter(stripped);
        String shopId = request.getHeaders().getFirst(SHOP_REQUEST);

        return staff.get()
                .uri(u -> {
                    u.path("/internal/shop-access").queryParam("userId", userId).queryParam("method", method).queryParam("path", sub);
                    if (shopId != null && !shopId.isBlank()) u.queryParam("shopId", shopId.trim());
                    return u.build();
                })
                .retrieve()
                .bodyToMono(Access.class)
                .map(Access::unwrap)
                .timeout(Duration.ofSeconds(5))
                .flatMap(a -> chain.filter(stripped.mutate().request(r -> r.headers(h -> {
                    h.set(SHOP_ID, String.valueOf(a.shopId));
                    h.set(SHOP_STATUS, a.status == null ? "ACTIVE" : a.status);
                    if (a.permissions != null) h.set(PERMISSIONS, String.join(",", a.permissions));
                    h.set(MAINTENANCE, String.valueOf(a.maintenance));
                })).build()))
                .onErrorResume(WebClientResponseException.class, e -> e.getStatusCode().is4xxClientError()
                        ? write(stripped, e.getStatusCode(), e.getResponseBodyAsString())
                        : unavailable(stripped))
                .onErrorResume(e -> !(e instanceof WebClientResponseException) && !exchange.getResponse().isCommitted(), e -> unavailable(stripped));
    }

    private Mono<Void> unavailable(ServerWebExchange exchange) {
        return write(exchange, HttpStatus.SERVICE_UNAVAILABLE,
                "{\"success\":false,\"error\":{\"code\":\"STAFF_SERVICE_UNAVAILABLE\",\"message\":\"Cannot check your shop access right now; try again\"}}");
    }

    private Mono<Void> write(ServerWebExchange exchange, HttpStatus status, String body) {
        var response = exchange.getResponse();
        if (response.isCommitted()) return Mono.empty();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        var buffer = response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }

    @Override
    public int getOrder() {
        // After UserContextFilter (which sets X-User-Id from the token).
        return Ordered.HIGHEST_PRECEDENCE + 20;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static class Access {
        public long shopId;
        public String status;
        public List<String> permissions;
        public boolean maintenance;
        /** Set when the answer comes in the ApiResponse envelope (API conventions §4): the access itself. */
        public Access data;

        Access unwrap() {
            return data != null ? data : this;
        }
    }
}
