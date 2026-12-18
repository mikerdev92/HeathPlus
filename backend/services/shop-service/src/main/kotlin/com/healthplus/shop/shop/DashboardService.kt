package com.healthplus.shop.shop

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.shop.domain.DateRange
import com.healthplus.shop.domain.MessageReview
import com.healthplus.shop.domain.OrderChartRow
import com.healthplus.shop.domain.OrderRepository
import com.healthplus.shop.domain.ProductQuestion
import com.healthplus.shop.domain.ProductQuestionRepository
import com.healthplus.shop.domain.ProductRepository
import com.healthplus.shop.domain.QuestionStatus
import com.healthplus.shop.domain.ShopRepository
import com.healthplus.shop.support.pageRequest
import com.healthplus.shop.support.toResult
import org.springframework.cache.annotation.Cacheable
import org.springframework.data.domain.Sort
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.io.Serializable
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.YearMonth
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

// ---- API views (android domain/Shop.kt) ----

data class ShopOverviewView(
    val id: Long,
    val name: String,
    val owner: String,
    val phone: String,
    val address: String,
    val hours: String,
    val rating: BigDecimal,
    val balance: BigDecimal,
    val status: String,
    val productsPermitted: Int,
    val productsCurrent: Long,
    val productsInUse: Boolean,
    val lowStock: Long,
    val outOfStock: Long,
    val visitorsWired: Int,
    val visitorsMobile: Int,
) : Serializable

data class OrderChartPointView(val label: String, val submitted: Int, val completed: Int, val canceled: Int) : Serializable
data class OrderTotalsView(val orders: Int, val products: Int) : Serializable

data class OrderStatsView(
    val range: DateRange,
    val periodStart: String,
    val periodEnd: String,
    val points: List<OrderChartPointView>,
    val submitted: OrderTotalsView,
    val completed: OrderTotalsView,
    val canceled: OrderTotalsView,
    val deliveryFee: BigDecimal,
    val unpaidDeliveryOrders: Int,
    val freeDeliveryOrders: Int,
) : Serializable

data class SalesPointView(val label: String, val amount: BigDecimal) : Serializable

data class SalesStatsView(
    val range: DateRange,
    val periodStart: String,
    val periodEnd: String,
    val points: List<SalesPointView>,
    val turnover: BigDecimal,
    val orders: Int,
) : Serializable

data class QuestionView(
    val id: Long,
    val status: QuestionStatus,
    val userName: String,
    val userAge: Int?,
    val askedAt: Instant,
    val product: String,
    val content: String,
    val productId: Long? = null,
    val answer: String? = null,
    val answeredAt: Instant? = null,
)

enum class Granularity { HOUR, DAY, MONTH }

/**
 * Chart buckets in the caller's time zone: hours for a single day, days for up to [MAX_DAILY_DAYS] days, months
 * beyond. [CUSTOM][DateRange.CUSTOM] takes [from] and [to] (inclusive dates); the end is clamped to today and the
 * span is limited to [MAX_DAYS].
 */
class Buckets(val start: ZonedDateTime, val end: ZonedDateTime, val granularity: Granularity, val labels: List<String>) {
    val hourly: Boolean get() = granularity == Granularity.HOUR

    fun indexOf(t: Instant): Int {
        val z = t.atZone(start.zone)
        val i = when (granularity) {
            Granularity.HOUR -> ChronoUnit.HOURS.between(start, z)
            Granularity.DAY -> ChronoUnit.DAYS.between(start.toLocalDate(), z.toLocalDate())
            Granularity.MONTH -> ChronoUnit.MONTHS.between(YearMonth.from(start), YearMonth.from(z))
        }
        return i.toInt()
    }

