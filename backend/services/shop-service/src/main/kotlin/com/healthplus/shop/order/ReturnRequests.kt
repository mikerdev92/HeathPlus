package com.healthplus.shop.order

import com.healthplus.common.error.ApiException
import com.healthplus.shop.domain.Order
import com.healthplus.shop.domain.OrderBadge
import com.healthplus.shop.domain.OrderEvent
import com.healthplus.shop.domain.OrderEventType
import com.healthplus.shop.domain.OrderRepository
import com.healthplus.shop.domain.OrderStatus
import com.healthplus.shop.domain.ShopRepository
import com.healthplus.shop.notify.Notifier
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Id
import javax.persistence.Table
import javax.validation.Valid
import javax.validation.constraints.NotBlank
import javax.validation.constraints.Size

enum class ReturnRequestStatus { PENDING, APPROVED, REJECTED, WITHDRAWN }

/**
 * A shopper asking to send products of a delivered order back. The shop approves it by taking the products back
 * (Order processing → Returns, which refunds) or rejects it with a note.
 */
@Entity
@Table(name = "return_requests")
class ReturnRequestRow(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "order_id") val orderId: Long,
    @Column(name = "user_id") val userId: Long,
    /** "itemId:quantity,itemId:quantity" */
    val lines: String,
    /** "Vitamin C ×2, Fish oil ×1" */
    val items: String,
    val amount: BigDecimal,
    val reason: String,
    @Enumerated(EnumType.STRING) var status: ReturnRequestStatus,
    @Column(name = "created_at") val createdAt: Instant,
    @Column(name = "shop_note") var shopNote: String? = null,
    @Column(name = "decided_at") var decidedAt: Instant? = null,
    @Column(name = "decided_by") var decidedBy: String? = null,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    /** Order item id → quantity. */
    fun lineMap(): Map<Long, Int> = lines.split(',').filter { it.isNotBlank() }.associate { l ->
        val (id, q) = l.split(':')
        id.toLong() to q.toInt()
    }
}

interface ReturnRequestRepository : JpaRepository<ReturnRequestRow, Long> {
    fun findFirstByOrderIdOrderByCreatedAtDescIdDesc(orderId: Long): ReturnRequestRow?
    fun findByOrderIdInAndStatus(orderIds: Collection<Long>, status: ReturnRequestStatus): List<ReturnRequestRow>
    fun findFirstByOrderIdAndStatus(orderId: Long, status: ReturnRequestStatus): ReturnRequestRow?
    fun countByShopIdAndStatus(shopId: Long, status: ReturnRequestStatus): Long
}

data class ReturnRequestLineView(val itemId: Long, val quantity: Int)

data class ReturnRequestView(
    val id: Long, val status: ReturnRequestStatus, val items: String, val lines: List<ReturnRequestLineView>, val amount: BigDecimal,
    val reason: String, val createdAt: Instant, val shopNote: String?, val decidedAt: Instant?,
)

fun ReturnRequestRow.view() = ReturnRequestView(
    id!!, status, items, lineMap().map { (i, q) -> ReturnRequestLineView(i, q) }, amount, reason, createdAt, shopNote, decidedAt,
)

/** What the shopper sends: products and how many of each, and why. */
data class BuyerReturnRequest(
    @field:Size(min = 1, max = 50) @field:Valid val lines: List<ReturnLine>,
    @field:NotBlank @field:Size(max = 500) val reason: String,
)

data class RejectReturnRequest(@field:NotBlank @field:Size(max = 500) val note: String)

