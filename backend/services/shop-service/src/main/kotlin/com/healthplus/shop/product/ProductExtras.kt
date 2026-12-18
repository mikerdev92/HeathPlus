package com.healthplus.shop.product

import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.common.error.ApiException
import com.healthplus.shop.change.queued
import com.healthplus.shop.domain.Currency
import com.healthplus.shop.domain.HistoryReason
import com.healthplus.shop.domain.ListingStatus
import com.healthplus.shop.domain.Product
import com.healthplus.shop.domain.ProductRepository
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import com.healthplus.shop.support.Csv
import com.healthplus.shop.support.Queries
import com.healthplus.shop.support.SortBy
import com.healthplus.shop.support.Where
import com.healthplus.shop.support.pageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.LocalDate
import javax.validation.constraints.NotNull
import javax.validation.constraints.Size

data class FeaturedRequest(@field:NotNull val featured: Boolean?)

data class HintsRequest(@field:NotNull @field:Size(max = ProductExtras.MAX_HINTS) val hints: List<String>?)

/** The product details as they were before an edit (what Reset product changes puts back). */
data class EditBackup(
    val currency: Currency = Currency.RMB,
    val priceNo: String? = null,
    val priceApprovalNo: String? = null,
    val priceApprovalDate: String? = null,
    val additionalInfo: String? = null,
    val noDuplication: Boolean = false,
    val collateralDate: String? = null,
    val minBuyCount: Int = 1,
    val searchWords: String? = null,
    val price: BigDecimal? = null,
) {
    companion object {
        fun of(p: Product) = EditBackup(
            p.currency, p.priceNo, p.priceApprovalNo, p.priceApprovalDate?.toString(), p.additionalInfo, p.noDuplication,
            p.collateralDate?.toString(), p.minBuyCount, p.searchWords, p.price,
        )
    }
}

/**
 * Product actions with permissions of their own: Featured, Manage hints, Reset product changes, and the product and
 * inventory downloads. (Preview is the store's view: StoreService.preview.)
 */
