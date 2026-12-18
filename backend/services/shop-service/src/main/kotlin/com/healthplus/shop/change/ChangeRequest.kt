package com.healthplus.shop.change

import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.shop.domain.MessageReview
import com.healthplus.shop.domain.ShopRepository
import com.healthplus.shop.notify.Notifier
import com.healthplus.shop.order.OrderView
import com.healthplus.shop.product.BulkResult
import com.healthplus.shop.product.ProductView
import com.healthplus.shop.staff.RoleView
import com.healthplus.shop.staff.StaffView
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import com.healthplus.shop.support.Queries
import com.healthplus.shop.support.SortBy
import com.healthplus.shop.support.Where
import com.healthplus.shop.support.containsAny
import com.healthplus.shop.support.pageRequest
import com.healthplus.shop.support.toResult
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Lazy
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.io.Serializable
import java.time.Clock
import java.time.Instant
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Id
import javax.persistence.Lob
import javax.persistence.Table
import javax.persistence.criteria.Predicate

enum class ChangeKind {
    LISTING_PRICE, LISTING_INVENTORY, LISTING_EDIT, LISTING_TRASH, LISTING_RESTORE, LISTING_UNBAN, LISTING_DELETE,
    LISTING_FEATURED, LISTING_HINTS, LISTING_RESET, LISTING_PICTURE, LISTING_PICTURE_REMOVE, LISTING_TRASH_CLASS,
    TRASH_CLASS_SAVE, TRASH_CLASS_DELETE,
    ORDER_ACCEPT, ORDER_AWAIT_SERVICE, ORDER_ARRIVED, ORDER_CANCEL, ORDER_EDIT, ORDER_DELIVERY_INFO,
    ORDER_PRODUCTS, ORDER_DELIVERY_TIME, ORDER_DELIVERY_FEES, ORDER_DELIVERER,
    ORDER_PRINT, ORDER_PACK, ORDER_UNPACK, ORDER_SHIP, ORDER_LEAVE_SHIPMENT, ORDER_RETURN, ORDER_REJECT_RETURN,
    DELIVERY_SETTINGS, REGION_SAVE, REGION_DELETE,
    STAFF_CREATE, STAFF_UPDATE, STAFF_DELETE, STAFF_PASSWORD, STAFF_STATUS, ROLE_CREATE, ROLE_UPDATE, ROLE_DELETE,
    RECEIPT_VERIFY, RECEIPT_REJECT, RETURN_RESTOCK, RETURN_DISCARD,
    CONSIGNOR_CREATE, CONSIGNOR_UPDATE, CONSIGNOR_STATUS, CONSIGN_ASSIGN, CONSIGN_APPROVE, CONSIGN_REJECT,
}

