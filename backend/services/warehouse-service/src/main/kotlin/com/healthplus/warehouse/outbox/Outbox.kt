package com.healthplus.warehouse.outbox

import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.kit.Caller
import com.healthplus.warehouse.clients.AuditRecord
import com.healthplus.warehouse.clients.NotifyEffect
import com.healthplus.warehouse.clients.ShopClient
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.data.jpa.repository.JpaRepository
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
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Id
import javax.persistence.Table

@Entity
@Table(name = "outbox_events")
class OutboxEvent(
    @Column(name = "event_id") val eventId: String,
    @Column(name = "event_type") val eventType: String,
    @javax.persistence.Lob val body: String,
    @Column(name = "created_at") val createdAt: Instant,
    @Column(name = "sent_at") var sentAt: Instant? = null,
    var attempts: Int = 0,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

interface OutboxRepository : JpaRepository<OutboxEvent, Long> {
    fun findTop100BySentAtIsNullOrderByIdAsc(): List<OutboxEvent>
}

/** Kicks the relay once the transaction that wrote events commits, so they go out at once. */
object OutboxWritten

/**
 * Written in the change's transaction and sent to shops-service afterwards, in order: audit entries (History →
 * Consignor, notification rules, admin-service's trail) and notifications (shops-service sends them). A repeat is
 * skipped there by event id.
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

    fun audit(actor: Caller, action: String, entityType: String, entityId: Any?, shopId: Long?, detail: String? = null) {
        val id = UUID.randomUUID().toString()
        add(AUDIT, id, AuditRecord(actor.userId, actor.rolesHeader, action, entityType, entityId?.toString()?.take(40), detail?.take(1000), shopId, id))
    }

    fun toShop(shopId: Long, notice: String, params: Map<String, Any?>, linkId: Long?) = notify("NOTIFY_SHOP", shopId, notice, params, linkId)

    fun toUser(userId: Long, notice: String, params: Map<String, Any?>, linkId: Long?) = notify("NOTIFY_USER", userId, notice, params, linkId)

    private fun notify(kind: String, target: Long, notice: String, params: Map<String, Any?>, linkId: Long?) {
        val id = UUID.randomUUID().toString()
        add(NOTIFY, id, NotifyEffect(id, kind, Instant.now(clock), target, notice, params.mapValues { it.value?.toString() }, linkId))
    }

    companion object {
        const val AUDIT = "AUDIT"
        const val NOTIFY = "NOTIFY"
    }
}

@Component
class OutboxRelay(
    private val events: OutboxRepository,
    private val shop: ShopClient,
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

    /** Retries what could not be sent (shops-service down); also covers events whose kick was lost. */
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
                        when (e.eventType) {
                            Outbox.AUDIT -> shop.audit(json.readValue(e.body, AuditRecord::class.java))
                            Outbox.NOTIFY -> shop.notify(json.readValue(e.body, NotifyEffect::class.java))
                        }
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
}
