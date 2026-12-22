package com.healthplus.statistics.stats

import com.healthplus.common.error.ApiException
import com.healthplus.statistics.support.utc
import com.healthplus.statistics.domain.CountUnit
import com.healthplus.statistics.domain.Currency
import com.healthplus.statistics.domain.DelivererAffiliation
import com.healthplus.statistics.domain.ListingStatus
import com.healthplus.statistics.domain.OrderStatus
import com.healthplus.statistics.domain.ProductKind
import com.healthplus.statistics.domain.ProductRepository
import com.healthplus.statistics.domain.ShopRepository
import com.healthplus.statistics.domain.SummaryRange
import com.healthplus.statistics.domain.VisitorNetwork
import com.healthplus.statistics.domain.csv
import org.springframework.cache.annotation.Cacheable
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.io.Serializable
import java.math.BigDecimal
import java.math.RoundingMode
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

// ---- Views (android domain/Analytics.kt) ----

enum class SaleOrderKind { SUBMITTED, COMPLETED, REJECTED }

enum class StatsOrderStatus { SUBMITTED, ACCEPTED, WAITING, DELIVERING, COMPLETED, CANCELED }

enum class DeliveryState { IN_PROGRESS, COMPLETED, CANCELED }

data class SaleTotalView(val orders: Int, val products: Int, val amount: BigDecimal) : Serializable

data class SaleStatusView(
    val range: SummaryRange, val labels: List<String>, val amounts: Map<Currency, List<BigDecimal>>,
    val totals: Map<SaleOrderKind, Map<Currency, SaleTotalView>>,
) : Serializable

data class CountRoundView(val start: LocalDate, val end: LocalDate, val values: List<Double>) : Serializable

data class VisitorsView(val range: SummaryRange, val unit: CountUnit, val labels: List<String>, val current: CountRoundView, val previous: CountRoundView) : Serializable

data class EarningRoundView(
    val start: LocalDate, val end: LocalDate, val days: Int, val orders: Int, val salePrice: BigDecimal, val deliveryFee: BigDecimal,
    val saleValues: List<BigDecimal>, val feeValues: List<BigDecimal>, val orderValues: List<Double>,
    val cancelled: Int, val completed: Int, val clients: Int, val saleCount: Int,
) : Serializable

data class EarningsView(
    val range: SummaryRange, val unit: CountUnit, val currency: Currency, val labels: List<String>, val current: EarningRoundView, val previous: EarningRoundView,
) : Serializable

data class EarningDayView(val date: LocalDate, val currency: Currency, val salePrice: BigDecimal, val completedOrders: Int, val deliveryFee: BigDecimal) : Serializable

data class StatsOrderItemView(val name: String, val quantity: Int) : Serializable

data class StatsOrderView(
    val number: String, val time: Instant, val status: StatsOrderStatus, val client: String, val phone: String, val items: List<StatsOrderItemView>,
    val salePrice: BigDecimal, val deliveryFee: BigDecimal, val currency: Currency,
) : Serializable

data class SearchWordView(val rank: Int, val word: String, val count: Int, val lastWeek: Int) : Serializable

/** [lastVisit] is the client's latest order time (the platform records visits per shop, not per client). */
data class StatsClientView(
    val name: String, val username: String, val currency: Currency, val orders: Int, val salePrice: BigDecimal, val lastVisit: Instant,
    val lastOrder: LocalDate, val region: String, val address: String,
) : Serializable

data class StatsDelivererView(
    val id: Long, val name: String, val phone: String, val affiliation: DelivererAffiliation, val inProgress: Int, val completed: Int, val canceled: Int,
    val onTime: Int,
) : Serializable

data class DeliveryRecordView(
    val delivererId: Long, val date: LocalDate, val status: DeliveryState, val paid: Int, val free: Int, val acceptedFee: BigDecimal,
    val outputFee: BigDecimal, val canceled: Int,
) : Serializable

data class DeliveryStatsView(val deliverers: List<StatsDelivererView>, val records: List<DeliveryRecordView>, val regions: List<RegionRecordView>) : Serializable

data class RegionRecordView(val region: String, val date: LocalDate, val count: Int) : Serializable

data class InspectionView(val name: String, val reviews: Int, val inventory: Int, val products: Int, val kinds: Set<ProductKind>) : Serializable

data class LookingView(val name: String, val success: Int, val fail: Int, val workMinutes: Int, val refunds: Int, val usedSeconds: Int) : Serializable

data class CheckingView(val name: String, val packages: Int, val success: Int, val fail: Int) : Serializable

