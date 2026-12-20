package com.healthplus.app.data.remote.shop

import com.healthplus.app.data.remote.ApiEnvelope
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/** shops-service order endpoints (Orders page, Order details, Service of an Order). */
interface ShopOrderApi {
    /** Orders page notice: whether the shop is running, and its overdue orders. */
    @GET("api/shop/operations")
    suspend fun operations(): ApiEnvelope<OperationDto>

    /** Return to Operations (409 ORDERS_OVERDUE while overdue orders are left). */
    @POST("api/shop/operations/actions/resume")
    suspend fun resumeOperations(): ApiEnvelope<OperationDto>

    @GET("api/shop/orders")
    suspend fun orders(
        @Query("status") status: String,
        @Query("q") q: String?,
        @Query("sort") sort: String,
        @Query("asc") asc: Boolean,
        @Query("period") period: String,
        @Query("product") product: String?,
        @Query("preferentialOnly") preferentialOnly: Boolean,
        @Query("bundledOnly") bundledOnly: Boolean,
        @Query("tz") tz: String,
        @Query("page") page: Int,
        @Query("size") size: Int,
    ): ApiEnvelope<OrderPageDto>

    @GET("api/shop/orders/{id}")
    suspend fun order(@Path("id") id: Long): ApiEnvelope<OrderDto>

    @GET("api/shop/orders/{id}/neighbours")
    suspend fun neighbours(@Path("id") id: Long, @Query("q") q: String?): ApiEnvelope<NeighboursDto>

    @GET("api/shop/deliveries")
    suspend fun deliveries(
        @Query("stage") stage: String,
        @Query("q") q: String?,
        @Query("sort") sort: String,
        @Query("asc") asc: Boolean,
        @Query("onlyPaid") onlyPaid: Boolean,
        @Query("page") page: Int,
        @Query("size") size: Int,
    ): ApiEnvelope<PageDto<OrderDto>>

    @PUT("api/shop/orders/{id}/deliverer")
    suspend fun setDeliverer(@Path("id") id: Long, @Body body: DelivererBody): ApiEnvelope<OrderDto>
    @GET("api/shop/orders/deliverer-options")
    suspend fun delivererOptions(): ApiEnvelope<List<DelivererOptionDto>>
    @POST("api/shop/orders/{id}/actions/accept")
    suspend fun accept(@Path("id") id: Long): ApiEnvelope<OrderDto>
    @POST("api/shop/orders/{id}/actions/arrive")
    suspend fun arrive(@Path("id") id: Long): ApiEnvelope<OrderDto>
    @POST("api/shop/orders/{id}/actions/await-service")
    suspend fun awaitService(@Path("id") id: Long): ApiEnvelope<OrderDto>

    @POST("api/shop/orders/{id}/actions/cancel")
    suspend fun cancel(@Path("id") id: Long, @Body body: CancelOrderDto): ApiEnvelope<OrderDto>

    @PUT("api/shop/orders/{id}")
    suspend fun edit(@Path("id") id: Long, @Body body: OrderEditDto): ApiEnvelope<OrderDto>

    @PUT("api/shop/orders/{id}/delivery-info")
    suspend fun editDelivery(@Path("id") id: Long, @Body body: DeliveryInfoDto): ApiEnvelope<OrderDto>

    @PUT("api/shop/orders/{id}/products")
    suspend fun editProducts(@Path("id") id: Long, @Body body: ProductsEditDto): ApiEnvelope<OrderDto>

    @PUT("api/shop/orders/{id}/delivery-time")
    suspend fun editDeliveryTime(@Path("id") id: Long, @Body body: DeliveryTimeDto): ApiEnvelope<OrderDto>

    @PUT("api/shop/orders/delivery-fee")
    suspend fun editDeliveryFees(@Body body: DeliveryFeeDto): ApiEnvelope<List<OrderDto>>
}

@Serializable
data class OrderItemDto(
    val id: Long,
    val productId: Long? = null,
    val productNo: String,
    val name: String,
    val kind: String,
    val inventoryId: String,
    val quantity: Int,
    val unitPrice: Double,
    val price: Double,
    val preferential: Boolean,
    /** Taken back after delivery. */
    val returnedQuantity: Int = 0,
)

@Serializable
data class OrderEventDto(val type: String, val at: String, val note: String? = null)

@Serializable
data class OrderDto(
    val id: Long,
    val number: String,
    val status: String,
    val badges: List<String> = emptyList(),
    val createdAt: String,
    val updatedAt: String,
    val acceptedAt: String? = null,
    val deliveryRequestAt: String,
    val arrivedAt: String? = null,
    val reason: String? = null,
    val clientName: String,
    val contactName: String,
    val contactPhone: String,
    val contactPhone2: String? = null,
    val address: String,
    val country: String? = null,
    val province: String? = null,
    val city: String? = null,
    val district: String? = null,
    val building: String? = null,
    val adminInfo: String? = null,
    val additionalInfo: String? = null,
    val paymentMethod: String,
    val paid: Boolean,
    val deliveryMethod: String,
    val salesPrice: Double,
    val deliveryFee: Double,
    val price: Double,
    val items: List<OrderItemDto> = emptyList(),
    /** Only in the detail response. */
    val history: List<OrderEventDto>? = null,
    /** Order processing: document printed (last, how often), packed (by whom; null = owner), shipped together, refunded. */
    val printedAt: String? = null,
    val printCount: Int = 0,
    val packedAt: String? = null,
    val packedBy: String? = null,
    val shipmentNo: String? = null,
    val refundedAmount: Double = 0.0,
    val delivererId: Long? = null,
    val delivererName: String? = null,
    val shippingCost: Double? = null,
    /** Order processing → Returns: the shopper's waiting return request. */
    val returnRequest: ReturnRequestDto? = null,
    val review: String? = null,
    val pendingKind: String? = null,
    val pendingSummary: String? = null,
)

@Serializable
data class DelivererBody(val delivererId: Long?)

@Serializable
data class DelivererOptionDto(val id: Long, val name: String, val username: String, val phone: String? = null, val delivering: Int = 0)

@Serializable
data class OrderPageDto(val page: PageDto<OrderDto>, val counts: Map<String, Long>, val notProcessed: Long)

@Serializable
data class NeighboursDto(val previous: Long? = null, val next: Long? = null)

@Serializable
data class CancelOrderDto(val reason: String? = null)

@Serializable
data class OperationDto(
    val running: Boolean,
    val stoppedAt: String? = null,
    val stoppedWithOrders: Int? = null,
    val resumedAt: String? = null,
    val overdueOrders: Long = 0,
    val dueSoon: Long = 0,
    val processHours: Int = 24,
    val suspended: Boolean = false,
)

@Serializable
data class OrderEditDto(val additionalInfo: String?, val deliveryMethod: String)

@Serializable
data class DeliveryInfoDto(
    val name: String,
    val address: String,
    val country: String? = null,
    val province: String? = null,
    val city: String? = null,
    val district: String? = null,
    val building: String?,
    val phone: String,
    val phone2: String?,
    val adminInfo: String?,
)

@Serializable
data class ProductsEditDto(
    val prices: Map<String, Double>,
    val amounts: Map<String, Int>,
    val deliveryMethod: String,
    val deliveryFee: Double,
    val exception: Boolean,
    val reason: String,
)

/** [at] is an ISO-8601 instant. */
@Serializable
data class DeliveryTimeDto(val at: String)

@Serializable
data class DeliveryFeeDto(val ids: List<Long>, val fee: Double)
