package com.healthplus.app.data.remote.shop

import com.healthplus.app.data.remote.ApiEnvelope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/** Products: approved listings (with price / inventory history) and products under review (drafts). */
interface ShopProductApi {
    @GET("api/shop/listings")
    suspend fun listings(
        @Query("status") status: String?, @Query("kind") kind: String?, @Query("q") q: String?,
        @Query("sort") sort: String, @Query("asc") asc: Boolean,
        @Query("outOfStock") outOfStock: Boolean, @Query("noInventory") noInventory: Boolean, @Query("noPrice") noPrice: Boolean,
        @Query("page") page: Int, @Query("size") size: Int,
    ): ApiEnvelope<TabbedPageDto<ProductDto>>

    @GET("api/shop/listings/{id}")
    suspend fun listing(@Path("id") id: Long): ApiEnvelope<ListingDetailDto>

    @PATCH("api/shop/listings/{id}/price")
    suspend fun setPrice(@Path("id") id: Long, @Body body: PriceDto): ApiEnvelope<ProductDto>

    @PATCH("api/shop/listings/{id}/inventory")
    suspend fun setInventory(@Path("id") id: Long, @Body body: InventoryDto): ApiEnvelope<ProductDto>

    @PUT("api/shop/listings/{id}")
    suspend fun saveListing(@Path("id") id: Long, @Body body: ListingDetailsDto): ApiEnvelope<ListingDetailDto>

    @POST("api/shop/listings/{id}/trash")
    suspend fun trashListing(@Path("id") id: Long): ApiEnvelope<ProductDto>

    @POST("api/shop/listings/{id}/restore")
    suspend fun restoreListing(@Path("id") id: Long): ApiEnvelope<ProductDto>

    @POST("api/shop/listings/{id}/unban")
    suspend fun unbanListing(@Path("id") id: Long): ApiEnvelope<ProductDto>

    @retrofit2.http.DELETE("api/shop/listings/{id}")
    suspend fun deleteListing(@Path("id") id: Long): ApiEnvelope<ProductDto>

    @retrofit2.http.DELETE("api/shop/submissions/{id}")
    suspend fun deleteSubmission(@Path("id") id: Long): ApiEnvelope<Unit?>

    @PUT("api/shop/listings/{id}/featured")
    suspend fun setFeatured(@Path("id") id: Long, @Body body: FeaturedBody): ApiEnvelope<ProductDto>

    @PUT("api/shop/listings/{id}/hints")
    suspend fun setHints(@Path("id") id: Long, @Body body: HintsBody): ApiEnvelope<ProductDto>

    @POST("api/shop/listings/{id}/reset")
    suspend fun resetListing(@Path("id") id: Long): ApiEnvelope<ProductDto>

    @GET("api/shop/listings/{id}/preview")
    suspend fun preview(@Path("id") id: Long): ApiEnvelope<StoreProductDetailDto>

    /** CSV bytes (not the JSON envelope). */
    @GET("api/shop/listings/export")
    suspend fun exportProducts(): retrofit2.Response<okhttp3.ResponseBody>

    @GET("api/shop/listings/inventory-export")
    suspend fun exportInventory(): retrofit2.Response<okhttp3.ResponseBody>

    @GET("api/shop/listings/{id}/inventory-history")
    suspend fun inventoryHistory(
        @Path("id") id: Long, @Query("period") period: String, @Query("reason") reason: String?, @Query("q") q: String?,
        @Query("tz") tz: String, @Query("page") page: Int, @Query("size") size: Int,
    ): ApiEnvelope<InventoryHistoryDto>

    @GET("api/shop/listings/{id}/price-history")
    suspend fun priceHistory(
        @Path("id") id: Long, @Query("period") period: String, @Query("reason") reason: String?, @Query("q") q: String?,
        @Query("tz") tz: String, @Query("page") page: Int, @Query("size") size: Int, @Query("kind") kind: String = "PRICE",
    ): ApiEnvelope<PriceHistoryDto>

    @GET("api/shop/submissions")
    suspend fun submissions(
        @Query("status") status: String?, @Query("kind") kind: String?, @Query("q") q: String?,
        @Query("scheduledOnly") scheduledOnly: Boolean, @Query("sort") sort: String, @Query("asc") asc: Boolean,
        @Query("outOfStock") outOfStock: Boolean, @Query("noInventory") noInventory: Boolean, @Query("noPrice") noPrice: Boolean,
        @Query("page") page: Int, @Query("size") size: Int,
    ): ApiEnvelope<TabbedPageDto<ProductDto>>

    @GET("api/shop/submissions/{id}")
    suspend fun submission(@Path("id") id: Long): ApiEnvelope<ProductDto>

    @POST("api/shop/submissions")
    suspend fun createDraft(@Body body: DraftDto): ApiEnvelope<ProductDto>

    @PUT("api/shop/submissions/{id}")
    suspend fun updateDraft(@Path("id") id: Long, @Body body: DraftDto): ApiEnvelope<ProductDto>

