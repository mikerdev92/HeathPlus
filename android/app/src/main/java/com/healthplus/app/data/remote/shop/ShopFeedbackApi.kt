package com.healthplus.app.data.remote.shop

import com.healthplus.app.data.remote.ApiEnvelope
import kotlinx.serialization.Serializable
import retrofit2.http.GET
import retrofit2.http.Query

/** Product / Company feedback (view only). Dates are yyyy-MM-dd in [tz]. */
interface ShopFeedbackApi {
    @GET("api/shop/feedback")
    suspend fun feedback(
        @Query("source") source: String,
        @Query("status") status: String?,
        @Query("q") q: String?,
        @Query("stars") stars: Int?,
        @Query("kind") kind: String?,
        @Query("reviewer") reviewer: String?,
        @Query("from") from: String?,
        @Query("to") to: String?,
        @Query("tz") tz: String,
        @Query("page") page: Int,
        @Query("size") size: Int,
    ): ApiEnvelope<FeedbackPageDto>
}

@Serializable
data class FeedbackDto(
    val id: Long,
    val productId: Long? = null,
    val productNo: String,
    val productName: String,
    val kind: String,
    val orderNo: String,
    val userName: String,
    val rating: Int,
    val explainScore: Int,
    val priceScore: Int,
    val deliveryScore: Int,
    val content: String,
    val photos: Int,
    val paidPrice: Double,
    val status: String,
    val rejectReason: String? = null,
    val createdAt: String,
)

@Serializable
data class FeedbackSummaryDto(
    val average: Double,
    val total: Long,
    val byStar: Map<String, Long> = emptyMap(),
    val explain: Double,
    val price: Double,
    val delivery: Double,
)

@Serializable
data class FeedbackPageDto(val page: PageDto<FeedbackDto>, val counts: Map<String, Long>, val summary: FeedbackSummaryDto)
