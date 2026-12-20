package com.healthplus.user.service;

import com.healthplus.common.error.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.util.Map;

/** {@link NetIdLinks} over the internal APIs of auth-service and shops-service (not routed by the gateway). */
@Component
public class HttpNetIdLinks implements NetIdLinks {

    private static final Logger log = LoggerFactory.getLogger(HttpNetIdLinks.class);

    private final RestTemplate http;
    private final String authUrl;
    private final String shopUrl;

    public HttpNetIdLinks(RestTemplateBuilder builder,
                          @Value("${healthplus.services.auth-service}") String authUrl,
                          @Value("${healthplus.services.staff-service}") String shopUrl) {
        this.http = builder.setConnectTimeout(Duration.ofSeconds(3)).setReadTimeout(Duration.ofSeconds(5)).build();
        this.authUrl = authUrl.replaceAll("/+$", "");
        this.shopUrl = shopUrl.replaceAll("/+$", "");
    }

    @Override
    public void rename(long userId, String from, String to) {
        put(authUrl + "/internal/credentials/" + userId + "/net-id", userId, from, to);
        try {
            put(shopUrl + "/internal/staff/net-id", userId, from, to);
        } catch (RuntimeException e) {
            try {
                put(authUrl + "/internal/credentials/" + userId + "/net-id", userId, to, from); // put the sign-in back
            } catch (RuntimeException undo) {
                log.error("Net ID of user {} is now '{}' for sign-in but '{}' elsewhere; fix by hand", userId, to, from, undo);
            }
            throw e;
        }
    }

    private void put(String url, long userId, String from, String to) {
        try {
            http.put(url, Map.of("userId", userId, "from", from, "to", to));
        } catch (HttpStatusCodeException e) {
            if (e.getStatusCode() == HttpStatus.CONFLICT) {
                throw ApiException.conflict("NET_ID_TAKEN", "This Net ID is already in use");
            }
            throw unavailable(e);
        } catch (RestClientException e) {
            throw unavailable(e);
        }
    }

    private static ApiException unavailable(Exception cause) {
        log.warn("Net ID change could not reach a service", cause);
        return new ApiException(503, "SERVICE_UNAVAILABLE", "Cannot change the Net ID right now; try again");
    }
}
