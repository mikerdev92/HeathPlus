package com.healthplus.orders.outbox

import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.kit.Caller
import com.healthplus.orders.clients.AuditRecord
import com.healthplus.orders.clients.OrderEffect
import com.healthplus.orders.clients.ShopClient
import com.healthplus.orders.clients.StatisticsClient
import com.healthplus.orders.clients.WarehouseClient
import com.healthplus.orders.domain.OutboxEvent
import com.healthplus.orders.domain.OutboxRepository
import com.healthplus.orders.sync.OrderSync
import com.healthplus.orders.sync.OrderSyncBatch
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.scheduling.annotation.Async
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

object EventType {
    /** An entry for the platform audit log, which shops-service keeps. */
    const val AUDIT = "AUDIT"

    /** Orders (reviews, refunds, return requests) changed: their current state goes to shops-service's read copy. */
    const val ORDER_SYNC = "ORDER_SYNC"

    /** What an order change means for the shop (score, notifications). */
    const val ORDER_EFFECT = "ORDER_EFFECT"

    /** What an order change means for the warehouse (consignment sales and refunds, returns to hold): warehouse-service's. */
    const val WAREHOUSE_EFFECT = "WAREHOUSE_EFFECT"

    /** The effect kinds warehouse-service applies. */
    val WAREHOUSE_KINDS = setOf("CONSIGN_SALES", "CONSIGN_REFUNDS", "CONSIGN_RETURN", "HOLD_RETURNS")

    /** The same order snapshots for statistics-service's copy. */
    const val STATS_ORDER_SYNC = "STATS_ORDER_SYNC"

    val SHOP_LANE = listOf(AUDIT, ORDER_SYNC, ORDER_EFFECT)
    val STATISTICS_LANE = listOf(STATS_ORDER_SYNC)
    val WAREHOUSE_LANE = listOf(WAREHOUSE_EFFECT)
}

/** Kicks the relay once the transaction that wrote events commits, so they go out at once. */
object OutboxWritten

/**
 * Writes events in the caller's transaction (transactional outbox): they exist exactly when the change does, and
 * [OutboxRelay] delivers them to shops-service afterwards, in order, at least once (shops-service skips a repeated
 * event id; order snapshots carry the order's version).
 */
@Component
class Outbox(
    private val events: OutboxRepository,
    private val json: ObjectMapper,
    private val clock: Clock,
    private val publisher: org.springframework.context.ApplicationEventPublisher,
) {
    private fun add(type: String, id: String, body: Any) {
        events.save(OutboxEvent(id, type, json.writeValueAsString(body), Instant.now(clock)))
        publisher.publishEvent(OutboxWritten)
    }

    /** Written after the transaction's ORDER_SYNC event: shops-service reads the order's new state for its notifications. */
    fun audit(actor: Caller, action: String, entityType: String, entityId: Any?, shopId: Long?, detail: String? = null) {
        val id = UUID.randomUUID().toString()
        val record = AuditRecord(actor.userId, actor.rolesHeader, action, entityType, entityId?.toString()?.take(40), detail?.take(1000), shopId, id)
        if (!OrderSync.afterSync { add(EventType.AUDIT, id, record) }) add(EventType.AUDIT, id, record)
    }

    /** Only the ids: the relay sends each row as it is when the event goes out. */
    fun ordersChanged(ids: Map<String, List<Long>>) {
        add(EventType.ORDER_SYNC, UUID.randomUUID().toString(), ids)
        add(EventType.STATS_ORDER_SYNC, UUID.randomUUID().toString(), ids)
    }

    fun effect(e: OrderEffect) {
        val id = UUID.randomUUID().toString()
        add(if (e.kind in EventType.WAREHOUSE_KINDS) EventType.WAREHOUSE_EFFECT else EventType.ORDER_EFFECT, id, e.copy(eventId = id))
    }
}

@Component
class OutboxRelay(
    private val events: OutboxRepository,
    private val shop: ShopClient,
    private val statistics: StatisticsClient,
    private val warehouse: WarehouseClient,
    private val sync: OrderSync,
    private val json: ObjectMapper,
    private val tx: TransactionTemplate,
    private val clock: Clock,
    @Value("\${healthplus.outbox.enabled:true}") private val enabled: Boolean,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val shopLane = AtomicBoolean(false)
    private val statisticsLane = AtomicBoolean(false)
    private val warehouseLane = AtomicBoolean(false)

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun onWritten(@Suppress("UNUSED_PARAMETER") e: OutboxWritten) = relay()

    /** Retries what could not be sent (shops-service down); also covers events whose kick was lost. */
    @Scheduled(fixedDelayString = "\${healthplus.outbox.interval-ms:5000}")
    fun scheduled() = relay()

    /**
     * Sends pending events in order, one lane per destination (statistics-service being down never holds up
     * shops-service's events); a lane stops at its first failure so a later event never overtakes an earlier one.
     */
    fun relay() {
        if (!enabled) return
        lane(EventType.SHOP_LANE, shopLane)
        lane(EventType.STATISTICS_LANE, statisticsLane)
        lane(EventType.WAREHOUSE_LANE, warehouseLane)
    }

    private fun lane(types: List<String>, running: AtomicBoolean) {
        if (!running.compareAndSet(false, true)) return
        try {
            while (true) {
                val batch = tx.execute { events.findTop100BySentAtIsNullAndEventTypeInOrderByIdAsc(types) }.orEmpty()
                if (batch.isEmpty()) return
                for (e in batch) {
                    try {
                        send(e)
                    } catch (ex: Exception) {
                        log.warn("Outbox event {} ({}) not delivered yet: {}", e.eventId, e.eventType, ex.message)
                        tx.executeWithoutResult { events.findById(e.id!!).ifPresent { it.attempts += 1 } }
                        return
                    }
                    tx.executeWithoutResult { events.findById(e.id!!).ifPresent { it.sentAt = Instant.now(clock) } }
                }
            }
        } finally {
            running.set(false)
        }
    }

    private fun send(e: OutboxEvent) {
        when (e.eventType) {
            EventType.AUDIT -> shop.audit(json.readValue(e.body, AuditRecord::class.java))
            EventType.ORDER_EFFECT -> shop.orderEffect(json.readValue(e.body, OrderEffect::class.java))
            EventType.WAREHOUSE_EFFECT -> warehouse.orderEffect(json.readValue(e.body, OrderEffect::class.java))
            EventType.ORDER_SYNC, EventType.STATS_ORDER_SYNC -> {
                val to: (OrderSyncBatch) -> Unit = if (e.eventType == EventType.ORDER_SYNC) shop::syncOrders else statistics::syncOrders
                @Suppress("UNCHECKED_CAST")
                val body = json.readValue(e.body, Map::class.java) as Map<String, List<Number>>
                fun ids(key: String) = body[key].orEmpty().map { it.toLong() }
                // Large transactions go in pieces; orders first, so the rest finds them.
                ids(OrderSync.ORDERS).chunked(100).forEach { c -> tx.execute { sync.batch(c, emptyList(), emptyList(), emptyList()) }?.let(to) }
                ids(OrderSync.FEEDBACK).chunked(200).forEach { c -> tx.execute { sync.batch(emptyList(), c, emptyList(), emptyList()) }?.let(to) }
                ids(OrderSync.REFUNDS).chunked(200).forEach { c -> tx.execute { sync.batch(emptyList(), emptyList(), c, emptyList()) }?.let(to) }
                ids(OrderSync.RETURN_REQUESTS).chunked(200).forEach { c -> tx.execute { sync.batch(emptyList(), emptyList(), emptyList(), c) }?.let(to) }
            }
        }
    }
}
