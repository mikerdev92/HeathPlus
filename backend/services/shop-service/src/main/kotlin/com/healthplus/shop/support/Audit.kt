package com.healthplus.shop.support

import com.healthplus.shop.domain.AuditEntry
import com.healthplus.shop.domain.AuditRepository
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
)

@Component
class Auditor(private val events: ApplicationEventPublisher) {
    fun record(actor: Caller, action: String, entityType: String, entityId: Any?, shopId: Long?, detail: String? = null) =
        events.publishEvent(AuditEvent(actor, action, entityType, entityId, shopId, detail?.take(1000)))
}

/**
 * Writes the audit trail off the request thread, after commit, so it never slows down or rolls back the
 * request. On Azure the same events can be forwarded to Service Bus for central retention.
 */
@Component
class AuditWriter(private val repository: AuditRepository, private val names: com.healthplus.shop.staff.ActorNames) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Async("auditExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    fun write(e: AuditEvent) {
        try {
            repository.save(
                AuditEntry(
                    e.actor.userId, e.actor.rolesHeader.ifEmpty { null }, e.action, e.entityType, e.entityId?.toString(), e.shopId, e.detail, e.requestId,
                    actorName = if (e.actor.isStaff) null else names.of(e.actor.userId, e.shopId),
                ),
            )
        } catch (ex: Exception) {
            log.error("Audit write failed: {} {} {}", e.action, e.entityType, e.entityId, ex)
        }
    }
}
