package com.healthplus.common.feign;

import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.healthplus.common.api.ApiResponse;
import feign.Response;
import feign.Util;
import feign.codec.Decoder;

import java.io.IOException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * API conventions §4: services answer each other in the {@link ApiResponse} envelope; this unwraps it for every Feign
 * client in one place, so a client method still declares the plain type it wants ({@code List<ShopName>}, ...).
 * A body without the envelope is read as it is, so a caller works against both old and new answers.
 * A client that declares {@code ApiResponse<T>} gets the envelope itself.
 */
public class EnvelopeDecoder implements Decoder {

    private final ObjectMapper mapper;

    public EnvelopeDecoder(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Object decode(Response response, Type type) throws IOException {
        boolean optional = isOptional(type);
        Type target = optional ? ((ParameterizedType) type).getActualTypeArguments()[0] : type;
        if (target == void.class || target == Void.class) return null;

        byte[] bytes = response.body() == null ? new byte[0] : Util.toByteArray(response.body().asInputStream());
        if (target == byte[].class) return bytes;
        if (bytes.length == 0 || response.status() == 204 || response.status() == 404) {
            return optional ? Optional.empty() : null;
        }

        JavaType javaType = mapper.getTypeFactory().constructType(target);
        if (javaType.getRawClass() == ApiResponse.class) return wrap(optional, mapper.readValue(bytes, javaType));

        JsonNode node;
        try {
            node = mapper.readTree(bytes);
        } catch (IOException notJson) {
            if (javaType.getRawClass() == String.class) return wrap(optional, new String(bytes, StandardCharsets.UTF_8));
            throw notJson;
        }
        if (isEnvelope(node)) node = node.get("data");
        if (node == null || node.isNull()) return optional ? Optional.empty() : null;
        if (javaType.getRawClass() == String.class && node.isTextual()) return wrap(optional, node.asText());
        if (javaType.getRawClass() == JsonNode.class) return wrap(optional, node);
        return wrap(optional, mapper.readerFor(javaType).readValue(mapper.treeAsTokens(node)));
    }

    /** {@code { "success": …, "data": …, "error": … }}: the shape {@link ApiResponse} writes. */
    public static boolean isEnvelope(JsonNode node) {
        return node != null && node.isObject() && node.has("success") && node.get("success").isBoolean()
                && (node.has("data") || node.has("error"));
    }

    private static boolean isOptional(Type type) {
        return type instanceof ParameterizedType p && p.getRawType() == Optional.class;
    }

    private static Object wrap(boolean optional, Object value) {
        return optional ? Optional.ofNullable(value) : value;
    }
}
