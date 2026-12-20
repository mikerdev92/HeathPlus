package com.healthplus.orders.support

import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.common.error.ApiException
import com.healthplus.kit.ActingShop
import com.healthplus.kit.Caller
import com.healthplus.orders.clients.EffectItem
import com.healthplus.orders.clients.OrderEffect
import com.healthplus.orders.clients.OrderFacts
import com.healthplus.orders.clients.OrderSettings
import com.healthplus.orders.clients.PendingChange
import com.healthplus.orders.clients.ProductsClient
import com.healthplus.orders.clients.ShopClient
import com.healthplus.orders.clients.ShopInfo
import com.healthplus.orders.clients.StaffClient
import com.healthplus.orders.clients.StaffDto
import com.healthplus.orders.clients.StockLine
import com.healthplus.orders.clients.StockMoveRequest
import com.healthplus.orders.clients.SubmitChange
import com.healthplus.orders.domain.HistoryReason
import com.healthplus.orders.domain.MessageReview
import com.healthplus.orders.domain.Order
import com.healthplus.orders.domain.OrderItem
import com.healthplus.orders.domain.ScoreReason
import com.healthplus.orders.order.OrderView
import com.healthplus.orders.outbox.Outbox
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant

/** Audit entries go to the platform audit log (shops-service) through the outbox, with the change. */
@Component
class Auditor(private val outbox: Outbox) {
    fun record(actor: Caller, action: String, entityType: String, entityId: Any?, shopId: Long?, detail: String? = null) =
        outbox.audit(actor, action, entityType, entityId, shopId, detail)
}

/**
 * Shop live writes wait for the Administration Department: order changes are sent to the shared change queue (in
 * shops-service) instead of applied, and run here when approved (`POST /internal/changes/actions/apply`). Tests turn the gate
 * off ([healthplus.shop.changes.gate]).
 */
@Service
class ChangeGate(
    private val shops: ShopClient,
    private val json: ObjectMapper,
    @Value("\${healthplus.shop.changes.gate:true}") private val gate: Boolean,
) {
    fun shouldQueue(applyApproved: Boolean): Boolean = gate && !applyApproved

    fun submit(caller: Caller, shopId: Long, kind: String, entityType: String, entityId: Long?, summary: String, payload: Any?): PendingChange =
        try {
            shops.submitChange(SubmitChange(shopId, caller.userId, caller.rolesHeader, kind, entityType, entityId, summary, payload?.let { json.valueToTree(it) }))
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException(503, "SHOP_SERVICE_UNAVAILABLE", "Cannot send the change for approval right now; try again")
        }

    /** The latest waiting change of each entity. */
    fun pendingFor(shopId: Long, entityType: String, ids: Collection<Long>): Map<Long, PendingChange> {
        if (!gate || ids.isEmpty()) return emptyMap()
        val rows = try {
            shops.pendingChanges(shopId, entityType, ids.toList())
        } catch (e: Exception) {
            emptyList() // the list still shows; only the "waiting for approval" marks are missing
        }
        return rows.groupBy { it.entityId }.mapNotNull { (id, r) -> id?.let { it to r.last() } }.toMap()
    }
}

fun OrderView.queued(c: PendingChange) = copy(review = MessageReview.valueOf(c.review), pendingKind = c.kind, pendingSummary = c.summary)

/** The shop facts orders need, from shops-service. */
@Component
class Shops(private val client: ShopClient) {
    fun info(shopId: Long): ShopInfo? = try {
        client.shop(shopId)
    } catch (e: ApiException) {
        if (e.status == 404) null else throw e
    } catch (e: Exception) {
        throw unavailable()
    }

    fun name(shopId: Long): String = names(listOf(shopId))[shopId].orEmpty()