/** The shopper's side of return requests. */
@Service
class ReturnRequestService(
    private val orders: OrderRepository,
    private val requests: ReturnRequestRepository,
    private val shops: ShopRepository,
    private val notifier: Notifier,
    private val audit: Auditor,
    private val clock: Clock,
) {
    /** Delivered (and not canceled), within [WINDOW] of delivery, with something left to send back. */
    fun canRequest(o: Order, now: Instant): Boolean =
        o.status == OrderStatus.PROGRESSING && o.arrivedAt?.let { !now.isAfter(it.plus(WINDOW)) } == true &&
            o.items.any { it.returnedQuantity < it.quantity }

    @Transactional
    fun request(caller: Caller, orderId: Long, req: BuyerReturnRequest): ReturnRequestView {
        val userId = caller.requireUser()
        val o = mine(userId, orderId)
        val now = Instant.now(clock)
        if (!canRequest(o, now)) throw ApiException.conflict("RETURN_NOT_ALLOWED", "Returns can be asked for within ${WINDOW.toDays()} days of delivery")
        if (requests.findFirstByOrderIdAndStatus(orderId, ReturnRequestStatus.PENDING) != null) {
            throw ApiException.conflict("RETURN_PENDING", "A return request for this order is waiting for the shop")
        }
        val byId = o.items.associateBy { it.id }
        val lines = req.lines.groupBy { it.itemId!! }.mapValues { (_, v) -> v.sumOf { it.quantity!! } }
        lines.forEach { (itemId, q) ->
            val item = byId[itemId] ?: throw ApiException.badRequest("UNKNOWN_ITEM", "Item $itemId is not part of this order")
            if (q > item.quantity - item.returnedQuantity) {
                throw ApiException.conflict("TOO_MANY_RETURNED", "Only ${item.quantity - item.returnedQuantity} of ${item.productName} can be returned")
            }
        }
        val amount = lines.entries.fold(BigDecimal.ZERO) { a, (itemId, q) -> a + byId.getValue(itemId).unitPrice.multiply(BigDecimal(q)) }
            .setScale(2, RoundingMode.HALF_UP)
        val summary = lines.entries.joinToString(", ") { (itemId, q) -> "${byId.getValue(itemId).productName} ×$q" }.take(1000)
        val reason = req.reason.trim()
        val row = requests.save(
            ReturnRequestRow(
                o.shopId, orderId, userId, lines.entries.joinToString(",") { (i, q) -> "$i:$q" }, summary, amount, reason,
                ReturnRequestStatus.PENDING, now,
            ),
        )
        o.badgeSet = o.badgeSet + OrderBadge.RETURN_REQUEST
        o.events += OrderEvent(OrderEventType.RETURN_REQUESTED, "$summary: $reason".take(500), now)
        o.updatedAt = now
        audit.record(caller, "ORDER_RETURN_REQUEST", "Order", orderId, o.shopId, "$summary; $amount")
        notifier.toShop(o.shopId, "RETURN_REQUESTED", mapOf("orderNo" to o.orderNo, "items" to summary, "amount" to amount.toPlainString()), orderId)
        return row.view()
    }

    /** The shopper takes a waiting request back. */
    @Transactional
    fun withdraw(caller: Caller, orderId: Long): ReturnRequestView {
        val o = mine(caller.requireUser(), orderId)
        val row = requests.findFirstByOrderIdAndStatus(orderId, ReturnRequestStatus.PENDING) ?: throw ApiException.notFound("Return request")
        val now = Instant.now(clock)
        row.status = ReturnRequestStatus.WITHDRAWN
        row.decidedAt = now
        o.badgeSet = o.badgeSet - OrderBadge.RETURN_REQUEST
        o.events += OrderEvent(OrderEventType.RETURN_WITHDRAWN, row.items, now)
        o.updatedAt = now
        audit.record(caller, "ORDER_RETURN_WITHDRAW", "Order", orderId, o.shopId, row.items)
        return row.view()
    }

    private fun mine(userId: Long, id: Long): Order =
        orders.findById(id).orElse(null)?.takeIf { it.buyerUserId == userId } ?: throw ApiException.notFound("Order")

    companion object {
        /** How long after delivery a shopper can ask for a return. */
        val WINDOW: Duration = Duration.ofDays(7)
    }
}
