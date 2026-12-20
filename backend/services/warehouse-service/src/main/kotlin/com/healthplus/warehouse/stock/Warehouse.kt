package com.healthplus.warehouse.stock

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.kit.Caller
import com.healthplus.kit.Queries
import com.healthplus.kit.SortBy
import com.healthplus.kit.Where
import com.healthplus.kit.containsAny
import com.healthplus.kit.pageRequest
import com.healthplus.kit.toResult
import com.healthplus.warehouse.clients.ChangeGate
import com.healthplus.warehouse.clients.Products
import com.healthplus.warehouse.clients.Shops
import com.healthplus.warehouse.clients.StockLine
import com.healthplus.warehouse.domain.ConsignorRepository
import com.healthplus.warehouse.domain.HistoryReason
import com.healthplus.warehouse.domain.MessageReview
import com.healthplus.warehouse.domain.OrderReturn
import com.healthplus.warehouse.domain.OrderReturnRepository
import com.healthplus.warehouse.domain.ProductKind
import com.healthplus.warehouse.domain.ReceiptStatus
import com.healthplus.warehouse.domain.ReturnStatus
import com.healthplus.warehouse.domain.StockReceipt
import com.healthplus.warehouse.domain.StockReceiptRepository
import com.healthplus.warehouse.outbox.Outbox
import org.springframework.stereotype.Service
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
    val review: MessageReview? = null,
)

