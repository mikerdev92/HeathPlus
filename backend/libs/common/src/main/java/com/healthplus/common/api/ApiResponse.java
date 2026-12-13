package com.healthplus.common.api;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Standard envelope for every REST response across HealthPLUS services.
 * Keeps the API contract consistent for the Android app and the admin panel.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(boolean success, T data, ApiError error) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, data, null);
    }

    public static <T> ApiResponse<T> fail(String code, String message) {
        return new ApiResponse<>(false, null, new ApiError(code, message));
    }

    public record ApiError(String code, String message) {
    }
}
