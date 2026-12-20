package com.healthplus.shop.events

import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.shop.admin.utc
import com.healthplus.shop.domain.AuditEntry
import com.healthplus.shop.domain.AuditRepository
import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

/** A notification as it travels through the queue (one row of `notifications`). */
data class NotificationMessage(
    val eventId: String,
    val audience: String,
    val userId: Long?,
    val shopId: Long?,
    val type: String,
    /** JSON object of the texts the app fills in. */
    val params: String?,
    val linkId: String?,
    val createdAt: Instant,
)

/** An audit entry as it travels through the queue (one row of `audit_log`). */
data class AuditMessage(
    val eventId: String,
    val actorId: Long?,
    val actorRoles: String?,
    val action: String,
    val entityType: String,
    val entityId: String?,
    val shopId: Long?,
    val detail: String?,
    val requestId: String?,
    val actorName: String?,
    val createdAt: Instant,
)

/** Message kinds (the Service Bus message subject). */
object EventSubject {
    const val NOTIFICATION = "notification"
    const val AUDIT = "audit"
}

/**
 * Where notifications and audit entries go to be written later: Azure Service Bus when it is configured. Without
 * one (local, offline, tests) there is no bean and they are written directly, as before.
 */
interface EventBus {
    /** False when it could not be sent; the caller then writes it directly, so nothing is lost. */
    fun send(subject: String, eventId: String, body: Any): Boolean
}

/**
 * Writes notifications and audit entries. A message delivered twice is written once (unique event id), so
 * consumers are idempotent.
 */
@Component
class EventStore(
    private val jdbc: JdbcTemplate,
    private val audits: AuditRepository,
    private val json: ObjectMapper,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** In the caller's transaction: a change that rolls back leaves no notification (no Service Bus). */
    @Transactional
    fun notification(m: NotificationMessage) = insert(m)

    /** In a transaction of its own: after the change committed, or from the queue. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun notificationNow(m: NotificationMessage) = insert(m)

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun auditNow(m: AuditMessage) {
        if (audits.existsByEventId(m.eventId)) return
        audits.save(
            AuditEntry(
                m.actorId, m.actorRoles, m.action, m.entityType, m.entityId, m.shopId, m.detail, m.requestId,
                actorName = m.actorName, createdAt = m.createdAt, eventId = m.eventId,
            ),
        )
        // The trail itself is admin-service's: forwarded through the outbox, in this transaction.
        com.healthplus.shop.admin.AuditOutbox.record(jdbc, json, m)
    }

    /** From the queue: a repeat (already written) is fine. */
    fun receive(subject: String, body: String, json: ObjectMapper) {
        try {
            when (subject) {
                EventSubject.NOTIFICATION -> notificationNow(json.readValue(body, NotificationMessage::class.java))
                EventSubject.AUDIT -> auditNow(json.readValue(body, AuditMessage::class.java))
                else -> log.warn("Unknown event subject {}", subject)
            }
        } catch (e: DataIntegrityViolationException) {
            log.debug("Event already written ({})", subject)
        }
    }

    private fun insert(m: NotificationMessage) {
        val exists = jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE event_id = ?", Long::class.java, m.eventId)!! > 0
        if (exists) return
        jdbc.update(
            "INSERT INTO notifications (audience, user_id, shop_id, type, params, link_id, created_at, event_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            m.audience, m.userId, m.shopId, m.type, m.params, m.linkId, utc(m.createdAt), m.eventId,
        )
    }
}
