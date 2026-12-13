package com.healthplus.app.data.remote

import kotlinx.serialization.Serializable

/** Mirrors backend libs/common ApiResponse<T>. */
@Serializable
data class ApiEnvelope<T>(val success: Boolean, val data: T? = null, val error: ApiErrorDto? = null)

@Serializable
data class ApiErrorDto(val code: String, val message: String)

@Serializable
data class LoginRequest(val email: String, val password: String)

@Serializable
data class RefreshRequest(val refreshToken: String)

@Serializable
data class TokenPair(val accessToken: String, val refreshToken: String, val expiresIn: Long)

@Serializable
data class TranslateRequest(val texts: List<String>, val to: String, val from: String? = null)

@Serializable
data class TranslateResponse(val texts: List<String>, val to: String)
