package com.healthplus.app.data.remote.shop

import com.healthplus.app.data.remote.ApiEnvelope
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * The store for app users with the Normal user role (shops-service /api/shop/store, backend store/StoreController.kt).
 * Nothing here needs or creates a shop.
 */
interface StoreApi {
    /** Opening the role page: the shop sees the join (last sign-in) in Employee management. */
    @POST("api/shop/me/roles/{shopId}/actions/join")
    suspend fun joinRole(@Path("shopId") shopId: Long): ApiEnvelope<MembershipDto>

    @GET("api/shop/store/me")
    suspend fun me(): ApiEnvelope<StoreMeDto>

    @GET("api/shop/store/products")
    suspend fun products(
        @Query("q") q: String?,
        @Query("kind") kind: String?,
        @Query("shopId") shopId: Long?,
        @Query("sort") sort: String,
        @Query("page") page: Int,
        @Query("size") size: Int,
    ): ApiEnvelope<PageDto<StoreProductDto>>

    @GET("api/shop/store/products/{id}")
    suspend fun product(@Path("id") id: Long): ApiEnvelope<StoreProductDetailDto>

    /** Answered questions on a product, plus the caller's own still waiting. */
    @GET("api/shop/store/products/{id}/questions")
    suspend fun productQuestions(@Path("id") id: Long, @Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<PageDto<StoreQuestionDto>>

    @POST("api/shop/store/products/{id}/questions")
    suspend fun ask(@Path("id") id: Long, @Body body: AskDto): ApiEnvelope<StoreQuestionDto>

    @GET("api/shop/store/cart")
    suspend fun cart(): ApiEnvelope<CartDto>

    @POST("api/shop/store/cart")
    suspend fun addToCart(@Body body: CartAddDto): ApiEnvelope<CartDto>

    @PATCH("api/shop/store/cart/{id}")
    suspend fun changeCart(@Path("id") id: Long, @Body body: CartChangeDto): ApiEnvelope<CartDto>

    @PUT("api/shop/store/cart/selection")
    suspend fun selectAll(@Body body: CartSelectDto): ApiEnvelope<CartDto>

    @DELETE("api/shop/store/cart/{id}")
    suspend fun removeFromCart(@Path("id") id: Long): ApiEnvelope<CartDto>

    @GET("api/shop/store/addresses")
    suspend fun addresses(): ApiEnvelope<List<AddressDto>>

    @POST("api/shop/store/addresses")
    suspend fun addAddress(@Body body: AddressBodyDto): ApiEnvelope<AddressDto>

    @PUT("api/shop/store/addresses/{id}")
    suspend fun editAddress(@Path("id") id: Long, @Body body: AddressBodyDto): ApiEnvelope<AddressDto>

    @DELETE("api/shop/store/addresses/{id}")
    suspend fun deleteAddress(@Path("id") id: Long): ApiEnvelope<Boolean>

    @GET("api/shop/store/favorites")
    suspend fun favorites(@Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<PageDto<StoreProductDto>>

    @PUT("api/shop/store/favorites/{id}")
    suspend fun addFavorite(@Path("id") productId: Long): ApiEnvelope<Boolean>

    @DELETE("api/shop/store/favorites/{id}")
    suspend fun removeFavorite(@Path("id") productId: Long): ApiEnvelope<Boolean>

    @POST("api/shop/store/quote")
    suspend fun quote(@Body body: QuoteBodyDto): ApiEnvelope<QuoteDto>

    @POST("api/shop/store/orders")
    suspend fun placeOrders(@Body body: PlaceOrderDto): ApiEnvelope<List<BuyerOrderDto>>

    @GET("api/shop/store/orders")
    suspend fun orders(@Query("tab") tab: String, @Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<BuyerOrderPageDto>

    @GET("api/shop/store/orders/{id}")
    suspend fun order(@Path("id") id: Long): ApiEnvelope<BuyerOrderDto>

    @POST("api/shop/store/orders/{id}/actions/pay")
    suspend fun pay(@Path("id") id: Long, @Body body: PayDto): ApiEnvelope<BuyerOrderDto>

    @POST("api/shop/store/orders/{id}/actions/cancel")
    suspend fun cancel(@Path("id") id: Long, @Body body: BuyerCancelDto): ApiEnvelope<BuyerOrderDto>

    @POST("api/shop/store/orders/{id}/actions/receive")
    suspend fun receive(@Path("id") id: Long): ApiEnvelope<BuyerOrderDto>

    @POST("api/shop/store/orders/{id}/review")
    suspend fun review(@Path("id") id: Long, @Body body: ReviewDto): ApiEnvelope<BuyerOrderDto>

    @POST("api/shop/store/orders/{id}/return-request")
    suspend fun requestReturn(@Path("id") id: Long, @Body body: BuyerReturnDto): ApiEnvelope<BuyerOrderDto>

    @retrofit2.http.DELETE("api/shop/store/orders/{id}/return-request")
    suspend fun withdrawReturn(@Path("id") id: Long): ApiEnvelope<BuyerOrderDto>
}

@Serializable
data class StoreMeDto(
    val userId: Long,
    val hasShop: Boolean,
    val shopName: String? = null,
    val shopStatus: String? = null,
    val cartCount: Long = 0,
    val favoriteCount: Long = 0,
    val addressCount: Long = 0,
    val orderCounts: Map<String, Long> = emptyMap(),
    /** Shops the user works for; null when the server could not check it (keep what we had). */
    val roles: List<MembershipDto>? = null,
    /** Shops the user consigns goods to ("To my consignor page"); null when the server could not check it. */
    val consignments: List<ConsignorMembershipDto>? = null,
)

/** A shop the user works for: their role there and its permissions (server staff/StaffAccess.kt). */
@Serializable
data class MembershipDto(
    val shopId: Long,
    val shopName: String,
    val shopStatus: String,
    val staffId: Long,
    val kind: String,
    val roleId: Long,
    val roleName: String,
    val builtIn: String? = null,
    val permissions: List<String> = emptyList(),
)

@Serializable
data class StoreProductDto(
    val id: Long,
    val shopId: Long,
    val shopName: String,
    val name: String,
    val kind: String,
    val imageUrl: String? = null,
    val price: Double,
    val stock: Int,
    val sales: Int = 0,
    val rating: Double? = null,
    val reviews: Long = 0,
    val favorite: Boolean = false,
)

@Serializable
data class StoreVariantDto(val id: Long, val spec: String, val price: Double, val stock: Int)

@Serializable
data class StoreReviewDto(val userName: String, val rating: Int, val content: String, val createdAt: String)

@Serializable
data class StoreProductDetailDto(
    val product: StoreProductDto,
    val description: String? = null,
    val additionalInfo: String? = null,
    val minBuyCount: Int = 1,
    val variants: List<StoreVariantDto> = emptyList(),
    val latestReviews: List<StoreReviewDto> = emptyList(),
    val ownShop: Boolean = false,
    /** Hints the shop gives with the product. */
    val hints: List<String> = emptyList(),
    /** Gallery URLs, cover first. */
    val images: List<String> = emptyList(),
)

@Serializable
data class CartLineDto(
    val id: Long,
    val productId: Long,
    val variantId: Long? = null,
    val shopId: Long,
    val shopName: String,
    val name: String,
    val kind: String,
    val imageUrl: String? = null,
    val spec: String? = null,
    val unitPrice: Double,
    val quantity: Int,
    val stock: Int,
    val available: Boolean,
    val selected: Boolean,
)

@Serializable
data class CartDto(val lines: List<CartLineDto> = emptyList(), val selectedCount: Int = 0, val selectedTotal: Double = 0.0)

@Serializable
data class CartAddDto(val productId: Long, val variantId: Long?, val quantity: Int)

@Serializable
data class CartChangeDto(val quantity: Int? = null, val selected: Boolean? = null)

@Serializable
data class CartSelectDto(val selected: Boolean)

@Serializable
data class AddressDto(
    val id: Long, val name: String, val phone: String, val address: String,
    val country: String? = null, val province: String? = null, val city: String? = null, val district: String? = null,
    val building: String? = null, val isDefault: Boolean = false,
)

@Serializable
data class AddressBodyDto(
    val name: String, val phone: String, val address: String,
    val country: String? = null, val province: String? = null, val city: String? = null, val district: String? = null,
    val building: String?, val isDefault: Boolean,
)

@Serializable
data class LineDto(val productId: Long, val variantId: Long?, val quantity: Int)

@Serializable
data class QuoteBodyDto(val items: List<LineDto>, val deliveryMethod: String)

@Serializable
data class QuoteLineDto(
    val productId: Long,
    val variantId: Long? = null,
    val name: String,
    val kind: String = "MEDICINE",
    val spec: String? = null,
    val imageUrl: String? = null,
    val unitPrice: Double,
    val quantity: Int,
)

@Serializable
data class QuoteGroupDto(val shopId: Long, val shopName: String, val lines: List<QuoteLineDto>, val subtotal: Double, val deliveryFee: Double, val total: Double)

@Serializable
data class QuoteDto(val groups: List<QuoteGroupDto>, val itemCount: Int, val subtotal: Double, val deliveryFee: Double, val total: Double)

@Serializable
data class PlaceOrderDto(
    val items: List<LineDto>,
    val addressId: Long,
    val deliveryMethod: String,
    val paymentMethod: String,
    val note: String?,
)

@Serializable
data class BuyerOrderItemDto(
    val productId: Long? = null, val name: String, val kind: String, val quantity: Int, val unitPrice: Double, val price: Double,
    /** The order line (for a return request) and how many of it went back already. */
    val itemId: Long? = null, val returnedQuantity: Int = 0,
)

/** The shopper's return request: PENDING, APPROVED, REJECTED (with the shop's note) or WITHDRAWN. */
@Serializable
data class ReturnRequestDto(
    val id: Long, val status: String, val items: String, val lines: List<ReturnLineBody> = emptyList(), val amount: Double,
    val reason: String, val createdAt: String, val shopNote: String? = null, val decidedAt: String? = null,
)

@Serializable
data class BuyerReturnDto(val lines: List<ReturnLineBody>, val reason: String)

@Serializable
data class BuyerOrderEventDto(val type: String, val at: String, val note: String? = null)

@Serializable
data class BuyerOrderDto(
    val id: Long,
    val number: String,
    val shopId: Long,
    val shopName: String,
    val tab: String,
    val status: String,
    val createdAt: String,
    val paid: Boolean,
    val paymentMethod: String,
    val deliveryMethod: String,
    val deliveryRequestAt: String,
    val acceptedAt: String? = null,
    val arrivedAt: String? = null,
    val canceledAt: String? = null,
    val reviewedAt: String? = null,
    val contactName: String,
    val contactPhone: String,
    val address: String,
    val country: String? = null,
    val province: String? = null,
    val city: String? = null,
    val district: String? = null,
    val building: String? = null,
    val note: String? = null,
    val salesPrice: Double,
    val deliveryFee: Double,
    val total: Double,
    val itemCount: Int,
    val items: List<BuyerOrderItemDto> = emptyList(),
    val canPay: Boolean = false,
    val canCancel: Boolean = false,
    val canConfirm: Boolean = false,
    val canReview: Boolean = false,
    val history: List<BuyerOrderEventDto>? = null,
    /** Detail only: a return can be asked for now (within 7 days of delivery). */
    val canRequestReturn: Boolean = false,
    /** Detail only: the latest return request. */
    val returnRequest: ReturnRequestDto? = null,
    val refundedAmount: Double = 0.0,
)

@Serializable
data class BuyerOrderPageDto(val page: PageDto<BuyerOrderDto>, val counts: Map<String, Long> = emptyMap())

@Serializable
data class PayDto(val method: String?)

@Serializable
data class BuyerCancelDto(val reason: String?)

@Serializable
data class ReviewDto(val rating: Int, val explainScore: Int, val priceScore: Int, val deliveryScore: Int, val content: String)

/** A question on a product's page; other shoppers' names come masked. */
@Serializable
data class StoreQuestionDto(
    val id: Long,
    val userName: String,
    val content: String,
    val askedAt: String,
    val answer: String? = null,
    val answeredAt: String? = null,
    val mine: Boolean = false,
    val review: String = "APPROVED",
    val rejectReason: String? = null,
)

@Serializable
data class AskDto(val content: String)
