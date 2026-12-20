package com.healthplus.statistics.stats

import com.healthplus.statistics.domain.Currency
import com.healthplus.statistics.domain.ListingStatus
import com.healthplus.statistics.domain.Product
import com.healthplus.statistics.domain.ProductKind
import com.healthplus.statistics.domain.ReviewStatus
import java.math.BigDecimal
import java.time.Instant

data class VariantView(
    val id: Long, val spec: String, val swatch: Long?, val price: BigDecimal?, val stock: Int?,
    val inventoryId: String = "", val imageUrl: String? = null,
) : java.io.Serializable

/** A listing as the shop's product pages show it (the same fields as products-service's view; no variants here). */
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
    val review: String? = null,
    val pendingKind: String? = null,
    val pendingSummary: String? = null,
    /** Price filing number (Price No.). */
    val priceNumber: String? = null,
    /** yyyy-MM-dd; null when none is set. */
    val priceApprovalDate: String? = null,
) : java.io.Serializable

fun Product.view() = ProductView(
    id, shopId, productNo, name, description.orEmpty(), kind, imageUrl, inventoryId, listingStatus, reviewStatus, price, minPrice,
    stock, sales, currency, submittedAt, approvedAt, banReason, rejectReason, scheduledShipment, emptyList(),
    priceApprovalNo, trashClassId, costPrice, recommended, hints?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
    priceNumber = priceNo, priceApprovalDate = priceApprovalDate?.toString(),
)
