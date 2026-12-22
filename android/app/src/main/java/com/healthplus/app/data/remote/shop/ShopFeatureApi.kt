package com.healthplus.app.data.remote.shop

import com.healthplus.app.data.remote.ApiEnvelope
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * shops-service features beyond products and orders: finance and paid services, ads and classification services,
 * promotions, delivery and management settings, FAQ, score and the Analyze statistics. Money is ¥ (Double),
 * days are "yyyy-MM-dd", instants ISO-8601 UTC, enums their names.
 */
interface ShopFeatureApi {
    // ---- Product extras ----
    @GET("api/shop/product-menu") suspend fun productMenu(): ApiEnvelope<ProductMenuDto>
    @GET("api/shop/trash-classes") suspend fun trashClasses(): ApiEnvelope<List<TrashClassDto>>
    @POST("api/shop/trash-classes") suspend fun addTrashClass(@Body body: TrashClassBody): ApiEnvelope<List<TrashClassDto>>
    @PUT("api/shop/trash-classes/{id}") suspend fun editTrashClass(@Path("id") id: Long, @Body body: TrashClassBody): ApiEnvelope<List<TrashClassDto>>
    @DELETE("api/shop/trash-classes/{id}") suspend fun deleteTrashClass(@Path("id") id: Long): ApiEnvelope<List<TrashClassDto>>
    @PUT("api/shop/listings/{id}/trash-class") suspend fun setTrashClass(@Path("id") id: Long, @Body body: ListingTrashClassBody): ApiEnvelope<ProductDto>

