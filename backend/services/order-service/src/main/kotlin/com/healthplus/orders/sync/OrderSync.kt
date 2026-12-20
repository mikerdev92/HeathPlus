package com.healthplus.orders.sync

import com.healthplus.orders.domain.Feedback
import com.healthplus.orders.domain.FeedbackRepository
import com.healthplus.orders.domain.Order
import com.healthplus.orders.domain.OrderRefund
import com.healthplus.orders.domain.OrderRefundRepository
import com.healthplus.orders.domain.OrderRepository
import com.healthplus.orders.domain.ReturnRequestRepository
import com.healthplus.orders.domain.ReturnRequestRow
import com.healthplus.orders.outbox.Outbox
import org.springframework.context.ApplicationContext
import org.springframework.context.ApplicationContextAware
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.math.BigDecimal
import java.time.Instant
import javax.persistence.EntityManager
import javax.persistence.PostLoad
import javax.persistence.PostPersist
import javax.persistence.PostUpdate

// ---- What shops-service's read copy receives ----

data class OrderItemRow(
    val id: Long, val productId: Long?, val productNo: String, val productName: String, val kind: String, val inventoryId: String,
    val quantity: Int, val unitPrice: BigDecimal, val preferential: Boolean, val returnedQuantity: Int,
)

data class OrderEventRow(val id: Long, val type: String, val note: String?, val createdAt: Instant)

/** An order as it is now, with its items and history; [version] keeps an older snapshot from overwriting a newer one. */
data class OrderSnapshot(
    val id: Long, val shopId: Long, val orderNo: String, val status: String, val badges: String?, val clientName: String,
    val contactName: String, val contactPhone: String, val contactPhone2: String?, val address: String, val country: String,
    val province: String?, val city: String?, val district: String?, val building: String?, val adminInfo: String?,
    val additionalInfo: String?, val reason: String?, val paymentMethod: String, val paid: Boolean, val deliveryMethod: String,
    val salesPrice: BigDecimal, val deliveryFee: BigDecimal, val itemCount: Int, val hasPreferential: Boolean, val hasBundle: Boolean,
    val createdAt: Instant, val updatedAt: Instant, val acceptedAt: Instant?, val deliveryRequestAt: Instant, val arrivedAt: Instant?,
    val canceledAt: Instant?, val currency: String, val delivererId: Long?, val region: String?, val clientUsername: String?,
    val buyerUserId: Long?, val reviewedAt: Instant?, val printedAt: Instant?, val printCount: Int, val packedAt: Instant?,
    val packedBy: String?, val shipmentNo: String?, val refundedAmount: BigDecimal, val delivererName: String?,
    val shippingCost: BigDecimal?, val shippingCostEntered: Boolean, val version: Long,
    val items: List<OrderItemRow>, val events: List<OrderEventRow>,
)

data class FeedbackRow(
    val id: Long, val shopId: Long, val source: String, val productId: Long?, val productNo: String, val productName: String,
    val kind: String, val orderNo: String, val userName: String, val rating: Int, val explainScore: Int, val priceScore: Int,
    val deliveryScore: Int, val content: String, val photos: Int, val paidPrice: BigDecimal, val status: String,
    val rejectReason: String?, val createdAt: Instant, val moderatedAt: Instant?, val moderatedBy: Long?,
)

data class RefundRow(
    val id: Long, val shopId: Long, val orderId: Long, val orderNo: String, val items: String, val quantity: Int,
    val amount: BigDecimal, val reason: String, val held: Boolean, val createdBy: String?, val createdAt: Instant,
)

data class ReturnRequestSnapshot(
    val id: Long, val shopId: Long, val orderId: Long, val userId: Long, val lines: String, val items: String, val amount: BigDecimal,
    val reason: String, val status: String, val createdAt: Instant, val shopNote: String?, val decidedAt: Instant?, val decidedBy: String?,
)

data class OrderSyncBatch(
    val orders: List<OrderSnapshot> = emptyList(),
    val feedback: List<FeedbackRow> = emptyList(),
    val refunds: List<RefundRow> = emptyList(),
    val returnRequests: List<ReturnRequestSnapshot> = emptyList(),
)

// ---- Collecting what a transaction wrote ----

/**
 * JPA callbacks: every order (and review, refund, return request) written in a transaction goes to shops-service's
 * read copy once it commits. A load starts watching the transaction: a change written only by the flush at commit
 * would otherwise be noticed too late.
 */
class OrderListener {
    @PostLoad
    fun loaded(o: Order) = OrderSync.watch()

    @PostPersist
    @PostUpdate
    fun changed(o: Order) {
        o.id?.let { OrderSync.mark(OrderSync.ORDERS, it) }
    }
}

class FeedbackListener {
    @PostLoad
    fun loaded(f: Feedback) = OrderSync.watch()

    @PostPersist
    @PostUpdate
    fun changed(f: Feedback) {
        f.id?.let { OrderSync.mark(OrderSync.FEEDBACK, it) }
    }
}

class RefundListener {
    @PostPersist
    fun added(r: OrderRefund) {
        r.id?.let { OrderSync.mark(OrderSync.REFUNDS, it) }
    }
}

class ReturnRequestListener {
    @PostLoad
    fun loaded(r: ReturnRequestRow) = OrderSync.watch()

