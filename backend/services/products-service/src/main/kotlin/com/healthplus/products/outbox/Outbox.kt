package com.healthplus.products.outbox

import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.kit.Caller
import com.healthplus.products.clients.AuditRecord
import com.healthplus.products.clients.ShopClient
import com.healthplus.products.domain.OutboxEvent
import com.healthplus.products.domain.OutboxRepository
import com.healthplus.products.sync.ProductSync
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
    /** An entry for the platform audit log, which shop-service keeps. */
    const val AUDIT = "AUDIT"

    /** Products changed: their current state goes to shop-service's read copy. */
    const val PRODUCT_SYNC = "PRODUCT_SYNC"
}

/** Kicks the relay once the transaction that wrote events commits, so they go out at once. */
object OutboxWritten

/**
 * Writes events in the caller's transaction (transactional outbox): they exist exactly when the change does, and
 * [OutboxRelay] delivers them to shop-service afterwards, at least once (audit repeats are skipped by event id;
 * product snapshots carry the product's version).
 */
@Component
class Outbox(
    private val events: OutboxRepository,
    private val json: ObjectMapper,
    private val clock: Clock,
    private val publisher: org.springframework.context.ApplicationEventPublisher,
) {
    private fun add(type: String, body: Map<String, Any?>) {
        val id = UUID.randomUUID().toString()
        events.save(OutboxEvent(id, type, json.writeValueAsString(body + ("eventId" to id) + ("type" to type)), Instant.now(clock)))
        publisher.publishEvent(OutboxWritten)
    }

    fun audit(actor: Caller, action: String, entityType: String, entityId: Any?, shopId: Long?, detail: String? = null) =
        add(
            EventType.AUDIT,
            mapOf(
                "actorId" to actor.userId, "actorRoles" to actor.rolesHeader, "action" to action, "entityType" to entityType,
                "entityId" to entityId?.toString()?.take(40), "detail" to detail?.take(1000), "shopId" to shopId,
            ),
        )

    /** Only the ids: the relay sends each product as it is when the event goes out, and the history rows. */
    fun productsChanged(ids: List<Long>, inventoryIds: List<Long>, priceIds: List<Long>) =
        add(EventType.PRODUCT_SYNC, mapOf("ids" to ids, "inventory" to inventoryIds, "prices" to priceIds))
}

@Component
class OutboxRelay(
    private val events: OutboxRepository,
    private val shop: ShopClient,
    private val sync: ProductSync,
    private val json: ObjectMapper,
    private val tx: TransactionTemplate,
    private val clock: Clock,
    @Value("\${healthplus.outbox.enabled:true}") private val enabled: Boolean,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val running = AtomicBoolean(false)

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun onWritten(@Suppress("UNUSED_PARAMETER") e: OutboxWritten) = relay()

    /** Retries what could not be sent (shop-service down); also covers events whose kick was lost. */
    @Scheduled(fixedDelayString = "\${healthplus.outbox.interval-ms:5000}")
    fun scheduled() = relay()

    /** Sends pending events in order; stops at the first failure so a later event never overtakes an earlier one. */
    fun relay() {
        if (!enabled || !running.compareAndSet(false, true)) return
        try {
            while (true) {
                val batch = tx.execute { events.findTop100BySentAtIsNullOrderByIdAsc() }.orEmpty()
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
        @Suppress("UNCHECKED_CAST")
        val body = json.readValue(e.body, Map::class.java) as Map<String, Any?>
        when (e.eventType) {
            EventType.AUDIT -> shop.audit(
                AuditRecord(
                    (body["actorId"] as Number?)?.toLong(), body["actorRoles"] as String? ?: "", body["action"] as String,
                    body["entityType"] as String, body["entityId"] as String?, body["detail"] as String?, (body["shopId"] as Number?)?.toLong(),
                    e.eventId,
                ),
            )
            EventType.PRODUCT_SYNC -> {
                fun ids(key: String) = (body[key] as List<*>?).orEmpty().map { (it as Number).toLong() }
                val ids = ids("ids")
                val inventory = ids("inventory")
                val prices = ids("prices")
                // Large transactions (a bulk approve) go in pieces; products first, so history rows find them.
                ids.chunked(200).forEach { chunk -> tx.execute { sync.batch(chunk, emptyList(), emptyList()) }?.let { shop.syncProducts(it) } }
                inventory.chunked(500).forEach { chunk -> tx.execute { sync.batch(emptyList(), chunk, emptyList()) }?.let { shop.syncProducts(it) } }
                prices.chunked(500).forEach { chunk -> tx.execute { sync.batch(emptyList(), emptyList(), chunk) }?.let { shop.syncProducts(it) } }
            }
        }
    }
}
