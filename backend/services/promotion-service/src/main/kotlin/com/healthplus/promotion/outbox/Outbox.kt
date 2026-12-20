package com.healthplus.promotion.outbox

import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.kit.Caller
import com.healthplus.promotion.clients.AuditRecord
import com.healthplus.promotion.clients.ShopClient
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
 * Audit entries, written in the change's transaction and sent to shops-service afterwards (its History pages and
 * notification rules read them; it forwards them to admin-service's trail). A repeat is skipped by event id.
 */
@Component
class Outbox(
    private val events: OutboxRepository,
    private val json: ObjectMapper,
    private val clock: Clock,
    private val publisher: org.springframework.context.ApplicationEventPublisher,
) {
    fun audit(actor: Caller, action: String, entityType: String, entityId: Any?, shopId: Long?, detail: String? = null) {
        val id = UUID.randomUUID().toString()
        val body = mapOf(
            "actorId" to actor.userId, "actorRoles" to actor.rolesHeader, "action" to action, "entityType" to entityType,
            "entityId" to entityId?.toString()?.take(40), "detail" to detail?.take(1000), "shopId" to shopId,
        )
        events.save(OutboxEvent(id, AUDIT, json.writeValueAsString(body), Instant.now(clock)))
        publisher.publishEvent(OutboxWritten)
    }

    companion object {
        const val AUDIT = "AUDIT"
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
                        @Suppress("UNCHECKED_CAST")
                        val b = json.readValue(e.body, Map::class.java) as Map<String, Any?>
                        shop.audit(
                            AuditRecord(
                                (b["actorId"] as Number?)?.toLong(), b["actorRoles"] as String? ?: "", b["action"] as String, b["entityType"] as String,
                                b["entityId"] as String?, b["detail"] as String?, (b["shopId"] as Number?)?.toLong(), e.eventId,
                            ),
                        )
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