data class EmployeeStatsView(val inspections: List<InspectionView>, val lookings: List<LookingView>, val checkings: List<CheckingView>) : Serializable

data class ProductStatView(val listing: ProductView, val visitors: Int, val salesCount: Int, val salesAmount: BigDecimal, val orders: Int) : Serializable

data class ProductHistoryPointView(val label: String, val visitors: Int, val salesCount: Int, val salesAmount: BigDecimal, val orders: Int) : Serializable

data class ProductSaleOrderView(
    val number: String, val inventoryId: String, val productName: String, val createdAt: Instant, val completedAt: Instant?, val cost: BigDecimal?,
    val price: BigDecimal, val quantity: Int, val refundCount: Int, val refundAmount: BigDecimal,
) : Serializable

data class CreditView(val level: Int, val score: Int, val updatedAt: LocalDate?) : Serializable

/**
 * Analyze pages, computed from the shop's orders, deliveries, visits and staff work. Each call reads one or two
 * rounds (at most ~60 days) of one shop and adds them up here; results are cached for a minute (spring.cache TTL).
 */
@Service
class StatsService(
    private val jdbc: JdbcTemplate,
    private val shops: ShopRepository,
    private val products: ProductRepository,
    private val clock: Clock,
    private val staff: com.healthplus.statistics.clients.Staff,
) {
    // ---- Rounds and slots ----

    /** Inclusive days. */
    data class Round(val start: LocalDate, val end: LocalDate) {
        val days: Int get() = ChronoUnit.DAYS.between(start, end).toInt() + 1
        val single: Boolean get() = start == end
    }

    /** Points of a chart: hours of a single day, or days / weeks of a longer round. */
    private class Slots(val labels: List<String>, private val index: (LocalDateTime) -> Int?) {
        val size get() = labels.size
        fun of(t: LocalDateTime): Int? = index(t)?.takeIf { it in labels.indices }
    }

    private fun now(zone: ZoneId): LocalDateTime = LocalDateTime.ofInstant(Instant.now(clock), zone)

    fun rounds(range: SummaryRange, today: LocalDate): Pair<Round, Round> = when (range) {
        SummaryRange.TODAY -> Round(today, today) to Round(today.minusDays(1), today.minusDays(1))
        SummaryRange.YESTERDAY -> today.minusDays(1).let { Round(it, it) } to today.minusDays(2).let { Round(it, it) }
        SummaryRange.THIS_WEEK -> {
            val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            Round(monday, today) to Round(monday.minusDays(7), today.minusDays(7))
        }
        SummaryRange.THIS_MONTH -> {
            val last = today.minusMonths(1)
            Round(today.withDayOfMonth(1), today) to Round(last.withDayOfMonth(1), last.withDayOfMonth(minOf(today.dayOfMonth, last.lengthOfMonth())))
        }
        SummaryRange.LAST_7_DAYS -> Round(today.minusDays(6), today) to Round(today.minusDays(13), today.minusDays(7))
        SummaryRange.LAST_30_DAYS -> Round(today.minusDays(29), today) to Round(today.minusDays(59), today.minusDays(30))
    }

    private fun slots(r: Round, unit: CountUnit, now: LocalDateTime): Slots {
        if (r.single) {
            val hours = if (r.start == now.toLocalDate()) now.hour + 1 else 24
            return Slots((0 until hours).map { "%02d:00".format(it) }) { t -> if (t.toLocalDate() == r.start) t.hour else null }
        }
        val days = (0 until r.days).map { r.start.plusDays(it.toLong()) }
        return if (unit == CountUnit.BY_DAY) Slots(days.map { it.format(MD) }) { t -> ChronoUnit.DAYS.between(r.start, t.toLocalDate()).toInt() }
        else Slots(days.chunked(7).map { it.first().format(MD) }) { t -> (ChronoUnit.DAYS.between(r.start, t.toLocalDate()) / 7).toInt() }
    }

    // ---- Raw rows ----

    private class OrderRow(
        val id: Long, val orderNo: String, val status: OrderStatus, val client: String, val phone: String, val username: String?, val address: String,
        val region: String?, val currency: Currency, val sales: BigDecimal, val fee: BigDecimal, val itemCount: Int, val created: Instant,
        val arrived: Instant?, val canceled: Instant?, val delivererId: Long?, val requested: Instant,
    ) {
        val isCanceled get() = status == OrderStatus.CANCELED
    }

    private fun ts(rs: ResultSet, col: String): Instant? = rs.getTimestamp(col)?.toLocalDateTime()?.toInstant(ZoneOffset.UTC)

    private fun from(day: LocalDate, zone: ZoneId): Timestamp = utc(day.atStartOfDay(zone).toInstant())

    private fun orders(shopId: Long, start: LocalDate, end: LocalDate, zone: ZoneId): List<OrderRow> = orders("created_at", shopId, start, end, zone)

    /** The shop's orders whose [column] (created_at or arrived_at) falls from [start] to [end], days in [zone]. */
    private fun orders(column: String, shopId: Long, start: LocalDate, end: LocalDate, zone: ZoneId): List<OrderRow> = jdbc.query(
        "SELECT id, order_no, status, client_name, contact_phone, client_username, address, region, currency, sales_price, delivery_fee, item_count, " +
            "created_at, arrived_at, canceled_at, deliverer_id, delivery_request_at FROM orders WHERE shop_id = ? AND $column >= ? AND $column < ?",
        { rs, _ ->
            OrderRow(
                rs.getLong("id"), rs.getString("order_no"), OrderStatus.valueOf(rs.getString("status")), rs.getString("client_name"),
                rs.getString("contact_phone"), rs.getString("client_username"), rs.getString("address"), rs.getString("region"),
                Currency.valueOf(rs.getString("currency")), rs.getBigDecimal("sales_price"), rs.getBigDecimal("delivery_fee"), rs.getInt("item_count"),
                ts(rs, "created_at")!!, ts(rs, "arrived_at"), ts(rs, "canceled_at"), rs.getLong("deliverer_id").takeIf { !rs.wasNull() },
                ts(rs, "delivery_request_at")!!,
            )
        },
        shopId, from(start, zone), from(end.plusDays(1), zone),
    )

    /**
     * Earnings: the orders delivered (arrived_at) from [start] to [end], whenever they were placed. An order earns on the
     * day it is completed, so unpaid, unprocessed, accepted and still-delivering orders are not earnings yet.
     */
    private fun completedOrders(shopId: Long, start: LocalDate, end: LocalDate, zone: ZoneId): List<OrderRow> =
        orders("arrived_at", shopId, start, end, zone).filter { !it.isCanceled && it.arrived != null }

    private fun local(t: Instant, zone: ZoneId) = LocalDateTime.ofInstant(t, zone)

    // ---- Analyze summary ----

    @Cacheable(cacheNames = [CACHE], key = "'sale:' + #shopId + ':' + #range + ':' + T(String).valueOf(#zone)")
    @Transactional(readOnly = true)
    fun saleStatus(shopId: Long, range: SummaryRange, zone: ZoneId): SaleStatusView {
        val now = now(zone)
        val (cur, _) = rounds(range, now.toLocalDate())
        val slots = slots(cur, CountUnit.BY_DAY, now)
        val rows = orders(shopId, cur.start, cur.end, zone)
        val amounts = Currency.values().associateWith { c ->
            val v = MutableList(slots.size) { BigDecimal.ZERO }
            rows.filter { it.currency == c && !it.isCanceled }.forEach { o -> slots.of(local(o.created, zone))?.let { v[it] = v[it] + o.sales } }
            v.map { it.setScale(2, RoundingMode.HALF_UP) }
        }
        fun total(list: List<OrderRow>) = SaleTotalView(list.size, list.sumOf { it.itemCount }, list.fold(BigDecimal.ZERO) { a, o -> a + o.sales }.setScale(2))
        val totals = mapOf(
            SaleOrderKind.SUBMITTED to Currency.values().associateWith { c -> total(rows.filter { it.currency == c }) },
            SaleOrderKind.COMPLETED to Currency.values().associateWith { c -> total(rows.filter { it.currency == c && it.arrived != null }) },
            SaleOrderKind.REJECTED to Currency.values().associateWith { c -> total(rows.filter { it.currency == c && it.isCanceled }) },
        )
        return SaleStatusView(range, slots.labels, amounts, totals)
    }

    @Transactional(readOnly = true)
    fun credit(shopId: Long): CreditView = shops.findById(shopId).map { CreditView(it.creditLevel, it.creditScore, it.creditUpdated) }
        .orElseThrow { ApiException.notFound("Shop") }

    // ---- Visitors ----

    /** Storefront visitors ([network] null = both networks) for the round and the previous one. */
    @Cacheable(cacheNames = [CACHE], key = "'visit:' + #shopId + ':' + #range + ':' + #unit + ':' + #network + ':' + T(String).valueOf(#zone)")
    @Transactional(readOnly = true)
    fun visitors(shopId: Long, range: SummaryRange, unit: CountUnit, network: VisitorNetwork?, zone: ZoneId): VisitorsView {
        val now = now(zone)
        val (cur, prev) = rounds(range, now.toLocalDate())
        fun col() = when (network) { null -> "wired + mobile"; VisitorNetwork.FIXED -> "wired"; VisitorNetwork.MOBILE -> "mobile" }
        fun values(r: Round): Pair<List<String>, List<Double>> {
            val s = slots(r, unit, now)
            val v = DoubleArray(s.size)
            if (r.single) {
                jdbc.query("SELECT hour_at, ${col()} AS n FROM shop_hourly_visits WHERE shop_id = ? AND hour_at >= ? AND hour_at < ?", { rs, _ ->
                    s.of(local(ts(rs, "hour_at")!!, zone))?.let { v[it] += rs.getInt("n").toDouble() }
                }, shopId, from(r.start, zone), from(r.end.plusDays(1), zone))
            } else {
                jdbc.query("SELECT day, ${col()} AS n FROM shop_daily_visits WHERE shop_id = ? AND day BETWEEN ? AND ?", { rs, _ ->
                    s.of(rs.getDate("day").toLocalDate().atStartOfDay())?.let { v[it] += rs.getInt("n").toDouble() }
                }, shopId, java.sql.Date.valueOf(r.start), java.sql.Date.valueOf(r.end))
            }
            return s.labels to v.toList()
        }
        val (labels, c) = values(cur)
        val (_, p) = values(prev)
        return VisitorsView(range, unit, labels, CountRoundView(cur.start, cur.end, c), CountRoundView(prev.start, prev.end, p))
    }

    // ---- Earnings, orders and clients ----

    @Cacheable(cacheNames = [CACHE], key = "'earn:' + #shopId + ':' + #range + ':' + #unit + ':' + #currency + ':' + T(String).valueOf(#zone)")
    @Transactional(readOnly = true)
    fun earnings(shopId: Long, range: SummaryRange, unit: CountUnit, currency: Currency, zone: ZoneId): EarningsView {
        val now = now(zone)
        val (cur, prev) = rounds(range, now.toLocalDate())
        val first = minOf(cur.start, prev.start)
        val last = maxOf(cur.end, prev.end)
        // Orders placed (order counts, canceled, clients) and orders completed (the money, completed count, products sold).
        val all = orders(shopId, first, last, zone).filter { it.currency == currency }
        val done = completedOrders(shopId, first, last, zone).filter { it.currency == currency }
        fun inRound(t: Instant, r: Round) = local(t, zone).toLocalDate().let { d -> !d.isBefore(r.start) && !d.isAfter(r.end) }
        fun round(r: Round): Pair<List<String>, EarningRoundView> {
            val s = slots(r, unit, now)
            val rows = all.filter { inRound(it.created, r) }
            val earned = done.filter { inRound(it.arrived!!, r) }
            val sale = MutableList(s.size) { BigDecimal.ZERO }
            val fee = MutableList(s.size) { BigDecimal.ZERO }
            val count = DoubleArray(s.size)
            rows.forEach { o -> s.of(local(o.created, zone))?.let { count[it] += 1.0 } }
            earned.forEach { o ->
                val i = s.of(local(o.arrived!!, zone)) ?: return@forEach
                sale[i] = sale[i] + o.sales; fee[i] = fee[i] + o.fee
            }
            return s.labels to EarningRoundView(
                r.start, r.end, r.days, rows.size, money(earned.fold(BigDecimal.ZERO) { a, o -> a + o.sales }), money(earned.fold(BigDecimal.ZERO) { a, o -> a + o.fee }),
                sale.map(::money), fee.map(::money), count.toList(), rows.count { it.isCanceled }, earned.size,
                rows.map { it.username ?: it.client }.distinct().size, earned.sumOf { it.itemCount },
            )
        }
        val (labels, c) = round(cur)
        val (_, p) = round(prev)
        return EarningsView(range, unit, currency, labels, c, p)
    }

    /** One entry per day of the round, newest first: what the orders completed that day earned. */
    @Cacheable(cacheNames = [CACHE], key = "'days:' + #shopId + ':' + #range + ':' + #currency + ':' + T(String).valueOf(#zone)")
    @Transactional(readOnly = true)
    fun earningDays(shopId: Long, range: SummaryRange, currency: Currency, zone: ZoneId): List<EarningDayView> {
        val (cur, _) = rounds(range, now(zone).toLocalDate())
        val byDay = completedOrders(shopId, cur.start, cur.end, zone).filter { it.currency == currency }
            .groupBy { local(it.arrived!!, zone).toLocalDate() }
        return (0 until cur.days).map { cur.end.minusDays(it.toLong()) }.map { d ->
            val rows = byDay[d].orEmpty()
            EarningDayView(d, currency, money(rows.fold(BigDecimal.ZERO) { a, o -> a + o.sales }), rows.size,
                money(rows.fold(BigDecimal.ZERO) { a, o -> a + o.fee }))
        }
    }

    /** Orders of the round (one currency, or both when null), newest first, with their products. */
    @Cacheable(cacheNames = [CACHE], key = "'orders:' + #shopId + ':' + #range + ':' + #currency + ':' + T(String).valueOf(#zone)")
    @Transactional(readOnly = true)
    fun orderList(shopId: Long, range: SummaryRange, currency: Currency?, zone: ZoneId): List<StatsOrderView> {
        val (cur, _) = rounds(range, now(zone).toLocalDate())
        val rows = orders(shopId, cur.start, cur.end, zone).filter { currency == null || it.currency == currency }.sortedByDescending { it.created }
        val items = HashMap<Long, MutableList<StatsOrderItemView>>()
        rows.map { it.id }.chunked(900).forEach { ids ->
            jdbc.query("SELECT order_id, product_name, quantity FROM order_items WHERE order_id IN (${ids.joinToString(",") { "?" }}) ORDER BY id", { rs, _ ->
                items.getOrPut(rs.getLong(1)) { mutableListOf() } += StatsOrderItemView(rs.getString(2), rs.getInt(3))
            }, *ids.toTypedArray())
        }
        return rows.map { o ->
            StatsOrderView(o.orderNo, o.created, statusOf(o), o.client, o.phone, items[o.id].orEmpty(), o.sales, o.fee, o.currency)
        }
    }

    /** Clients who ordered in the round, per currency; most orders first. */
    @Cacheable(cacheNames = [CACHE], key = "'clients:' + #shopId + ':' + #range + ':' + T(String).valueOf(#zone)")
    @Transactional(readOnly = true)
    fun clients(shopId: Long, range: SummaryRange, zone: ZoneId): List<StatsClientView> {
        val (cur, _) = rounds(range, now(zone).toLocalDate())
        return orders(shopId, cur.start, cur.end, zone).groupBy { (it.username ?: it.phone) to it.currency }.map { (key, list) ->
            val last = list.maxByOrNull { it.created }!!
            val live = list.filterNot { it.isCanceled }
            StatsClientView(last.client, key.first, key.second, list.size, money(live.fold(BigDecimal.ZERO) { a, o -> a + o.sales }), last.created,
                local(last.created, zone).toLocalDate(), last.region.orEmpty(), last.address)
        }.sortedWith(compareByDescending<StatsClientView> { it.orders }.thenByDescending { it.lastOrder })
    }

    // ---- Deliveries ----

    @Cacheable(cacheNames = [CACHE], key = "'deliv:' + #shopId + ':' + #range + ':' + T(String).valueOf(#zone)")
    @Transactional(readOnly = true)
    fun deliveries(shopId: Long, range: SummaryRange, zone: ZoneId): DeliveryStatsView {
        val (cur, _) = rounds(range, now(zone).toLocalDate())
        // Deliverers live in staff-service.
        val people = staff.ofShop(shopId).filter { it.kind == "DELIVERER" }.map {
            Triple(it.id, it.name, it.phones.firstOrNull().orEmpty()) to (it.affiliation?.let(DelivererAffiliation::valueOf) ?: DelivererAffiliation.SHOP)
        }.associateBy { it.first.first }
        val rows = orders(shopId, cur.start, cur.end, zone).filter { it.delivererId != null && it.delivererId in people }
        val records = rows.groupBy { it.delivererId!! to local(it.created, zone).toLocalDate() }.map { (key, list) ->
            val aff = people.getValue(key.first).second
            val canceled = list.count { it.isCanceled }
            val completed = list.count { it.arrived != null }
            val inProgress = list.size - canceled - completed
            val delivered = list.filterNot { it.isCanceled }
            DeliveryRecordView(
                key.first, key.second,
                when { inProgress > 0 -> DeliveryState.IN_PROGRESS; completed == 0 -> DeliveryState.CANCELED; else -> DeliveryState.COMPLETED },
                delivered.count { it.fee.signum() > 0 }, delivered.count { it.fee.signum() == 0 }, money(delivered.fold(BigDecimal.ZERO) { a, o -> a + o.fee }),
                money(PAYOUT.getValue(aff).multiply(BigDecimal(completed))), canceled,
            )
        }.sortedWith(compareByDescending<DeliveryRecordView> { it.date }.thenBy { people[it.delivererId]?.first?.second })
        val deliverers = people.values.map { (info, aff) ->
            val list = rows.filter { it.delivererId == info.first }
            val completed = list.filter { it.arrived != null }
            StatsDelivererView(info.first, info.second, mask(info.third), aff, list.size - completed.size - list.count { it.isCanceled }, completed.size,
                list.count { it.isCanceled }, completed.count { !it.arrived!!.isAfter(it.requested) })
        }.sortedWith(compareByDescending<StatsDelivererView> { it.inProgress + it.completed + it.canceled }.thenBy { it.name })
        val regions = rows.groupBy { local(it.created, zone).toLocalDate() to (it.region ?: "—") }
            .map { (k, list) -> RegionRecordView(k.second, k.first, list.size) }
            .sortedWith(compareByDescending<RegionRecordView> { it.date }.thenByDescending { it.count })
        return DeliveryStatsView(deliverers, records, regions)
    }

    // ---- Employees ----

    @Cacheable(cacheNames = [CACHE], key = "'staff:' + #shopId + ':' + #range + ':' + T(String).valueOf(#zone)")
    @Transactional(readOnly = true)
    fun employees(shopId: Long, range: SummaryRange, zone: ZoneId): EmployeeStatsView {
        val (cur, _) = rounds(range, now(zone).toLocalDate())
        class Sum(val name: String) {
            var reviews = 0; var inventory = 0; var products = 0; val kinds = mutableSetOf<ProductKind>()
            var lookOk = 0; var lookFail = 0; var minutes = 0; var refunds = 0; var seconds = 0; var packages = 0; var checkOk = 0; var checkFail = 0
        }
        val sums = LinkedHashMap<Long, Sum>()
        val names = staff.ofShop(shopId).associate { it.id to it.name }
        jdbc.query(
            "SELECT w.staff_id, w.reviews, w.inventory, w.products, w.kinds, w.look_success, w.look_fail, w.work_minutes, w.refunds, w.used_seconds, " +
                "w.packages, w.check_success, w.check_fail FROM staff_daily_work w " +
                "WHERE w.shop_id = ? AND w.day BETWEEN ? AND ?",
            { rs, _ ->
                val name = names[rs.getLong(1)] ?: return@query
                val s = sums.getOrPut(rs.getLong(1)) { Sum(name) }
                s.reviews += rs.getInt(2); s.inventory += rs.getInt(3); s.products += rs.getInt(4)
                rs.getString(5).csv().forEach { k -> runCatching { ProductKind.valueOf(k) }.getOrNull()?.let(s.kinds::add) }
                s.lookOk += rs.getInt(6); s.lookFail += rs.getInt(7); s.minutes += rs.getInt(8); s.refunds += rs.getInt(9); s.seconds += rs.getInt(10)
                s.packages += rs.getInt(11); s.checkOk += rs.getInt(12); s.checkFail += rs.getInt(13)
            },
            shopId, java.sql.Date.valueOf(cur.start), java.sql.Date.valueOf(cur.end),
        )
        val all = sums.values
        return EmployeeStatsView(
            all.filter { it.reviews > 0 }.map { InspectionView(it.name, it.reviews, it.inventory, it.products, it.kinds) }.sortedByDescending { it.reviews },
            all.filter { it.lookOk + it.lookFail > 0 }.map { LookingView(it.name, it.lookOk, it.lookFail, it.minutes, it.refunds, it.seconds) }
                .sortedByDescending { it.success + it.fail },
            all.filter { it.packages > 0 }.map { CheckingView(it.name, it.packages, it.checkOk, it.checkFail) }.sortedByDescending { it.packages },
        )
    }

    // ---- Search words ----

    /** Words searched in the shop in the last 30 days, most first, with last week's count. */
    @Cacheable(cacheNames = [CACHE], key = "'words:' + #shopId + ':' + T(String).valueOf(#zone)")
    @Transactional(readOnly = true)
    fun searchWords(shopId: Long, zone: ZoneId): List<SearchWordView> {
        val today = now(zone).toLocalDate()
        val lastWeekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusDays(7)
        val rows = jdbc.query(
            "SELECT word, SUM(hits) AS total, SUM(CASE WHEN day BETWEEN ? AND ? THEN hits ELSE 0 END) AS last_week FROM search_words " +
                "WHERE shop_id = ? AND day > ? GROUP BY word",
            { rs, _ -> Triple(rs.getString(1), rs.getInt(2), rs.getInt(3)) },
            java.sql.Date.valueOf(lastWeekStart), java.sql.Date.valueOf(lastWeekStart.plusDays(6)), shopId, java.sql.Date.valueOf(today.minusDays(30)),
        )
        return rows.sortedWith(compareByDescending<Triple<String, Int, Int>> { it.second }.thenBy { it.first })
            .mapIndexed { i, (w, n, last) -> SearchWordView(i + 1, w, n, last) }
    }

    // ---- Products ----

    private class Sale(var count: Int = 0, var amount: BigDecimal = BigDecimal.ZERO, val orders: MutableSet<Long> = HashSet())

    private fun productSales(shopId: Long, r: Round, zone: ZoneId, productId: Long?): List<Triple<Long, LocalDateTime, Triple<Long, Int, BigDecimal>>> = jdbc.query(
        "SELECT i.product_id, o.created_at, o.id, i.quantity, i.unit_price FROM order_items i JOIN orders o ON o.id = i.order_id " +
            "WHERE o.shop_id = ? AND o.created_at >= ? AND o.created_at < ? AND o.status <> 'CANCELED' AND i.product_id IS NOT NULL" +
            (if (productId != null) " AND i.product_id = ?" else ""),
        { rs, _ -> Triple(rs.getLong(1), local(ts(rs, "created_at")!!, zone), Triple(rs.getLong(3), rs.getInt(4), rs.getBigDecimal(5))) },
        *listOfNotNull(shopId, from(r.start, zone), from(r.end.plusDays(1), zone), productId).toTypedArray(),
    )

    /** Visitors per product (single day: from the hourly table). [slotOf] null = the whole round. */
    private fun productVisits(shopId: Long, r: Round, zone: ZoneId, productId: Long?, each: (Long, LocalDateTime, Int) -> Unit) {
        val only = if (productId != null) " AND product_id = ?" else ""
        if (r.single) {
            jdbc.query("SELECT product_id, hour_at, visitors FROM product_hourly_visits WHERE shop_id = ? AND hour_at >= ? AND hour_at < ?$only", { rs, _ ->
                each(rs.getLong(1), local(ts(rs, "hour_at")!!, zone), rs.getInt(3))
            }, *listOfNotNull(shopId, from(r.start, zone), from(r.end.plusDays(1), zone), productId).toTypedArray())
        } else {
            jdbc.query("SELECT product_id, day, visitors FROM product_daily_visits WHERE shop_id = ? AND day BETWEEN ? AND ?$only", { rs, _ ->
                each(rs.getLong(1), rs.getDate(2).toLocalDate().atStartOfDay(), rs.getInt(3))
            }, *listOfNotNull(shopId, java.sql.Date.valueOf(r.start), java.sql.Date.valueOf(r.end), productId).toTypedArray())
        }
    }

    /** Products not in the trash, with their figures for the round; most visited first. */
    @Cacheable(cacheNames = [CACHE], key = "'prod:' + #shopId + ':' + #range + ':' + #kind + ':' + #q + ':' + T(String).valueOf(#zone)")
    @Transactional(readOnly = true)
    fun productStats(shopId: Long, range: SummaryRange, kind: ProductKind?, q: String?, zone: ZoneId): List<ProductStatView> {
        val (cur, _) = rounds(range, now(zone).toLocalDate())
        val text = q?.trim().orEmpty()
        val list = products.findAll(org.springframework.data.jpa.domain.Specification<com.healthplus.statistics.domain.Product> { root, _, cb ->
            cb.and(cb.equal(root.get<Long>("shopId"), shopId), root.get<ListingStatus>("listingStatus").`in`(ListingStatus.SELLING, ListingStatus.BANNED))
        }).filter { p ->
            (kind == null || p.kind == kind) && (text.isEmpty() || p.name.contains(text, true) || p.productNo.contains(text, true) || p.inventoryId.contains(text, true))
        }
        val sales = HashMap<Long, Sale>()
        productSales(shopId, cur, zone, null).forEach { (pid, _, s) ->
            val x = sales.getOrPut(pid) { Sale() }
            x.count += s.second; x.amount += s.third.multiply(BigDecimal(s.second)); x.orders += s.first
        }
        val visits = HashMap<Long, Int>()
        productVisits(shopId, cur, zone, null) { pid, _, n -> visits[pid] = (visits[pid] ?: 0) + n }
        return list.map { p ->
            val s = sales[p.id]
            ProductStatView(p.view(), visits[p.id] ?: 0, s?.count ?: 0, money(s?.amount ?: BigDecimal.ZERO), s?.orders?.size ?: 0)
        }.sortedWith(compareByDescending<ProductStatView> { it.visitors }.thenByDescending { it.salesCount })
    }

    /** The product's figures per hour (Today / Yesterday) or per day, newest first. */
    @Transactional(readOnly = true)
    fun productHistory(shopId: Long, productId: Long, range: SummaryRange, zone: ZoneId): List<ProductHistoryPointView> {
        listing(shopId, productId)
        val now = now(zone)
        val (cur, _) = rounds(range, now.toLocalDate())
        val s = slots(cur, CountUnit.BY_DAY, now)
        val labels = if (cur.single) s.labels else (0 until cur.days).map { cur.start.plusDays(it.toLong()).toString() }
        val sale = Array(s.size) { Sale() }
        productSales(shopId, cur, zone, productId).forEach { (_, t, x) ->
            s.of(t)?.let { sale[it].count += x.second; sale[it].amount += x.third.multiply(BigDecimal(x.second)); sale[it].orders += x.first }
        }
        val visits = IntArray(s.size)
        productVisits(shopId, cur, zone, productId) { _, t, n -> s.of(t)?.let { visits[it] += n } }
        return labels.indices.map { i -> ProductHistoryPointView(labels[i], visits[i], sale[i].count, money(sale[i].amount), sale[i].orders.size) }.asReversed()
    }

    /** The product's order lines in the round, newest first; a canceled order counts as refunded. */
    @Transactional(readOnly = true)
    fun productOrders(shopId: Long, productId: Long, range: SummaryRange, zone: ZoneId): List<ProductSaleOrderView> {
        val p = listing(shopId, productId)
        val (cur, _) = rounds(range, now(zone).toLocalDate())
        return jdbc.query(
            "SELECT o.order_no, o.created_at, o.arrived_at, o.status, i.inventory_id, i.product_name, i.quantity, i.unit_price FROM order_items i " +
                "JOIN orders o ON o.id = i.order_id WHERE o.shop_id = ? AND i.product_id = ? AND o.created_at >= ? AND o.created_at < ? ORDER BY o.created_at DESC",
            { rs, _ ->
                val qty = rs.getInt("quantity")
                val price = rs.getBigDecimal("unit_price")
                val refunded = if (rs.getString("status") == OrderStatus.CANCELED.name) qty else 0
                ProductSaleOrderView(
                    rs.getString("order_no"), rs.getString("inventory_id"), rs.getString("product_name"), ts(rs, "created_at")!!, ts(rs, "arrived_at"),
                    p.costPrice, price, qty, refunded, money(price.multiply(BigDecimal(refunded))),
                )
            },
            shopId, productId, from(cur.start, zone), from(cur.end.plusDays(1), zone),
        )
    }

    @Transactional(readOnly = true)
    fun product(shopId: Long, productId: Long): ProductView = listing(shopId, productId).view()

    private fun listing(shopId: Long, id: Long) =
        products.findByIdAndShopId(id, shopId)?.takeIf { it.listingStatus != null } ?: throw ApiException.notFound("Listing")

    private fun statusOf(o: OrderRow): StatsOrderStatus = when {
        o.isCanceled -> StatsOrderStatus.CANCELED
        o.arrived != null -> StatsOrderStatus.COMPLETED
        o.status == OrderStatus.PROGRESSING -> StatsOrderStatus.DELIVERING
        o.status == OrderStatus.REQUEST -> StatsOrderStatus.WAITING
        o.status == OrderStatus.ACCEPTED -> StatsOrderStatus.ACCEPTED
        else -> StatsOrderStatus.SUBMITTED
    }

    companion object {
        const val CACHE = "stats"
        private val MD: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")

        /** What one completed delivery costs the shop, by who delivers it. */
        val PAYOUT: Map<DelivererAffiliation, BigDecimal> = mapOf(
            DelivererAffiliation.SHOP to BigDecimal("5.00"), DelivererAffiliation.DADA to BigDecimal("6.50"), DelivererAffiliation.MEITUAN to BigDecimal("6.50"),
            DelivererAffiliation.SF_EXPRESS to BigDecimal("7.50"), DelivererAffiliation.JD_LOGISTICS to BigDecimal("7.50"),
        )

        fun money(v: BigDecimal): BigDecimal = v.setScale(2, RoundingMode.HALF_UP)

        /** 13812345678 → 138****5678 */
        fun mask(phone: String) = if (phone.length == 11) phone.take(3) + "****" + phone.takeLast(4) else phone
    }
}
