package com.healthplus.shop.feedback

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.shop.domain.Feedback
import com.healthplus.shop.domain.FeedbackRepository
import com.healthplus.shop.domain.FeedbackSource
import com.healthplus.shop.domain.FeedbackStatus
import com.healthplus.shop.domain.ProductKind
import com.healthplus.shop.product.BulkResult
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import com.healthplus.shop.support.Queries
import com.healthplus.shop.support.SortBy
import com.healthplus.shop.support.Where
import com.healthplus.shop.support.containsAny
import com.healthplus.shop.support.pageRequest
import com.healthplus.shop.support.toResult
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.persistence.EntityManager
import javax.persistence.Tuple
import javax.persistence.criteria.Predicate

data class FeedbackView(
    val id: Long,
    val shopId: Long,
    val source: FeedbackSource,
    val productId: Long?,
    val productNo: String,
    val productName: String,
    val kind: ProductKind,
    val orderNo: String,
    val userName: String,
    val rating: Int,
    val explainScore: Int,
    val priceScore: Int,
    val deliveryScore: Int,
    val content: String,
    val photos: Int,
    val paidPrice: BigDecimal,
    val status: FeedbackStatus,
    val rejectReason: String?,
    val createdAt: Instant,
    val moderatedAt: Instant?,
)

/** Ratings of the reviews in the tab and filter shown. credit = mean of the three company scores. */
data class FeedbackSummaryView(
    val average: BigDecimal,
    val total: Long,
    val byStar: Map<Int, Long>,
    val explain: BigDecimal,
    val price: BigDecimal,
    val delivery: BigDecimal,
    val credit: BigDecimal,
)

data class FeedbackPageView(val page: PageResult<FeedbackView>, val counts: Map<String, Long>, val summary: FeedbackSummaryView)

data class FeedbackQuery(
    val source: FeedbackSource? = null,
    val status: FeedbackStatus? = null,
    val q: String? = null,
    val stars: Int? = null,
    val kind: ProductKind? = null,
    val reviewer: String? = null,
    val from: LocalDate? = null,
    val to: LocalDate? = null,
    val shopId: Long? = null,
)

@Service
class FeedbackService(
    private val feedback: FeedbackRepository,
    private val queries: Queries,
    private val em: EntityManager,
    private val audit: Auditor,
    private val clock: Clock,
) {
    @Transactional(readOnly = true)
    fun page(query: FeedbackQuery, zone: ZoneId, page: Int, size: Int): FeedbackPageView {
        val filtered: Where<Feedback> = { r, cq, cb ->
            val p = mutableListOf<Predicate>()
            query.shopId?.let { p += cb.equal(r.get<Long>("shopId"), it) }
            query.source?.let { p += cb.equal(r.get<FeedbackSource>("source"), it) }
            query.q?.takeIf { it.isNotBlank() }?.let { p += cb.containsAny(r, it, "productName", "productNo", "orderNo", "content") }
            query.stars?.let { p += cb.equal(r.get<Int>("rating"), it) }
            query.kind?.let { p += cb.equal(r.get<ProductKind>("kind"), it) }
            query.reviewer?.takeIf { it.isNotBlank() }?.let { p += cb.containsAny(r, it, "userName") }
            query.from?.let { p += cb.greaterThanOrEqualTo(r.get("createdAt"), it.atStartOfDay(zone).toInstant()) }
            query.to?.let { p += cb.lessThan(r.get("createdAt"), it.plusDays(1).atStartOfDay(zone).toInstant()) }
            p
        }
        val tab: Where<Feedback> = { r, cq, cb -> filtered(r, cq, cb) + listOfNotNull(query.status?.let { cb.equal(r.get<FeedbackStatus>("status"), it) }) }
        val result = queries.page(Feedback::class.java, tab, listOf(SortBy("createdAt", false), SortBy("id", false)), pageRequest(page, size))
        val byStatus = queries.countBy(Feedback::class.java, "status", filtered)
        val counts = linkedMapOf("ALL" to byStatus.values.sum()) + FeedbackStatus.values().associate { it.name to (byStatus[it.name] ?: 0L) }
        return FeedbackPageView(result.toResult { it.view() }, counts, summary(tab))
    }

    /** Averages and star counts in two aggregate queries (no rows loaded). */
    private fun summary(where: Where<Feedback>): FeedbackSummaryView {
        val cb = em.criteriaBuilder
        val q = cb.createTupleQuery()
        val r = q.from(Feedback::class.java)
        q.multiselect(cb.count(r), cb.avg(r.get<Int>("rating")), cb.avg(r.get<Int>("explainScore")), cb.avg(r.get<Int>("priceScore")), cb.avg(r.get<Int>("deliveryScore")))
            .where(*where(r, q, cb).toTypedArray())
        val t: Tuple = em.createQuery(q).singleResult
        val stars = queries.countBy(Feedback::class.java, "rating", where)
        fun avg(i: Int) = (t.get(i) as Double?)?.let { BigDecimal(it).setScale(2, RoundingMode.HALF_UP) } ?: BigDecimal.ZERO.setScale(2)
        val explain = avg(2); val price = avg(3); val delivery = avg(4)
        return FeedbackSummaryView(
            avg(1), t.get(0) as Long, (1..5).associateWith { stars[it.toString()] ?: 0L }, explain, price, delivery,
            (explain + price + delivery).divide(BigDecimal(3), 2, RoundingMode.HALF_UP),
        )
    }

    // ---- Moderation (admin) ----

    @Transactional
    fun approve(caller: Caller, id: Long): FeedbackView = moderate(caller, id, FeedbackStatus.APPROVED, null)

    @Transactional
    fun reject(caller: Caller, id: Long, reason: String): FeedbackView = moderate(caller, id, FeedbackStatus.REJECTED, reason.trim())

    @Transactional
    fun bulk(caller: Caller, ids: List<Long>, status: FeedbackStatus, reason: String?): BulkResult {
        val ok = mutableListOf<Long>()
        val failed = linkedMapOf<Long, String>()
        val found = feedback.findAllById(ids.distinct()).associateBy { it.id!! }
        ids.distinct().forEach { id ->
            val f = found[id]
            when {
                f == null -> failed[id] = "NOT_FOUND"
                status == FeedbackStatus.REJECTED && reason.isNullOrBlank() -> failed[id] = "REASON_REQUIRED"
                else -> { apply(caller, f, status, reason); ok += id }
            }
        }
        return BulkResult(ok, failed)
    }

    private fun moderate(caller: Caller, id: Long, status: FeedbackStatus, reason: String?): FeedbackView {
        val f = feedback.findById(id).orElseThrow { ApiException.notFound("Review") }
        apply(caller, f, status, reason)
        return f.view()
    }

    private fun apply(caller: Caller, f: Feedback, status: FeedbackStatus, reason: String?) {
        f.status = status
        f.rejectReason = if (status == FeedbackStatus.REJECTED) reason else null
        f.moderatedAt = Instant.now(clock)
        f.moderatedBy = caller.userId
        audit.record(caller, "REVIEW_" + status.name, "Feedback", f.id, f.shopId, reason)
    }
}

fun Feedback.view() = FeedbackView(
    id!!, shopId, source, productId, productNo, productName, kind, orderNo, userName, rating, explainScore, priceScore, deliveryScore,
    content, photos, paidPrice, status, rejectReason, createdAt, moderatedAt,
)
