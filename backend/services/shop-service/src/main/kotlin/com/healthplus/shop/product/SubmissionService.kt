package com.healthplus.shop.product

import com.healthplus.common.error.ApiException
import com.healthplus.shop.domain.Product
import com.healthplus.shop.domain.ProductKind
import com.healthplus.shop.domain.ProductRepository
import com.healthplus.shop.domain.ReviewStatus
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import com.healthplus.shop.support.Queries
import com.healthplus.shop.support.SortBy
import com.healthplus.shop.support.Where
import com.healthplus.shop.support.containsAny
import com.healthplus.shop.support.pageRequest
import com.healthplus.shop.support.toResult
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant
import javax.persistence.criteria.Predicate

/** Product and inventory numbers from Oracle sequences (the API range starts above the seeded data). */
@Component
class Numbers(private val jdbc: JdbcTemplate) {
    fun productNo(): String = "P" + next("product_no_seq")
    fun inventoryId(): String = "INV" + next("inventory_no_seq")
    fun orderNo(): String = "O" + next("order_no_seq")

    private fun next(sequence: String): Long =
        jdbc.queryForObject("SELECT $sequence.NEXTVAL FROM dual", Long::class.java)!!
}

data class SubmissionQuery(
    val status: ReviewStatus? = null,
    val kind: ProductKind? = null,
    val q: String? = null,
    val scheduledOnly: Boolean = false,
    /** Sales sorts as Latest (nothing is sold before approval). */
    val sort: ListingSort = ListingSort.LATEST,
    val ascending: Boolean = false,
    val outOfStock: Boolean = false,
    val noInventory: Boolean = false,
    val noPrice: Boolean = false,
)

