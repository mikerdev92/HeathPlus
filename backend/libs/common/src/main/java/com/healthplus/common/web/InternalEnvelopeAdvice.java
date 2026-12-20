package com.healthplus.common.web;

import com.healthplus.common.api.ApiResponse;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * API conventions §4: every answer uses the {@link ApiResponse} envelope, internal ones too. Internal controllers keep
 * returning their plain objects; this wraps them on the way out, so no {@code /internal/**} endpoint can answer bare.
 * The Feign clients unwrap it again in one place ({@code EnvelopeDecoder}).
 */
@RestControllerAdvice
public class InternalEnvelopeAdvice implements ResponseBodyAdvice<Object> {

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return MappingJackson2HttpMessageConverter.class.isAssignableFrom(converterType);
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType contentType,
                                  Class<? extends HttpMessageConverter<?>> converterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        if (body instanceof ApiResponse<?>) return body;
        String path = request.getURI().getPath();
        if (path == null || !path.startsWith("/internal/")) return body;
        return ApiResponse.ok(body);
    }
}
