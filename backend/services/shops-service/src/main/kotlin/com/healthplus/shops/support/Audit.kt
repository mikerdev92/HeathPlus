package com.healthplus.shops.support

import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationEventPublisher
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

/** Something changed. Published inside the business transaction; written only if that transaction commits. */
data class AuditEvent(
    val actor: Caller,
    val action: String,
    val entityType: String,
    val entityId: Any?,
    val shopId: Long?,
    val detail: String?,
    val requestId: String? = RequestIdFilter.current(),
    val at: java.time.Instant = java.time.Instant.now(),
    val eventId: String = java.util.UUID.randomUUID().toString(),
)

@Component
class Auditor(private val events: ApplicationEventPublisher) {
    fun record(actor: Caller, action: String, entityType: String, entityId: Any?, shopId: Long?, detail: String? = null, eventId: String? = null) =
        events.publishEvent(
            AuditEvent(actor, action, entityType, entityId, shopId, detail?.take(1000)).let { if (eventId != null) it.copy(eventId = eventId) else it },
        )
}

/**
 * Writes the audit trail off the request thread, after commit, so it never slows down or rolls back the
 * request. With Azure Service Bus the entry is sent there and its listener writes it; if sending fails (or there
 * is no Service Bus) it is written directly.
 */
@Component
class AuditWriter(
    private val store: com.healthplus.shops.events.EventStore,
    private val names: com.healthplus.shops.staff.ActorNames,
    private val bus: org.springframework.beans.factory.ObjectProvider<com.healthplus.shops.events.EventBus>,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Async("auditExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    fun write(e: AuditEvent) {
        try {
            val m = com.healthplus.shops.events.AuditMessage(
                e.eventId, e.actor.userId, e.actor.rolesHeader.ifEmpty { null }, e.action, e.entityType, e.entityId?.toString()?.take(40), e.shopId,
                e.detail, e.requestId, if (e.actor.isStaff) null else names.of(e.actor.userId, e.shopId), e.at,
            )
            val b = bus.ifAvailable
            if (b == null || !b.send(com.healthplus.shops.events.EventSubject.AUDIT, m.eventId, m)) store.auditNow(m)
        } catch (ex: Exception) {
            log.error("Audit write failed: {} {} {}", e.action, e.entityType, e.entityId, ex)
        }
    }
}
