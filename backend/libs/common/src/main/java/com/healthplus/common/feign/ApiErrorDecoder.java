package com.healthplus.common.feign;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.healthplus.common.error.ApiException;
import feign.Response;
import feign.codec.ErrorDecoder;

import java.io.InputStream;

/**
 * Converts a downstream {@code ApiResponse} error body back into an {@link ApiException},
 * so a 409 from user-service stays a 409 for the caller instead of becoming a 500.
 */
public class ApiErrorDecoder implements ErrorDecoder {

    private final ObjectMapper mapper;
    private final ErrorDecoder fallback = new ErrorDecoder.Default();

    public ApiErrorDecoder(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Exception decode(String methodKey, Response response) {
        if (response.status() >= 500 || response.body() == null) {
            return fallback.decode(methodKey, response);
        }
        try (InputStream body = response.body().asInputStream()) {
            JsonNode error = mapper.readTree(body).path("error");
            if (error.hasNonNull("code")) {
                return new ApiException(response.status(), error.get("code").asText(), error.path("message").asText());
            }
        } catch (Exception ignored) {
            // fall through to default decoding
        }
        return new ApiException(response.status(), "DOWNSTREAM_ERROR", "Downstream call failed: " + methodKey);
    }
}
