package com.healthplus.shop.order

import com.healthplus.common.api.PageResult
import com.healthplus.shop.change.queued
import com.healthplus.common.error.ApiException
import com.healthplus.shop.domain.HistoryReason
import com.healthplus.shop.domain.ManagementInfoRepository
import com.healthplus.shop.domain.Order
import com.healthplus.shop.domain.OrderBadge
import com.healthplus.shop.domain.OrderEvent
import com.healthplus.shop.domain.OrderEventType
import com.healthplus.shop.domain.OrderRepository
import com.healthplus.shop.domain.OrderStatus
import com.healthplus.shop.domain.ProductRepository
import com.healthplus.shop.domain.ShopRepository
import com.healthplus.shop.domain.StaffRepository
import com.healthplus.shop.notify.Notifier
import com.healthplus.shop.product.ListingService
import com.healthplus.shop.staff.StaffMemberships
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import com.healthplus.shop.support.Queries
import com.healthplus.shop.support.SortBy
import com.healthplus.shop.support.Where
import com.healthplus.shop.support.containsAny
import com.healthplus.shop.support.pageRequest
import com.healthplus.shop.support.toResult
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Id
import javax.persistence.Table
import javax.persistence.criteria.Predicate
import javax.validation.Valid
import javax.validation.constraints.DecimalMin
import javax.validation.constraints.Digits
import javax.validation.constraints.Min
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Size

// ---- Entity ----

/** Products of a delivered order taken back, with the refund. [held]: the goods wait in the Warehouse's Return processing. */
@Entity
@Table(name = "order_refunds")
class OrderRefund(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "order_id") val orderId: Long,
    @Column(name = "order_no") val orderNo: String,
    /** "Vitamin C ×2, Fish oil ×1" */
    val items: String,
    val quantity: Int,
    val amount: BigDecimal,
    val reason: String,
    val held: Boolean,
    @Column(name = "created_by") val createdBy: String?,
    @Column(name = "created_at") val createdAt: Instant,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

interface OrderRefundRepository : JpaRepository<OrderRefund, Long>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<OrderRefund>

// ---- Views and requests ----

data class ProcessingSummaryView(
    val toPrint: Long,
    val toPack: Long,
    /** Groups of open orders to one phone and address that could go together (not yet one shipment). */
    val toShipTogether: Long,
    val returnable: Long,
    val packingRequired: Boolean,
    /** For the printed document's header. */
    val shopName: String = "",
    val shopPhone: String? = null,
    val shopAddress: String? = null,
    /** Shoppers' return requests waiting for the shop. */
    val returnRequests: Long = 0,
)

enum class PrintFilter { NOT_PRINTED, PRINTED }

enum class PackFilter { TO_PACK, PACKED }

/** Orders that could go together (no [shipmentNo]) or already do. */
data class ShipmentGroupView(val shipmentNo: String?, val orders: List<OrderView>)

data class RefundView(
    val id: Long, val orderId: Long, val orderNo: String, val items: String, val quantity: Int, val amount: BigDecimal,
    val reason: String, val held: Boolean, val createdBy: String?, val createdAt: Instant,
)

data class IdsRequest(@field:Size(min = 1, max = 100) val ids: List<Long>)

data class PrintStatusRequest(@field:Size(min = 1, max = 100) val ids: List<Long>, val printed: Boolean)

data class ReturnLine(@field:NotNull val itemId: Long?, @field:NotNull @field:Min(1) val quantity: Int?)

data class ReturnRequest(
    @field:Size(min = 1, max = 50) @field:Valid val lines: List<ReturnLine>,
    @field:NotNull @field:DecimalMin("0.00") @field:Digits(integer = 10, fraction = 2) val refund: BigDecimal?,
    @field:NotBlank @field:Size(max = 500) val reason: String,
)

/**
 * Order processing: print documents (and the printed mark), packing, shipping orders together, returns after
 * delivery and the CSV download. Each change writes the order's history and the audit log.
 */
