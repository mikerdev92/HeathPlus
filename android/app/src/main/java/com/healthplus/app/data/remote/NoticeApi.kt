package com.healthplus.app.data.remote

import retrofit2.http.GET

/** Published notices, newest first (notice-service, GET /api/notices). */
interface NoticeApi {
    @GET("api/notices")
    suspend fun list(): ApiEnvelope<List<NoticeDto>>
}
