package com.healthplus.app.data.remote.shop

import com.healthplus.app.data.remote.ApiEnvelope
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * shops-service Warehouse (stock, Product verification, Return processing) and Consignment (server
 * api/WarehouseController.kt). The shop's pages act for the shop of the role page (X-Shop-Id, added by
 * AuthInterceptor); /consignor is the signed-in consignor's own page. Money is ¥ (Double), instants ISO-8601 UTC.
 */
interface WarehouseApi {
    // ---- Warehouse ----
    @GET("api/shop/storage/summary") suspend fun storageSummary(@Query("low") low: Int): ApiEnvelope<StorageSummaryDto>
    @GET("api/shop/storage/items")
    suspend fun storageItems(@Query("filter") filter: String, @Query("low") low: Int, @Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<PageDto<StockItemDto>>
    @PUT("api/shop/listings/{id}/inventory") suspend fun setInventory(@Path("id") id: Long, @Body body: StockBody): ApiEnvelope<ProductDto>

    @GET("api/shop/receipts") suspend fun receipts(@Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<PageDto<ReceiptDto>>
    @POST("api/shop/receipts") suspend fun receive(@Body body: ReceiptBody): ApiEnvelope<ReceiptDto>
    @PUT("api/shop/receipts/{id}/decision") suspend fun decideReceipt(@Path("id") id: Long, @Body body: DecisionBody): ApiEnvelope<ReceiptDto>

    @GET("api/shop/returns") suspend fun returns(@Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<PageDto<ReturnDto>>
    @POST("api/shop/returns/{id}/actions/restock") suspend fun restock(@Path("id") id: Long, @Body body: ReasonBody): ApiEnvelope<ReturnDto>
    @POST("api/shop/returns/{id}/actions/discard") suspend fun discard(@Path("id") id: Long, @Body body: ReasonBody): ApiEnvelope<ReturnDto>

    // ---- Consignment (shop side) ----
    @GET("api/shop/consignment/summary") suspend fun consignSummary(): ApiEnvelope<ConsignSummaryDto>
    @GET("api/shop/consignors") suspend fun consignors(): ApiEnvelope<List<ConsignorDto>>
    @POST("api/shop/consignors") suspend fun addConsignor(@Body body: ConsignorBody): ApiEnvelope<ConsignorDto>
    @PUT("api/shop/consignors/{id}") suspend fun editConsignor(@Path("id") id: Long, @Body body: ConsignorBody): ApiEnvelope<ConsignorDto>
    @PUT("api/shop/consignors/{id}/status") suspend fun consignorStatus(@Path("id") id: Long, @Body body: ConsignorStatusBody): ApiEnvelope<ConsignorDto>

    @GET("api/shop/consignment/products")
    suspend fun consignProducts(@Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<PageDto<ConsignProductDto>>
    @PUT("api/shop/consignment/products/{id}") suspend fun assign(@Path("id") id: Long, @Body body: AssignBody): ApiEnvelope<ConsignProductDto>

    /** [kind]: inventory, price or payment. */
    @GET("api/shop/consignment/{kind}-requests")
    suspend fun consignRequests(@Path("kind") kind: String, @Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<PageDto<ConsignRequestDto>>
    @PUT("api/shop/consignment/{kind}-requests/{id}/decision")
    suspend fun decideRequest(@Path("kind") kind: String, @Path("id") id: Long, @Body body: DecisionBody): ApiEnvelope<ConsignRequestDto>

    @GET("api/shop/consignment/finance")
    suspend fun consignFinance(@Query("from") from: String, @Query("to") to: String, @Query("tz") tz: String): ApiEnvelope<ConsignFinanceDto>
    @GET("api/shop/consignment/refunds") suspend fun consignRefunds(@Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<PageDto<ConsignEntryDto>>

    // ---- The consignor's own page ----
    @GET("api/shop/consignor/shops") suspend fun myConsignments(): ApiEnvelope<List<ConsignorMembershipDto>>
    @GET("api/shop/consignor/{cid}/products") suspend fun myProducts(@Path("cid") consignorId: Long): ApiEnvelope<List<ConsignProductDto>>
    @GET("api/shop/consignor/{cid}/requests")
    suspend fun myRequests(@Path("cid") consignorId: Long, @Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<PageDto<ConsignRequestDto>>
    @POST("api/shop/consignor/{cid}/requests") suspend fun sendRequest(@Path("cid") consignorId: Long, @Body body: ConsignRequestBody): ApiEnvelope<ConsignRequestDto>
    @POST("api/shop/consignor/{cid}/requests/{id}/actions/cancel") suspend fun cancelRequest(@Path("cid") consignorId: Long, @Path("id") id: Long): ApiEnvelope<ConsignRequestDto>
    @GET("api/shop/consignor/{cid}/entries")
    suspend fun myEntries(@Path("cid") consignorId: Long, @Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<PageDto<ConsignEntryDto>>
}

@Serializable
data class StorageSummaryDto(
    val products: Long = 0, val totalUnits: Long = 0, val lowStock: Long = 0, val outOfStock: Long = 0, val lowThreshold: Int = 10,
    val pendingReceipts: Long = 0, val pendingReturns: Long = 0, val returnsManaged: Boolean = false,
)

@Serializable
data class StockItemDto(
    val id: Long, val productNo: String, val inventoryId: String, val name: String, val kind: String, val imageUrl: String? = null,
    val stock: Int, val price: Double? = null, val consignorId: Long? = null, val consignorName: String? = null, val updatedAt: String,
)

@Serializable
data class StockBody(val stock: Int, val reason: String)

@Serializable
data class ReceiptDto(
    val id: Long, val productId: Long, val productName: String, val quantity: Int, val batchNo: String? = null, val expiryDate: String? = null,
    val supplier: String? = null, val note: String? = null, val status: String, val rejectReason: String? = null, val createdAt: String,
    val decidedAt: String? = null,
    val review: String? = null,
)

@Serializable
data class ReceiptBody(
    val productId: Long, val quantity: Int, val batchNo: String? = null, val expiryDate: String? = null, val supplier: String? = null, val note: String? = null,
)

@Serializable
data class ReasonBody(val reason: String? = null)

/**
 * API conventions §3: every workflow decision is `{ decision: APPROVED | REJECTED, reason }`. [decision] has no default
 * on purpose: the app's Json leaves defaults out, and the server needs it.
 */
@Serializable
data class DecisionBody(val decision: String, val reason: String? = null) {
    companion object {
        const val APPROVED = "APPROVED"
        const val REJECTED = "REJECTED"
    }
}

@Serializable
data class ReturnDto(
    val id: Long, val orderId: Long, val orderNo: String, val productId: Long? = null, val productName: String, val quantity: Int,
    val reason: String? = null, val status: String, val note: String? = null, val createdAt: String, val decidedAt: String? = null,
    val review: String? = null,
)

@Serializable
data class ConsignSummaryDto(
    val consignors: Long = 0, val products: Long = 0, val pendingInventory: Long = 0, val pendingPrice: Long = 0, val pendingPayment: Long = 0,
    val owed: Double = 0.0,
)

@Serializable
data class ConsignorDto(
    val id: Long, val shopId: Long, val username: String, val name: String, val phone: String? = null, val commissionRate: Double,
    val status: String, val note: String? = null, val products: Long = 0, val balance: Double = 0.0, val createdAt: String,
    val review: String? = null,
)

@Serializable
data class ConsignorBody(val username: String, val name: String?, val phone: String?, val commissionRate: Double, val note: String? = null)

@Serializable
data class ConsignorStatusBody(val status: String)

@Serializable
data class AssignBody(val consignorId: Long?)

@Serializable
data class ConsignProductDto(
    val id: Long, val productNo: String, val name: String, val kind: String, val imageUrl: String? = null, val price: Double? = null,
    val stock: Int = 0, val sales: Int = 0, val consignorId: Long? = null, val consignorName: String? = null,
)

@Serializable
data class ConsignRequestDto(
    val id: Long, val consignorId: Long, val consignorName: String? = null, val kind: String, val productId: Long? = null,
    val productName: String? = null, val quantity: Int? = null, val price: Double? = null, val currentPrice: Double? = null,
    val currentStock: Int? = null, val amount: Double? = null, val note: String? = null, val status: String, val rejectReason: String? = null,
    val createdAt: String, val decidedAt: String? = null,
)

@Serializable
data class ConsignRequestBody(
    val kind: String, val productId: Long? = null, val quantity: Int? = null, val price: Double? = null, val amount: Double? = null, val note: String? = null,
)

@Serializable
data class ConsignEntryDto(
    val id: Long, val consignorId: Long, val consignorName: String? = null, val kind: String, val orderNo: String? = null,
    val productId: Long? = null, val productName: String? = null, val quantity: Int? = null, val amount: Double, val commission: Double = 0.0,
    val payable: Double = 0.0, val createdAt: String,
)

@Serializable
data class ConsignFinanceRowDto(
    val consignorId: Long, val name: String, val commissionRate: Double, val sales: Long = 0, val salesAmount: Double = 0.0,
    val commission: Double = 0.0, val refunds: Long = 0, val refundAmount: Double = 0.0, val paidOut: Double = 0.0, val balance: Double = 0.0,
)

@Serializable
data class ConsignFinanceDto(
    val from: String, val to: String, val salesAmount: Double = 0.0, val commission: Double = 0.0, val paidOut: Double = 0.0, val owed: Double = 0.0,
    val rows: List<ConsignFinanceRowDto> = emptyList(),
)

/** A shop the user consigns goods to (server consign/ConsignmentService.kt). */
@Serializable
data class ConsignorMembershipDto(
    val consignorId: Long, val shopId: Long, val shopName: String, val name: String, val commissionRate: Double, val status: String,
    val products: Long = 0, val balance: Double = 0.0, val pendingRequests: Long = 0,
)
