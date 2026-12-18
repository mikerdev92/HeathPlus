package com.healthplus.shop.product

import com.healthplus.common.error.ApiException
import com.healthplus.shop.domain.HistoryPeriod
import com.healthplus.shop.domain.HistoryReason
import com.healthplus.shop.domain.InventoryChange
import com.healthplus.shop.domain.InventoryChangeRepository
import com.healthplus.shop.domain.ListingStatus
import com.healthplus.shop.domain.PriceChange
import com.healthplus.shop.domain.PriceKind
import com.healthplus.shop.domain.PriceChangeRepository
import com.healthplus.shop.domain.Product
import com.healthplus.shop.domain.ProductKind
import com.healthplus.shop.domain.ProductRepository
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import com.healthplus.shop.support.Queries
import com.healthplus.shop.support.SortBy
import com.healthplus.shop.support.Where
import com.healthplus.shop.support.containsAny
import com.healthplus.shop.support.pageRequest
import com.healthplus.shop.support.toResult
import org.springframework.data.jpa.domain.Specification
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import javax.persistence.criteria.Predicate

enum class ListingSort { LATEST, SALES, PRICE, INVENTORY }

/** Approved listings filter: a listing passes when it matches ANY ticked box (none = all), as in the app. */
data class ListingQuery(
    val status: ListingStatus? = null,
    val kind: ProductKind? = null,
    val q: String? = null,
    val sort: ListingSort = ListingSort.LATEST,
    val ascending: Boolean = false,
    val outOfStock: Boolean = false,
    val noInventory: Boolean = false,
    val noPrice: Boolean = false,
)