@Service
class ProductExtras(
    private val products: ProductRepository,
    private val listings: ListingService,
    private val queries: Queries,
    private val audit: Auditor,
    private val json: ObjectMapper,
    @org.springframework.context.annotation.Lazy private val changes: com.healthplus.shop.change.ChangeRequestService,
) {
    /** Featured: the product is recommended in the store. */
    @Transactional
    fun setFeatured(caller: Caller, shopId: Long, id: Long, featured: Boolean, applyApproved: Boolean = false): ProductView {
        val p = listings.listing(shopId, id)
        if (p.listingStatus == ListingStatus.TRASH) throw ApiException.conflict("IN_TRASH", "Restore the listing first")
        if (changes.shouldQueue(applyApproved)) {
            return p.view().queued(changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.LISTING_FEATURED, "Product", id, "${p.name}: featured ${if (featured) "on" else "off"}", FeaturedRequest(featured)))
        }
        if (p.recommended != featured) {
            p.recommended = featured
            p.updatedAt = java.time.Instant.now()
            audit.record(caller, "LISTING_FEATURED", "Product", id, shopId, if (featured) "on" else "off")
        }
        return p.view()
    }

    /** Hints customers see on the product: at most [MAX_HINTS], each one line of at most [HINT_MAX] characters. */
    @Transactional
    fun setHints(caller: Caller, shopId: Long, id: Long, hints: List<String>, applyApproved: Boolean = false): ProductView {
        val p = listings.listing(shopId, id)
        val clean = hints.map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }
        if (clean.size > MAX_HINTS) throw ApiException.badRequest("TOO_MANY_HINTS", "At most $MAX_HINTS hints")
        clean.firstOrNull { it.length > HINT_MAX }?.let { throw ApiException.badRequest("HINT_TOO_LONG", "A hint is at most $HINT_MAX characters") }
        if (changes.shouldQueue(applyApproved)) {
            return p.view().queued(changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.LISTING_HINTS, "Product", id, "${p.name}: ${clean.size} hints", HintsRequest(clean)))
        }
        p.hints = clean.joinToString("\n").ifEmpty { null }
        p.updatedAt = java.time.Instant.now()
        audit.record(caller, "LISTING_HINTS", "Product", id, shopId, "${clean.size} hints")
        return p.view()
    }

    /** Reset product changes: the details and price go back to how they were before the last edit (stock stays). */
    @Transactional
    fun reset(caller: Caller, shopId: Long, id: Long, applyApproved: Boolean = false): ProductView {
        val p = listings.listing(shopId, id)
        val b = p.editBackup?.let { runCatching { json.readValue(it, EditBackup::class.java) }.getOrNull() }
            ?: throw ApiException.conflict("NOTHING_TO_RESET", "The product has no changes to reset")
        if (changes.shouldQueue(applyApproved)) {
            return p.view().queued(changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.LISTING_RESET, "Product", id, "${p.name}: reset changes", null))
        }
        p.currency = b.currency
        p.priceNo = b.priceNo
        p.priceApprovalNo = b.priceApprovalNo
        p.priceApprovalDate = b.priceApprovalDate?.let(LocalDate::parse)
        p.additionalInfo = b.additionalInfo
        p.noDuplication = b.noDuplication
        p.collateralDate = b.collateralDate?.let(LocalDate::parse)
        p.minBuyCount = b.minBuyCount
        p.searchWords = b.searchWords
        if (b.price != null && b.price.compareTo(p.price ?: BigDecimal.ZERO) != 0) listings.changePrice(p, b.price, HistoryReason.REQUEST, "Reset changes")
        p.editBackup = null
        p.editBackupAt = null
        p.updatedAt = java.time.Instant.now()
        audit.record(caller, "LISTING_RESET", "Product", id, shopId)
        return p.view()
    }

    /** Product download: every approved listing (Trash included, marked) as CSV. */
    @Transactional(readOnly = true)
    fun exportProducts(shopId: Long): ByteArray {
        val csv = Csv(listOf("No.", "Name", "Kind", "Status", "Price", "Lowest price", "Currency", "Stock", "Sales", "Featured", "Hints",
            "Inventory ID", "Approved", "Updated"))
        listingsOf(shopId).forEach { p ->
            csv.row(listOf(p.productNo, p.name, p.kind.name, p.listingStatus?.name, p.price, p.minPrice, p.currency.name, p.stock, p.sales,
                p.recommended, p.hintList().joinToString(" / "), p.inventoryId, p.approvedAt?.toString()?.take(10), p.updatedAt.toString().take(10)))
        }
        return csv.bytes()
    }

    /** Inventory download: one row per product, or per option for products with options; value at price and at cost. */
    @Transactional(readOnly = true)
    fun exportInventory(shopId: Long): ByteArray {
        val csv = Csv(listOf("No.", "Name", "Option", "Inventory ID", "Status", "Stock", "Sales", "Price", "Cost price", "Stock value", "Stock cost"))
        val list = listingsOf(shopId)
        products.findWithVariants(list.mapNotNull { it.id }).sortedBy { it.productNo }.forEach { p ->
            if (p.variants.isEmpty()) {
                val stock = p.stock ?: 0
                csv.row(listOf(p.productNo, p.name, "", p.inventoryId, p.listingStatus?.name, stock, p.sales, p.price, p.costPrice,
                    p.price?.multiply(BigDecimal(stock)), p.costPrice?.multiply(BigDecimal(stock))))
            } else p.variants.forEach { v ->
                val stock = v.stock ?: 0
                val price = v.price ?: p.price
                csv.row(listOf(p.productNo, p.name, v.spec, v.inventoryId.ifBlank { p.inventoryId }, p.listingStatus?.name, stock, p.sales, price, p.costPrice,
                    price?.multiply(BigDecimal(stock)), p.costPrice?.multiply(BigDecimal(stock))))
            }
        }
        return csv.bytes()
    }

    private fun listingsOf(shopId: Long): List<Product> {
        val where: Where<Product> = { r, _, cb -> listOf(cb.equal(r.get<Long>("shopId"), shopId), cb.isNotNull(r.get<ListingStatus>("listingStatus"))) }
        return queries.page(Product::class.java, where, listOf(SortBy("productNo", true)), pageRequest(1, MAX_EXPORT)).content
    }

    companion object {
        const val MAX_HINTS = 5
        const val HINT_MAX = 60
        const val MAX_EXPORT = 10_000
    }
}
