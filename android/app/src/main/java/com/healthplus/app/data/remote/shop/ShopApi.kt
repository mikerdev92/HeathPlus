package com.healthplus.app.data.remote.shop

import com.healthplus.app.data.remote.ApiEnvelope
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/** shop-service app endpoints (under /api/shop), through the gateway. Amounts arrive as JSON numbers. */
interface ShopApi {
    @GET("api/shop/config")
    suspend fun config(): ApiEnvelope<AppConfigDto>

    @GET("api/shop/me")
    suspend fun me(@Query("tz") tz: String): ApiEnvelope<ShopOverviewDto>

    @GET("api/shop/dashboard/orders")
    suspend fun orderStats(@Query("range") range: String, @Query("tz") tz: String): ApiEnvelope<OrderStatsDto>

    @GET("api/shop/dashboard/sales")
    suspend fun salesStats(@Query("range") range: String, @Query("tz") tz: String): ApiEnvelope<SalesStatsDto>

    @GET("api/shop/questions")
    suspend fun questions(@Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<PageDto<QuestionDto>>

    /** Answer a shopper's product question (or change the answer); it becomes RESOLVED. */
    @POST("api/shop/questions/{id}/answer")
    suspend fun answerQuestion(@Path("id") id: Long, @Body body: AnswerDto): ApiEnvelope<QuestionDto>

    /** ACCEPTED (taken on) or DISCUSSING before the answer. */
    @PATCH("api/shop/questions/{id}/status")
    suspend fun questionStatus(@Path("id") id: Long, @Body body: QuestionStatusDto): ApiEnvelope<QuestionDto>
}

@Serializable
data class PageDto<T>(val items: List<T>, val total: Long, val page: Int, val size: Int)

@Serializable
data class AppConfigDto(val defaultLocale: String, val maintenanceMode: Boolean, val maintenanceMessage: String? = null)

@Serializable
data class ShopOverviewDto(
    val id: Long,
    val name: String,
    val owner: String,
    val phone: String,
    val address: String,
    val hours: String,
    val rating: Double,
    val balance: Double,
    val status: String,
    val productsPermitted: Int,
    val productsCurrent: Int,
    val productsInUse: Boolean,
    val lowStock: Int,
    val outOfStock: Int,
    val visitorsWired: Int,
    val visitorsMobile: Int,
)

@Serializable
data class OrderChartPointDto(val label: String, val submitted: Int, val completed: Int, val canceled: Int)

@Serializable
data class OrderTotalsDto(val orders: Int, val products: Int)

@Serializable
data class OrderStatsDto(
    val range: String,
    val periodStart: String,
    val periodEnd: String,
    val points: List<OrderChartPointDto>,
    val submitted: OrderTotalsDto,
    val completed: OrderTotalsDto,
    val canceled: OrderTotalsDto,
    val deliveryFee: Double,
    val unpaidDeliveryOrders: Int,
    val freeDeliveryOrders: Int,
)

@Serializable
data class SalesPointDto(val label: String, val amount: Double)

@Serializable
data class SalesStatsDto(
    val range: String,
    val periodStart: String,
    val periodEnd: String,
    val points: List<SalesPointDto>,
    val turnover: Double,
    val orders: Int,
)

@Serializable
data class QuestionDto(
    val id: Long,
    val status: String,
    val userName: String,
    val userAge: Int? = null,
    /** ISO-8601 instant. */
    val askedAt: String,
    val product: String,
    val content: String,
    val productId: Long? = null,
    val answer: String? = null,
    val answeredAt: String? = null,
)

@Serializable
data class AnswerDto(val answer: String)

@Serializable
data class QuestionStatusDto(val status: String)
