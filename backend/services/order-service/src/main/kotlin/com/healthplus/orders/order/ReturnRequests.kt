package com.healthplus.orders.order

import com.healthplus.common.error.ApiException
import com.healthplus.orders.domain.Order
import com.healthplus.orders.domain.OrderBadge
import com.healthplus.orders.domain.OrderEvent
import com.healthplus.orders.domain.OrderEventType
import com.healthplus.orders.domain.OrderRepository
import com.healthplus.orders.domain.OrderStatus
import com.healthplus.orders.domain.ReturnRequestRepository
import com.healthplus.orders.domain.ReturnRequestRow
import com.healthplus.orders.domain.ReturnRequestStatus
import com.healthplus.orders.support.Auditor
import com.healthplus.kit.Caller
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
    private val effects: com.healthplus.orders.support.Effects,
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
        effects.notifyShop(o.shopId, "RETURN_REQUESTED", mapOf("orderNo" to o.orderNo, "items" to summary, "amount" to amount.toPlainString()), orderId, now)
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
