package com.healthplus.app.data.remote

import retrofit2.http.GET

/** Published notices, newest first. Backend endpoint not implemented yet (see docs/requirements/notice.md). */
interface NoticeApi {
    @GET("api/notices")
    suspend fun list(): ApiEnvelope<List<NoticeDto>>
}
