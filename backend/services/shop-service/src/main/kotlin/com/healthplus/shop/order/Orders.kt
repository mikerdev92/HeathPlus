package com.healthplus.shop.order

import com.fasterxml.jackson.databind.JsonNode
import com.healthplus.common.error.ApiException
import org.slf4j.LoggerFactory
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import java.math.BigDecimal
import java.sql.Timestamp
import java.time.Instant

/*
 * order-service owns orders, their items and history, refunds, return requests and reviews. shop-service keeps a
 * read copy of those tables (statistics, Home, History, notifications, the admin dashboard read it), applies what an
 * order change means for the shop (score, consignment, returns waiting in the warehouse, notifications), and
 * forwards approved order changes from its change queue.
 */

data class ApplyOrderChange(
    val shopId: Long, val kind: String, val entityId: Long?, val payload: JsonNode?, val actorId: Long?, val actorRoles: String,
)

@FeignClient(name = "order-service", url = "\${healthplus.services.order-service}", primary = false)
interface OrdersClient {
    /** An order change the Administration Department approved. */
    @PostMapping("/internal/changes/apply")
    fun applyChange(@RequestBody req: ApplyOrderChange)
}

@Component
class OrderLink(private val client: OrdersClient) {
    fun applyChange(req: ApplyOrderChange) = call { client.applyChange(req) }

    private fun <T> call(block: () -> T): T = try {
        block()
    } catch (e: ApiException) {
        throw e
    } catch (e: Exception) {
        throw ApiException(503, "ORDER_SERVICE_UNAVAILABLE", "Orders cannot be changed right now; try again")
    }
}

// ---- The read copy ----

data class OrderItemRow(
    val id: Long, val productId: Long?, val productNo: String, val productName: String, val kind: String, val inventoryId: String,
    val quantity: Int, val unitPrice: BigDecimal, val preferential: Boolean, val returnedQuantity: Int,
)

data class OrderEventRow(val id: Long, val type: String, val note: String?, val createdAt: Instant)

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

/**
 * Writes order-service's snapshots into the read copy. An order snapshot replaces the order with its items and history
 * unless the copy already has a newer version; reviews, refunds and return requests are upserted.
 */
@Service
class OrderReplica(private val jdbc: JdbcTemplate) {
    @Transactional
    fun apply(batch: OrderSyncBatch) {
        batch.orders.forEach { apply(it) }
        batch.feedback.forEach { f ->
            upsert(
                "feedback", f.id,
                listOf("shop_id", "source", "product_id", "product_no", "product_name", "kind", "order_no", "user_name", "rating", "explain_score",
                    "price_score", "delivery_score", "content", "photos", "paid_price", "status", "reject_reason", "created_at", "moderated_at", "moderated_by"),
                arrayOf(f.shopId, f.source, f.productId, f.productNo, f.productName, f.kind, f.orderNo, f.userName, f.rating, f.explainScore,
                    f.priceScore, f.deliveryScore, f.content, f.photos, f.paidPrice, f.status, f.rejectReason, ts(f.createdAt), ts(f.moderatedAt), f.moderatedBy),
            )
        }
        batch.refunds.forEach { r ->
            upsert(
                "order_refunds", r.id,
                listOf("shop_id", "order_id", "order_no", "items", "quantity", "amount", "reason", "held", "created_by", "created_at"),
                arrayOf(r.shopId, r.orderId, r.orderNo, r.items, r.quantity, r.amount, r.reason, r.held.bit(), r.createdBy, ts(r.createdAt)),
            )
        }
        batch.returnRequests.forEach { r ->
            upsert(
                "return_requests", r.id,
                listOf("shop_id", "order_id", "user_id", "lines", "items", "amount", "reason", "status", "created_at", "shop_note", "decided_at", "decided_by"),
                arrayOf(r.shopId, r.orderId, r.userId, r.lines, r.items, r.amount, r.reason, r.status, ts(r.createdAt), r.shopNote, ts(r.decidedAt), r.decidedBy),
            )
        }
    }

