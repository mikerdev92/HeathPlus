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

    @POST("api/auth/logout")
    suspend fun logout(@Body body: RefreshRequest): ApiEnvelope<Unit>
}
