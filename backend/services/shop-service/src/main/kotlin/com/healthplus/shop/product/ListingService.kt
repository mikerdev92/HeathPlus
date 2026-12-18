package com.healthplus.shop.product

import com.healthplus.common.error.ApiException
import com.healthplus.shop.change.queued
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
    private val numbers: Numbers,
    @org.springframework.context.annotation.Lazy private val changes: com.healthplus.shop.change.ChangeRequestService,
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
        val pending = shopId?.let { changes.pendingFor(it, "Product", result.content.mapNotNull { p -> p.id }) }.orEmpty()
        val galleries = files.imagesOf(result.content.mapNotNull { it.id })
        return TabbedPage(result.toResult { p ->
            val gallery = galleries[p.id].orEmpty().ifEmpty { listOfNotNull(p.imageUrl) }
            val images = listImages(p, gallery)
            val v = p.view().copy(images = images, imageUrl = images.firstOrNull() ?: p.imageUrl)
            pending[p.id]?.let { v.queued(it) } ?: v
        }, counts)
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
        val pendingRows = changes.pendingRows(shopId, "Product", listOf(id))
        val pending = pendingRows.maxByOrNull { r -> r.createdAt }
        val edit = pendingRows.find { r -> r.kind == com.healthplus.shop.change.ChangeKind.LISTING_EDIT }
        val req = edit?.payload?.let { body -> runCatching { json.readValue(body, ListingDetailsRequest::class.java) }.getOrNull() }
        val view = overlayProduct(it, it.view().copy(images = files.imagesOf(id).ifEmpty { listOfNotNull(it.imageUrl) }), req)
        ListingDetailView(pending?.let { r -> view.queued(r) } ?: view, overlayDetails(it, edit))
    }

    /** Price modal. Not below the product's minimum price; options each get their own price. */
    @Transactional
    fun setPrice(caller: Caller, shopId: Long, id: Long, req: PriceRequest, applyApproved: Boolean = false): ProductView {
        val p = listing(shopId, id)
        if (p.variants.isEmpty() || req.variants.isEmpty()) {
            val price = req.price ?: throw ApiException.badRequest("VALIDATION_FAILED", "price is required")
            checkMinPrice(p, price)
            if (changes.shouldQueue(applyApproved)) {
                return p.view().queued(changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.LISTING_PRICE, "Product", id, "${p.name}: price → $price", req))
            }
            changePrice(p, price, HistoryReason.REQUEST, "Price modal")
        } else {
            val byId = p.variants.associateBy { it.id }
            req.variants.forEach { v ->
                val variant = byId[v.id] ?: throw ApiException.badRequest("UNKNOWN_VARIANT", "Option ${v.id} is not part of this product")
                v.price?.let { checkMinPrice(p, it) }
            }
            if (changes.shouldQueue(applyApproved)) {
                return p.view().queued(changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.LISTING_PRICE, "Product", id, "${p.name}: option prices", req))
            }
            req.variants.forEach { v ->
                val variant = byId[v.id] ?: return@forEach
                v.price?.let { variant.price = it }
            }
            p.variants.mapNotNull { it.price }.minOrNull()?.let { changePrice(p, it, HistoryReason.REQUEST, "Option prices") }
        }
        applyPriceMeta(p, req)
        touch(p)
        audit.record(caller, "LISTING_PRICE", "Product", id, shopId, "price=${p.price}")
        return p.view()
    }

    /** Price No. / approval number / date from the Price modal. Null fields are left as they are. */
    fun applyPriceMeta(p: Product, req: PriceRequest) {
        req.priceNumber?.let { p.priceNo = it.trim().ifEmpty { null } }
        req.priceApprovalNumber?.let { p.priceApprovalNo = it.trim().ifEmpty { null } }
        req.priceApprovalDate?.let { p.priceApprovalDate = parseDay(it) }
    }

    /** yyyy-MM-dd; blank is none. */
    fun parseDay(raw: String?): java.time.LocalDate? {
        val t = raw?.trim()?.ifEmpty { null } ?: return null
        return runCatching { java.time.LocalDate.parse(t) }.getOrElse {
            throw ApiException.badRequest("VALIDATION_FAILED", "Date must be yyyy-MM-dd")
        }
    }

    /** Inventory modal (reason required); options each get their own stock and the listing shows the total. */
    @Transactional
    fun setInventory(caller: Caller, shopId: Long, id: Long, req: InventoryRequest, applyApproved: Boolean = false): ProductView {
        val p = listing(shopId, id)
        if (p.variants.isEmpty() || req.variants.isEmpty()) {
            req.stock ?: throw ApiException.badRequest("VALIDATION_FAILED", "stock is required")
        } else {
            val byId = p.variants.associateBy { it.id }
            req.variants.forEach { v ->
                byId[v.id] ?: throw ApiException.badRequest("UNKNOWN_VARIANT", "Option ${v.id} is not part of this product")
            }
        }
        if (changes.shouldQueue(applyApproved)) {
            val summary = "${p.name}: stock → ${req.stock ?: "options"}"
            return p.view().queued(changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.LISTING_INVENTORY, "Product", id, summary, req))
        }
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
    fun saveDetails(caller: Caller, shopId: Long, id: Long, req: ListingDetailsRequest, applyApproved: Boolean = false): ListingDetailView {
        val p = listing(shopId, id)
        // Featured has its own permission: a role without it keeps the product's current setting.
        if (req.recommended != p.recommended) com.healthplus.shop.staff.ActingPermissions.require("PRODUCT_FEATURED")
        val optionPrices = req.variants.mapNotNull { it.price }
        checkMinPrice(p, (optionPrices.minOrNull() ?: req.price)!!)
        optionPrices.forEach { checkMinPrice(p, it) }
        if (changes.shouldQueue(applyApproved)) {
            val ack = changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.LISTING_EDIT, "Product", id, "${p.name}: edit", req)
            val view = overlayProduct(p, p.view().queued(ack), req)
            return ListingDetailView(view, detailsOf(req, p))
        }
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
        applyListingSkus(shopId, p, req)
        touch(p)
        audit.record(caller, "LISTING_EDIT", "Product", id, shopId)
        return ListingDetailView(p.view(), p.details())
    }

    private fun applyListingSkus(shopId: Long, p: Product, req: ListingDetailsRequest) {
        if (req.variants.isNotEmpty()) {
            val byId = p.variants.associateBy { it.id }
            req.variants.forEachIndexed { i, e ->
                val existing = e.id?.takeIf { it > 0 }?.let { byId[it] }
                if (existing != null) {
                    e.spec?.trim()?.ifEmpty { null }?.let { existing.spec = it }
                    e.price?.let { existing.price = it }
                    e.stock?.let { existing.stock = it }
                    e.imageKey?.trim()?.ifEmpty { null }?.let { key -> existing.imageUrl = files.approvedUrl(shopId, key) }
                    existing.position = i
                } else if (e.id != null && e.id > 0) {
                    throw ApiException.badRequest("UNKNOWN_VARIANT", "Option ${e.id} is not part of this product")
                } else {
                    val spec = e.spec?.trim()?.ifEmpty { null }
                        ?: throw ApiException.badRequest("VALIDATION_FAILED", "Option spec is required")
                    val url = e.imageKey?.trim()?.ifEmpty { null }?.let { files.approvedUrl(shopId, it) }
                    p.variants += com.healthplus.shop.domain.ProductVariant(
                        spec, null, e.price, e.stock ?: 1, i, numbers.inventoryId(), url,
                    )
                }
            }
            products.saveAndFlush(p)
            p.variants.mapNotNull { it.price }.minOrNull()?.let { changePrice(p, it, HistoryReason.REQUEST, "Product edit") }
            changeStock(p, p.variants.sumOf { it.stock ?: 0 }, HistoryReason.INVENTORY_UPGRADE, "Product edit")
        } else {
            changePrice(p, req.price!!, HistoryReason.REQUEST, "Product edit")
            changeStock(p, req.stock ?: 1, HistoryReason.INVENTORY_UPGRADE, "Product edit")
        }
        applyGallery(shopId, p, req)
    }

    /** One SKU → product gallery. Several SKUs → the first option's pictures (gallery when that option uses it). */
    private fun listImages(p: Product, gallery: List<String>): List<String> {
        if (p.variants.size <= 1) return gallery
        val first = p.variants.first().imageUrl
        return if (first != null && first in gallery) gallery else listOfNotNull(first).ifEmpty { gallery }
    }

    private fun applyGallery(shopId: Long, p: Product, req: ListingDetailsRequest) {
        val fromOptions = req.variants.mapNotNull { it.imageKey?.trim()?.ifEmpty { null } }
        val keys = req.imageKeys?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()
            ?: (listOfNotNull(req.imageKey?.trim()?.ifEmpty { null }) + fromOptions).distinct().takeIf { it.isNotEmpty() }
        if (keys == null) return
        val stored = files.setGallery(shopId, p.id!!, keys)
        p.imageUrl = stored.firstOrNull()?.let { files.approvedUrl(shopId, it) }
            ?: p.variants.mapNotNull { it.imageUrl }.firstOrNull()
    }

    private fun overlayProduct(p: Product, view: ProductView, req: ListingDetailsRequest?): ProductView {
        if (req == null) return view
        var next = view.copy(price = req.price ?: view.price, stock = req.stock ?: view.stock, currency = req.currency ?: view.currency)
        if (req.variants.isNotEmpty()) {
            val byId = view.variants.associateBy { it.id }
            next = next.copy(variants = req.variants.map { e ->
                val o = e.id?.takeIf { it > 0 }?.let { byId[it] }
                val url = e.imageKey?.trim()?.ifEmpty { null }?.let { com.healthplus.shop.media.MediaController.PATH + it }
                VariantView(
                    id = o?.id ?: 0L,
                    spec = e.spec?.trim()?.ifEmpty { null } ?: o?.spec.orEmpty(),
                    swatch = o?.swatch,
                    price = e.price ?: o?.price,
                    stock = e.stock ?: o?.stock,
                    inventoryId = o?.inventoryId.orEmpty(),
                    imageUrl = url ?: o?.imageUrl,
                )
            })
            next = next.copy(
                price = next.variants.mapNotNull { it.price }.minOrNull() ?: next.price,
                stock = next.variants.sumOf { it.stock ?: 0 },
            )
        }
        req.imageKeys?.let { keys ->
            val urls = keys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                .map { com.healthplus.shop.media.MediaController.PATH + it }
            next = next.copy(images = urls, imageUrl = urls.firstOrNull() ?: next.imageUrl)
        } ?: req.imageKey?.trim()?.ifEmpty { null }?.let { key ->
            val url = com.healthplus.shop.media.MediaController.PATH + key
            next = next.copy(imageUrl = url, images = listOf(url) + next.images.filter { it != url })
        }
        return next
    }

    @Transactional
    fun trash(caller: Caller, shopId: Long, id: Long, applyApproved: Boolean = false): ProductView {
        val p = listing(shopId, id)
        if (p.listingStatus == ListingStatus.TRASH) throw ApiException.conflict("ALREADY_IN_TRASH", "The listing is already in Trash")
        if (changes.shouldQueue(applyApproved)) {
            return p.view().queued(changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.LISTING_TRASH, "Product", id, "${p.name}: move to Trash", null))
        }
        return transition(caller, shopId, id, "LISTING_TRASH") { it.listingStatus = ListingStatus.TRASH }
    }

    /** Back to Selling. A banned listing stays banned until the platform lifts the ban. */
    @Transactional
    fun restore(caller: Caller, shopId: Long, id: Long, applyApproved: Boolean = false): ProductView {
        val p = listing(shopId, id)
        if (p.listingStatus != ListingStatus.TRASH) throw ApiException.conflict("NOT_IN_TRASH", "Only listings in Trash can be restored")
        if (changes.shouldQueue(applyApproved)) {
            return p.view().queued(changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.LISTING_RESTORE, "Product", id, "${p.name}: restore", null))
        }
        return transition(caller, shopId, id, "LISTING_RESTORE") { it.listingStatus = if (it.banReason != null) ListingStatus.BANNED else ListingStatus.SELLING }
    }

    /** Shop asks to put a banned listing back on sale. Administration Department still has to approve it. */
    @Transactional
    fun unban(caller: Caller, shopId: Long, id: Long, applyApproved: Boolean = false): ProductView {
        val p = listing(shopId, id)
        if (p.listingStatus != ListingStatus.BANNED) throw ApiException.conflict("NOT_BANNED", "Only banned listings can be put back on sale")
        if (changes.shouldQueue(applyApproved)) {
            return p.view().queued(changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.LISTING_UNBAN, "Product", id, "${p.name}: restore to sale", null))
        }
        return transition(caller, shopId, id, "LISTING_UNBAN") {
            it.listingStatus = ListingStatus.SELLING
            it.banReason = null
        }
    }

    /** Delete for good; only from Trash. History rows go with it (ON DELETE CASCADE); order lines keep their copy. */
    @Transactional
    fun delete(caller: Caller, shopId: Long, id: Long, applyApproved: Boolean = false): ProductView {
        val p = listing(shopId, id)
        if (p.listingStatus != ListingStatus.TRASH) throw ApiException.conflict("NOT_IN_TRASH", "Move the listing to Trash before deleting it")
        if (changes.shouldQueue(applyApproved)) {
            return p.view().queued(changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.LISTING_DELETE, "Product", id, "${p.name}: delete", null))
        }
        products.delete(p)
        audit.record(caller, "LISTING_DELETE", "Product", id, shopId, p.productNo)
        return p.view()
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

    /** While a Product Edit waits for approval, the form shows the submitted values, not the live (unchanged) ones. */
    private fun overlayDetails(p: Product, edit: com.healthplus.shop.change.ShopChangeRequest?): ListingDetailsView {
        val req = edit?.payload?.let { runCatching { json.readValue(it, ListingDetailsRequest::class.java) }.getOrNull() } ?: return p.details()
        return detailsOf(req, p)
    }

    private fun detailsOf(req: ListingDetailsRequest, p: Product) = ListingDetailsView(
        req.currency ?: p.currency,
        req.priceNumber?.trim()?.ifEmpty { null },
        req.priceApprovalNumber?.trim()?.ifEmpty { null },
        req.priceApprovalDate,
        req.additionalInfo?.trim()?.ifEmpty { null },
        req.recommended,
        req.noDuplication,
        req.collateralDate,
        req.minBuyCount ?: 1,
        req.searchWords?.trim()?.ifEmpty { null },
    )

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