    /** Shop names by id; empty names when shops-service cannot be reached (a list still shows). */
    fun names(ids: Collection<Long>): Map<Long, String> {
        if (ids.isEmpty()) return emptyMap()
        return try {
            client.names(ids.distinct()).associate { it.id to it.name }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    fun settings(shopId: Long): OrderSettings = try {
        client.orderSettings(shopId)
    } catch (e: ApiException) {
        if (e.status == 404) OrderSettings() else throw e
    } catch (e: Exception) {
        throw unavailable()
    }

    private fun unavailable() = ApiException(503, "SHOP_SERVICE_UNAVAILABLE", "Shop information is not available right now; try again")
}

/** Deliverers and staff names, from staff-service. */
@Component
class Staff(private val client: StaffClient, private val shops: Shops) {
    /** The shop's deliverer [id] who can take orders, or 400 UNKNOWN_DELIVERER. */
    fun deliverer(shopId: Long, id: Long): StaffDto {
        val s = try {
            client.member(id, shopId)
        } catch (e: ApiException) {
            if (e.status == 404) null else throw e
        } catch (e: Exception) {
            throw unavailable()
        }
        return s?.takeIf { it.isActiveDeliverer } ?: throw ApiException.badRequest("UNKNOWN_DELIVERER", "Pick one of the shop's deliverers")
    }

    fun deliverers(shopId: Long): List<StaffDto> = try {
        client.ofShop(shopId, "DELIVERER")
    } catch (e: ApiException) {
        throw e
    } catch (e: Exception) {
        throw unavailable()
    }

    /** The staff member's name, or null for the shop owner (and when it cannot be found out); never throws. */
    fun actorName(caller: Caller, shopId: Long): String? {
        val uid = caller.userId ?: return null
        return try {
            if (shops.info(shopId)?.ownerUserId == uid) return null
            if (ActingShop.current()?.id != shopId) return null
            client.actorName(uid, shopId).name
        } catch (e: Exception) {
            null
        }
    }

    private fun unavailable() = ApiException(503, "STAFF_SERVICE_UNAVAILABLE", "Staff information is not available right now; try again")
}

/**
 * Stock for orders (taken when placed, put back on cancel or return), moved by products-service. A move made inside a
 * transaction that then rolls back is undone ([StockMoveRequest.ref]).
 */
@Component
class Stock(private val client: ProductsClient, txManager: PlatformTransactionManager) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val fresh = TransactionTemplate(txManager).apply { propagationBehavior = TransactionDefinition.PROPAGATION_REQUIRES_NEW }

    fun move(ref: String, shopId: Long, reason: HistoryReason, note: String?, lines: List<StockLine>) {
        if (lines.isEmpty()) return
        val result = call { client.move(StockMoveRequest(ref, shopId, reason, note?.take(200), lines)) }
        if (result.applied && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
                override fun afterCompletion(status: Int) {
                    if (status != TransactionSynchronization.STATUS_COMMITTED) undo(ref)
                }
            })
        }
    }

    /** Puts [items] (with their quantities) back into stock, the ones still listed (drafts and deleted products are skipped). */
    fun putBack(ref: String, shopId: Long, note: String, items: List<Pair<OrderItem, Int>>) {
        val ids = items.mapNotNull { it.first.productId }.distinct()
        if (ids.isEmpty()) return
        val listed = call { client.products(ids) }.filter { !it.deleted && it.listingStatus != null }.map { it.id }.toSet()
        move(ref, shopId, HistoryReason.CANCEL, note, items.mapNotNull { (item, q) -> item.productId?.takeIf { it in listed }?.let { StockLine(it, delta = q) } })
    }

    private fun undo(ref: String) {
        try {
            fresh.executeWithoutResult { client.undo(ref) }
        } catch (e: Exception) {
            log.error("Stock move {} could not be undone after a rollback; check the products' stock: {}", ref, e.message)
        }
    }

    private fun <T> call(block: () -> T): T = try {
        block()
    } catch (e: ApiException) {
        throw e
    } catch (e: Exception) {
        throw ApiException(503, "PRODUCTS_SERVICE_UNAVAILABLE", "Stock cannot be changed right now; try again")
    }
}

/**
 * What an order change means for the shop (score, consignment, returns waiting in the warehouse, notifications):
 * written to the outbox with the change and applied by shops-service once.
 */
@Component
class Effects(private val outbox: Outbox) {
    fun score(o: Order, reason: ScoreReason, at: Instant) = add("SCORE", at, o, reason = reason.name)

    fun consignSales(o: Order, at: Instant) = add("CONSIGN_SALES", at, o)

    fun consignRefunds(o: Order, at: Instant) = add("CONSIGN_REFUNDS", at, o)

    fun consignReturn(o: Order, lines: Map<Long, Int>, at: Instant) = add("CONSIGN_RETURN", at, o, lines)

    /** The goods of [lines] wait in the warehouse's Return processing. */
    fun holdReturns(o: Order, lines: Map<Long, Int>, reason: String?, at: Instant) = add("HOLD_RETURNS", at, o, lines, reason)

    fun notifyUser(userId: Long, notice: String, params: Map<String, Any?>, linkId: Long?, at: Instant) =
        outbox.effect(OrderEffect("", "NOTIFY_USER", at, targetId = userId, notice = notice, params = params.mapValues { it.value?.toString() }, linkId = linkId))

    fun notifyShop(shopId: Long, notice: String, params: Map<String, Any?>, linkId: Long?, at: Instant) =
        outbox.effect(OrderEffect("", "NOTIFY_SHOP", at, targetId = shopId, notice = notice, params = params.mapValues { it.value?.toString() }, linkId = linkId))

    private fun add(kind: String, at: Instant, o: Order, lines: Map<Long, Int>? = null, reason: String? = null) =
        outbox.effect(OrderEffect("", kind, at, facts(o), lines, reason))

    private fun facts(o: Order) = OrderFacts(
        o.id!!, o.shopId, o.orderNo, o.salesPrice, o.buyerUserId,
        o.items.map { EffectItem(it.id!!, it.productId, it.productNo, it.productName, it.kind.name, it.quantity, it.unitPrice) },
    )
}

data class ReasonRequest(@field:javax.validation.constraints.NotBlank @field:javax.validation.constraints.Size(max = 300) val reason: String)

data class BulkReasonRequest(
    @field:javax.validation.constraints.Size(min = 1, max = 200) val ids: List<Long>,
    @field:javax.validation.constraints.Size(max = 300) val reason: String? = null,
)

data class BulkResult(val succeeded: List<Long>, val failed: Map<Long, String>)
