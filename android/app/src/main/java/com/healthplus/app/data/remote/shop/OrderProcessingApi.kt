package com.healthplus.app.data.remote.shop

import retrofit2.http.PUT
import com.healthplus.app.data.remote.ApiEnvelope
import kotlinx.serialization.Serializable
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/** shops-service Order processing: print, packing, ship together, returns after delivery, CSV download. */
interface OrderProcessingApi {
    @GET("api/shop/order-processing/summary")
    suspend fun summary(): ApiEnvelope<ProcessingSummaryDto>

    @GET("api/shop/orders/print-queue")
    suspend fun printQueue(@Query("filter") filter: String, @Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<PageDto<OrderDto>>

    /** The documents went to the printer: marks the orders printed. */
    @POST("api/shop/orders/actions/print")
    suspend fun printed(@Body body: IdsBody): ApiEnvelope<List<OrderDto>>

    @PUT("api/shop/orders/print-status")
    suspend fun printStatus(@Body body: PrintStatusBody): ApiEnvelope<List<OrderDto>>

    @GET("api/shop/orders/packing")
    suspend fun packQueue(@Query("filter") filter: String, @Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<PageDto<OrderDto>>

    @POST("api/shop/orders/{id}/actions/pack")
    suspend fun pack(@Path("id") id: Long): ApiEnvelope<OrderDto>

    @POST("api/shop/orders/{id}/actions/unpack")
    suspend fun unpack(@Path("id") id: Long): ApiEnvelope<OrderDto>

    @GET("api/shop/orders/shipments")
    suspend fun shipments(): ApiEnvelope<List<ShipmentGroupDto>>

    @POST("api/shop/orders/shipments")
    suspend fun shipTogether(@Body body: IdsBody): ApiEnvelope<ShipmentGroupDto>

    @POST("api/shop/orders/{id}/actions/leave-shipment")
    suspend fun leaveShipment(@Path("id") id: Long): ApiEnvelope<OrderDto>

    @GET("api/shop/orders/returnable")
    suspend fun returnable(@Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<PageDto<OrderDto>>

    @POST("api/shop/orders/{id}/returns")
    suspend fun returnItems(@Path("id") id: Long, @Body body: ReturnBody): ApiEnvelope<OrderDto>

    /** Approving is taking the products back ([returnItems]). */
    @PUT("api/shop/orders/{id}/return-request/decision")
    suspend fun rejectReturn(@Path("id") id: Long, @Body body: RejectReturnBody): ApiEnvelope<OrderDto>

    @GET("api/shop/orders/refunds")
    suspend fun refunds(@Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<PageDto<RefundDto>>

    /** CSV bytes (not the JSON envelope). */
    @GET("api/shop/orders/export")
    suspend fun export(@Query("from") from: String, @Query("to") to: String, @Query("tz") tz: String, @Query("status") status: String?): Response<ResponseBody>
}

@Serializable
data class ProcessingSummaryDto(
    val toPrint: Long = 0, val toPack: Long = 0, val toShipTogether: Long = 0, val returnable: Long = 0, val packingRequired: Boolean = false,
    val shopName: String = "", val shopPhone: String? = null, val shopAddress: String? = null,
    /** Shoppers' return requests waiting. */
    val returnRequests: Long = 0,
)

/** API conventions §3: a decision with its reason; only REJECTED is sent (approving is taking the products back). */
@Serializable data class RejectReturnBody(val decision: String, val reason: String)

@Serializable data class IdsBody(val ids: List<Long>)

@Serializable data class PrintStatusBody(val ids: List<Long>, val printed: Boolean)

@Serializable data class ShipmentGroupDto(val shipmentNo: String? = null, val orders: List<OrderDto> = emptyList())

@Serializable data class ReturnLineBody(val itemId: Long, val quantity: Int)

@Serializable data class ReturnBody(val lines: List<ReturnLineBody>, val refund: Double, val reason: String)

@Serializable
data class RefundDto(
    val id: Long, val orderId: Long, val orderNo: String, val items: String, val quantity: Int, val amount: Double, val reason: String,
    val held: Boolean = false, val createdBy: String? = null, val createdAt: String,
)