    companion object {
        /** Longest custom range (two years). */
        const val MAX_DAYS = 731L
        /** Longest range charted by day; longer ones are charted by month. */
        const val MAX_DAILY_DAYS = 92L
        private val DAY = DateTimeFormatter.ofPattern("MM-dd")
        private val DAY_YEAR = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        private val MONTH = DateTimeFormatter.ofPattern("yyyy-MM")

        fun of(range: DateRange, now: ZonedDateTime, from: LocalDate? = null, to: LocalDate? = null): Buckets {
            val today = now.toLocalDate()
            val (first, last) = when (range) {
                DateRange.TODAY -> today to today
                DateRange.YESTERDAY -> today.minusDays(1) to today.minusDays(1)
                DateRange.LAST_7_DAYS -> today.minusDays(6) to today
                DateRange.THIS_WEEK -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) to today
                DateRange.THIS_MONTH -> today.withDayOfMonth(1) to today
                DateRange.LAST_30_DAYS -> today.minusDays(29) to today
                DateRange.LAST_90_DAYS -> today.minusDays(89) to today
                DateRange.THIS_YEAR -> today.withDayOfYear(1) to today
                DateRange.LAST_YEAR -> {
                    val y = today.year - 1
                    java.time.LocalDate.of(y, 1, 1) to java.time.LocalDate.of(y, 12, 31)
                }
                DateRange.CUSTOM -> custom(from, to, today)
            }
            val start = first.atStartOfDay(now.zone)
            val end = last.plusDays(1).atStartOfDay(now.zone)
            val days = ChronoUnit.DAYS.between(first, last) + 1
            return when {
                days == 1L -> {
                    val lastHour = if (last == today) now.hour else 23
                    Buckets(start, end, Granularity.HOUR, (0..lastHour).map { "%02d".format(it) })
                }
                days <= MAX_DAILY_DAYS -> {
                    val fmt = if (first.year == last.year) DAY else DAY_YEAR
                    Buckets(start, end, Granularity.DAY, generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.map { fmt.format(it) }.toList())
                }
                else -> Buckets(
                    start, end, Granularity.MONTH,
                    generateSequence(YearMonth.from(first)) { it.plusMonths(1) }.takeWhile { !it.isAfter(YearMonth.from(last)) }.map { MONTH.format(it) }.toList(),
                )
            }
        }

        private fun custom(from: LocalDate?, to: LocalDate?, today: LocalDate): Pair<LocalDate, LocalDate> {
            if (from == null || to == null) throw ApiException.badRequest("INVALID_RANGE", "A custom range needs from and to dates")
            if (from.isAfter(to)) throw ApiException.badRequest("INVALID_RANGE", "The start date is after the end date")
            if (from.isAfter(today)) throw ApiException.badRequest("INVALID_RANGE", "The range starts in the future")
            val last = if (to.isAfter(today)) today else to
            if (ChronoUnit.DAYS.between(from, last) + 1 > MAX_DAYS) throw ApiException.badRequest("RANGE_TOO_LONG", "A range can cover at most $MAX_DAYS days")
            return from to last
        }
    }
}

