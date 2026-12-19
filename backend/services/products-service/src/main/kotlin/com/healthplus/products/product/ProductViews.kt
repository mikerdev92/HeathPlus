package com.healthplus.products.product

import com.healthplus.common.api.PageResult
import com.healthplus.products.domain.Currency
import com.healthplus.products.domain.HistoryReason
import com.healthplus.products.domain.ListingStatus
import com.healthplus.products.domain.Product
import com.healthplus.products.domain.ProductKind
import com.healthplus.products.domain.ProductVariant
import com.healthplus.products.domain.ReviewStatus
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import javax.validation.Valid
import javax.validation.constraints.DecimalMin
import javax.validation.constraints.Digits
import javax.validation.constraints.Min
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Size

// ---- Views (android domain/Shop.kt: ShopProduct, ProductVariant, Listing, Submission, histories) ----

data class VariantView(
    val id: Long, val spec: String, val swatch: Long?, val price: BigDecimal?, val stock: Int?,
    val inventoryId: String = "", val imageUrl: String? = null,
) : java.io.Serializable

data class ProductView(
    val id: Long,
    val shopId: Long,
    val number: String,
    val name: String,
    val description: String,
    val kind: ProductKind,
    val imageUrl: String?,
    val inventoryId: String,
    val listingStatus: ListingStatus?,
    val reviewStatus: ReviewStatus?,
    val price: BigDecimal?,
    val minPrice: BigDecimal?,
    val stock: Int?,
    val sales: Int,
    val currency: Currency,
    val submittedAt: Instant,
    val approvedAt: Instant?,
    val banReason: String?,
    val rejectReason: String?,
    val scheduledShipment: Boolean,
    val variants: List<VariantView>,
    /** Price approval number (Create draft page). */
    val approvalNumber: String? = null,
    /** Trash classification of a listing; null = "Other". */
    val trashClassId: Long? = null,
    val costPrice: BigDecimal? = null,
    /** Featured (recommended) in the store. */
    val featured: Boolean = false,
    /** Hints customers see on the product. */
    val hints: List<String> = emptyList(),
    /** When the last edit was, while it can still be reset; null = nothing to reset. */
    val resettableSince: Instant? = null,
    /** Gallery URLs, cover first. Empty when the listing has no pictures. */
    val images: List<String> = emptyList(),
    /** A shop change waiting for Administration Department approval (null = none). */
    val review: com.healthplus.products.domain.MessageReview? = null,
    val pendingKind: String? = null,
    val pendingSummary: String? = null,
    /** Price filing number (Price No.). */
    val priceNumber: String? = null,
    /** yyyy-MM-dd; null when none is set. */
    val priceApprovalDate: String? = null,
) : java.io.Serializable

data class ListingDetailsView(
    val currency: Currency,
    val priceNumber: String?,
    val priceApprovalNumber: String?,
    val priceApprovalDate: LocalDate?,
    val additionalInfo: String?,
    val recommended: Boolean,
    val noDuplication: Boolean,
    val collateralDate: LocalDate?,
    val minBuyCount: Int,
    val searchWords: String?,
)

data class ListingDetailView(val product: ProductView, val details: ListingDetailsView)

/** One page plus each tab's count. Count keys: "ALL" and each status name. */
data class TabbedPage<T>(val page: PageResult<T>, val counts: Map<String, Long>)

data class InventoryChangeView(
    val id: Long, val before: Int?, val after: Int, val delta: Int, val reason: HistoryReason, val note: String?, val at: Instant,
)

data class PriceChangeView(
    val id: Long, val before: BigDecimal?, val after: BigDecimal, val reason: HistoryReason, val note: String?, val at: Instant,
)

data class InventoryHistoryView(val entries: PageResult<InventoryChangeView>, val inboundReturn: Long, val sale: Long, val current: Int?)

data class PriceHistoryView(val entries: PageResult<PriceChangeView>, val raised: Long, val lowered: Long, val current: BigDecimal?)

// ---- Requests ----

data class VariantPrice(@field:NotNull val id: Long?, @field:DecimalMin("0.01") @field:Digits(integer = 10, fraction = 2) val price: BigDecimal?)

data class VariantStock(@field:NotNull val id: Long?, @field:Min(0) val stock: Int?)

/** Price modal. A product with options sets each option's price; the listing shows the lowest. */
data class PriceRequest(
    @field:DecimalMin("0.01") @field:Digits(integer = 10, fraction = 2) val price: BigDecimal? = null,
    @field:Valid val variants: List<VariantPrice> = emptyList(),
    @field:Size(max = 40) val priceNumber: String? = null,
    @field:Size(max = 40) val priceApprovalNumber: String? = null,
    /** yyyy-MM-dd; empty clears it. Null leaves the stored date as it is. */
    @field:Size(max = 10) val priceApprovalDate: String? = null,
)

