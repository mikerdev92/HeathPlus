package com.healthplus.shops.admin

import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.shops.events.AuditMessage
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicBoolean

/** One audit entry as admin-service stores it. */
data class AuditRecord(
    val eventId: String,
    val actorId: Long?,
    val actorRoles: String?,
    val actorName: String?,
    val action: String,
    val entityType: String,
    val entityId: String?,
    val shopId: Long?,
    val detail: String?,
    val requestId: String?,
    val createdAt: Instant,
)

data class AuditBatch(val entries: List<AuditRecord>)

@FeignClient(name = "admin-audit", url = "\${healthplus.services.admin-service}", primary = false)
interface AuditClient {
    @PostMapping("/internal/audit/entries")
    fun entries(@RequestBody batch: AuditBatch): Map<String, Int>
}

/**
 * The audit trail is admin-service's. shops-service still writes each entry it records (its own and the other
 * services') to its audit_log, which History and the notification rules read, and in the same transaction to the
 * outbox; [AuditRelay] sends them on.
 */
object AuditOutbox {
    const val TYPE = "ADMIN_AUDIT"

    fun record(jdbc: JdbcTemplate, json: ObjectMapper, m: AuditMessage) {
        val r = AuditRecord(m.eventId, m.actorId, m.actorRoles, m.actorName, m.action, m.entityType, m.entityId, m.shopId, m.detail, m.requestId, m.createdAt)
        jdbc.update(
            "INSERT INTO outbox_events (event_id, event_type, body, created_at) VALUES (?, ?, ?, ?)",
            "audit-${m.eventId}".take(64), TYPE, json.writeValueAsString(r), Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC)),
        )
    }
}

/** Sends the audit entries to admin-service in order, at least once; stops at the first failure and retries later. */
@Component
class AuditRelay(
    private val jdbc: JdbcTemplate,
    private val client: AuditClient,
    private val json: ObjectMapper,
    @Value("\${healthplus.outbox.enabled:true}") private val enabled: Boolean,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val running = AtomicBoolean(false)

    private class Pending(val id: Long, val body: String)

    @Scheduled(fixedDelayString = "\${healthplus.outbox.interval-ms:2000}")
    fun relay() {
        if (!enabled || !running.compareAndSet(false, true)) return
        try {
            while (true) {
                val batch = jdbc.query(
                    "SELECT id, body FROM outbox_events WHERE sent_at IS NULL AND event_type = ? ORDER BY id FETCH FIRST 200 ROWS ONLY",
                    { rs, _ -> Pending(rs.getLong(1), rs.getString(2)) }, AuditOutbox.TYPE,
                )
                if (batch.isEmpty()) return
                try {
                    client.entries(AuditBatch(batch.map { json.readValue(it.body, AuditRecord::class.java) }))
                } catch (e: Exception) {
                    log.warn("Audit entries for admin-service not delivered yet: {}", e.message)
                    jdbc.update("UPDATE outbox_events SET attempts = attempts + 1 WHERE id = ?", batch.first().id)
                    return
                }
                val now = Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC))
                batch.chunked(500).forEach { c ->
                    jdbc.update("UPDATE outbox_events SET sent_at = ? WHERE id IN (${c.joinToString(",") { "?" }})", now, *c.map { it.id }.toTypedArray())
                }
            }
        } finally {
            running.set(false)
        }
    }
}