data class ReturnView(
    val id: Long, val orderId: Long, val orderNo: String, val productId: Long?, val productName: String, val quantity: Int, val reason: String?,
    val status: ReturnStatus, val note: String?, val createdAt: Instant, val decidedAt: Instant?,
    val review: MessageReview? = null,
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
 * Warehouse (sidebar → Warehouse): the stock of every listing (products-service's), goods received waiting for
 * Product verification and, when the shop manages returns (Management Information → Manage returns), canceled
 * orders' products waiting for Return processing. Verified receipts and restocked returns go into stock through
 * products-service, with an inventory history row.
 */
@Service
class WarehouseService(
    private val receipts: StockReceiptRepository,
    private val returns: OrderReturnRepository,
    private val consignors: ConsignorRepository,
    private val products: Products,
    private val shops: Shops,
    private val changes: ChangeGate,
    private val queries: Queries,
    private val outbox: Outbox,
    private val clock: Clock,
) {
    @Transactional(readOnly = true)
    fun summary(shopId: Long, low: Int): StorageSummaryView {
        val s = products.summary(shopId, low)
        return StorageSummaryView(
            s.products, s.units, s.low, s.out, low,
            receipts.countByShopIdAndStatus(shopId, ReceiptStatus.PENDING), returns.countByShopIdAndStatus(shopId, ReturnStatus.PENDING),
            shops.returnsManaged(shopId),
        )
    }

    /** Listings by stock, fewest first (out of stock, then low), so what needs attention comes first. */
    @Transactional(readOnly = true)
    fun items(shopId: Long, filter: StockFilter, low: Int, q: String?, page: Int, size: Int): PageResult<StockItemView> {
        val result = products.items(shopId, filter.name, low, q, page, size)
        val names = consignors.findAllById(result.items.mapNotNull { it.consignorId }.distinct()).associate { it.id to it.name }
        return PageResult(
            result.items.map {
                StockItemView(it.id, it.productNo, it.inventoryId, it.name, it.kind, it.imageUrl, it.stock, it.price, it.consignorId,
                    it.consignorId?.let(names::get), it.updatedAt)
            },
            result.total, result.page, result.size,
        )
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
        if (body.expiryDate != null && body.expiryDate.isBefore(LocalDate.now(clock))) {
            throw ApiException.badRequest("EXPIRED", "The expiry date has already passed")
        }
        val p = products.listing(shopId, body.productId!!)
        val r = receipts.save(
            StockReceipt(
                shopId, p.id, p.name, body.quantity!!, body.batchNo.clean(), body.expiryDate, body.supplier.clean(), body.note.clean(),
                createdBy = caller.userId, createdAt = Instant.now(clock),
            ),
        )
        outbox.audit(caller, "RECEIPT_CREATE", "StockReceipt", r.id, shopId, "${p.name} ×${r.quantity}")
        return r.view()
    }

    /** Checked and correct: the quantity goes into stock (inventory history: Product add). */
    @Transactional
    fun verify(caller: Caller, shopId: Long, id: Long, applyApproved: Boolean = false): ReceiptView = decideReceipt(caller, shopId, id, "RECEIPT_VERIFY", applyApproved) { r ->
        val p = products.byIds(listOf(r.productId))[r.productId]?.takeIf { it.shopId == shopId && it.listed }
            ?: throw ApiException.conflict("LISTING_GONE", "The product is no longer listed; reject the receipt")
        r.status = ReceiptStatus.VERIFIED
        products.move(
            "receipt:${r.id}:verify", shopId, HistoryReason.PRODUCT_ADD, listOfNotNull("Receipt #${r.id}", r.batchNo?.let { "batch $it" }).joinToString(", "),
            listOf(StockLine(p.id, delta = r.quantity)),
        )
    }

    @Transactional
    fun reject(caller: Caller, shopId: Long, id: Long, reason: String?, applyApproved: Boolean = false): ReceiptView {
        if (reason.clean() == null) throw ApiException.badRequest("VALIDATION_FAILED", "Enter why the goods are rejected")
        return decideReceipt(caller, shopId, id, "RECEIPT_REJECT", applyApproved, ReasonBody(reason)) { r ->
            r.status = ReceiptStatus.REJECTED
            r.rejectReason = reason.clean()
        }
    }

    private fun decideReceipt(
        caller: Caller, shopId: Long, id: Long, action: String, applyApproved: Boolean, payload: Any? = null, block: (StockReceipt) -> Unit,
    ): ReceiptView {
        val r = receipts.findByIdAndShopId(id, shopId) ?: throw ApiException.notFound("Receipt")
        if (r.status != ReceiptStatus.PENDING) throw ApiException.conflict("ALREADY_DECIDED", "This receipt has already been handled")
        if (changes.shouldQueue(applyApproved)) {
            return r.view().copy(review = changes.submit(caller, shopId, action, "StockReceipt", id, "${r.productName} ×${r.quantity}", payload))
        }
        block(r)
        r.decidedBy = caller.userId
        r.decidedAt = Instant.now(clock)
        outbox.audit(caller, action, "StockReceipt", r.id, shopId, "${r.productName} ×${r.quantity}")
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
        val p = r.productId?.let { products.byIds(listOf(it))[it] }?.takeIf { it.shopId == shopId && it.listed }
            ?: throw ApiException.conflict("LISTING_GONE", "The product is no longer listed; discard the return")
        products.move("return:${r.id}:restock", shopId, HistoryReason.CANCEL, "Return of order ${r.orderNo}", listOf(StockLine(p.id, delta = r.quantity)))
        r.status = ReturnStatus.RESTOCKED
    }

    /** Damaged or unsellable: stock does not change. */
    @Transactional
    fun discard(caller: Caller, shopId: Long, id: Long, note: String?, applyApproved: Boolean = false): ReturnView = decideReturn(caller, shopId, id, "RETURN_DISCARD", note, applyApproved) { r ->
        r.status = ReturnStatus.DISCARDED
    }

    private fun decideReturn(caller: Caller, shopId: Long, id: Long, action: String, note: String?, applyApproved: Boolean, block: (OrderReturn) -> Unit): ReturnView {
        val r = returns.findByIdAndShopId(id, shopId) ?: throw ApiException.notFound("Return")
        if (r.status != ReturnStatus.PENDING) throw ApiException.conflict("ALREADY_DECIDED", "This return has already been handled")
        if (changes.shouldQueue(applyApproved)) {
            return r.view().copy(review = changes.submit(caller, shopId, action, "OrderReturn", id, "${r.orderNo} ${r.productName}", ReasonBody(note)))
        }
        block(r)
        r.note = note.clean()
        r.decidedBy = caller.userId
        r.decidedAt = Instant.now(clock)
        outbox.audit(caller, action, "OrderReturn", r.id, shopId, "${r.orderNo} ${r.productName} ×${r.quantity}")
        return r.view()
    }

    /**
     * A canceled order, or products taken back after delivery ([lines]: order item id → quantity), of a shop that
     * manages returns (order-service checked "Manage returns"): the products wait in Return processing.
     */
    fun holdReturnLines(o: com.healthplus.warehouse.consign.OrderFacts, lines: Map<Long, Int>, reason: String?, at: Instant) {
        val byId = o.items.associateBy { it.id }
        returns.saveAll(lines.mapNotNull { (itemId, q) -> byId[itemId]?.let { item -> OrderReturn(o.shopId, o.id, o.orderNo, item.productId, item.productName, q, reason.clean(), createdAt = at) } })
    }

    private fun String?.clean(): String? = this?.trim()?.ifEmpty { null }
}

fun StockReceipt.view() = ReceiptView(id!!, productId, productName, quantity, batchNo, expiryDate, supplier, note, status, rejectReason, createdAt, decidedAt)

fun OrderReturn.view() = ReturnView(id!!, orderId, orderNo, productId, productName, quantity, reason, status, note, createdAt, decidedAt)