    private fun apply(s: OrderSnapshot) {
        val values = arrayOf<Any?>(
            s.shopId, s.orderNo, s.status, s.badges, s.clientName, s.contactName, s.contactPhone, s.contactPhone2, s.address, s.country,
            s.province, s.city, s.district, s.building, s.adminInfo, s.additionalInfo, s.reason, s.paymentMethod, s.paid.bit(), s.deliveryMethod,
            s.salesPrice, s.deliveryFee, s.itemCount, s.hasPreferential.bit(), s.hasBundle.bit(), ts(s.createdAt), ts(s.updatedAt), ts(s.acceptedAt),
            ts(s.deliveryRequestAt), ts(s.arrivedAt), ts(s.canceledAt), s.currency, s.delivererId, s.region, s.clientUsername, s.buyerUserId,
            ts(s.reviewedAt), ts(s.printedAt), s.printCount, ts(s.packedAt), s.packedBy, s.shipmentNo, s.refundedAmount, s.delivererName,
            s.shippingCost, s.shippingCostEntered.bit(), s.version,
        )
        val set = ORDER_COLUMNS.joinToString(", ") { "$it = ?" }
        val updated = jdbc.update("UPDATE orders SET $set WHERE id = ? AND version <= ?", *values, s.id, s.version)
        if (updated == 0) {
            val exists = jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE id = ?", Long::class.java, s.id)!! > 0
            if (exists) return // the copy already has a newer state
            try {
                jdbc.update("INSERT INTO orders (${ORDER_COLUMNS.joinToString(", ")}, id) VALUES (${ORDER_COLUMNS.joinToString(", ") { "?" }}, ?)", *values, s.id)
            } catch (e: DuplicateKeyException) {
                if (jdbc.update("UPDATE orders SET $set WHERE id = ? AND version <= ?", *values, s.id, s.version) == 0) return
            }
        }
        // Items and history as the order has them now.
        val keep = s.items.map { it.id }
        if (keep.isEmpty()) jdbc.update("DELETE FROM order_items WHERE order_id = ?", s.id)
        else jdbc.update("DELETE FROM order_items WHERE order_id = ? AND id NOT IN (${keep.joinToString(",") { "?" }})", s.id, *keep.toTypedArray())
        s.items.forEach { i ->
            val n = jdbc.update(
                "UPDATE order_items SET product_id = ?, product_no = ?, product_name = ?, kind = ?, inventory_id = ?, quantity = ?, unit_price = ?, preferential = ?, returned_quantity = ? WHERE id = ?",
                i.productId, i.productNo, i.productName, i.kind, i.inventoryId, i.quantity, i.unitPrice, i.preferential.bit(), i.returnedQuantity, i.id,
            )
            if (n == 0) {
                jdbc.update(
                    "INSERT INTO order_items (id, order_id, product_id, product_no, product_name, kind, inventory_id, quantity, unit_price, preferential, returned_quantity) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    i.id, s.id, i.productId, i.productNo, i.productName, i.kind, i.inventoryId, i.quantity, i.unitPrice, i.preferential.bit(), i.returnedQuantity,
                )
            }
        }
        val known = jdbc.queryForList("SELECT id FROM order_events WHERE order_id = ?", Long::class.java, s.id).toSet()
        s.events.filter { it.id !in known }.forEach { e ->
            jdbc.update("INSERT INTO order_events (id, order_id, event_type, note, created_at) VALUES (?, ?, ?, ?, ?)", e.id, s.id, e.type, e.note, ts(e.createdAt))
        }
    }

    private fun upsert(table: String, id: Long, columns: List<String>, values: Array<Any?>) {
        val n = jdbc.update("UPDATE $table SET ${columns.joinToString(", ") { "$it = ?" }} WHERE id = ?", *values, id)
        if (n > 0) return
        try {
            jdbc.update("INSERT INTO $table (${columns.joinToString(", ")}, id) VALUES (${columns.joinToString(", ") { "?" }}, ?)", *values, id)
        } catch (e: DuplicateKeyException) {
            jdbc.update("UPDATE $table SET ${columns.joinToString(", ") { "$it = ?" }} WHERE id = ?", *values, id)
        }
    }

