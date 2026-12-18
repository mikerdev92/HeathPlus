package com.healthplus.shop.product

import com.healthplus.common.api.PageResult
import com.healthplus.shop.domain.Currency
import com.healthplus.shop.domain.HistoryReason
import com.healthplus.shop.domain.ListingStatus
import com.healthplus.shop.domain.Product
import com.healthplus.shop.domain.ProductKind
import com.healthplus.shop.domain.ProductVariant
import com.healthplus.shop.domain.ReviewStatus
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

data class VariantView(val id: Long, val spec: String, val swatch: Long?, val price: BigDecimal?, val stock: Int?) : java.io.Serializable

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
)

data class ReasonRequest(@field:NotBlank @field:Size(max = 300) val reason: String)

data class BulkIdsRequest(@field:Size(min = 1, max = 200) val ids: List<Long>)

data class BulkReasonRequest(@field:Size(min = 1, max = 200) val ids: List<Long>, @field:Size(max = 300) val reason: String? = null)

data class BulkResult(val succeeded: List<Long>, val failed: Map<Long, String>)

fun ProductVariant.view() = VariantView(id!!, spec, swatch, price, stock)

fun Product.view(withVariants: Boolean = true) = ProductView(
    id!!, shopId, productNo, name, description.orEmpty(), kind, imageUrl, inventoryId, listingStatus, reviewStatus, price, minPrice,
    stock, sales, currency, submittedAt, approvedAt, banReason, rejectReason, scheduledShipment,
    if (withVariants) variants.map { it.view() } else emptyList(),
    priceApprovalNo, trashClassId, costPrice, recommended, hintList(), editBackupAt,
)

/** The product's hints, one per line in the column. */
fun Product.hintList(): List<String> = hints?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

fun Product.details() = ListingDetailsView(
    currency, priceNo, priceApprovalNo, priceApprovalDate, additionalInfo, recommended, noDuplication, collateralDate, minBuyCount, searchWords,
)