@Service
class DashboardService(
    private val shops: ShopRepository,
    private val products: ProductRepository,
    private val orders: OrderRepository,
    private val questions: ProductQuestionRepository,
    private val jdbc: JdbcTemplate,
    private val clock: Clock,
    private val settings: com.healthplus.shop.settings.SettingsService,
) {
    @Transactional(readOnly = true)
    @Cacheable(cacheNames = ["shopOverview"], key = "#shopId + ':' + #zone")
    fun overview(shopId: Long, zone: String): ShopOverviewView {
        val shop = shops.findById(shopId).orElseThrow { ApiException.notFound("Shop") }
        val today = LocalDate.now(clock.withZone(zoneOf(zone)))
        val visits = jdbc.query(
            "SELECT wired, mobile FROM shop_daily_visits WHERE shop_id = ? AND day = ?",
            { rs, _ -> rs.getInt(1) to rs.getInt(2) }, shopId, java.sql.Date.valueOf(today),
        ).firstOrNull() ?: (0 to 0)
        val selling = products.countSelling(shopId)
        return ShopOverviewView(
            id = shopId, name = shop.name, owner = shop.ownerName, phone = shop.phone, address = shop.address,
            hours = shop.hours, rating = shop.rating, balance = shop.balance, status = shop.status.name,
            productsPermitted = shop.productsPermitted, productsCurrent = selling, productsInUse = selling > 0,
            lowStock = products.countLowStock(shopId, settings.current().lowStockThreshold), outOfStock = products.countOutOfStock(shopId),
            visitorsWired = visits.first, visitorsMobile = visits.second,
        )
    }

    /** [open]: only those still to be answered (PENDING, ACCEPTED, DISCUSSING). */
    @Transactional(readOnly = true)
    fun questions(shopId: Long, page: Int, size: Int, open: Boolean = false): PageResult<QuestionView> {
        val pageable = pageRequest(page, size, Sort.by(Sort.Order.desc("askedAt"), Sort.Order.desc("id")))
        val found = if (open) questions.findByShopIdAndReviewAndStatusIn(shopId, MessageReview.APPROVED, QuestionStatus.entries - QuestionStatus.RESOLVED, pageable)
        else questions.findByShopIdAndReview(shopId, MessageReview.APPROVED, pageable)
        return found.toResult { it.view() }
    }

    /** Order status section. Short cache: the figures may lag new orders by up to the cache TTL. */
    @Transactional(readOnly = true)
    @Cacheable(cacheNames = ["orderStats"], key = "#shopId + ':' + #range + ':' + #zone + ':' + #from + ':' + #to")
    fun orderStats(shopId: Long, range: DateRange, zone: String, from: LocalDate? = null, to: LocalDate? = null): OrderStatsView {
        val b = Buckets.of(range, ZonedDateTime.now(clock.withZone(zoneOf(zone))), from, to)
        return orderStatsOf(range, b, orders.chartRows(shopId, b.start.toInstant(), b.end.toInstant()))
    }

    @Transactional(readOnly = true)
    @Cacheable(cacheNames = ["salesStats"], key = "#shopId + ':' + #range + ':' + #zone + ':' + #from + ':' + #to")
    fun salesStats(shopId: Long, range: DateRange, zone: String, from: LocalDate? = null, to: LocalDate? = null): SalesStatsView {
        val b = Buckets.of(range, ZonedDateTime.now(clock.withZone(zoneOf(zone))), from, to)
        return salesStatsOf(range, b, orders.chartRows(shopId, b.start.toInstant(), b.end.toInstant()))
    }

    companion object {
        /** Stock at or below this counts as "running low". */
        const val LOW_STOCK = 5

        fun zoneOf(zone: String): ZoneId = try {
            ZoneId.of(zone)
        } catch (e: Exception) {
            throw ApiException.badRequest("VALIDATION_FAILED", "Unknown time zone: $zone")
        }

        /** Submitted = created in the range; completed = arrived; canceled = canceled (each by creation bucket). */
        fun orderStatsOf(range: DateRange, b: Buckets, rows: List<OrderChartRow>): OrderStatsView {
            val n = b.labels.size
            val sub = IntArray(n); val done = IntArray(n); val canc = IntArray(n)
            var subItems = 0; var doneItems = 0; var cancItems = 0
            var fee = BigDecimal.ZERO; var unpaid = 0; var free = 0
            for (r in rows) {
                val i = b.indexOf(r.createdAt)
                if (i !in 0 until n) continue
                sub[i]++; subItems += r.itemCount
                when {
                    r.canceledAt != null -> { canc[i]++; cancItems += r.itemCount }
                    else -> {
                        if (r.arrivedAt != null) { done[i]++; doneItems += r.itemCount }
                        if (r.deliveryFee.signum() == 0) free++ else {
                            fee += r.deliveryFee
                            if (r.arrivedAt == null) unpaid++
                        }
                    }
                }
            }
            return OrderStatsView(
                range, b.start.toLocalDate().toString(), b.end.toLocalDate().minusDays(1).toString(),
                b.labels.mapIndexed { i, l -> OrderChartPointView(l, sub[i], done[i], canc[i]) },
                OrderTotalsView(sub.sum(), subItems), OrderTotalsView(done.sum(), doneItems), OrderTotalsView(canc.sum(), cancItems),
                fee.setScale(2, RoundingMode.HALF_UP), unpaid, free,
            )
        }

        /** Turnover (流水) = sales of orders not canceled, by creation bucket. */
        fun salesStatsOf(range: DateRange, b: Buckets, rows: List<OrderChartRow>): SalesStatsView {
            val n = b.labels.size
            val amounts = Array(n) { BigDecimal.ZERO }
            var count = 0
            for (r in rows) {
                if (r.canceledAt != null) continue
                val i = b.indexOf(r.createdAt)
                if (i !in 0 until n) continue
                amounts[i] += r.salesPrice
                count++
            }
            val points = b.labels.mapIndexed { i, l -> SalesPointView(l, amounts[i].setScale(2, RoundingMode.HALF_UP)) }
            return SalesStatsView(
                range, b.start.toLocalDate().toString(), b.end.toLocalDate().minusDays(1).toString(), points,
                amounts.fold(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP), count,
            )
        }
    }
}

fun ProductQuestion.view() = QuestionView(id!!, status, userName, userAge, askedAt, productName, content, productId, answer, answeredAt)
