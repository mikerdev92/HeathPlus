package com.healthplus.shops.score

import com.healthplus.common.api.PageResult
import com.healthplus.shops.domain.Order
import com.healthplus.shops.domain.ScoreEntry
import com.healthplus.shops.domain.ScoreEntryRepository
import com.healthplus.shops.domain.ScoreReason
import com.healthplus.shops.support.Queries
import com.healthplus.shops.support.SortBy
import com.healthplus.shops.support.Where
import com.healthplus.shops.support.containsAny
import com.healthplus.shops.support.pageRequest
import com.healthplus.shops.support.toResult
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class ScoreEntryView(
    val id: Long, val reason: ScoreReason, val product: String, val orderNo: String, val amount: BigDecimal, val change: Int, val total: Int, val at: Instant,
)

/**
 * The shop's score: completed orders add a tenth of the sale (at least 1), good reviews 2, returns take the same
 * back and cancellations after acceptance 5. Each change keeps the running total.
 */
@Service
class ScoreService(private val entries: ScoreEntryRepository, private val queries: Queries) {

    @Transactional(readOnly = true)
    fun history(shopId: Long, from: LocalDate?, to: LocalDate?, q: String?, zone: ZoneId, page: Int, size: Int): PageResult<ScoreEntryView> {
        val where: Where<ScoreEntry> = { r, _, cb ->
            listOfNotNull(
                cb.equal(r.get<Long>("shopId"), shopId),
                from?.let { cb.greaterThanOrEqualTo(r.get("createdAt"), it.atStartOfDay(zone).toInstant()) },
                to?.let { cb.lessThan(r.get("createdAt"), it.plusDays(1).atStartOfDay(zone).toInstant()) },
                q?.takeIf { it.isNotBlank() }?.let { cb.containsAny(r, it, "product", "orderNo") },
            )
        }
        return queries.page(ScoreEntry::class.java, where, listOf(SortBy("createdAt", false), SortBy("id", false)), pageRequest(page, size))
            .toResult { ScoreEntryView(it.id!!, it.reason, it.product, it.orderNo, it.amount, it.points, it.total, it.createdAt) }
    }

    /** Called inside the order's transaction (arrive / cancel). */
    @Transactional(propagation = Propagation.MANDATORY)
    fun record(o: com.healthplus.shops.order.OrderFacts, reason: ScoreReason, at: Instant) {
        val amount = o.salesPrice
        val tenth = amount.divide(BigDecimal.TEN, 0, RoundingMode.HALF_UP).toInt().coerceAtLeast(1)
        val change = when (reason) {
            ScoreReason.ORDER -> tenth
            ScoreReason.REVIEW -> 2
            ScoreReason.RETURN -> -tenth
            ScoreReason.CANCEL -> -5
        }
        val total = (entries.findFirstByShopIdOrderByIdDesc(o.shopId)?.total ?: START) + change
        val first = o.items.firstOrNull()
        val product = first?.let { if (it.quantity > 1) "${it.productName} ×${it.quantity}" else it.productName } ?: o.orderNo
        val extra = if (o.items.size > 1) " +${o.items.size - 1}" else ""
        entries.save(ScoreEntry(o.shopId, reason, (product + extra).take(200), o.orderNo, if (reason == ScoreReason.RETURN) amount.negate() else amount, change, total, at))
    }

    companion object {
        const val START = 1000
    }
}