    @PATCH("api/shop/submissions/{id}/price")
    suspend fun setSubmissionPrice(@Path("id") id: Long, @Body body: PriceDto): ApiEnvelope<ProductDto>

    @PATCH("api/shop/submissions/{id}/inventory")
    suspend fun setSubmissionInventory(@Path("id") id: Long, @Body body: InventoryDto): ApiEnvelope<ProductDto>

    /** submit / withdraw / trash / restore */
    @POST("api/shop/submissions/{id}/{action}")
    suspend fun submissionAction(@Path("id") id: Long, @Path("action") action: String): ApiEnvelope<JsonElement>
}

@Serializable
data class TabbedPageDto<T>(val page: PageDto<T>, val counts: Map<String, Long> = emptyMap())

@Serializable
data class VariantDto(
    val id: Long, val spec: String, val swatch: Long? = null, val price: Double? = null, val stock: Int? = null,
    val inventoryId: String = "", val imageUrl: String? = null,
)

@Serializable
data class ProductDto(
    val id: Long,
    val number: String,
    val name: String,
    val description: String = "",
    val kind: String,
    val imageUrl: String? = null,
    val inventoryId: String = "",
    val listingStatus: String? = null,
    val reviewStatus: String? = null,
    val price: Double? = null,
    val stock: Int? = null,
    val sales: Int = 0,
    val currency: String = "RMB",
    val submittedAt: String,
    val approvedAt: String? = null,
    val banReason: String? = null,
    val rejectReason: String? = null,
    val scheduledShipment: Boolean = false,
    val variants: List<VariantDto> = emptyList(),
    val approvalNumber: String? = null,
    val minPrice: Double? = null,
    val trashClassId: Long? = null,
    val costPrice: Double? = null,
    val featured: Boolean = false,
    val hints: List<String> = emptyList(),
    /** When the last edit was, while Reset can still undo it. */
    val resettableSince: String? = null,
    val images: List<String> = emptyList(),
    /** PENDING while a shop change waits for Administration Department approval. */
    val review: String? = null,
    val pendingKind: String? = null,
    val pendingSummary: String? = null,
    val priceNumber: String? = null,
    val priceApprovalDate: String? = null,
)

@Serializable
data class FeaturedBody(val featured: Boolean)

@Serializable
data class HintsBody(val hints: List<String>)

/** Product Edit page fields; dates are yyyy-MM-dd. Sent as the PUT body with [price] and [stock]. */
@Serializable
data class ListingDetailsDto(
    val currency: String,
    val priceNumber: String? = null,
    val priceApprovalNumber: String? = null,
    val priceApprovalDate: String? = null,
    val additionalInfo: String? = null,
    val recommended: Boolean = false,
    val noDuplication: Boolean = false,
    val collateralDate: String? = null,
    val minBuyCount: Int? = null,
    val searchWords: String? = null,
    val price: Double? = null,
    val stock: Int? = null,
    val imageKey: String? = null,
    val imageKeys: List<String>? = null,
    val variants: List<ListingVariantEditDto> = emptyList(),
)

@Serializable
data class ListingVariantEditDto(
    val id: Long = 0,
    val price: Double? = null,
    val stock: Int? = null,
    val imageKey: String? = null,
    val spec: String? = null,
)

@Serializable
data class ListingDetailDto(val product: ProductDto, val details: ListingDetailsDto)

@Serializable
data class VariantPriceDto(val id: Long, val price: Double)

@Serializable
data class VariantStockDto(val id: Long, val stock: Int)

@Serializable
data class PriceDto(
    val price: Double? = null,
    val variants: List<VariantPriceDto> = emptyList(),
    val priceNumber: String? = null,
    val priceApprovalNumber: String? = null,
    val priceApprovalDate: String? = null,
)

@Serializable
data class InventoryDto(val stock: Int? = null, val variants: List<VariantStockDto> = emptyList(), val reason: String)

@Serializable
data class InventoryChangeDto(val id: Long, val before: Int? = null, val after: Int, val reason: String, val note: String? = null, val at: String)

@Serializable
data class PriceChangeDto(val id: Long, val before: Double? = null, val after: Double, val reason: String, val note: String? = null, val at: String)

@Serializable
data class InventoryHistoryDto(val entries: PageDto<InventoryChangeDto>, val inboundReturn: Long, val sale: Long, val current: Int? = null)

@Serializable
data class PriceHistoryDto(val entries: PageDto<PriceChangeDto>, val raised: Long, val lowered: Long, val current: Double? = null)

@Serializable
data class DraftDto(
    val name: String,
    val kind: String,
    val description: String,
    val currency: String,
    val price: Double? = null,
    val stock: Int? = null,
    val approvalNumber: String,
    val imageKey: String? = null,
    val imageKeys: List<String>? = null,
    val variants: List<DraftVariantDto> = emptyList(),
    val priceNumber: String = "",
    val priceApprovalDate: String? = null,
)

@Serializable
data class DraftVariantDto(val spec: String, val price: Double? = null, val stock: Int? = null, val imageKey: String? = null)