    @GET("api/shop/photo-requests")
    suspend fun photoRequests(@Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<TabbedPageDto<PhotoRequestDto>>
    @POST("api/shop/photo-requests") suspend fun createPhoto(@Body body: PhotoRequestBody): ApiEnvelope<PhotoRequestDto>
    @PUT("api/shop/photo-requests/{id}") suspend fun updatePhoto(@Path("id") id: Long, @Body body: PhotoRequestBody): ApiEnvelope<PhotoRequestDto>
    @DELETE("api/shop/photo-requests/{id}") suspend fun cancelPhoto(@Path("id") id: Long): ApiEnvelope<JsonElement>

    @GET("api/shop/lowest-price")
    suspend fun lowestPrice(
        @Query("requestsOnly") requestsOnly: Boolean, @Query("kind") kind: String?, @Query("requestStatus") requestStatus: String?,
        @Query("q") q: String?, @Query("sort") sort: String, @Query("asc") asc: Boolean, @Query("page") page: Int, @Query("size") size: Int,
    ): ApiEnvelope<LowestPricePageDto>
    @GET("api/shop/lowest-price/{productId}") suspend fun lowestPriceItem(@Path("productId") productId: Long): ApiEnvelope<LowestPriceItemDto>
    @POST("api/shop/lowest-price/requests") suspend fun requestMinPrices(@Body body: MinPriceRequestBody): ApiEnvelope<Int>
    @PUT("api/shop/lowest-price/requests/reason") suspend fun setRequestReason(@Body body: RequestReasonBody): ApiEnvelope<Int>

    @GET("api/shop/catalogue")
    suspend fun catalogue(@Query("q") q: String?, @Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<PageDto<ProductDto>>
    @GET("api/shop/catalogue/by-ids") suspend fun catalogueByIds(@Query("ids") ids: List<Long>): ApiEnvelope<List<ProductDto>>
    @POST("api/shop/duplicates") suspend fun duplicate(@Body body: DuplicateBody): ApiEnvelope<DuplicateResultDto>

    // ---- Finance ----
    @GET("api/shop/wallet") suspend fun wallet(): ApiEnvelope<WalletDto>
    @GET("api/shop/bills")
    suspend fun bills(@Query("status") status: String?, @Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<BillPageDto>
    @POST("api/shop/bills/{number}/actions/pay") suspend fun payBill(@Path("number") number: String, @Body body: PayBillBody): ApiEnvelope<BillDto>
    @GET("api/shop/deposits") suspend fun deposits(@Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<PageDto<DepositDto>>
    @POST("api/shop/deposits") suspend fun deposit(@Body body: DepositBody): ApiEnvelope<DepositDto>

    // ---- Ads ----
    @GET("api/shop/ads")
    suspend fun ads(@Query("kind") kind: String, @Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<TabbedPageDto<AdDto>>
    @DELETE("api/shop/ads/{id}") suspend fun removeAd(@Path("id") id: Long): ApiEnvelope<JsonElement>
    /** Shop Wallet management: pays the ad's waiting bill from the shop wallet. */
    @POST("api/shop/ads/{id}/actions/pay-wallet") suspend fun payAdFromWallet(@Path("id") id: Long): ApiEnvelope<AdDto>
    @GET("api/shop/ads/notices") suspend fun adNotices(@Query("kind") kind: String): ApiEnvelope<List<ShopNoticeDto>>
    @POST("api/shop/ads/requests") suspend fun requestAd(@Body body: AdRequestBody): ApiEnvelope<AdDto>
    @POST("api/shop/ads/censor-news") suspend fun censorNews(@Body body: CensorNewsBody): ApiEnvelope<AdDto>
    @POST("api/shop/ads/censor-images") suspend fun censorImage(@Body body: CensorImageBody): ApiEnvelope<AdDto>

    @GET("api/shop/classification/themes") suspend fun themes(): ApiEnvelope<List<ThemeDto>>
    @GET("api/shop/classification/themes/{id}/services") suspend fun classServices(@Path("id") themeId: Long): ApiEnvelope<List<ClassServiceDto>>
    @GET("api/shop/classification/services/{id}") suspend fun classService(@Path("id") id: Long): ApiEnvelope<ClassServiceDto>
    @GET("api/shop/classification/services/{id}/products") suspend fun classProducts(@Path("id") id: Long): ApiEnvelope<List<ClassProductDto>>
    @POST("api/shop/classification/services/{id}/products") suspend fun addClassProducts(@Path("id") id: Long, @Body body: ProductIdsBody): ApiEnvelope<Int>
    @POST("api/shop/classification/services/{id}/products/actions/remove") suspend fun removeClassProducts(@Path("id") id: Long, @Body body: ProductIdsBody): ApiEnvelope<Int>

    // ---- Promotions ----
    @GET("api/shop/promo/candidates")
    suspend fun candidates(@Query("q") q: String?, @Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<PageDto<ProductDto>>
    @GET("api/shop/lowest-service") suspend fun lowestRequests(@Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<PageDto<LowestRequestDto>>
    @POST("api/shop/lowest-service") suspend fun requestLowest(@Body body: LowestRequestBody): ApiEnvelope<LowestRequestDto>

    @GET("api/shop/bundles") suspend fun bundles(): ApiEnvelope<List<BundleDto>>
    @POST("api/shop/bundles") suspend fun createBundle(@Body body: BundleBody): ApiEnvelope<BundleDto>
    @PUT("api/shop/bundles/{id}") suspend fun updateBundle(@Path("id") id: Long, @Body body: BundleBody): ApiEnvelope<BundleDto>
    @PUT("api/shop/bundles/{id}/in-use") suspend fun bundleInUse(@Path("id") id: Long, @Body body: InUseBody): ApiEnvelope<BundleDto>
    @DELETE("api/shop/bundles/{id}") suspend fun deleteBundle(@Path("id") id: Long): ApiEnvelope<JsonElement>

    @GET("api/shop/preferentials") suspend fun preferentials(): ApiEnvelope<PreferentialPageDto>
    @POST("api/shop/preferentials") suspend fun addPreferentials(@Body body: PreferentialBody): ApiEnvelope<List<PreferentialDto>>
    @PUT("api/shop/preferentials") suspend fun setPreferentials(@Body body: PreferentialBody): ApiEnvelope<List<PreferentialDto>>

    @GET("api/shop/reductions") suspend fun reductions(): ApiEnvelope<List<ReductionDto>>
    @POST("api/shop/reductions") suspend fun addReduction(@Body body: ReductionBody): ApiEnvelope<ReductionDto>
    @PUT("api/shop/reductions/{id}/reduced-price") suspend fun editReduction(@Path("id") id: Long, @Body body: ReducedPriceBody): ApiEnvelope<ReductionDto>

    // ---- Settings ----
    @GET("api/shop/delivery-settings") suspend fun delivery(): ApiEnvelope<DeliverySettingsDto>
    @PUT("api/shop/delivery-settings") suspend fun saveDelivery(@Body body: DeliverySettingsDto): ApiEnvelope<DeliverySettingsDto>
    @GET("api/shop/region-services") suspend fun regions(): ApiEnvelope<List<RegionServiceDto>>
    @POST("api/shop/region-services") suspend fun addRegion(@Body body: RegionServiceBody): ApiEnvelope<RegionServiceDto>
    @PUT("api/shop/region-services/{id}") suspend fun editRegion(@Path("id") id: Long, @Body body: RegionServiceBody): ApiEnvelope<RegionServiceDto>
    @DELETE("api/shop/region-services/{id}") suspend fun deleteRegion(@Path("id") id: Long): ApiEnvelope<RegionServiceDto>
    @GET("api/shop/management-info") suspend fun managementInfo(): ApiEnvelope<ManagementInfoDto>
    @PUT("api/shop/management-info") suspend fun saveManagementInfo(@Body body: ManagementInfoDto): ApiEnvelope<ManagementInfoDto>
    @GET("api/shop/faq") suspend fun faq(): ApiEnvelope<List<FaqDto>>

    /** History (sidebar): [type] is account, company, product, inventory, order-item, shipping, deliverer, review, comment, file, consignor, classification, financial, discount or waste. */
    @GET("api/shop/history/{type}")
    suspend fun history(
        @Path("type") type: String, @Query("from") from: String, @Query("to") to: String, @Query("tz") tz: String,
        @Query("page") page: Int, @Query("size") size: Int,
    ): ApiEnvelope<PageDto<HistoryEntryDto>>

    @GET("api/shop/score")
    suspend fun score(@Query("from") from: String, @Query("to") to: String, @Query("page") page: Int, @Query("size") size: Int): ApiEnvelope<PageDto<ScoreEntryDto>>

    // ---- Analyze ----
    @GET("api/shop/stats/sale-status") suspend fun saleStatus(@Query("range") range: String, @Query("tz") tz: String): ApiEnvelope<SaleStatusDto>
    @GET("api/shop/stats/credit") suspend fun credit(): ApiEnvelope<CreditDto>
    @GET("api/shop/stats/visitors")
    suspend fun visitors(@Query("range") range: String, @Query("unit") unit: String, @Query("network") network: String?, @Query("tz") tz: String): ApiEnvelope<VisitorsDto>
    @GET("api/shop/stats/earnings")
    suspend fun earnings(@Query("range") range: String, @Query("unit") unit: String, @Query("currency") currency: String, @Query("tz") tz: String): ApiEnvelope<EarningsDto>
    @GET("api/shop/stats/earning-days")
    suspend fun earningDays(@Query("range") range: String, @Query("currency") currency: String, @Query("tz") tz: String): ApiEnvelope<List<EarningDayDto>>
    @GET("api/shop/stats/orders")
    suspend fun statsOrders(@Query("range") range: String, @Query("currency") currency: String?, @Query("tz") tz: String): ApiEnvelope<List<StatsOrderDto>>
    @GET("api/shop/stats/clients") suspend fun clients(@Query("range") range: String, @Query("tz") tz: String): ApiEnvelope<List<StatsClientDto>>
    @GET("api/shop/stats/deliveries") suspend fun deliveries(@Query("range") range: String, @Query("tz") tz: String): ApiEnvelope<DeliveryStatsDto>
    @GET("api/shop/stats/employees") suspend fun employees(@Query("range") range: String, @Query("tz") tz: String): ApiEnvelope<EmployeeStatsDto>
    @GET("api/shop/stats/search-words") suspend fun searchWords(@Query("tz") tz: String): ApiEnvelope<List<SearchWordDto>>
    @GET("api/shop/stats/products")
    suspend fun productStats(@Query("range") range: String, @Query("kind") kind: String?, @Query("q") q: String?, @Query("tz") tz: String): ApiEnvelope<List<ProductStatDto>>
    @GET("api/shop/stats/products/{id}") suspend fun statsProduct(@Path("id") id: Long): ApiEnvelope<ProductDto>
    @GET("api/shop/stats/products/{id}/history")
    suspend fun productHistory(@Path("id") id: Long, @Query("range") range: String, @Query("tz") tz: String): ApiEnvelope<List<ProductHistoryPointDto>>
    @GET("api/shop/stats/products/{id}/orders")
    suspend fun productOrders(@Path("id") id: Long, @Query("range") range: String, @Query("tz") tz: String): ApiEnvelope<List<ProductSaleOrderDto>>
}

// ---- Product extras ----
@Serializable data class ProductMenuDto(val duplicates: Long = 0, val approved: Long = 0, val underReview: Long = 0, val photography: Long = 0, val lowestPrice: Long = 0)
@Serializable data class TrashClassDto(val id: Long, val name: String, val days: Int, val productCount: Long = 0, val isOther: Boolean = false)
@Serializable data class TrashClassBody(val name: String, val days: Int)
@Serializable data class ListingTrashClassBody(val classId: Long)
@Serializable
data class PhotoRequestDto(
    val id: Long, val number: String, val status: String, val kind: String, val requestedAt: String, val expectedDate: String? = null,
    val contact: String = "", val note: String = "", val productCount: Int, val quantity: Int, val address: String, val building: String = "", val way: String = "",
    val photographerName: String? = null, val photographerPhone: String? = null,
)
@Serializable
data class PhotoRequestBody(
    val kind: String, val productCount: Int, val quantity: Int, val address: String, val building: String, val way: String, val description: String, val contact: String,
)
@Serializable data class PriceRequestDto(val price: Double, val status: String, val requestedAt: String, val rejectReason: String? = null, val reason: String = "")
@Serializable data class LowestPriceItemDto(val product: ProductDto, val price: Double, val minPrice: Double? = null, val stock: Int? = null, val request: PriceRequestDto? = null)
@Serializable data class LowestPricePageDto(val page: PageDto<LowestPriceItemDto>, val productCount: Long = 0, val requestCount: Long = 0)
@Serializable data class MinPriceItemBody(val productId: Long, val price: Double)
@Serializable data class MinPriceRequestBody(val prices: List<MinPriceItemBody>, val reason: String)
@Serializable data class RequestReasonBody(val productIds: List<Long>, val reason: String)
@Serializable data class DuplicateVariantBody(val variantId: Long, val price: Double, val stock: Int)
@Serializable data class DuplicateItemBody(val productId: Long, val variants: List<DuplicateVariantBody> = emptyList())
@Serializable data class DuplicateBody(val items: List<DuplicateItemBody>)
@Serializable data class DuplicateResultDto(val created: List<ProductDto>)

// ---- Finance ----
@Serializable data class WalletDto(val foreign: Double, val rmb: Double)
@Serializable
data class BillDto(
    val number: String, val kind: String, val status: String, val amount: Double, val issuedAt: String, val dueDate: String,
    val paidAt: String? = null, val confirmedAt: String? = null, val payMethod: String? = null,
)
@Serializable data class BillPageDto(val page: PageDto<BillDto>, val counts: Map<String, Long> = emptyMap())
@Serializable data class PayBillBody(val method: String)
@Serializable
data class DepositDto(
    val id: Long, val number: String, val amount: Double, val currency: String, val method: String, val collateral: Boolean = false,
    val requestedAt: String, val status: String,
)
@Serializable data class DepositBody(val amount: Double, val currency: String, val method: String, val collateral: Boolean)

// ---- Ads ----
@Serializable
data class AdDto(
    val id: Long, val kind: String, val title: String, val content: String = "", val requestedAt: String, val displayFrom: String, val displayTo: String,
    val todayVisitors: Int = 0, val totalVisitors: Int = 0, val paid: Double = 0.0, val status: String, val rejectReason: String? = null,
    val classification: String? = null, val byPoints: Boolean = false, val description: String? = null, val withContact: Boolean = false,
    val withImages: Boolean = false, val additionalInfo: String? = null, val contactInfo: String? = null, val imageUrl: String? = null,
)
/** An approved notice, or image ad with its picture ([imageKey]), that a request can be made from. */
/**
 * What an ad can be made from. Notice news: a Publication censorship notice the admin approved ([requestedAt],
 * [description], [withContact], [withImages] as submitted). Image ads: [imageKey] and [position].
 */
@Serializable data class ShopNoticeDto(
    val id: Long, val title: String, val content: String, val imageKey: String? = null, val position: String? = null,
    val requestedAt: String? = null, val description: String? = null, val withContact: Boolean = false, val withImages: Boolean = false,
    /** Image ads (an approved Publication censorship image ad): its additional and contact info. */
    val additionalInfo: String? = null, val contactInfo: String? = null,
)
@Serializable
data class AdRequestBody(
    val kind: String, val noticeId: Long?, val from: String, val to: String, val classification: String, val position: String? = null, val byPoints: Boolean = false,
    val imageKey: String? = null,
)
@Serializable data class CensorNewsBody(val title: String, val content: String, val description: String, val withContact: Boolean, val withImages: Boolean)
@Serializable data class CensorImageBody(val positionName: String, val additional: String, val contact: String, val description: String, val imageKey: String)
@Serializable data class ThemeDto(val id: Long, val name: String, val description: String, val icon: String, val classifications: Int = 0)
@Serializable
data class ClassServiceDto(val id: Long, val group: String, val name: String, val kind: String, val products: Long = 0, val inService: Boolean = false, val until: String? = null)
@Serializable data class ClassProductDto(val listing: ProductDto, val status: String, val rejectReason: String? = null)
@Serializable data class ProductIdsBody(val productIds: List<Long>)

// ---- Promotions ----
@Serializable
data class LowestRequestDto(
    val id: Long, val position: String, val days: Int, val start: String, val end: String, val productNumbers: List<String> = emptyList(),
    val amount: Double, val requestedAt: String, val billNumber: String? = null,
    val review: String = "PENDING", val rejectReason: String? = null,
)
@Serializable data class LowestRequestBody(val position: String, val days: Int, val start: String, val numbers: List<String>)
@Serializable
data class BundleItemDto(
    val product: ProductDto, val inventoryId: String = "", val stock: Int = 0, val price: Double = 0.0, val cost: Double = 0.0, val count: Int = 1,
    val reduction: Int = 0, val display: Boolean = true,
)
@Serializable data class BundleDto(val id: Long, val number: String, val name: String, val updatedAt: String, val inUse: Boolean, val items: List<BundleItemDto> = emptyList())
@Serializable data class BundleItemBody(val productId: Long, val count: Int, val reduction: Int, val display: Boolean)
@Serializable data class BundleBody(val name: String, val items: List<BundleItemBody>)
@Serializable data class InUseBody(val inUse: Boolean)
@Serializable
data class PreferentialDto(
    val id: Long, val product: ProductDto, val price: Double, val status: String, val type: String, val value: Int, val start: String, val end: String,
    val addedAt: String, val rejectReason: String? = null,
)
@Serializable
data class PreferentialPageDto(val items: List<PreferentialDto> = emptyList(), val counts: Map<String, Long> = emptyMap(), val waitUntil: Map<String, String> = emptyMap())
@Serializable data class PreferentialBody(val ids: List<Long>, val type: String, val value: Int, val start: String, val end: String)
@Serializable
data class ReductionDto(val id: Long, val product: ProductDto, val price: Double, val reducedPrice: Double, val start: String, val end: String, val stock: Int? = null)
@Serializable data class ReductionBody(val productId: Long, val reducedPrice: Double, val start: String, val end: String)
@Serializable data class ReducedPriceBody(val reducedPrice: Double)

// ---- Settings ----
@Serializable data class DeliveryOptionDto(val fee: Double, val companyFee: Double? = null, val days: String, val by: String)
@Serializable
@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
data class DeliverySettingsDto(
    // Always sent: the app's JSON leaves out values equal to their defaults, and the server requires the currency,
    // so a shop in RMB (the default) could never save its delivery method.
    @EncodeDefault val currency: String = "RMB", @EncodeDefault val regions: List<String> = emptyList(), val normal: DeliveryOptionDto, val outFee: Double? = null,
    @EncodeDefault val usePaid: Boolean = false, val paid: DeliveryOptionDto, val freeShipping: String, val freeFrom: Double? = null,
    val review: String? = null,
)
@Serializable
data class RegionServiceDto(val id: Long, val name: String, val places: List<String> = emptyList(), val normal: DeliveryOptionDto, val paid: DeliveryOptionDto? = null, val noDelivery: Boolean = false, val review: String? = null)
@Serializable
data class RegionServiceBody(val name: String, val places: List<String>, val normal: DeliveryOptionDto, val paid: DeliveryOptionDto?, val noDelivery: Boolean)
@Serializable
data class ManagementInfoDto(
    val productKinds: List<String> = emptyList(), val customTypes: List<String> = emptyList(), val selectedCustom: List<String> = emptyList(),
    val currency: String? = null, val contactNumbers: List<String> = emptyList(), val orderStatuses: List<String> = emptyList(),
    val payMethods: List<String> = emptyList(), val maxInventoryValue: Long? = null, val priceDiscussion: Boolean = false,
    val exceedDeliveryCapacity: Boolean = false, val storageManaged: Boolean = false, val returnsManaged: Boolean = false,
    val packingRequired: Boolean = false,
)
@Serializable data class FaqDto(val id: Long, val type: String, val question: String, val answer: String, val link: String)
@Serializable
data class ScoreEntryDto(val id: Long, val reason: String, val product: String, val orderNo: String, val amount: Double, val change: Int, val total: Int, val at: String)

/** One History entry; see HistoryService on the server for what each field holds per type. */
@Serializable
data class HistoryEntryDto(
    val id: String, val at: String, val kind: String, val subject: String? = null, val ref: String? = null, val detail: String? = null,
    val extra: String? = null, val actor: String? = null, val amount: Double? = null,
)

// ---- Analyze ----
@Serializable data class SaleTotalDto(val orders: Int = 0, val products: Int = 0, val amount: Double = 0.0)
@Serializable
data class SaleStatusDto(
    val range: String, val labels: List<String> = emptyList(), val amounts: Map<String, List<Double>> = emptyMap(),
    val totals: Map<String, Map<String, SaleTotalDto>> = emptyMap(),
)
@Serializable data class CountRoundDto(val start: String, val end: String, val values: List<Double> = emptyList())
@Serializable data class VisitorsDto(val range: String, val unit: String, val labels: List<String> = emptyList(), val current: CountRoundDto, val previous: CountRoundDto)
@Serializable
data class EarningRoundDto(
    val start: String, val end: String, val days: Int, val orders: Int, val salePrice: Double, val deliveryFee: Double,
    val saleValues: List<Double> = emptyList(), val feeValues: List<Double> = emptyList(), val orderValues: List<Double> = emptyList(),
    val cancelled: Int = 0, val completed: Int = 0, val clients: Int = 0, val saleCount: Int = 0,
)
@Serializable
data class EarningsDto(val range: String, val unit: String, val currency: String, val labels: List<String> = emptyList(), val current: EarningRoundDto, val previous: EarningRoundDto)
@Serializable data class EarningDayDto(val date: String, val currency: String, val salePrice: Double, val completedOrders: Int, val deliveryFee: Double)
@Serializable data class StatsOrderItemDto(val name: String, val quantity: Int)
@Serializable
data class StatsOrderDto(
    val number: String, val time: String, val status: String, val client: String, val phone: String = "", val items: List<StatsOrderItemDto> = emptyList(),
    val salePrice: Double, val deliveryFee: Double, val currency: String,
)
@Serializable data class SearchWordDto(val rank: Int, val word: String, val count: Int, val lastWeek: Int)
@Serializable
data class StatsClientDto(
    val name: String, val username: String = "", val currency: String, val orders: Int, val salePrice: Double, val lastVisit: String, val lastOrder: String,
    val region: String = "", val address: String = "",
)
@Serializable
data class StatsDelivererDto(
    val id: Long, val name: String, val phone: String = "", val affiliation: String, val inProgress: Int = 0, val completed: Int = 0, val canceled: Int = 0, val onTime: Int = 0,
)
@Serializable
data class DeliveryRecordDto(
    val delivererId: Long, val date: String, val status: String, val paid: Int = 0, val free: Int = 0, val acceptedFee: Double = 0.0, val outputFee: Double = 0.0, val canceled: Int = 0,
)
@Serializable data class RegionRecordDto(val region: String, val date: String, val count: Int)
@Serializable
data class DeliveryStatsDto(val deliverers: List<StatsDelivererDto> = emptyList(), val records: List<DeliveryRecordDto> = emptyList(), val regions: List<RegionRecordDto> = emptyList())
@Serializable data class InspectionDto(val name: String, val reviews: Int, val inventory: Int, val products: Int, val kinds: List<String> = emptyList())
@Serializable data class LookingDto(val name: String, val success: Int, val fail: Int, val workMinutes: Int, val refunds: Int, val usedSeconds: Int)
@Serializable data class CheckingDto(val name: String, val packages: Int, val success: Int, val fail: Int)
@Serializable
data class EmployeeStatsDto(val inspections: List<InspectionDto> = emptyList(), val lookings: List<LookingDto> = emptyList(), val checkings: List<CheckingDto> = emptyList())
@Serializable data class ProductStatDto(val listing: ProductDto, val visitors: Int, val salesCount: Int, val salesAmount: Double, val orders: Int)
@Serializable data class ProductHistoryPointDto(val label: String, val visitors: Int, val salesCount: Int, val salesAmount: Double, val orders: Int)
@Serializable
data class ProductSaleOrderDto(
    val number: String, val inventoryId: String, val productName: String, val createdAt: String, val completedAt: String? = null, val cost: Double? = null,
    val price: Double, val quantity: Int, val refundCount: Int = 0, val refundAmount: Double = 0.0,
)
@Serializable data class CreditDto(val level: Int, val score: Int, val updatedAt: String? = null)
