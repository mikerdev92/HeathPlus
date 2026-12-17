package com.healthplus.app.data.remote

import kotlinx.serialization.Serializable

/** Mirrors backend libs/common ApiResponse<T>. */
@Serializable
data class ApiEnvelope<T>(val success: Boolean, val data: T? = null, val error: ApiErrorDto? = null)

@Serializable
data class ApiErrorDto(val code: String, val message: String)

/** App sign-in: CID + Net ID + password. */
@Serializable
data class LoginRequest(val cid: String, val netId: String, val password: String)

/** App sign-up. The CID must already have been issued by HealthPlus. Birthday is ISO yyyy-MM-dd. */
@Serializable
data class RegisterRequest(
    val cid: String,
    val mobile: String,
    val name: String,
    val gender: String,
    val birthday: String,
    val job: String,
    val netId: String,
    val password: String,
    val passwordConfirm: String,
    val locale: String,
)

@Serializable
data class RefreshRequest(val refreshToken: String)

@Serializable
data class ChangePasswordRequest(val currentPassword: String, val newPassword: String, val newPasswordConfirm: String)

@Serializable
data class TokenPair(val accessToken: String, val refreshToken: String, val expiresIn: Long)

@Serializable
data class TranslateRequest(val texts: List<String>, val to: String, val from: String? = null)

@Serializable
data class TranslateResponse(val texts: List<String>, val to: String)

@Serializable
data class NoticeDto(
    val id: Long,
    val title: String,
    val body: String,
    val important: Boolean = false,
    /** ISO-8601, e.g. 2026-12-13T09:30:00Z */
    val publishedAt: String,
)

/** GET /api/users/me (user-service UserView). */
@Serializable
data class UserDto(
    val id: Long,
    val cid: String? = null,
    val netId: String? = null,
    val displayName: String? = null,
    val mobile: String? = null,
    val gender: String? = null,
    val birthday: String? = null,
    val job: String? = null,
)