@Entity
@Table(name = "shop_change_requests")
class ShopChangeRequest(
    @Column(name = "shop_id", nullable = false) val shopId: Long,
    @Column(name = "actor_user_id") var actorUserId: Long?,
    @Enumerated(EnumType.STRING) var kind: ChangeKind,
    @Column(name = "entity_type") var entityType: String,
    @Column(name = "entity_id") var entityId: Long?,
    var summary: String?,
    @Lob @Column(name = "payload") var payload: String?,
    @Enumerated(EnumType.STRING) var review: MessageReview = MessageReview.PENDING,
    @Column(name = "reject_reason") var rejectReason: String? = null,
    @Column(name = "created_at") val createdAt: Instant = Instant.now(),
    @Column(name = "decided_at") var decidedAt: Instant? = null,
    @Column(name = "decided_by") var decidedBy: Long? = null,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

interface ShopChangeRequestRepository : JpaRepository<ShopChangeRequest, Long>, JpaSpecificationExecutor<ShopChangeRequest> {
    fun countByReview(review: MessageReview): Long
    fun countByShopIdAndReview(shopId: Long, review: MessageReview): Long
    fun findFirstByShopIdAndKindAndEntityIdAndReview(shopId: Long, kind: ChangeKind, entityId: Long, review: MessageReview): ShopChangeRequest?
    fun findByShopIdAndEntityTypeAndEntityIdInAndReview(
        shopId: Long, entityType: String, entityIds: Collection<Long>, review: MessageReview,
    ): List<ShopChangeRequest>
}

data class AdminChangeView(
    val id: Long,
    val shopId: Long,
    val shopName: String?,
    val kind: ChangeKind,
    val entityType: String,
    val entityId: Long?,
    val summary: String?,
    val review: MessageReview,
    val rejectReason: String?,
    val createdAt: Instant,
    val decidedAt: Instant?,
    val payload: com.fasterxml.jackson.databind.JsonNode? = null,
) : Serializable

fun ProductView.queued(r: ShopChangeRequest) = copy(review = r.review, pendingKind = r.kind.name, pendingSummary = r.summary)
fun OrderView.queued(r: ShopChangeRequest) = copy(review = r.review, pendingKind = r.kind.name, pendingSummary = r.summary)
fun StaffView.queued(r: ShopChangeRequest) = copy(review = r.review, pendingKind = r.kind.name, pendingSummary = r.summary)
fun RoleView.queued(r: ShopChangeRequest) = copy(review = r.review, pendingKind = r.kind.name, pendingSummary = r.summary)

/**
 * Shop live writes: the shop submits, Administration Department decides, then the original action runs.
 * Tests turn the gate off ([healthplus.shop.changes.gate]) so existing suites keep applying at once.
 */
@Service
class ChangeRequestService(
    private val rows: ShopChangeRequestRepository,
    private val shops: ShopRepository,
    private val queries: Queries,
    private val json: ObjectMapper,
    private val audit: Auditor,
    private val notifier: Notifier,
    private val clock: Clock,
    @Lazy private val applier: ChangeApplier,
    @Value("\${healthplus.shop.changes.gate:true}") private val gate: Boolean,
) {
    fun shouldQueue(applyApproved: Boolean): Boolean = gate && !applyApproved

    fun submit(
        caller: Caller, shopId: Long, kind: ChangeKind, entityType: String, entityId: Long?, summary: String, payload: Any?,
    ): ShopChangeRequest {
        val now = Instant.now(clock)
        val body = payload?.let { json.writeValueAsString(it) }
        val existing = entityId?.let { rows.findFirstByShopIdAndKindAndEntityIdAndReview(shopId, kind, it, MessageReview.PENDING) }
        val row = existing?.also {
            it.actorUserId = caller.userId
            it.summary = summary.take(500)
            it.payload = body
        } ?: rows.save(
            ShopChangeRequest(shopId, caller.userId, kind, entityType, entityId, summary.take(500), body, MessageReview.PENDING, createdAt = now),
        )
        audit.record(caller, "CHANGE_SUBMIT", "ShopChangeRequest", row.id, shopId, "${kind.name} $summary")
        notifier.toStaff("STAFF_CHANGE", mapOf("shop" to shopName(shopId), "kind" to kind.name, "summary" to summary), row.id, shopId)
        return row
    }

    fun pendingFor(shopId: Long, entityType: String, ids: Collection<Long>): Map<Long, ShopChangeRequest> {
        if (ids.isEmpty()) return emptyMap()
        return pendingRows(shopId, entityType, ids).mapNotNull { r -> r.entityId?.let { it to r } }.toMap()
    }

    fun pendingRows(shopId: Long, entityType: String, ids: Collection<Long>): List<ShopChangeRequest> {
        if (ids.isEmpty()) return emptyList()
        return rows.findByShopIdAndEntityTypeAndEntityIdInAndReview(shopId, entityType, ids, MessageReview.PENDING)
    }

    fun countPending(shopId: Long? = null): Long =
        if (shopId != null) rows.countByShopIdAndReview(shopId, MessageReview.PENDING) else rows.countByReview(MessageReview.PENDING)

    @Transactional(readOnly = true)
    fun adminPage(review: MessageReview?, kind: ChangeKind?, q: String?, page: Int, size: Int): PageResult<AdminChangeView> {
        val where: Where<ShopChangeRequest> = { r, _, cb ->
            val p = mutableListOf<Predicate>()
            p += cb.equal(r.get<MessageReview>("review"), review ?: MessageReview.PENDING)
            kind?.let { p += cb.equal(r.get<ChangeKind>("kind"), it) }
            q?.takeIf { it.isNotBlank() }?.let { p += cb.containsAny(r, it, "summary", "kind", "entityType") }
            p
        }
        val names = mutableMapOf<Long, String?>()
        return queries.page(ShopChangeRequest::class.java, where, listOf(SortBy("createdAt", true), SortBy("id", true)), pageRequest(page, size))
            .toResult { it.view(names.getOrPut(it.shopId) { shopName(it.shopId) }) }
    }

    @Transactional
    fun decide(caller: Caller, id: Long, approve: Boolean, reason: String?): AdminChangeView {
        val row = rows.findById(id).orElse(null) ?: throw ApiException.notFound("Change request")
        applyDecision(caller, row, approve, reason)
        return row.view(shopName(row.shopId))
    }

    @Transactional
    fun bulkDecide(caller: Caller, ids: List<Long>, approve: Boolean, reason: String?): BulkResult {
        val found = rows.findAllById(ids.distinct()).associateBy { it.id!! }
        val ok = mutableListOf<Long>()
        val failed = linkedMapOf<Long, String>()
        ids.distinct().forEach { id ->
            val row = found[id]
            if (row == null) failed[id] = "NOT_FOUND"
            else if (row.review != MessageReview.PENDING) failed[id] = "ALREADY_REVIEWED"
            else {
                try {
                    applyDecision(caller, row, approve, reason)
                    ok += id
                } catch (e: ApiException) {
                    failed[id] = e.code
                }
            }
        }
        return BulkResult(ok, failed)
    }

    private fun applyDecision(caller: Caller, row: ShopChangeRequest, approve: Boolean, reason: String?) {
        if (row.review != MessageReview.PENDING) throw ApiException.conflict("ALREADY_REVIEWED", "This change has already been decided")
        if (!approve && reason.isNullOrBlank()) throw ApiException.badRequest("VALIDATION_FAILED", "reason: required to reject")
        val now = Instant.now(clock)
        if (approve) {
            applier.apply(caller, row)
            row.review = MessageReview.APPROVED
            row.rejectReason = null
        } else {
            row.review = MessageReview.REJECTED
            row.rejectReason = reason!!.trim().take(500)
            notifier.toShop(row.shopId, "CHANGE_REJECTED", mapOf("kind" to row.kind.name, "summary" to row.summary, "reason" to row.rejectReason), row.id)
        }
        row.decidedAt = now
        row.decidedBy = caller.userId
        audit.record(caller, if (approve) "CHANGE_APPROVE" else "CHANGE_REJECT", "ShopChangeRequest", row.id, row.shopId, row.kind.name)
    }

    private fun shopName(id: Long) = shops.findById(id).orElse(null)?.name

    private fun ShopChangeRequest.view(shopName: String?) = AdminChangeView(
        id!!, shopId, shopName, kind, entityType, entityId, summary, review, rejectReason, createdAt, decidedAt,
        payload?.let { runCatching { json.readTree(it) }.getOrNull() },
    )
}
