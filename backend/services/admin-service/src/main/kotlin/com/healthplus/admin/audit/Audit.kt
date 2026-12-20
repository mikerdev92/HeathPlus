package com.healthplus.admin.audit

import com.healthplus.common.api.PageResult
import com.healthplus.kit.Caller
import com.healthplus.kit.Queries
import com.healthplus.kit.SortBy
import com.healthplus.kit.Where
import com.healthplus.kit.pageRequest
import com.healthplus.kit.toResult
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant
import java.util.UUID
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Id
import javax.persistence.Table
import javax.persistence.criteria.Predicate
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Size

@Entity
@Table(name = "audit_log")
class AuditEntry(
    @Column(name = "actor_id") val actorId: Long?,
    @Column(name = "actor_roles") val actorRoles: String?,
    @Column(name = "actor_name") val actorName: String?,
    val action: String,
    @Column(name = "entity_type") val entityType: String,
    @Column(name = "entity_id") val entityId: String?,
    @Column(name = "shop_id") val shopId: Long?,
    val detail: String?,
    @Column(name = "request_id") val requestId: String?,
    @Column(name = "created_at") val createdAt: Instant,
    @Column(name = "event_id") val eventId: String?,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

interface AuditRepository : JpaRepository<AuditEntry, Long> {
    fun findByEventIdIn(eventIds: Collection<String>): List<AuditEntry>
}

data class AuditView(
    val id: Long, val actorId: Long?, val actorRoles: String?, val action: String, val entityType: String, val entityId: String?,
    val shopId: Long?, val detail: String?, val requestId: String?, val at: Instant,
)

/** One entry as shops-service forwards it: written as it was recorded there, once per event id. */
data class AuditRecord(
    @field:NotBlank @field:Size(max = 40) val eventId: String,
    val actorId: Long? = null,
    @field:Size(max = 100) val actorRoles: String? = null,
    @field:Size(max = 100) val actorName: String? = null,
    @field:NotBlank @field:Size(max = 60) val action: String,
    @field:NotBlank @field:Size(max = 40) val entityType: String,
    @field:Size(max = 40) val entityId: String? = null,
    val shopId: Long? = null,
    @field:Size(max = 1000) val detail: String? = null,
    @field:Size(max = 64) val requestId: String? = null,
    @field:NotNull val createdAt: Instant?,
)

data class AuditBatch(@field:javax.validation.Valid @field:Size(max = 500) val entries: List<AuditRecord>)

@Service
class AuditService(private val audits: AuditRepository, private val queries: Queries, private val clock: Clock) {
    @Transactional(readOnly = true)
    fun page(
        actorId: Long?, action: String?, entityType: String?, entityId: String?, shopId: Long?, from: Instant?, to: Instant?, page: Int, size: Int,
    ): PageResult<AuditView> {
        val where: Where<AuditEntry> = { r, _, cb ->
            val p = mutableListOf<Predicate>()
            actorId?.let { p += cb.equal(r.get<Long>("actorId"), it) }
            action?.takeIf { it.isNotBlank() }?.let { p += cb.equal(r.get<String>("action"), it.trim().uppercase()) }
            entityType?.takeIf { it.isNotBlank() }?.let { p += cb.equal(r.get<String>("entityType"), it.trim()) }
            entityId?.takeIf { it.isNotBlank() }?.let { p += cb.equal(r.get<String>("entityId"), it.trim()) }
            shopId?.let { p += cb.equal(r.get<Long>("shopId"), it) }
            from?.let { p += cb.greaterThanOrEqualTo(r.get("createdAt"), it) }
            to?.let { p += cb.lessThan(r.get("createdAt"), it) }
            p
        }
        return queries.page(AuditEntry::class.java, where, listOf(SortBy("createdAt", false), SortBy("id", false)), pageRequest(page, size)).toResult {
            AuditView(it.id!!, it.actorId, it.actorRoles, it.action, it.entityType, it.entityId, it.shopId, it.detail, it.requestId, it.createdAt)
        }
    }

    /** Entries from shops-service's outbox; ones already written (a retry) are skipped. Returns how many were new. */
    @Transactional
    fun receive(batch: List<AuditRecord>): Int {
        val distinct = batch.distinctBy { it.eventId }
        val known = audits.findByEventIdIn(distinct.map { it.eventId }).mapNotNull { it.eventId }.toSet()
        val fresh = distinct.filter { it.eventId !in known }
        audits.saveAll(fresh.map {
            AuditEntry(it.actorId, it.actorRoles, it.actorName, it.action.uppercase(), it.entityType, it.entityId, it.shopId, it.detail, it.requestId, it.createdAt!!, it.eventId)
        })
        return fresh.size
    }

    /** A change made here (settings, FAQ), in the change's transaction. */
    fun record(caller: Caller, action: String, entityType: String, entityId: Any?, detail: String?) {
        audits.save(
            AuditEntry(
                caller.userId, caller.roles.sorted().joinToString(",").ifEmpty { null }, null, action, entityType, entityId?.toString()?.take(40), null,
                detail?.take(1000), null, Instant.now(clock), UUID.randomUUID().toString(),
            ),
        )
    }
}
