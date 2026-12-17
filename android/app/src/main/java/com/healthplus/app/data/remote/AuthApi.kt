package com.healthplus.app.data.remote

import retrofit2.http.Body
import retrofit2.http.POST

interface AuthApi {
    @POST("api/auth/register")
    suspend fun register(@Body body: RegisterRequest): ApiEnvelope<TokenPair>

    @POST("api/auth/login")
    suspend fun login(@Body body: LoginRequest): ApiEnvelope<TokenPair>

    @POST("api/auth/refresh")
    suspend fun refresh(@Body body: RefreshRequest): ApiEnvelope<TokenPair>

    /** The signed-in user's own password; other sign-ins end and this device gets a new token pair. */
    @POST("api/auth/password")
    suspend fun changePassword(@Body body: ChangePasswordRequest): ApiEnvelope<TokenPair>

    @POST("api/auth/logout")
    suspend fun logout(@Body body: RefreshRequest): ApiEnvelope<Unit>
}
