package com.healthplus.shop.shop

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.shop.domain.DateRange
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
    val userAge: Int,
    val askedAt: Instant,
    val product: String,
    val content: String,
)

/** Chart buckets: hours of today, or days of the range, in the caller's time zone. */
class Buckets(val start: ZonedDateTime, val end: ZonedDateTime, val hourly: Boolean, val labels: List<String>) {
    fun indexOf(t: Instant): Int {
        val z = t.atZone(start.zone)
        val i = if (hourly) ChronoUnit.HOURS.between(start, z) else ChronoUnit.DAYS.between(start.toLocalDate(), z.toLocalDate())
        return i.toInt()
    }

    companion object {
        private val DAY = DateTimeFormatter.ofPattern("MM-dd")

        fun of(range: DateRange, now: ZonedDateTime): Buckets {
            val today = now.toLocalDate()
            val first: LocalDate = when (range) {
                DateRange.TODAY -> today
                DateRange.LAST_7_DAYS -> today.minusDays(6)
                DateRange.THIS_WEEK -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                DateRange.THIS_MONTH -> today.withDayOfMonth(1)
                DateRange.LAST_30_DAYS -> today.minusDays(29)
            }
            val start = first.atStartOfDay(now.zone)
            val end = today.plusDays(1).atStartOfDay(now.zone)
            return if (range == DateRange.TODAY) {
                Buckets(start, end, true, (0..now.hour).map { "%02d".format(it) })
            } else {
                Buckets(start, end, false, generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }.map { DAY.format(it) }.toList())
            }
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

    @Transactional(readOnly = true)
    fun questions(shopId: Long, page: Int, size: Int): PageResult<QuestionView> =
        questions.findByShopId(shopId, pageRequest(page, size, Sort.by(Sort.Order.desc("askedAt"), Sort.Order.desc("id"))))
            .toResult { it.view() }

    /** Order status section. Short cache: the figures may lag new orders by up to the cache TTL. */
    @Transactional(readOnly = true)
    @Cacheable(cacheNames = ["orderStats"], key = "#shopId + ':' + #range + ':' + #zone")
    fun orderStats(shopId: Long, range: DateRange, zone: String): OrderStatsView {
        val b = Buckets.of(range, ZonedDateTime.now(clock.withZone(zoneOf(zone))))
        return orderStatsOf(range, b, orders.chartRows(shopId, b.start.toInstant(), b.end.toInstant()))
    }

    @Transactional(readOnly = true)
    @Cacheable(cacheNames = ["salesStats"], key = "#shopId + ':' + #range + ':' + #zone")
    fun salesStats(shopId: Long, range: DateRange, zone: String): SalesStatsView {
        val b = Buckets.of(range, ZonedDateTime.now(clock.withZone(zoneOf(zone))))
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

fun ProductQuestion.view() = QuestionView(id!!, status, userName, userAge, askedAt, productName, content)