@Service
class OrderProcessingService(
    private val orders: OrderRepository,
    private val orderService: OrderService,
    private val refunds: OrderRefundRepository,
    private val products: ProductRepository,
    private val listings: ListingService,
    private val warehouse: com.healthplus.shop.warehouse.WarehouseService,
    private val consignment: com.healthplus.shop.consign.ConsignmentService,
    private val management: ManagementInfoRepository,
    private val memberships: StaffMemberships,
    private val staff: StaffRepository,
    private val shops: ShopRepository,
    private val notifier: Notifier,
    private val queries: Queries,
    private val audit: Auditor,
    private val clock: Clock,
    private val returnRequests: ReturnRequestRepository,
    @org.springframework.context.annotation.Lazy private val changes: com.healthplus.shop.change.ChangeRequestService,
) {
    // ---- Lists ----

    @Transactional(readOnly = true)
    fun summary(shopId: Long): ProcessingSummaryView {
        val shop = shops.findById(shopId).orElse(null)
        return ProcessingSummaryView(
        queries.count(Order::class.java) { r, q, cb -> toPrint(shopId)(r, q, cb) + cb.isNull(r.get<Instant>("printedAt")) },
        queries.count(Order::class.java) { r, q, cb -> toPack(shopId)(r, q, cb) + cb.isNull(r.get<Instant>("packedAt")) },
        candidateGroups(shopId).count { it.shipmentNo == null }.toLong(),
        queries.count(Order::class.java, returnable(shopId)),
        management.findById(shopId).map { it.packingRequired }.orElse(false),
        shop?.name.orEmpty(), shop?.phone, shop?.address,
        returnRequests = returnRequests.countByShopIdAndStatus(shopId, ReturnRequestStatus.PENDING),
    )
    }

    /** Accepted and on-the-way orders, by printed mark; oldest delivery time first (what goes out next). */
    @Transactional(readOnly = true)
    fun printQueue(shopId: Long, filter: PrintFilter, q: String?, page: Int, size: Int): PageResult<OrderView> {
        val where: Where<Order> = { r, cq, cb ->
            toPrint(shopId)(r, cq, cb) + searched(q)(r, cq, cb) +
                if (filter == PrintFilter.PRINTED) cb.isNotNull(r.get<Instant>("printedAt")) else cb.isNull(r.get<Instant>("printedAt"))
        }
        return withItems(where, listOf(SortBy("deliveryRequestAt", true), SortBy("id", true)), page, size)
    }

    /** Accepted orders (not yet out for delivery), to pack or packed. */
    @Transactional(readOnly = true)
    fun packQueue(shopId: Long, filter: PackFilter, q: String?, page: Int, size: Int): PageResult<OrderView> {
        val where: Where<Order> = { r, cq, cb ->
            toPack(shopId)(r, cq, cb) + searched(q)(r, cq, cb) +
                if (filter == PackFilter.PACKED) cb.isNotNull(r.get<Instant>("packedAt")) else cb.isNull(r.get<Instant>("packedAt"))
        }
        return withItems(where, listOf(SortBy("deliveryRequestAt", true), SortBy("id", true)), page, size)
    }

    /** Delivered orders with something left to take back; newest delivery first. */
    @Transactional(readOnly = true)
    fun returnable(shopId: Long, q: String?, page: Int, size: Int, requested: Boolean = false): PageResult<OrderView> {
        val where: Where<Order> = { r, cq, cb ->
            val extra = if (!requested) emptyList() else {
                // Only orders with a shopper's return request waiting.
                val sub = cq.subquery(Long::class.javaObjectType)
                val rr = sub.from(ReturnRequestRow::class.java)
                sub.select(rr.get("orderId")).where(cb.equal(rr.get<Long>("shopId"), shopId), cb.equal(rr.get<ReturnRequestStatus>("status"), ReturnRequestStatus.PENDING))
                listOf(r.get<Long>("id").`in`(sub))
            }
            returnable(shopId)(r, cq, cb) + searched(q)(r, cq, cb) + extra
        }
        val found = withItems(where, listOf(SortBy("arrivedAt", false), SortBy("id", false)), page, size)
        val pending = if (found.items().isEmpty()) emptyMap()
            else returnRequests.findByOrderIdInAndStatus(found.items().map { it.id }, ReturnRequestStatus.PENDING).associateBy { it.orderId }
        return PageResult(found.items().map { o -> pending[o.id]?.let { o.copy(returnRequest = it.view()) } ?: o }, found.total(), found.page(), found.size())
    }

    @Transactional(readOnly = true)
    fun refundList(shopId: Long, q: String?, page: Int, size: Int): PageResult<RefundView> {
        val where: Where<OrderRefund> = { r, _, cb ->
            listOfNotNull(cb.equal(r.get<Long>("shopId"), shopId), q?.takeIf { it.isNotBlank() }?.let { cb.containsAny(r, it, "orderNo", "items") })
        }
        return queries.page(OrderRefund::class.java, where, listOf(SortBy("createdAt", false), SortBy("id", false)), pageRequest(page, size))
            .toResult { it.view() }
    }

    /**
     * Ship together: open orders (not yet out for delivery) grouped by phone and address; groups of two or more,
     * and the shipments already made. At most [MAX_OPEN] open orders are looked at.
     */
    @Transactional(readOnly = true)
    fun candidateGroups(shopId: Long): List<ShipmentGroupView> {
        val open = queries.page(Order::class.java, openForShipment(shopId), listOf(SortBy("createdAt", true), SortBy("id", true)), pageRequest(1, MAX_OPEN)).content
        if (open.isEmpty()) return emptyList()
        val full = orders.findWithItems(open.map { it.id!! }).associateBy { it.id }
        val all = open.map { full[it.id] ?: it }
        val made = all.filter { it.shipmentNo != null }.groupBy { it.shipmentNo!! }
            .filterValues { it.size > 1 }
            .map { (no, list) -> ShipmentGroupView(no, list.map { it.view(withHistory = false) }) }
        val loose = all.filter { it.shipmentNo == null || made.none { m -> m.shipmentNo == it.shipmentNo } }
            .groupBy { OrderService.shipKey(it.contactPhone, it.address, it.building) + "|" + it.deliveryMethod }
            .values.filter { it.size > 1 }
            .map { list -> ShipmentGroupView(null, list.map { it.view(withHistory = false) }) }
        return made + loose
    }

    // ---- Print ----

    /** The documents were sent to the printer: printed now, one more print each. Returns the orders with their products. */
    @Transactional
    fun markPrinted(caller: Caller, shopId: Long, ids: List<Long>, applyApproved: Boolean = false): List<OrderView> {
        if (changes.shouldQueue(applyApproved) && ids.isNotEmpty()) {
            val ack = changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.ORDER_PRINT, "Order", ids.first(), "Print ${ids.size} orders", IdsRequest(ids))
            return load(shopId, ids).map { it.view(withHistory = false).queued(ack) }
        }
        val now = Instant.now(clock)
        return load(shopId, ids).map { o ->
            if (o.status == OrderStatus.CANCELED) conflict("Order ${o.orderNo} is canceled")
            o.printedAt = now
            o.printCount += 1
            o.updatedAt = now
            o.events += OrderEvent(OrderEventType.PRINTED, if (o.printCount > 1) "Print ${o.printCount}" else null, now)
            audit.record(caller, "ORDER_PRINT", "Order", o.id, shopId, "print ${o.printCount}")
            o.view(withHistory = false)
        }
    }

    /** Sets or clears the printed mark by hand (a document lost, or printed elsewhere). */
    @Transactional
    fun setPrintStatus(caller: Caller, shopId: Long, ids: List<Long>, printed: Boolean, applyApproved: Boolean = false): List<OrderView> {
        if (changes.shouldQueue(applyApproved) && ids.isNotEmpty()) {
            val ack = changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.ORDER_PRINT, "Order", ids.first(), if (printed) "Mark printed" else "Mark not printed", PrintStatusRequest(ids, printed))
            return load(shopId, ids).map { it.view(withHistory = false).queued(ack) }
        }
        val now = Instant.now(clock)
        return load(shopId, ids).map { o ->
            if (printed && o.printedAt == null) {
                o.printedAt = now
                o.events += OrderEvent(OrderEventType.PRINTED, "Marked printed", now)
            } else if (!printed && o.printedAt != null) {
                o.printedAt = null
                o.events += OrderEvent(OrderEventType.PRINTED, "Marked not printed", now)
            }
            o.updatedAt = now
            audit.record(caller, "ORDER_PRINT_STATUS", "Order", o.id, shopId, if (printed) "printed" else "not printed")
            o.view(withHistory = false)
        }
    }

    // ---- Packing ----

    @Transactional
    fun pack(caller: Caller, shopId: Long, id: Long, applyApproved: Boolean = false): OrderView {
        val o = orderService.order(shopId, id)
        if (o.status != OrderStatus.ACCEPTED) conflict("Only accepted orders that are not out for delivery can be packed")
        if (o.packedAt != null) conflict("The order is already packed")
        if (changes.shouldQueue(applyApproved)) {
            return o.view(withHistory = true).queued(changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.ORDER_PACK, "Order", id, o.orderNo, null))
        }
        val now = Instant.now(clock)
        o.packedAt = now
        o.packedBy = actorName(caller, shopId)
        o.updatedAt = now
        o.events += OrderEvent(OrderEventType.PACKED, o.packedBy, now)
        audit.record(caller, "ORDER_PACK", "Order", id, shopId, null)
        return o.view(withHistory = true)
    }

    @Transactional
    fun unpack(caller: Caller, shopId: Long, id: Long, applyApproved: Boolean = false): OrderView {
        val o = orderService.order(shopId, id)
        if (o.packedAt == null) conflict("The order is not packed")
        if (o.status != OrderStatus.ACCEPTED) conflict("The order is already out for delivery")
        if (changes.shouldQueue(applyApproved)) {
            return o.view(withHistory = true).queued(changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.ORDER_UNPACK, "Order", id, o.orderNo, null))
        }
        val now = Instant.now(clock)
        o.packedAt = null
        o.packedBy = null
        o.updatedAt = now
        o.events += OrderEvent(OrderEventType.PACKED, "Unpacked", now)
        audit.record(caller, "ORDER_UNPACK", "Order", id, shopId, null)
        return o.view(withHistory = true)
    }

    // ---- Ship together ----

    /**
     * The orders go together: same phone, address and delivery method, none out for delivery or canceled. Joins the
     * shipment one of them is already in, else starts one numbered after the oldest order.
     */
    @Transactional
    fun shipTogether(caller: Caller, shopId: Long, ids: List<Long>, applyApproved: Boolean = false): ShipmentGroupView {
        val list = load(shopId, ids.distinct())
        if (list.size < 2) throw ApiException.badRequest("VALIDATION_FAILED", "ids: choose at least two orders")
        if (changes.shouldQueue(applyApproved)) {
            val ack = changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.ORDER_SHIP, "Order", list.first().id, "Ship ${list.size} together", IdsRequest(ids.distinct()))
            return ShipmentGroupView(null, list.map { it.view(withHistory = false).queued(ack) })
        }
        list.firstOrNull { it.status !in OPEN_STATUSES }?.let { conflict("Order ${it.orderNo} is out for delivery or canceled") }
        val keys = list.map { OrderService.shipKey(it.contactPhone, it.address, it.building) + "|" + it.deliveryMethod }.toSet()
        if (keys.size > 1) throw ApiException.conflict("NOT_SAME_ADDRESS", "The orders go to different addresses, phones or delivery methods")
        val existing = list.mapNotNull { it.shipmentNo }.toSet()
        if (existing.size > 1) throw ApiException.conflict("OTHER_SHIPMENT", "Some orders are already in another shipment")
        val now = Instant.now(clock)
        val no = existing.singleOrNull() ?: ("S" + list.minByOrNull { it.createdAt }!!.orderNo)
        val all = (list + orders.findByShopIdAndShipmentNo(shopId, no)).distinctBy { it.id }.filter { it.status != OrderStatus.CANCELED }
        list.filter { it.shipmentNo == null }.forEach { o ->
            o.shipmentNo = no
            o.updatedAt = now
            o.events += OrderEvent(OrderEventType.SHIPMENT, "Shipment $no: " + all.filter { it !== o }.joinToString(", ") { it.orderNo }, now)
            audit.record(caller, "ORDER_SHIP_TOGETHER", "Order", o.id, shopId, no)
        }
        return ShipmentGroupView(no, all.sortedBy { it.createdAt }.map { it.view(withHistory = false) })
    }

    @Transactional
    fun leaveShipment(caller: Caller, shopId: Long, id: Long, applyApproved: Boolean = false): OrderView {
        val o = orderService.order(shopId, id)
        if (o.shipmentNo == null) conflict("The order is not in a shipment")
        if (o.status !in OPEN_STATUSES) conflict("The order is already out for delivery")
        if (changes.shouldQueue(applyApproved)) {
            return o.view(withHistory = true).queued(changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.ORDER_LEAVE_SHIPMENT, "Order", id, o.orderNo, null))
        }
        val now = Instant.now(clock)
        orderService.leaveShipment(o, now)
        o.updatedAt = now
        audit.record(caller, "ORDER_LEAVE_SHIPMENT", "Order", id, shopId, null)
        return o.view(withHistory = true)
    }

    // ---- Returns ----

    /**
     * Products of a delivered order taken back: each line at most what is left of it; the refund at most their price.
     * The goods go back into stock (inventory history: Cancel), or wait in Return processing when the shop manages
     * returns; a consignor gives back what the sale owed them; the buyer is told.
     */
    @Transactional
    fun returnItems(caller: Caller, shopId: Long, id: Long, req: ReturnRequest, applyApproved: Boolean = false): OrderView {
        val o = orderService.order(shopId, id)
        if (o.arrivedAt == null || o.status == OrderStatus.CANCELED) conflict("Only delivered orders can take returns")
        if (changes.shouldQueue(applyApproved)) {
            return o.view(withHistory = true).queued(changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.ORDER_RETURN, "Order", id, o.orderNo, req))
        }
        val byId = o.items.associateBy { it.id }
        val lines = req.lines.groupBy { it.itemId!! }.mapValues { (_, v) -> v.sumOf { it.quantity!! } }
        lines.forEach { (itemId, q) ->
            val item = byId[itemId] ?: throw ApiException.badRequest("UNKNOWN_ITEM", "Item $itemId is not part of this order")
            if (q > item.quantity - item.returnedQuantity) {
                throw ApiException.conflict("TOO_MANY_RETURNED", "Only ${item.quantity - item.returnedQuantity} of ${item.productName} can be returned")
            }
        }
        val worth = lines.entries.fold(BigDecimal.ZERO) { a, (itemId, q) -> a + byId.getValue(itemId).unitPrice.multiply(BigDecimal(q)) }
            .setScale(2, RoundingMode.HALF_UP)
        val refund = req.refund!!.setScale(2, RoundingMode.HALF_UP)
        if (refund > worth) throw ApiException.badRequest("REFUND_TOO_HIGH", "The refund is more than the returned products' price ($worth)")
        val now = Instant.now(clock)
        val reason = req.reason.trim()
        val picked = lines.map { (itemId, q) -> byId.getValue(itemId) to q }
        picked.forEach { (item, q) -> item.returnedQuantity += q }
        o.refundedAmount = o.refundedAmount + refund
        o.badgeSet = o.badgeSet - OrderBadge.RETURN_REQUEST
        o.updatedAt = now
        // Taking products back answers the shopper's waiting request (approved).
        returnRequests.findFirstByOrderIdAndStatus(id, ReturnRequestStatus.PENDING)?.let {
            it.status = ReturnRequestStatus.APPROVED
            it.decidedAt = now
            it.decidedBy = actorName(caller, shopId)
        }
        val summary = picked.joinToString(", ") { (item, q) -> "${item.productName} ×$q" }
        o.events += OrderEvent(OrderEventType.RETURNED, "$summary; refund ¥$refund: $reason".take(500), now)
        val held = warehouse.holdReturnLines(o, picked, reason, now)
        if (!held) restock(o, picked)
        consignment.recordReturn(o, lines, now)
        refunds.save(OrderRefund(shopId, o.id!!, o.orderNo, summary.take(1000), lines.values.sum(), refund, reason, held, actorName(caller, shopId), now))
        audit.record(caller, "ORDER_RETURN", "Order", id, shopId, "${lines.values.sum()} items, refund $refund")
        o.buyerUserId?.let { buyer ->
            notifier.toUser(buyer, "ORDER_RETURNED", mapOf("shop" to shops.findById(shopId).orElse(null)?.name, "orderNo" to o.orderNo, "amount" to refund.toPlainString()), o.id)
        }
        return o.view(withHistory = true)
    }

    /** Says no to the shopper's waiting return request, with a [RejectReturnRequest.note] they see. */
    @Transactional
    fun rejectReturn(caller: Caller, shopId: Long, id: Long, req: RejectReturnRequest, applyApproved: Boolean = false): OrderView {
        val o = orderService.order(shopId, id)
        val row = returnRequests.findFirstByOrderIdAndStatus(id, ReturnRequestStatus.PENDING) ?: throw ApiException.notFound("Return request")
        if (changes.shouldQueue(applyApproved)) {
            return o.view(withHistory = true).queued(changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.ORDER_REJECT_RETURN, "Order", id, o.orderNo, req))
        }
        val now = Instant.now(clock)
        val note = req.note.trim()
        row.status = ReturnRequestStatus.REJECTED
        row.shopNote = note
        row.decidedAt = now
        row.decidedBy = actorName(caller, shopId)
        o.badgeSet = o.badgeSet - OrderBadge.RETURN_REQUEST
        o.events += OrderEvent(OrderEventType.RETURN_REJECTED, note.take(500), now)
        o.updatedAt = now
        audit.record(caller, "ORDER_RETURN_REJECT", "Order", id, shopId, note.take(200))
        notifier.toUser(row.userId, "RETURN_REJECTED", mapOf("shop" to shops.findById(shopId).orElse(null)?.name, "orderNo" to o.orderNo, "note" to note), id)
        return o.view(withHistory = true)
    }

    // ---- Download ----

    /** Orders created in [from]..[to] (shop's days in [zone]) as CSV, at most [MAX_EXPORT] rows; UTF-8 with BOM for Excel. */
    @Transactional(readOnly = true)
    fun export(shopId: Long, from: LocalDate, to: LocalDate, zone: ZoneId, status: OrderStatus?): ByteArray {
        if (to.isBefore(from)) throw ApiException.badRequest("END_BEFORE_START", "to must not be before from")
        if (from.plusDays(366).isBefore(to)) throw ApiException.badRequest("TOO_LONG", "At most one year at a time")
        val start = from.atStartOfDay(zone).toInstant()
        val end = to.plusDays(1).atStartOfDay(zone).toInstant()
        val where: Where<Order> = { r, _, cb ->
            listOfNotNull(
                cb.equal(r.get<Long>("shopId"), shopId), cb.greaterThanOrEqualTo(r.get("createdAt"), start), cb.lessThan(r.get("createdAt"), end),
                status?.let { cb.equal(r.get<OrderStatus>("status"), it) },
            )
        }
        val ids = queries.page(Order::class.java, where, listOf(SortBy("createdAt", true), SortBy("id", true)), pageRequest(1, MAX_EXPORT)).content.map { it.id!! }
        val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(zone)
        fun t(i: Instant?) = i?.let(time::format).orEmpty()
        val out = StringBuilder("﻿")
        out.append(HEADER.joinToString(",") { csv(it) }).append("\r\n")
        ids.chunked(200).forEach { chunk ->
            orders.findWithItems(chunk).sortedBy { it.createdAt }.forEach { o ->
                val row = listOf(
                    o.orderNo, t(o.createdAt), o.status.name, o.clientName, o.contactName, o.contactPhone, listOfNotNull(o.address, o.building).joinToString(" "),
                    o.paymentMethod.name, if (o.paid) "Y" else "N", o.deliveryMethod.name,
                    o.items.joinToString("; ") { "${it.productName} ×${it.quantity}" }, o.itemCount.toString(),
                    o.salesPrice.toPlainString(), o.deliveryFee.toPlainString(), o.total.toPlainString(),
                    t(o.acceptedAt), t(o.arrivedAt), t(o.canceledAt), t(o.printedAt), t(o.packedAt), o.shipmentNo.orEmpty(), o.refundedAmount.toPlainString(),
                )
                out.append(row.joinToString(",") { csv(it) }).append("\r\n")
            }
        }
        return out.toString().toByteArray(Charsets.UTF_8)
    }

    // ---- helpers ----

    private fun toPrint(shopId: Long): Where<Order> = { r, _, cb ->
        listOf(
            cb.equal(r.get<Long>("shopId"), shopId),
            cb.or(cb.equal(r.get<OrderStatus>("status"), OrderStatus.ACCEPTED),
                cb.and(cb.equal(r.get<OrderStatus>("status"), OrderStatus.PROGRESSING), cb.isNull(r.get<Instant>("arrivedAt")))),
        )
    }

    private fun toPack(shopId: Long): Where<Order> = { r, _, cb ->
        listOf(cb.equal(r.get<Long>("shopId"), shopId), cb.equal(r.get<OrderStatus>("status"), OrderStatus.ACCEPTED))
    }

    private fun openForShipment(shopId: Long): Where<Order> = { r, _, cb ->
        listOf(cb.equal(r.get<Long>("shopId"), shopId), r.get<OrderStatus>("status").`in`(OPEN_STATUSES))
    }

    private fun returnable(shopId: Long): Where<Order> = { r, cq, cb ->
        // EXISTS an item with something left to take back.
        val sub = cq.subquery(Long::class.javaObjectType)
        val so = sub.from(Order::class.java)
        val item = so.join<Order, com.healthplus.shop.domain.OrderItem>("items")
        sub.select(so.get("id")).where(
            cb.equal(so.get<Long>("id"), r.get<Long>("id")),
            cb.lessThan(item.get<Int>("returnedQuantity"), item.get<Int>("quantity")),
        )
        listOf(
            cb.equal(r.get<Long>("shopId"), shopId), cb.equal(r.get<OrderStatus>("status"), OrderStatus.PROGRESSING),
            cb.isNotNull(r.get<Instant>("arrivedAt")), cb.exists(sub),
        )
    }

    private fun searched(q: String?): Where<Order> = { r, _, cb ->
        listOfNotNull<Predicate>(q?.takeIf { it.isNotBlank() }?.let { cb.containsAny(r, it, "orderNo", "clientName", "contactName", "contactPhone") })
    }

    private fun withItems(where: Where<Order>, sort: List<SortBy>, page: Int, size: Int): PageResult<OrderView> {
        val result = queries.page(Order::class.java, where, sort, pageRequest(page, size))
        val full = if (result.content.isEmpty()) emptyMap() else orders.findWithItems(result.content.map { it.id!! }).associateBy { it.id }
        return result.toResult { (full[it.id] ?: it).view(withHistory = false) }
    }

    private fun load(shopId: Long, ids: List<Long>): List<Order> {
        val distinct = ids.distinct()
        val found = orders.findWithItems(distinct).filter { it.shopId == shopId }.associateBy { it.id }
        return distinct.map { found[it] ?: throw ApiException.notFound("Order") }
    }

    private fun restock(o: Order, lines: List<Pair<com.healthplus.shop.domain.OrderItem, Int>>) {
        val byId = products.findAllById(lines.mapNotNull { it.first.productId }.distinct()).associateBy { it.id }
        lines.forEach { (item, q) ->
            val p = byId[item.productId] ?: return@forEach
            if (p.listingStatus == null) return@forEach
            listings.changeStock(p, (p.stock ?: 0) + q, HistoryReason.CANCEL, "Return of order ${o.orderNo}")
        }
    }

    /** The staff member's name, or null for the shop owner. */
    private fun actorName(caller: Caller, shopId: Long): String? {
        val uid = caller.userId ?: return null
        val m = memberships.of(uid).firstOrNull { it.shopId == shopId } ?: return null
        return staff.findById(m.staffId).map { it.name }.orElse(null)
    }

    private fun conflict(message: String): Nothing = throw ApiException.conflict("INVALID_ORDER_STATE", message)

    private fun csv(v: String): String {
        // Quote every field; a leading = + - @ is prefixed so spreadsheets do not run it as a formula.
        val safe = if (v.isNotEmpty() && v[0] in "=+-@") "'$v" else v
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }

    private companion object {
        val OPEN_STATUSES = listOf(OrderStatus.NOT_PROCESSED, OrderStatus.PAID, OrderStatus.ACCEPTED)
        const val MAX_OPEN = 2000
        const val MAX_EXPORT = 10_000
        val HEADER = listOf(
            "Order No.", "Created", "Status", "Client", "Contact", "Phone", "Address", "Payment", "Paid", "Delivery", "Products", "Items",
            "Sales", "Delivery fee", "Total", "Accepted", "Arrived", "Canceled", "Printed", "Packed", "Shipment", "Refunded",
        )
    }
}

fun OrderRefund.view() = RefundView(id!!, orderId, orderNo, items, quantity, amount, reason, held, createdBy, createdAt)
