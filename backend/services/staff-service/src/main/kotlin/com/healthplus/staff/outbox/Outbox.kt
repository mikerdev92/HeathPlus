package com.healthplus.staff.outbox

import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.staff.domain.OutboxEvent
import com.healthplus.staff.domain.OutboxRepository
import com.healthplus.staff.clients.AuditRecord
import com.healthplus.staff.clients.ShopClient
import com.healthplus.kit.Caller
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
}

/** Kicks the relay once the transaction that wrote events commits, so they go out at once. */
object OutboxWritten

/**
 * Writes audit entries in the caller's transaction (transactional outbox): they exist exactly when the change does,
 * and [OutboxRelay] delivers them to the audit log in shops-service afterwards, at least once (repeats are skipped by
 * event id).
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
        if (e.eventType == EventType.AUDIT) {
            shop.audit(
                AuditRecord(
                    (body["actorId"] as Number?)?.toLong(), body["actorRoles"] as String? ?: "", body["action"] as String,
                    body["entityType"] as String, body["entityId"] as String?, body["detail"] as String?, (body["shopId"] as Number?)?.toLong(),
                    e.eventId,
                ),
            )
        }
    }
}