    private fun ts(i: Instant?) = i?.let { Timestamp.from(it) }

    private fun Boolean.bit() = if (this) 1 else 0

    companion object {
        val ORDER_COLUMNS = listOf(
            "shop_id", "order_no", "status", "badges", "client_name", "contact_name", "contact_phone", "contact_phone2", "address", "country",
            "province", "city", "district", "building", "admin_info", "additional_info", "reason", "payment_method", "paid", "delivery_method",
            "sales_price", "delivery_fee", "item_count", "has_preferential", "has_bundle", "created_at", "updated_at", "accepted_at",
            "delivery_request_at", "arrived_at", "canceled_at", "currency", "deliverer_id", "region", "client_username", "buyer_user_id",
            "reviewed_at", "printed_at", "print_count", "packed_at", "packed_by", "shipment_no", "refunded_amount", "deliverer_name",
            "shipping_cost", "shipping_cost_entered", "version",
        )
    }
}

// ---- What order changes mean for the shop ----

data class EffectItem(
    val id: Long, val productId: Long?, val productNo: String, val productName: String, val kind: String, val quantity: Int,
    val unitPrice: BigDecimal,
)

/** The facts of an order as an order change saw them (the read copy may not have caught up yet). */
data class OrderFacts(
    val id: Long, val shopId: Long, val orderNo: String, val salesPrice: BigDecimal, val buyerUserId: Long?, val items: List<EffectItem>,
)

data class OrderEffect(
    val eventId: String,
    val kind: String,
    val at: Instant,
    val order: OrderFacts? = null,
    val lines: Map<Long, Int>? = null,
    val reason: String? = null,
    val targetId: Long? = null,
    val notice: String? = null,
    val params: Map<String, String?>? = null,
    val linkId: Long? = null,
)

/**
 * Applies order-service's ORDER_EFFECT events, each once (order-service sends at least once): the shop's score,
 * consignment sales and refunds, returns waiting in the warehouse, and notifications.
 */
@Service
class OrderEffects(
    private val jdbc: JdbcTemplate,
    private val score: com.healthplus.shop.score.ScoreService,
    private val consignment: com.healthplus.shop.consign.ConsignmentService,
    private val warehouse: com.healthplus.shop.warehouse.WarehouseService,
    private val notifier: com.healthplus.shop.notify.Notifier,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    fun apply(e: OrderEffect) {
        try {
            jdbc.update("INSERT INTO applied_order_effects (event_id, kind, applied_at) VALUES (?, ?, ?)", e.eventId, e.kind, Timestamp.from(Instant.now()))
        } catch (dup: DuplicateKeyException) {
            return // applied before
        }
        val o = e.order
        when (e.kind) {
            "SCORE" -> score.record(o!!, com.healthplus.shop.domain.ScoreReason.valueOf(e.reason!!), e.at)
            "CONSIGN_SALES" -> consignment.recordSales(o!!, e.at)
            "CONSIGN_REFUNDS" -> consignment.recordRefunds(o!!, e.at)
            "CONSIGN_RETURN" -> consignment.recordReturn(o!!, e.lines.orEmpty(), e.at)
            "HOLD_RETURNS" -> warehouse.holdReturnLines(o!!, e.lines.orEmpty(), e.reason, e.at)
            "NOTIFY_USER" -> notifier.toUser(e.targetId!!, e.notice!!, e.params.orEmpty(), e.linkId)
            "NOTIFY_SHOP" -> notifier.toShop(e.targetId!!, e.notice!!, e.params.orEmpty(), e.linkId)
            else -> log.warn("Unknown order effect {} ({}) skipped", e.kind, e.eventId)
        }
    }
}
