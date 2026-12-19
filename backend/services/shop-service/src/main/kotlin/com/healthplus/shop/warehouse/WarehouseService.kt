package com.healthplus.shop.warehouse

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.shop.domain.ConsignorRepository
import com.healthplus.shop.domain.HistoryReason
import com.healthplus.shop.domain.ManagementInfoRepository
import com.healthplus.shop.domain.Order
import com.healthplus.shop.domain.OrderReturn
import com.healthplus.shop.domain.OrderReturnRepository
import com.healthplus.shop.domain.Product
import com.healthplus.shop.domain.ProductKind
import com.healthplus.shop.domain.ProductRepository
import com.healthplus.shop.domain.ReceiptStatus
import com.healthplus.shop.domain.ReturnStatus
import com.healthplus.shop.domain.StockReceipt
import com.healthplus.shop.domain.StockReceiptRepository
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import com.healthplus.shop.support.Queries
import com.healthplus.shop.support.SortBy
import com.healthplus.shop.support.Where
import com.healthplus.shop.support.containsAny
import com.healthplus.shop.support.pageRequest
import com.healthplus.shop.support.toResult
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import javax.validation.constraints.Max
import javax.validation.constraints.Min
import javax.validation.constraints.NotNull
import javax.validation.constraints.Size

// ---- Views (android domain/Warehouse.kt) ----

data class StorageSummaryView(
    val products: Long,
    val totalUnits: Long,
    val lowStock: Long,
    val outOfStock: Long,
    val lowThreshold: Int,
    val pendingReceipts: Long,
    val pendingReturns: Long,
    val returnsManaged: Boolean,
)

enum class StockFilter { ALL, LOW, OUT }

data class StockItemView(
    val id: Long,
    val productNo: String,
    val inventoryId: String,
    val name: String,
    val kind: ProductKind,
    val imageUrl: String?,
    val stock: Int,
    val price: BigDecimal?,
    val consignorId: Long?,
    val consignorName: String?,
    val updatedAt: Instant,
)

data class ReceiptView(
    val id: Long, val productId: Long, val productName: String, val quantity: Int, val batchNo: String?, val expiryDate: LocalDate?,
    val supplier: String?, val note: String?, val status: ReceiptStatus, val rejectReason: String?, val createdAt: Instant, val decidedAt: Instant?,
    val review: com.healthplus.shop.domain.MessageReview? = null,
)

data class ReturnView(
    val id: Long, val orderId: Long, val orderNo: String, val productId: Long?, val productName: String, val quantity: Int, val reason: String?,
    val status: ReturnStatus, val note: String?, val createdAt: Instant, val decidedAt: Instant?,
    val review: com.healthplus.shop.domain.MessageReview? = null,
)

data class ReceiptBody(
    @field:NotNull val productId: Long?,
    @field:NotNull @field:Min(1) @field:Max(1_000_000) val quantity: Int?,
    @field:Size(max = 40) val batchNo: String? = null,
    val expiryDate: LocalDate? = null,
    @field:Size(max = 100) val supplier: String? = null,
    @field:Size(max = 500) val note: String? = null,
)

data class ReasonBody(@field:Size(max = 500) val reason: String? = null)

/**
 * Warehouse (sidebar → Warehouse): the stock of every listing, goods received waiting for Product verification and,
 * when the shop manages returns (Management Information → Manage returns), canceled orders' products waiting for
 * Return processing. Verified receipts and restocked returns go into stock with an inventory history row.
 */