    @PostPersist
    @PostUpdate
    fun changed(r: ReturnRequestRow) {
        r.id?.let { OrderSync.mark(OrderSync.RETURN_REQUESTS, it) }
    }
}

/**
 * Collects what a transaction changed and, just before it commits, writes one ORDER_SYNC outbox event with the ids;
 * the relay sends their current state to shops-service.
 */
@Component
class OrderSync : ApplicationContextAware {
    override fun setApplicationContext(applicationContext: ApplicationContext) {
        context = applicationContext
    }

    /** The batch for one ORDER_SYNC event: everything as it is now. */
    fun batch(orderIds: Collection<Long>, feedbackIds: Collection<Long>, refundIds: Collection<Long>, requestIds: Collection<Long>): OrderSyncBatch {
        val ctx = context ?: return OrderSyncBatch()
        val orders = if (orderIds.isEmpty()) emptyList() else ctx.getBean(OrderRepository::class.java).findWithItems(orderIds).map { it.snapshot() }
        val feedback = if (feedbackIds.isEmpty()) emptyList() else ctx.getBean(FeedbackRepository::class.java).findAllById(feedbackIds).map { it.row() }
        val refunds = if (refundIds.isEmpty()) emptyList() else ctx.getBean(OrderRefundRepository::class.java).findAllById(refundIds).map { it.row() }
        val requests = if (requestIds.isEmpty()) emptyList() else ctx.getBean(ReturnRequestRepository::class.java).findAllById(requestIds).map { it.snapshot() }
        return OrderSyncBatch(orders, feedback, refunds, requests)
    }

    companion object {
        const val ORDERS = "orders"
        const val FEEDBACK = "feedback"
        const val REFUNDS = "refunds"
        const val RETURN_REQUESTS = "returnRequests"
        private const val KEY = "com.healthplus.orders.sync.changed"

        @Volatile
        private var context: ApplicationContext? = null

        fun watch() {
            changes()
        }

        fun mark(kind: String, id: Long) {
            changes()?.ids?.getOrPut(kind) { linkedSetOf() }?.add(id)
        }

        /**
         * Runs [write] just before the transaction commits, after its ORDER_SYNC event is written, so shops-service has
         * the new state before it reads it for the event (an audit entry turns into a notification there). False when
         * no transaction is active (the caller writes at once).
         */
        fun afterSync(write: () -> Unit): Boolean {
            val c = changes() ?: return false
            c.after += write
            return true
        }

        private fun changes(): Changes? {
            if (!TransactionSynchronizationManager.isSynchronizationActive()) return null
            return TransactionSynchronizationManager.getResource(KEY) as Changes? ?: Changes().also { c ->
                TransactionSynchronizationManager.bindResource(KEY, c)
                TransactionSynchronizationManager.registerSynchronization(Flush(c))
            }
        }
    }

    private class Changes {
        val ids = linkedMapOf<String, MutableSet<Long>>()
        val after = mutableListOf<() -> Unit>()
    }

    private class Flush(private val c: Changes) : TransactionSynchronization {
        override fun beforeCommit(readOnly: Boolean) {
            if (readOnly && c.ids.isEmpty() && c.after.isEmpty()) return
            val ctx = context ?: return
            // Flush first: that runs the JPA callbacks of changes still pending in the persistence context.
            ctx.getBean(EntityManager::class.java).flush()
            if (c.ids.values.any { it.isNotEmpty() }) ctx.getBean(Outbox::class.java).ordersChanged(c.ids.mapValues { it.value.toList() })
            c.after.forEach { it() }
        }

        override fun afterCompletion(status: Int) {
            if (TransactionSynchronizationManager.hasResource(KEY)) TransactionSynchronizationManager.unbindResource(KEY)
        }
    }
}

fun Order.snapshot() = OrderSnapshot(
    id!!, shopId, orderNo, status.name, badges, clientName, contactName, contactPhone, contactPhone2, address, country, province, city,
    district, building, adminInfo, additionalInfo, reason, paymentMethod.name, paid, deliveryMethod.name, salesPrice, deliveryFee,
    itemCount, hasPreferential, hasBundle, createdAt, updatedAt, acceptedAt, deliveryRequestAt, arrivedAt, canceledAt, currency.name,
    delivererId, region, clientUsername, buyerUserId, reviewedAt, printedAt, printCount, packedAt, packedBy, shipmentNo, refundedAmount,
    delivererName, shippingCost, shippingCostEntered, version,
    items.map { OrderItemRow(it.id!!, it.productId, it.productNo, it.productName, it.kind.name, it.inventoryId, it.quantity, it.unitPrice, it.preferential, it.returnedQuantity) },
    events.map { OrderEventRow(it.id!!, it.type.name, it.note, it.createdAt) },
)

fun Feedback.row() = FeedbackRow(
    id!!, shopId, source.name, productId, productNo, productName, kind.name, orderNo, userName, rating, explainScore, priceScore,
    deliveryScore, content, photos, paidPrice, status.name, rejectReason, createdAt, moderatedAt, moderatedBy,
)

fun OrderRefund.row() = RefundRow(id!!, shopId, orderId, orderNo, items, quantity, amount, reason, held, createdBy, createdAt)

fun ReturnRequestRow.snapshot() = ReturnRequestSnapshot(
    id!!, shopId, orderId, userId, lines, items, amount, reason, status.name, createdAt, shopNote, decidedAt, decidedBy,
)