/** Under review page: drafts the shop prepares and sends for the platform's review. */
@Service
class SubmissionService(
    private val products: ProductRepository,
    private val numbers: Numbers,
    private val queries: Queries,
    private val audit: Auditor,
    private val clock: Clock,
    private val files: com.healthplus.shop.media.FileService,
    private val listings: ListingService,
) {
    @Transactional(readOnly = true)
    fun page(shopId: Long?, query: SubmissionQuery, page: Int, size: Int): TabbedPage<ProductView> {
        val base: Where<Product> = { r, cq, cb ->
            val p = mutableListOf<Predicate>(cb.isNotNull(r.get<ReviewStatus>("reviewStatus")))
            shopId?.let { p += cb.equal(r.get<Long>("shopId"), it) }
            query.kind?.let { p += cb.equal(r.get<ProductKind>("kind"), it) }
            query.q?.takeIf { it.isNotBlank() }?.let { p += cb.containsAny(r, it, "name", "productNo") }
            // A product passes when it matches any ticked filter (none ticked = all).
            val any = mutableListOf<Predicate>()
            if (query.scheduledOnly) any += cb.isTrue(r.get("scheduledShipment"))
            if (query.outOfStock) any += cb.equal(r.get<Int>("stock"), 0)
            if (query.noInventory) any += cb.isNull(r.get<Int>("stock"))
            if (query.noPrice) any += cb.isNull(r.get<java.math.BigDecimal>("price"))
            if (any.isNotEmpty()) p += cb.or(*any.toTypedArray())
            p
        }
        val tab: Where<Product> = { r, cq, cb ->
            base(r, cq, cb) + if (query.status == null) cb.notEqual(r.get<ReviewStatus>("reviewStatus"), ReviewStatus.TRASH)
            else cb.equal(r.get<ReviewStatus>("reviewStatus"), query.status)
        }
        val sort = when (query.sort) {
            ListingSort.LATEST, ListingSort.SALES -> listOf(SortBy("submittedAt", query.ascending))
            ListingSort.PRICE -> listOf(SortBy("price", query.ascending, nullsLast = true))
            ListingSort.INVENTORY -> listOf(SortBy("stock", query.ascending, nullsLast = true))
        } + SortBy("id", false)
        val result = queries.page(Product::class.java, tab, sort, pageRequest(page, size))
        val byStatus = queries.countBy(Product::class.java, "reviewStatus", base)
        val counts = linkedMapOf("ALL" to byStatus.filterKeys { it != ReviewStatus.TRASH.name }.values.sum()) +
            ReviewStatus.values().associate { it.name to (byStatus[it.name] ?: 0L) }
        val galleries = files.imagesOf(result.content.mapNotNull { it.id })
        return TabbedPage(result.toResult { p ->
            val gallery = galleries[p.id].orEmpty().ifEmpty { listOfNotNull(p.imageUrl) }
            p.view().copy(images = gallery)
        }, counts)
    }

    @Transactional(readOnly = true)
    fun get(shopId: Long, id: Long): ProductView = viewed(submission(shopId, id))

    @Transactional
    fun createDraft(caller: Caller, shopId: Long, req: DraftRequest): ProductView {
        val now = Instant.now(clock)
        val p = products.save(
            Product(
                shopId = shopId, productNo = numbers.productNo(), name = req.name.trim(), description = req.description.trim().ifEmpty { null },
                kind = req.kind!!, reviewStatus = ReviewStatus.DRAFT, price = req.price, stock = req.stock,
                inventoryId = numbers.inventoryId(), currency = req.currency!!,
                priceApprovalNo = req.approvalNumber.trim().ifEmpty { null },
                priceNo = req.priceNumber.trim().ifEmpty { null },
                priceApprovalDate = listings.parseDay(req.priceApprovalDate),
                submittedAt = now, createdAt = now, updatedAt = now,
            ),
        )
        applyDraftSkus(shopId, p, req)
        audit.record(caller, "DRAFT_CREATE", "Product", p.id, shopId, p.name)
        return viewed(p)
    }

    /** Drafts, rejected products and those being updated can be edited; a product under review cannot. */
    @Transactional
    fun updateDraft(caller: Caller, shopId: Long, id: Long, req: DraftRequest): ProductView {
        val p = submission(shopId, id)
        if (p.reviewStatus !in EDITABLE) throw ApiException.conflict("NOT_EDITABLE", "A product under review cannot be edited")
        p.name = req.name.trim()
        p.description = req.description.trim().ifEmpty { null }
        p.kind = req.kind!!
        p.currency = req.currency!!
        p.price = req.price
        p.stock = req.stock
        p.priceApprovalNo = req.approvalNumber.trim().ifEmpty { null }
        p.priceNo = req.priceNumber.trim().ifEmpty { null }
        p.priceApprovalDate = listings.parseDay(req.priceApprovalDate)
        applyDraftSkus(shopId, p, req)
        p.updatedAt = Instant.now(clock)
        audit.record(caller, "DRAFT_UPDATE", "Product", id, shopId)
        return viewed(p)
    }

    /** Options and pictures on Create / Edit draft. A single SKU with no spec stays on the product itself. */
    private fun applyDraftSkus(shopId: Long, p: Product, req: DraftRequest) {
        if (req.variants.isNotEmpty()) {
            p.variants.clear()
            req.variants.forEachIndexed { i, v ->
                val url = v.imageKey?.trim()?.ifEmpty { null }?.let { files.approvedUrl(shopId, it) }
                p.variants += com.healthplus.shop.domain.ProductVariant(
                    v.spec.trim(), null, v.price, v.stock ?: 1, i, numbers.inventoryId(), url,
                )
            }
            p.price = p.variants.mapNotNull { it.price }.minOrNull() ?: req.price
            p.stock = p.variants.sumOf { it.stock ?: 0 }
            products.saveAndFlush(p)
        }
        val fromOptions = req.variants.mapNotNull { it.imageKey?.trim()?.ifEmpty { null } }
        val keys = req.imageKeys?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()
            ?: (listOfNotNull(req.imageKey?.trim()?.ifEmpty { null }) + fromOptions).distinct().takeIf { it.isNotEmpty() }
        if (keys != null) {
            val stored = files.setGallery(shopId, p.id!!, keys)
            p.imageUrl = stored.firstOrNull()?.let { files.approvedUrl(shopId, it) }
                ?: p.variants.mapNotNull { it.imageUrl }.firstOrNull()
        }
    }

    private fun viewed(p: Product) = p.view().copy(images = files.imagesOf(p.id!!).ifEmpty { listOfNotNull(p.imageUrl) })

    /** Price modal on Under review (same body as Approved listings). */
    @Transactional
    fun setPrice(caller: Caller, shopId: Long, id: Long, req: PriceRequest): ProductView {
        val p = submission(shopId, id)
        if (p.variants.isEmpty() || req.variants.isEmpty()) {
            val price = req.price ?: throw ApiException.badRequest("VALIDATION_FAILED", "price is required")
            listings.changePrice(p, price, com.healthplus.shop.domain.HistoryReason.REQUEST, "Price modal")
        } else {
            val byId = p.variants.associateBy { it.id }
            req.variants.forEach { v ->
                val variant = byId[v.id] ?: throw ApiException.badRequest("UNKNOWN_VARIANT", "Option ${v.id} is not part of this product")
                v.price?.let { variant.price = it }
            }
            p.variants.mapNotNull { it.price }.minOrNull()?.let {
                listings.changePrice(p, it, com.healthplus.shop.domain.HistoryReason.REQUEST, "Option prices")
            }
        }
        listings.applyPriceMeta(p, req)
        p.updatedAt = Instant.now(clock)
        audit.record(caller, "SUBMISSION_PRICE", "Product", id, shopId, "price=${p.price}")
        return viewed(p)
    }

    /** Inventory modal on Under review (reason required). */
    @Transactional
    fun setInventory(caller: Caller, shopId: Long, id: Long, req: InventoryRequest): ProductView {
        val p = submission(shopId, id)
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
        listings.changeStock(p, newStock, com.healthplus.shop.domain.HistoryReason.INVENTORY_UPGRADE, req.reason.trim())
        p.updatedAt = Instant.now(clock)
        audit.record(caller, "SUBMISSION_INVENTORY", "Product", id, shopId, "stock=${p.stock} reason=${req.reason.trim()}")
        return viewed(p)
    }

    /** Send for review. A price is required before the platform can approve it. */
    @Transactional
    fun submit(caller: Caller, shopId: Long, id: Long): ProductView = move(caller, shopId, id, "SUBMIT", ReviewStatus.REVIEWING) {
        if (it.reviewStatus !in EDITABLE) throw ApiException.conflict("NOT_SUBMITTABLE", "Only drafts, rejected or updating products can be submitted")
        if (it.price == null) throw ApiException.badRequest("PRICE_REQUIRED", "Set a price before sending the product for review")
        it.rejectReason = null
        it.submittedAt = Instant.now(clock)
    }

    @Transactional
    fun withdraw(caller: Caller, shopId: Long, id: Long): ProductView = move(caller, shopId, id, "WITHDRAW", ReviewStatus.DRAFT) {
        if (it.reviewStatus != ReviewStatus.REVIEWING) throw ApiException.conflict("NOT_UNDER_REVIEW", "The product is not under review")
    }

    @Transactional
    fun trash(caller: Caller, shopId: Long, id: Long): ProductView = move(caller, shopId, id, "SUBMISSION_TRASH", ReviewStatus.TRASH) {
        if (it.reviewStatus == ReviewStatus.TRASH) throw ApiException.conflict("ALREADY_IN_TRASH", "The product is already in Trash")
    }

    @Transactional
    fun restore(caller: Caller, shopId: Long, id: Long): ProductView = move(caller, shopId, id, "SUBMISSION_RESTORE", ReviewStatus.DRAFT) {
        if (it.reviewStatus != ReviewStatus.TRASH) throw ApiException.conflict("NOT_IN_TRASH", "Only products in Trash can be restored")
    }

    @Transactional
    fun delete(caller: Caller, shopId: Long, id: Long) {
        val p = submission(shopId, id)
        if (p.reviewStatus != ReviewStatus.TRASH) throw ApiException.conflict("NOT_IN_TRASH", "Move the product to Trash before deleting it")
        products.delete(p)
        audit.record(caller, "SUBMISSION_DELETE", "Product", id, shopId, p.productNo)
    }

    private fun move(caller: Caller, shopId: Long, id: Long, action: String, to: ReviewStatus, check: (Product) -> Unit): ProductView {
        val p = submission(shopId, id)
        check(p)
        p.reviewStatus = to
        p.updatedAt = Instant.now(clock)
        audit.record(caller, action, "Product", id, shopId, to.name)
        return p.view()
    }

    private fun submission(shopId: Long, id: Long): Product =
        products.findByIdAndShopId(id, shopId)?.takeIf { it.reviewStatus != null } ?: throw ApiException.notFound("Product")

    companion object {
        val EDITABLE = setOf(ReviewStatus.DRAFT, ReviewStatus.REJECTED, ReviewStatus.UPDATING)
    }
}