@Service
class WarehouseService(
    private val products: ProductRepository,
    private val receipts: StockReceiptRepository,
    private val returns: OrderReturnRepository,
    private val consignors: ConsignorRepository,
    private val management: ManagementInfoRepository,
    private val catalog: com.healthplus.shop.catalog.ProductCatalog,
    private val queries: Queries,
    private val audit: Auditor,
    private val clock: Clock,
    @org.springframework.context.annotation.Lazy private val changes: com.healthplus.shop.change.ChangeRequestService,
) {
    @Transactional(readOnly = true)
    fun summary(shopId: Long, low: Int): StorageSummaryView {
        val selling: Where<Product> = { r, _, cb -> listOf(cb.equal(r.get<Long>("shopId"), shopId), cb.isNotNull(r.get<Any>("listingStatus"))) }
        val count = queries.count(Product::class.java, selling)
        val lowCount = queries.count(Product::class.java) { r, q, cb ->
            selling(r, q, cb) + cb.greaterThan(cb.coalesce(r.get<Int>("stock"), 0), 0) + cb.lessThanOrEqualTo(cb.coalesce(r.get<Int>("stock"), 0), low)
        }
        val outCount = queries.count(Product::class.java) { r, q, cb -> selling(r, q, cb) + cb.lessThanOrEqualTo(cb.coalesce(r.get<Int>("stock"), 0), 0) }
        val units = products.stockUnits(shopId)
        return StorageSummaryView(
            count, units, lowCount, outCount, low,
            receipts.countByShopIdAndStatus(shopId, ReceiptStatus.PENDING), returns.countByShopIdAndStatus(shopId, ReturnStatus.PENDING),
            management.findById(shopId).map { it.returnsManaged }.orElse(false),
        )
    }

    /** Listings by stock, fewest first (out of stock, then low), so what needs attention comes first. */
    @Transactional(readOnly = true)
    fun items(shopId: Long, filter: StockFilter, low: Int, q: String?, page: Int, size: Int): PageResult<StockItemView> {
        val where: Where<Product> = { r, _, cb ->
            val stock = cb.coalesce(r.get<Int>("stock"), 0)
            listOfNotNull(
                cb.equal(r.get<Long>("shopId"), shopId), cb.isNotNull(r.get<Any>("listingStatus")),
                when (filter) {
                    StockFilter.ALL -> null
                    StockFilter.LOW -> cb.and(cb.greaterThan(stock, 0), cb.lessThanOrEqualTo(stock, low))
                    StockFilter.OUT -> cb.lessThanOrEqualTo(stock, 0)
                },
                q?.takeIf { it.isNotBlank() }?.let { cb.containsAny(r, it, "name", "productNo", "inventoryId") },
            )
        }
        val result = queries.page(Product::class.java, where, listOf(SortBy("stock", true, nullsLast = false), SortBy("id", true)), pageRequest(page, size))
        val names = consignors.findAllById(result.content.mapNotNull { it.consignorId }.distinct()).associate { it.id to it.name }
        return result.toResult {
            StockItemView(it.id!!, it.productNo, it.inventoryId, it.name, it.kind, it.imageUrl, it.stock ?: 0, it.price, it.consignorId,
                it.consignorId?.let(names::get), it.updatedAt)
        }
    }

    // ---- Product verification ----

    @Transactional(readOnly = true)
    fun receipts(shopId: Long, status: ReceiptStatus?, q: String?, page: Int, size: Int): PageResult<ReceiptView> {
        val where: Where<StockReceipt> = { r, _, cb ->
            listOfNotNull(
                cb.equal(r.get<Long>("shopId"), shopId),
                status?.let { cb.equal(r.get<ReceiptStatus>("status"), it) },
                q?.takeIf { it.isNotBlank() }?.let { cb.containsAny(r, it, "productName", "batchNo", "supplier") },
            )
        }
        return queries.page(StockReceipt::class.java, where, listOf(SortBy("createdAt", false), SortBy("id", false)), pageRequest(page, size))
            .toResult { it.view() }
    }

    /** Goods arrived: recorded as waiting for verification; stock does not change yet. */
    @Transactional
    fun receive(caller: Caller, shopId: Long, body: ReceiptBody): ReceiptView {
        val p = catalog.listing(shopId, body.productId!!)
        val now = Instant.now(clock)
        if (body.expiryDate != null && body.expiryDate.isBefore(LocalDate.now(clock))) {
            throw ApiException.badRequest("EXPIRED", "The expiry date has already passed")
        }
        val r = receipts.save(
            StockReceipt(
                shopId, p.id!!, p.name, body.quantity!!, body.batchNo.clean(), body.expiryDate, body.supplier.clean(), body.note.clean(),
                createdBy = caller.userId, createdAt = now,
            ),
        )
        audit.record(caller, "RECEIPT_CREATE", "StockReceipt", r.id, shopId, "${p.name} ×${r.quantity}")
        return r.view()
    }

    /** Checked and correct: the quantity goes into stock (inventory history: Product add). */
    @Transactional
    fun verify(caller: Caller, shopId: Long, id: Long, applyApproved: Boolean = false): ReceiptView = decideReceipt(caller, shopId, id, "RECEIPT_VERIFY", applyApproved) { r, p ->
        r.status = ReceiptStatus.VERIFIED
        catalog.move(
            "receipt:${r.id}:verify", shopId, HistoryReason.PRODUCT_ADD, listOfNotNull("Receipt #${r.id}", r.batchNo?.let { "batch $it" }).joinToString(", "),
            listOf(com.healthplus.shop.catalog.StockLine(p!!.id!!, delta = r.quantity)),
        )
    }

    @Transactional
    fun reject(caller: Caller, shopId: Long, id: Long, reason: String?, applyApproved: Boolean = false): ReceiptView = decideReceipt(caller, shopId, id, "RECEIPT_REJECT", applyApproved, ReasonBody(reason)) { r, _ ->
        r.status = ReceiptStatus.REJECTED
        r.rejectReason = reason.clean() ?: throw ApiException.badRequest("VALIDATION_FAILED", "Enter why the goods are rejected")
    }

    private fun decideReceipt(caller: Caller, shopId: Long, id: Long, action: String, applyApproved: Boolean = false, payload: Any? = null, block: (StockReceipt, Product?) -> Unit): ReceiptView {
        val r = receipts.findByIdAndShopId(id, shopId) ?: throw ApiException.notFound("Receipt")
        if (r.status != ReceiptStatus.PENDING) throw ApiException.conflict("ALREADY_DECIDED", "This receipt has already been handled")
        val kind = runCatching { com.healthplus.shop.change.ChangeKind.valueOf(action) }.getOrNull()
        if (kind != null && changes.shouldQueue(applyApproved)) {
            val ack = changes.submit(caller, shopId, kind, "StockReceipt", id, "${r.productName} ×${r.quantity}", payload)
            return r.view().copy(review = ack.review)
        }
        val p = products.findByIdAndShopId(r.productId, shopId)?.takeIf { it.listingStatus != null }
        if (p == null && action == "RECEIPT_VERIFY") throw ApiException.conflict("LISTING_GONE", "The product is no longer listed; reject the receipt")
        block(r, p)
        r.decidedBy = caller.userId
        r.decidedAt = Instant.now(clock)
        audit.record(caller, action, "StockReceipt", r.id, shopId, "${r.productName} ×${r.quantity}")
        return r.view()
    }

    // ---- Return processing ----

    @Transactional(readOnly = true)
    fun returns(shopId: Long, status: ReturnStatus?, q: String?, page: Int, size: Int): PageResult<ReturnView> {
        val where: Where<OrderReturn> = { r, _, cb ->
            listOfNotNull(
                cb.equal(r.get<Long>("shopId"), shopId),
                status?.let { cb.equal(r.get<ReturnStatus>("status"), it) },
                q?.takeIf { it.isNotBlank() }?.let { cb.containsAny(r, it, "productName", "orderNo") },
            )
        }
        return queries.page(OrderReturn::class.java, where, listOf(SortBy("createdAt", false), SortBy("id", false)), pageRequest(page, size))
            .toResult { it.view() }
    }

    /** Back into stock (inventory history: Cancel). */
    @Transactional
    fun restock(caller: Caller, shopId: Long, id: Long, note: String?, applyApproved: Boolean = false): ReturnView = decideReturn(caller, shopId, id, "RETURN_RESTOCK", note, applyApproved) { r ->
        val p = r.productId?.let { products.findByIdAndShopId(it, shopId) }?.takeIf { it.listingStatus != null }
            ?: throw ApiException.conflict("LISTING_GONE", "The product is no longer listed; discard the return")
        catalog.move(
            "return:${r.id}:restock", shopId, HistoryReason.CANCEL, "Return of order ${r.orderNo}",
            listOf(com.healthplus.shop.catalog.StockLine(p.id!!, delta = r.quantity)),
        )
        r.status = ReturnStatus.RESTOCKED
    }

    /** Damaged or unsellable: stock does not change. */
    @Transactional
    fun discard(caller: Caller, shopId: Long, id: Long, note: String?, applyApproved: Boolean = false): ReturnView = decideReturn(caller, shopId, id, "RETURN_DISCARD", note, applyApproved) { r ->
        r.status = ReturnStatus.DISCARDED
    }

    private fun decideReturn(caller: Caller, shopId: Long, id: Long, action: String, note: String?, applyApproved: Boolean = false, block: (OrderReturn) -> Unit): ReturnView {
        val r = returns.findByIdAndShopId(id, shopId) ?: throw ApiException.notFound("Return")
        if (r.status != ReturnStatus.PENDING) throw ApiException.conflict("ALREADY_DECIDED", "This return has already been handled")
        val kind = runCatching { com.healthplus.shop.change.ChangeKind.valueOf(action) }.getOrNull()
        if (kind != null && changes.shouldQueue(applyApproved)) {
            val ack = changes.submit(caller, shopId, kind, "OrderReturn", id, "${r.orderNo} ${r.productName}", ReasonBody(note))
            return r.view().copy(review = ack.review)
        }
        block(r)
        r.note = note.clean()
        r.decidedBy = caller.userId
        r.decidedAt = Instant.now(clock)
        audit.record(caller, action, "OrderReturn", r.id, shopId, "${r.orderNo} ${r.productName} ×${r.quantity}")
        return r.view()
    }

    /**
     * Called by OrderService.cancel in the order's transaction. With "Manage returns" on, the order's products wait
     * in Return processing and true is returned; otherwise false (the caller puts them back into stock at once).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    fun holdReturns(o: Order, reason: String?, at: Instant): Boolean = holdReturnLines(o, o.items.map { it to it.quantity }, reason, at)

    /** Like [holdReturns] for some products of the order (taken back after delivery). */
    @Transactional(propagation = Propagation.MANDATORY)
    fun holdReturnLines(o: Order, lines: List<Pair<com.healthplus.shop.domain.OrderItem, Int>>, reason: String?, at: Instant): Boolean {
        if (!management.findById(o.shopId).map { it.returnsManaged }.orElse(false)) return false
        returns.saveAll(lines.map { (item, q) -> OrderReturn(o.shopId, o.id!!, o.orderNo, item.productId, item.productName, q, reason.clean(), createdAt = at) })
        return true
    }

    private fun String?.clean(): String? = this?.trim()?.ifEmpty { null }
}

fun StockReceipt.view() = ReceiptView(id!!, productId, productName, quantity, batchNo, expiryDate, supplier, note, status, rejectReason, createdAt, decidedAt)

fun OrderReturn.view() = ReturnView(id!!, orderId, orderNo, productId, productName, quantity, reason, status, note, createdAt, decidedAt)
