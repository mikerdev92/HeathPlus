package com.healthplus.app.data.remote

import retrofit2.http.Body
import retrofit2.http.POST

interface TranslationApi {
    @POST("api/translate")
    suspend fun translate(@Body body: TranslateRequest): ApiEnvelope<TranslateResponse>
}