/** Inventory modal: a reason is required. */
data class InventoryRequest(
    @field:Min(0) val stock: Int? = null,
    @field:Valid val variants: List<VariantStock> = emptyList(),
    @field:NotBlank @field:Size(max = 200) val reason: String,
)

/** Product Edit page. Empty stock → 1 (as the app explains under the field). */
data class ListingDetailsRequest(
    @field:NotNull val currency: Currency?,
    @field:Size(max = 40) val priceNumber: String? = null,
    @field:Size(max = 40) val priceApprovalNumber: String? = null,
    val priceApprovalDate: LocalDate? = null,
    @field:Size(max = 500) val additionalInfo: String? = null,
    val recommended: Boolean = false,
    val noDuplication: Boolean = false,
    val collateralDate: LocalDate? = null,
    @field:Min(1) val minBuyCount: Int? = null,
    @field:Size(max = 200) val searchWords: String? = null,
    @field:NotNull @field:DecimalMin("0.01") @field:Digits(integer = 10, fraction = 2) val price: BigDecimal?,
    @field:Min(0) val stock: Int? = null,
    /** Approved picture to use as the listing cover when the product has no options. */
    @field:Size(max = 120) val imageKey: String? = null,
    /** Product slideshow; null = leave the gallery as it is, empty = clear it. */
    @field:Size(max = 8) val imageKeys: List<String>? = null,
    @field:Valid val variants: List<ListingVariantEdit> = emptyList(),
)

/** One option on Product Edit: its own price, inventory and picture. id 0 / null = a new similar product. */
data class ListingVariantEdit(
    val id: Long? = null,
    @field:Size(max = 60) val spec: String? = null,
    @field:DecimalMin("0.01") @field:Digits(integer = 10, fraction = 2) val price: BigDecimal? = null,
    @field:Min(0) val stock: Int? = null,
    @field:Size(max = 120) val imageKey: String? = null,
)

/** Create draft page (android DraftInput). */
data class DraftRequest(
    @field:NotBlank @field:Size(max = 200) val name: String,
    @field:NotNull val kind: ProductKind?,
    @field:Size(max = 1000) val description: String = "",
    @field:NotNull val currency: Currency?,
    @field:DecimalMin("0.01") @field:Digits(integer = 10, fraction = 2) val price: BigDecimal? = null,
    @field:Min(0) val stock: Int? = null,
    @field:Size(max = 40) val approvalNumber: String = "",
    @field:Size(max = 120) val imageKey: String? = null,
    @field:Size(max = 8) val imageKeys: List<String>? = null,
    @field:Valid val variants: List<DraftVariantRequest> = emptyList(),
    @field:Size(max = 40) val priceNumber: String = "",
    @field:Size(max = 10) val priceApprovalDate: String? = null,
)

data class DraftVariantRequest(
    @field:NotBlank @field:Size(max = 60) val spec: String,
    @field:DecimalMin("0.01") @field:Digits(integer = 10, fraction = 2) val price: BigDecimal? = null,
    @field:Min(0) val stock: Int? = null,
    @field:Size(max = 120) val imageKey: String? = null,
)

data class ReasonRequest(@field:NotBlank @field:Size(max = 300) val reason: String)

data class BulkIdsRequest(@field:Size(min = 1, max = 200) val ids: List<Long>)

data class BulkReasonRequest(@field:Size(min = 1, max = 200) val ids: List<Long>, @field:Size(max = 300) val reason: String? = null)

data class BulkResult(val succeeded: List<Long>, val failed: Map<Long, String>)

fun ProductVariant.view() = VariantView(id!!, spec, swatch, price, stock, inventoryId, imageUrl)

fun Product.view(withVariants: Boolean = true) = ProductView(
    id!!, shopId, productNo, name, description.orEmpty(), kind, imageUrl, inventoryId, listingStatus, reviewStatus, price, minPrice,
    stock, sales, currency, submittedAt, approvedAt, banReason, rejectReason, scheduledShipment,
    if (withVariants) variants.map { it.view() } else emptyList(),
    priceApprovalNo, trashClassId, costPrice, recommended, hintList(), editBackupAt,
).copy(priceNumber = priceNo, priceApprovalDate = priceApprovalDate?.toString())

/** The product's hints, one per line in the column. */
fun Product.hintList(): List<String> = hints?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

fun Product.details() = ListingDetailsView(
    currency, priceNo, priceApprovalNo, priceApprovalDate, additionalInfo, recommended, noDuplication, collateralDate, minBuyCount, searchWords,
)