@Service
class ListingService(
    private val products: ProductRepository,
    private val inventory: InventoryChangeRepository,
    private val prices: PriceChangeRepository,
    private val queries: Queries,
    private val audit: Auditor,
    private val clock: Clock,
    private val json: com.fasterxml.jackson.databind.ObjectMapper,
    private val files: com.healthplus.shop.media.FileService,
) {
    /** One page of the shop's approved listings, plus the count of each status tab (All excludes Trash). */
    @Transactional(readOnly = true)
    fun page(shopId: Long?, query: ListingQuery, page: Int, size: Int): TabbedPage<ProductView> {
        val base = baseWhere(shopId, query)
        val tab: Where<Product> = { r, cq, cb ->
            base(r, cq, cb) + if (query.status == null) cb.notEqual(r.get<ListingStatus>("listingStatus"), ListingStatus.TRASH)
            else cb.equal(r.get<ListingStatus>("listingStatus"), query.status)
        }
        val sort = when (query.sort) {
            ListingSort.LATEST -> listOf(SortBy("approvedAt", query.ascending))
            ListingSort.SALES -> listOf(SortBy("sales", query.ascending))
            ListingSort.PRICE -> listOf(SortBy("price", query.ascending, nullsLast = true))
            ListingSort.INVENTORY -> listOf(SortBy("stock", query.ascending, nullsLast = true))
        } + SortBy("id", false)
        val result = queries.page(Product::class.java, tab, sort, pageRequest(page, size))
        val byStatus = queries.countBy(Product::class.java, "listingStatus", base)
        val counts = linkedMapOf("ALL" to byStatus.filterKeys { it != ListingStatus.TRASH.name }.values.sum()) +
            ListingStatus.values().associate { it.name to (byStatus[it.name] ?: 0L) }
        return TabbedPage(result.toResult { it.view() }, counts)
    }

    private fun baseWhere(shopId: Long?, query: ListingQuery): Where<Product> = { r, cq, cb ->
        val p = mutableListOf<Predicate>(cb.isNotNull(r.get<ListingStatus>("listingStatus")))
        shopId?.let { p += cb.equal(r.get<Long>("shopId"), it) }
        query.kind?.let { p += cb.equal(r.get<ProductKind>("kind"), it) }
        query.q?.takeIf { it.isNotBlank() }?.let { p += cb.containsAny(r, it, "name", "productNo") }
        val any = mutableListOf<Predicate>()
        if (query.outOfStock) any += cb.equal(r.get<Int>("stock"), 0)
        if (query.noInventory) any += cb.isNull(r.get<Int>("stock"))
        if (query.noPrice) any += cb.isNull(r.get<BigDecimal>("price"))
        if (any.isNotEmpty()) p += cb.or(*any.toTypedArray())
        p
    }

    @Transactional(readOnly = true)
    fun detail(shopId: Long, id: Long): ListingDetailView = listing(shopId, id).let {
        ListingDetailView(it.view().copy(images = files.imagesOf(id).ifEmpty { listOfNotNull(it.imageUrl) }), it.details())
    }

    /** Price modal. Not below the product's minimum price; options each get their own price. */
    @Transactional
    fun setPrice(caller: Caller, shopId: Long, id: Long, req: PriceRequest): ProductView {
        val p = listing(shopId, id)
        if (p.variants.isEmpty() || req.variants.isEmpty()) {
            val price = req.price ?: throw ApiException.badRequest("VALIDATION_FAILED", "price is required")
            changePrice(p, price, HistoryReason.REQUEST, "Price modal")
        } else {
            val byId = p.variants.associateBy { it.id }
            req.variants.forEach { v ->
                val variant = byId[v.id] ?: throw ApiException.badRequest("UNKNOWN_VARIANT", "Option ${v.id} is not part of this product")
                v.price?.let { checkMinPrice(p, it); variant.price = it }
            }
            p.variants.mapNotNull { it.price }.minOrNull()?.let { changePrice(p, it, HistoryReason.REQUEST, "Option prices") }
        }
        touch(p)
        audit.record(caller, "LISTING_PRICE", "Product", id, shopId, "price=${p.price}")
        return p.view()
    }

    /** Inventory modal (reason required); options each get their own stock and the listing shows the total. */
    @Transactional
    fun setInventory(caller: Caller, shopId: Long, id: Long, req: InventoryRequest): ProductView {
        val p = listing(shopId, id)
        val newStock = if (p.variants.isEmpty() || req.variants.isEmpty()) {
            req.stock ?: throw ApiException.badRequest("VALIDATION_FAILED", "stock is required")
        } else {
            val byId = p.variants.associateBy { it.id }
            req.variants.forEach { v ->
                val variant = byId[v.id] ?: throw ApiException.badRequest("UNKNOWN_VARIANT", "Option ${v.id} is not part of this product")
                variant.stock = v.stock
            }
            p.variants.sumOf { it.stock ?: 0 }
        }
        changeStock(p, newStock, HistoryReason.INVENTORY_UPGRADE, req.reason.trim())
        touch(p)
        audit.record(caller, "LISTING_INVENTORY", "Product", id, shopId, "stock=${p.stock} reason=${req.reason.trim()}")
        return p.view()
    }

    /** Product Edit page: details, price and inventory (empty → 1) in one save. */
    @Transactional
    fun saveDetails(caller: Caller, shopId: Long, id: Long, req: ListingDetailsRequest): ListingDetailView {
        val p = listing(shopId, id)
        // Featured has its own permission: a role without it keeps the product's current setting.
        if (req.recommended != p.recommended) com.healthplus.shop.staff.ActingPermissions.require("PRODUCT_FEATURED")
        // Keep the details as they were, for Reset product changes.
        p.editBackup = json.writeValueAsString(EditBackup.of(p))
        p.editBackupAt = Instant.now(clock)
        p.currency = req.currency!!
        p.priceNo = req.priceNumber?.trim()?.ifEmpty { null }
        p.priceApprovalNo = req.priceApprovalNumber?.trim()?.ifEmpty { null }
        p.priceApprovalDate = req.priceApprovalDate
        p.additionalInfo = req.additionalInfo?.trim()?.ifEmpty { null }
        p.recommended = req.recommended
        p.noDuplication = req.noDuplication
        p.collateralDate = req.collateralDate
        p.minBuyCount = req.minBuyCount ?: 1
        p.searchWords = req.searchWords?.trim()?.ifEmpty { null }
        changePrice(p, req.price!!, HistoryReason.REQUEST, "Product edit")
        changeStock(p, req.stock ?: 1, HistoryReason.INVENTORY_UPGRADE, "Product edit")
        touch(p)
        audit.record(caller, "LISTING_EDIT", "Product", id, shopId)
        return ListingDetailView(p.view(), p.details())
    }

    @Transactional
    fun trash(caller: Caller, shopId: Long, id: Long): ProductView = transition(caller, shopId, id, "LISTING_TRASH") { p ->
        if (p.listingStatus == ListingStatus.TRASH) throw ApiException.conflict("ALREADY_IN_TRASH", "The listing is already in Trash")
        p.listingStatus = ListingStatus.TRASH
    }

    /** Back to Selling. A banned listing stays banned until the platform lifts the ban. */
    @Transactional
    fun restore(caller: Caller, shopId: Long, id: Long): ProductView = transition(caller, shopId, id, "LISTING_RESTORE") { p ->
        if (p.listingStatus != ListingStatus.TRASH) throw ApiException.conflict("NOT_IN_TRASH", "Only listings in Trash can be restored")
        p.listingStatus = if (p.banReason != null) ListingStatus.BANNED else ListingStatus.SELLING
    }

    /** Delete for good; only from Trash. History rows go with it (ON DELETE CASCADE); order lines keep their copy. */
    @Transactional
    fun delete(caller: Caller, shopId: Long, id: Long) {
        val p = listing(shopId, id)
        if (p.listingStatus != ListingStatus.TRASH) throw ApiException.conflict("NOT_IN_TRASH", "Move the listing to Trash before deleting it")
        products.delete(p)
        audit.record(caller, "LISTING_DELETE", "Product", id, shopId, p.productNo)
    }

    // ---- History pages ----

    @Transactional(readOnly = true)
    fun inventoryHistory(
        shopId: Long, id: Long, period: HistoryPeriod, reason: HistoryReason?, q: String?, zone: ZoneId, page: Int, size: Int,
    ): InventoryHistoryView {
        val p = listing(shopId, id)
        val from = periodStart(period, zone)
        val inPeriod: Where<InventoryChange> = { r, cq, cb ->
            listOfNotNull(cb.equal(r.get<Long>("productId"), id), from?.let { cb.greaterThanOrEqualTo(r.get("createdAt"), it) })
        }
        val where: Where<InventoryChange> = { r, cq, cb ->
            inPeriod(r, cq, cb) + listOfNotNull(
                reason?.let { cb.equal(r.get<HistoryReason>("reason"), it) },
                q?.takeIf { it.isNotBlank() }?.let { text ->
                    text.trim().toIntOrNull()?.let { n -> cb.or(cb.containsAny(r, text, "note"), cb.equal(r.get<Int>("afterQty"), n)) }
                        ?: cb.containsAny(r, text, "note")
                },
            )
        }
        val entries = queries.page(InventoryChange::class.java, where, listOf(SortBy("createdAt", false), SortBy("id", false)), pageRequest(page, size))
        // Footer covers the period whatever the reason filter.
        val all = inventory.findAll(Specification { r, cq, cb -> cb.and(*inPeriod(r, cq, cb).toTypedArray()) })
        val inbound = all.filter { it.reason == HistoryReason.PRODUCT_ADD || it.reason == HistoryReason.CANCEL }.sumOf { maxOf(0, it.afterQty - (it.beforeQty ?: 0)).toLong() }
        val sale = all.filter { it.reason == HistoryReason.REQUEST }.sumOf { maxOf(0, (it.beforeQty ?: 0) - it.afterQty).toLong() }
        return InventoryHistoryView(
            entries.toResult { InventoryChangeView(it.id!!, it.beforeQty, it.afterQty, it.afterQty - (it.beforeQty ?: 0), it.reason, it.note, it.createdAt) },
            inbound, sale, p.stock,
        )
    }

    @Transactional(readOnly = true)
    fun priceHistory(
        shopId: Long, id: Long, period: HistoryPeriod, reason: HistoryReason?, q: String?, zone: ZoneId, page: Int, size: Int,
        kind: PriceKind = PriceKind.PRICE,
    ): PriceHistoryView {
        val p = listing(shopId, id)
        val from = periodStart(period, zone)
        val inPeriod: Where<PriceChange> = { r, cq, cb ->
            listOfNotNull(
                cb.equal(r.get<Long>("productId"), id), cb.equal(r.get<PriceKind>("kind"), kind),
                from?.let { cb.greaterThanOrEqualTo(r.get("createdAt"), it) },
            )
        }
        val where: Where<PriceChange> = { r, cq, cb ->
            inPeriod(r, cq, cb) + listOfNotNull(
                reason?.let { cb.equal(r.get<HistoryReason>("reason"), it) },
                q?.takeIf { it.isNotBlank() }?.let { text ->
                    text.trim().toBigDecimalOrNull()?.let { n -> cb.or(cb.containsAny(r, text, "note"), cb.equal(r.get<BigDecimal>("afterPrice"), n)) }
                        ?: cb.containsAny(r, text, "note")
                },
            )
        }
        val entries = queries.page(PriceChange::class.java, where, listOf(SortBy("createdAt", false), SortBy("id", false)), pageRequest(page, size))
        val all = prices.findAll(Specification { r, cq, cb -> cb.and(*inPeriod(r, cq, cb).toTypedArray()) })
        val raised = all.count { it.beforePrice != null && it.afterPrice > it.beforePrice }.toLong()
        val lowered = all.count { it.beforePrice != null && it.afterPrice < it.beforePrice }.toLong()
        return PriceHistoryView(
            entries.toResult { PriceChangeView(it.id!!, it.beforePrice, it.afterPrice, it.reason, it.note, it.createdAt) },
            raised, lowered, if (kind == PriceKind.MIN_PRICE) p.minPrice else p.price,
        )
    }

    // ---- Shared with orders and admin ----

    fun listing(shopId: Long, id: Long): Product =
        products.findByIdAndShopId(id, shopId)?.takeIf { it.listingStatus != null } ?: throw ApiException.notFound("Listing")

    /** Writes the price and its history row in the caller's transaction. No row when nothing changed. */
    fun changePrice(p: Product, price: BigDecimal, reason: HistoryReason, note: String?) {
        checkMinPrice(p, price)
        val before = p.price
        if (before != null && before.compareTo(price) == 0) return
        p.price = price
        prices.save(PriceChange(p.shopId, p.id!!, before, price, reason, note, Instant.now(clock)))
    }

    /** Writes the stock and its history row in the caller's transaction. No row when nothing changed. */
    fun changeStock(p: Product, stock: Int, reason: HistoryReason, note: String?) {
        if (stock < 0) throw ApiException.badRequest("VALIDATION_FAILED", "stock must not be negative")
        val before = p.stock
        if (before == stock) return
        p.stock = stock
        inventory.save(InventoryChange(p.shopId, p.id!!, before, stock, reason, note, Instant.now(clock)))
    }

    private fun checkMinPrice(p: Product, price: BigDecimal) {
        val min = p.minPrice ?: return
        if (price < min) throw ApiException.badRequest("BELOW_MIN_PRICE", "The price cannot be lower than the minimum price ¥$min")
    }

    private fun transition(caller: Caller, shopId: Long, id: Long, action: String, change: (Product) -> Unit): ProductView {
        val p = listing(shopId, id)
        change(p)
        touch(p)
        audit.record(caller, action, "Product", id, shopId, p.listingStatus?.name)
        return p.view()
    }

    private fun touch(p: Product) {
        p.updatedAt = Instant.now(clock)
    }

    private fun periodStart(period: HistoryPeriod, zone: ZoneId): Instant? {
        val today = ZonedDateTime.now(clock.withZone(zone)).toLocalDate()
        val day = when (period) {
            HistoryPeriod.ALL -> return null
            HistoryPeriod.TODAY -> today
            HistoryPeriod.THIS_WEEK -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            HistoryPeriod.THIS_MONTH -> today.withDayOfMonth(1)
            HistoryPeriod.LAST_30_DAYS -> today.minusDays(29)
        }
        return day.atStartOfDay(zone).toInstant()
    }
}
