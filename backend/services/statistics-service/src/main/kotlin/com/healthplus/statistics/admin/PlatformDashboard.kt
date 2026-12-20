package com.healthplus.statistics.admin

import com.healthplus.common.error.ApiException
import com.healthplus.statistics.clients.Shops
import com.healthplus.statistics.clients.Staff
import com.healthplus.statistics.clients.Users
import com.healthplus.statistics.dashboard.Buckets
import com.healthplus.statistics.dashboard.Granularity
import com.healthplus.statistics.dashboard.OrderChartRow
import com.healthplus.statistics.dashboard.OrderStatsView
import com.healthplus.statistics.dashboard.SalesStatsView
import com.healthplus.statistics.dashboard.ShopCharts
import com.healthplus.statistics.domain.DateRange
import com.healthplus.statistics.domain.ListingStatus
import com.healthplus.statistics.domain.OrderStatus
import com.healthplus.statistics.domain.ProductKind
import com.healthplus.statistics.domain.ReviewStatus
import com.healthplus.statistics.domain.Shop
import com.healthplus.statistics.domain.ShopRepository
import com.healthplus.statistics.domain.ShopStatus
import com.healthplus.statistics.support.instant
import com.healthplus.statistics.support.utc
import com.healthplus.statistics.support.zone
import org.slf4j.LoggerFactory
import org.springframework.cache.annotation.Cacheable
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import java.io.Serializable
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime

// ---- Platform dashboard ----

data class TopShopView(val shopId: Long, val name: String, val orders: Long, val turnover: BigDecimal) : Serializable

/** The shop a dashboard is narrowed to. */
data class ShopRefView(val id: Long, val name: String, val status: ShopStatus) : Serializable

data class NamedCount(val name: String, val value: Long) : Serializable

data class CountDelta(val current: Long, val previous: Long, val change: Long, val changePct: Double?) : Serializable {
    companion object {
        fun of(current: Long, previous: Long) = CountDelta(
            current, previous, current - previous,
            if (previous == 0L) if (current == 0L) 0.0 else null else (current - previous) * 100.0 / previous,
        )
    }
}

data class MoneyDelta(val current: BigDecimal, val previous: BigDecimal, val change: BigDecimal, val changePct: Double?) : Serializable {
    companion object {
        fun of(current: BigDecimal, previous: BigDecimal): MoneyDelta {
            val change = current.subtract(previous)
            val pct = if (previous.compareTo(BigDecimal.ZERO) == 0) {
                if (current.compareTo(BigDecimal.ZERO) == 0) 0.0 else null
            } else change.multiply(BigDecimal(100)).divide(previous, 2, RoundingMode.HALF_UP).toDouble()
            return MoneyDelta(current, previous, change, pct)
        }
    }
}

data class ProductMetrics(
    val total: Long,
    val active: Long,
    val inactive: Long,
    val outOfStock: Long,
    val byKind: List<NamedCount>,
    val byListing: Map<String, Long>,
    val bestSellers: List<ProductPerfView>,
) : Serializable

data class ProductPerfView(val id: Long, val name: String, val kind: String, val sales: Long, val revenue: BigDecimal, val stock: Int) : Serializable

data class ShopMetrics(
    val total: Long,
    val active: Long,
    val suspended: Long,
    val closed: Long,
    val revenue: BigDecimal,
    val newInPeriod: Long,
    val withOrders: Long,
) : Serializable

data class UserMetrics(
    val total: Long,
    val active: Long,
    val inactive: Long,
    val newInPeriod: Long,
    val buyers: Long,
    val shopOwners: Long,
    val staff: Long,
) : Serializable

data class SalesMetrics(
    val orders: Long,
    val revenue: BigDecimal,
    val deliveryFees: BigDecimal,
    val shippingCosts: BigDecimal,
    val cogs: BigDecimal,
    val profit: BigDecimal,
    val avgOrder: BigDecimal,
    val items: Long,
) : Serializable

data class PriceMetrics(
    val listed: Long,
    val withMinPrice: Long,
    val avgPrice: BigDecimal,
    val avgMinPrice: BigDecimal,
    val discounted: Long,
    val changesInPeriod: Long,
    val promotionalOrders: Long,
) : Serializable

data class VisitorMetrics(
    val total: Long,
    val wired: Long,
    val mobile: Long,
    val productViews: Long,
    val shopsWithTraffic: Long,
    val productsViewed: Long,
) : Serializable

data class AddressMetrics(
    val shops: Long,
    val orders: Long,
    val buyerAddresses: Long,
    val byCountry: List<NamedCount>,
    val byProvince: List<NamedCount>,
    val byCity: List<NamedCount>,
) : Serializable

data class DeliveryMetrics(
    val total: Long,
    val pending: Long,
    val processing: Long,
    val delivered: Long,
    val delayed: Long,
    val failed: Long,
    val returned: Long,
) : Serializable

data class PeriodComparison(
    val currentStart: String,
    val currentEnd: String,
    val previousStart: String,
    val previousEnd: String,
    val revenue: MoneyDelta,
    val orders: CountDelta,
    val completed: CountDelta,
    val canceled: CountDelta,
    val users: CountDelta,
    val visitors: CountDelta,
    val productsSold: CountDelta,
    val newShops: CountDelta,
) : Serializable

data class DualChartPoint(val label: String, val current: BigDecimal, val previous: BigDecimal) : Serializable

data class StackedPoint(val label: String, val values: Map<String, Long>) : Serializable

data class DashboardCharts(
    val salesVsPrevious: List<DualChartPoint>,
    val visitorsOverTime: List<DualChartPoint>,
    val usersOverTime: List<NamedCount>,
    val stackedOrders: List<StackedPoint>,
    val orderStatus: List<NamedCount>,
    val deliveryStatus: List<NamedCount>,
    val productKinds: List<NamedCount>,
    val userTypes: List<NamedCount>,
    val salesByKind: List<NamedCount>,
    val shopStatus: List<NamedCount>,
) : Serializable

data class PlatformDashboardView(
    val shops: Map<String, Long>,
    val orders: Map<String, Long>,
    val listings: Map<String, Long>,
    val submissions: Map<String, Long>,
    val reviews: Map<String, Long>,
    val pendingMessages: Long,
    val pendingChanges: Long = 0,
    val orderStats: OrderStatsView,
    val salesStats: SalesStatsView,
    val topShops: List<TopShopView>,
    val generatedAt: Instant,
    /** Set when the dashboard shows one shop (then the counts and charts are that shop's). */
    val shop: ShopRefView? = null,
    /** HOUR, DAY or MONTH: what one chart point covers. */
    val granularity: String = "DAY",
    val products: ProductMetrics? = null,
    val shopMetrics: ShopMetrics? = null,
    val users: UserMetrics? = null,
    val sales: SalesMetrics? = null,
    val prices: PriceMetrics? = null,
    val visitors: VisitorMetrics? = null,
    val addresses: AddressMetrics? = null,
    val deliveries: DeliveryMetrics? = null,
    val comparison: PeriodComparison? = null,
    val charts: DashboardCharts? = null,
) : Serializable

/** One shop's figures for a period (orders created in the period). */
data class ShopStatsRow(
    val shopId: Long,
    val name: String,
    val status: ShopStatus,
    val submitted: Long,
    val items: Long,
    val completed: Long,
    val canceled: Long,
    /** canceled / submitted, 0..1. */
    val cancelRate: Double,
    /** Sales of orders not canceled. */
    val turnover: BigDecimal,
    /** turnover / orders not canceled. */
    val avgOrder: BigDecimal,
    val deliveryFees: BigDecimal,
) : Serializable

data class ShopStatsTotals(
    val shops: Long,
    val activeShops: Long,
    val submitted: Long,
    val items: Long,
    val completed: Long,
    val canceled: Long,
    val turnover: BigDecimal,
    val deliveryFees: BigDecimal,
) : Serializable

/** A page of [ShopStatsRow]s (its own class, not PageResult, so it can be cached). */
data class ShopStatsPage(
    val items: List<ShopStatsRow>,
    val total: Long,
    val page: Int,
    val size: Int,
    val totals: ShopStatsTotals,
    val periodStart: String,
    val periodEnd: String,
) : Serializable

enum class ShopStatsSort(val column: String) {
    TURNOVER("turnover"), SUBMITTED("submitted"), COMPLETED("completed"), CANCELED("canceled"), CANCEL_RATE("cancel_rate"),
    AVG_ORDER("avg_order"), ITEMS("items"), DELIVERY_FEES("delivery_fees"), NAME("name"),
}

@Service
class PlatformDashboardService(
    private val shops: ShopRepository,
    private val jdbc: JdbcTemplate,
    private val clock: Clock,
    private val users: Users,
    private val staffDirectory: Staff,
    private val shopService: Shops,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * Platform KPIs, or one shop's when [shopId] is set; order and sales charts for the period. Cached for a
     * minute: it aggregates the order table. Optional geo / product / status filters apply to every section.
     */
    @Cacheable(
        cacheNames = ["platformDashboard"],
        key = "#range + ':' + #zone + ':' + #shopId + ':' + #from + ':' + #to + ':' + #country + ':' + #province + ':' + #city + ':' + #district + ':' + #productId + ':' + #kind + ':' + #orderStatus + ':' + #deliveryStatus + ':' + #userType",
    )
    fun dashboard(
        range: DateRange,
        zone: String,
        shopId: Long? = null,
        from: LocalDate? = null,
        to: LocalDate? = null,
        country: String? = null,
        province: String? = null,
        city: String? = null,
        district: String? = null,
        productId: Long? = null,
        kind: ProductKind? = null,
        orderStatus: OrderStatus? = null,
        deliveryStatus: String? = null,
        userType: String? = null,
    ): PlatformDashboardView {
        val z = zone(zone)
        val b = Buckets.of(range, ZonedDateTime.now(clock.withZone(z)), from, to)
        val shop = shopId?.let { shops.findById(it).orElseThrow { ApiException.notFound("Shop") } }
        val scope = DashScope(shop?.id, country?.trim()?.ifEmpty { null }, province?.trim()?.ifEmpty { null },
            city?.trim()?.ifEmpty { null }, district?.trim()?.ifEmpty { null }, productId, kind, orderStatus, deliveryStatus?.trim()?.ifEmpty { null }, userType)
        val start = utc(b.start.toInstant())
        val end = utc(b.end.toInstant())
        val prev = previousWindow(range, b)
        val prevStart = utc(prev.first)
        val prevEnd = utc(prev.second)

        val rows = chartRows(scope, b.start.toInstant(), b.end.toInstant())
        val orderStats = ShopCharts.orderStatsOf(range, b, rows)
        val salesStats = ShopCharts.salesStatsOf(range, b, rows)
        val top = if (shop != null) emptyList() else topShops(scope, start, end)

        val shopCounts = shopCounts(scope, shop)
        val orderCounts = orderCounts(scope)
        val listingCounts = listingCounts(scope)
        val submissionCounts = submissionCounts(scope)
        val reviewCounts = reviewCounts(shop?.id)

        val productMetrics = productMetrics(scope, listingCounts)
        val shopMetrics = shopMetrics(scope, start, end)
        val userMetrics = userMetrics(scope, b.start.toInstant(), b.end.toInstant())
        val salesMetrics = salesMetrics(scope, start, end)
        val prevSales = salesMetrics(scope, prevStart, prevEnd)
        val priceMetrics = priceMetrics(scope, start, end)
        val visitorMetrics = visitorMetrics(scope, b.start.toLocalDate(), b.end.toLocalDate().minusDays(1))
        val prevVisitors = visitorMetrics(scope, prev.first.atZone(b.start.zone).toLocalDate(), prev.second.atZone(b.start.zone).toLocalDate().minusDays(1))
        val addressMetrics = addressMetrics(scope)
        val deliveryMetrics = deliveryMetrics(scope, start, end)
        val prevOrders = periodCounts(scope, prevStart, prevEnd)
        val comparison = PeriodComparison(
            currentStart = b.start.toLocalDate().toString(),
            currentEnd = b.end.toLocalDate().minusDays(1).toString(),
            previousStart = prev.first.atZone(b.start.zone).toLocalDate().toString(),
            previousEnd = prev.second.atZone(b.start.zone).toLocalDate().minusDays(1).toString(),
            revenue = MoneyDelta.of(salesMetrics.revenue, prevSales.revenue),
            orders = CountDelta.of(orderStats.submitted.orders.toLong(), prevOrders.submitted),
            completed = CountDelta.of(orderStats.completed.orders.toLong(), prevOrders.completed),
            canceled = CountDelta.of(orderStats.canceled.orders.toLong(), prevOrders.canceled),
            users = CountDelta.of(userMetrics.newInPeriod, newUsers(scope, prev.first, prev.second)),
            visitors = CountDelta.of(visitorMetrics.total, prevVisitors.total),
            productsSold = CountDelta.of(salesMetrics.items, prevSales.items),
            newShops = CountDelta.of(shopMetrics.newInPeriod, newShops(scope, prevStart, prevEnd)),
        )
        // Messages and change requests waiting for the Administration Department are shops-service's (0 while it cannot answer).
        val pending = shopService.pending(shop?.id)
        val charts = dashboardCharts(scope, b, start, end, prevStart, prevEnd, orderCounts, deliveryMetrics, productMetrics, userMetrics, shopCounts, orderStats)

        return PlatformDashboardView(
            shops = ShopStatus.values().associate { it.name to (shopCounts[it.name] ?: 0L) },
            orders = orderCounts,
            listings = listingCounts,
            submissions = submissionCounts,
            reviews = reviewCounts,
            pendingMessages = pending?.messages ?: 0,
            pendingChanges = pending?.changes ?: 0,
            orderStats = orderStats,
            salesStats = salesStats,
            topShops = top,
            generatedAt = Instant.now(clock),
            shop = shop?.let { ShopRefView(it.id, it.name, it.status) },
            granularity = b.granularity.name,
            products = productMetrics,
            shopMetrics = shopMetrics,
            users = userMetrics,
            sales = salesMetrics,
            prices = priceMetrics,
            visitors = visitorMetrics,
            addresses = addressMetrics,
            deliveries = deliveryMetrics,
            comparison = comparison,
            charts = charts,
        )
    }

    private data class DashScope(
        val shopId: Long?,
        val country: String?,
        val province: String?,
        val city: String?,
        val district: String?,
        val productId: Long?,
        val kind: ProductKind?,
        val orderStatus: OrderStatus?,
        val deliveryStatus: String?,
        val userType: String?,
    ) {
        fun geo(alias: String, args: MutableList<Any>): String {
            val sql = StringBuilder()
            country?.let { sql.append(" AND $alias.country = ?"); args += it }
            province?.let { sql.append(" AND $alias.province = ?"); args += it }
            city?.let { sql.append(" AND $alias.city = ?"); args += it }
            district?.let { sql.append(" AND $alias.district = ?"); args += it }
            return sql.toString()
        }

        fun shopWhere(alias: String, args: MutableList<Any>): String {
            val sql = StringBuilder()
            shopId?.let { sql.append(" AND $alias.id = ?"); args += it }
            sql.append(geo(alias, args))
            return sql.toString()
        }

        fun orderWhere(alias: String, args: MutableList<Any>): String {
            val sql = StringBuilder()
            shopId?.let { sql.append(" AND $alias.shop_id = ?"); args += it }
            sql.append(geo(alias, args))
            orderStatus?.let { sql.append(" AND $alias.status = ?"); args += it.name }
            when (deliveryStatus) {
                "pending" -> sql.append(" AND $alias.status IN ('NOT_PROCESSED','PAID','ACCEPTED')")
                "processing" -> sql.append(" AND $alias.status = 'PROGRESSING'")
                "delivered" -> sql.append(" AND $alias.arrived_at IS NOT NULL")
                "delayed" -> sql.append(" AND $alias.status = 'PROGRESSING' AND $alias.delivery_request_at < CURRENT_TIMESTAMP")
                "failed" -> sql.append(" AND $alias.status = 'CANCELED'")
                "returned" -> sql.append(" AND EXISTS (SELECT 1 FROM return_requests r WHERE r.order_id = $alias.id AND r.status = 'APPROVED')")
            }
            if (productId != null || kind != null) {
                sql.append(" AND EXISTS (SELECT 1 FROM order_items i WHERE i.order_id = $alias.id")
                productId?.let { sql.append(" AND i.product_id = ?"); args += it }
                kind?.let { sql.append(" AND i.kind = ?"); args += it.name }
                sql.append(")")
            }
            if (userType == "SHOP_OWNER") sql.append(" AND $alias.buyer_user_id IS NULL")
            if (userType == "BUYER") sql.append(" AND $alias.buyer_user_id IS NOT NULL")
            return sql.toString()
        }

        fun productWhere(p: String, s: String, args: MutableList<Any>): String {
            val sql = StringBuilder()
            shopId?.let { sql.append(" AND $p.shop_id = ?"); args += it }
            kind?.let { sql.append(" AND $p.kind = ?"); args += it.name }
            productId?.let { sql.append(" AND $p.id = ?"); args += it }
            sql.append(geo(s, args))
            return sql.toString()
        }
    }

    private data class PeriodCounts(val submitted: Long, val completed: Long, val canceled: Long)

    /** Calendar twins for week/month/year (this month so far vs the same days last month); equal length otherwise. */
    private fun previousWindow(range: DateRange, b: Buckets): Pair<Instant, Instant> {
        val (from, to) = when (range) {
            DateRange.THIS_WEEK -> b.start.minusWeeks(1) to b.end.minusWeeks(1)
            DateRange.THIS_MONTH -> b.start.minusMonths(1) to b.end.minusMonths(1)
            DateRange.THIS_YEAR, DateRange.LAST_YEAR -> b.start.minusYears(1) to b.end.minusYears(1)
            else -> {
                val duration = java.time.Duration.between(b.start, b.end)
                b.start.minus(duration) to b.start
            }
        }
        return from.toInstant() to to.toInstant()
    }

    private fun chartRows(scope: DashScope, from: Instant, to: Instant): List<OrderChartRow> {
        val args = mutableListOf<Any>(utc(from), utc(to))
        val extra = scope.orderWhere("o", args)
        return ShopCharts.chartRows(jdbc, extra, args)
    }

    /** Reviews by moderation status (one shop's, or all). */
    private fun reviewCounts(shopId: Long?): Map<String, Long> = (if (shopId != null) jdbc.query(
        "SELECT status, COUNT(*) FROM feedback WHERE shop_id = ? GROUP BY status", { rs, _ -> rs.getString(1) to rs.getLong(2) }, shopId,
    ) else jdbc.query("SELECT status, COUNT(*) FROM feedback GROUP BY status") { rs, _ -> rs.getString(1) to rs.getLong(2) }).toMap()

    private fun topShops(scope: DashScope, start: java.sql.Timestamp, end: java.sql.Timestamp): List<TopShopView> {
        val args = mutableListOf<Any>(start, end)
        val extra = scope.orderWhere("o", args)
        return jdbc.query(
            """
            SELECT o.shop_id, s.name, COUNT(*) AS orders, SUM(o.sales_price) AS turnover
            FROM orders o JOIN shops s ON s.id = o.shop_id
            WHERE o.created_at >= ? AND o.created_at < ? AND o.status <> 'CANCELED'$extra
            GROUP BY o.shop_id, s.name ORDER BY turnover DESC FETCH FIRST 10 ROWS ONLY
            """.trimIndent(),
            { rs, _ -> TopShopView(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getBigDecimal(4) ?: BigDecimal.ZERO) },
            *args.toTypedArray(),
        )
    }

    private fun shopCounts(scope: DashScope, shop: Shop?): Map<String, Long> {
        if (shop != null && scope.country == null && scope.province == null && scope.city == null && scope.district == null) return mapOf(shop.status.name to 1L)
        val args = mutableListOf<Any>()
        val extra = scope.shopWhere("s", args)
        return jdbc.query(
            "SELECT s.status, COUNT(*) FROM shops s WHERE 1=1$extra GROUP BY s.status",
            { rs, _ -> rs.getString(1) to rs.getLong(2) },
            *args.toTypedArray(),
        ).toMap()
    }

    private fun orderCounts(scope: DashScope): Map<String, Long> {
        val args = mutableListOf<Any>()
        val extra = scope.orderWhere("o", args)
        val raw = jdbc.query(
            "SELECT o.status, COUNT(*) FROM orders o WHERE 1=1$extra GROUP BY o.status",
            { rs, _ -> rs.getString(1) to rs.getLong(2) },
            *args.toTypedArray(),
        ).toMap()
        return OrderStatus.values().associate { it.name to (raw[it.name] ?: 0L) }
    }

    private fun listingCounts(scope: DashScope): Map<String, Long> {
        val args = mutableListOf<Any>()
        val extra = scope.productWhere("p", "s", args)
        val raw = jdbc.query(
            "SELECT p.listing_status, COUNT(*) FROM products p JOIN shops s ON s.id = p.shop_id WHERE p.listing_status IS NOT NULL$extra GROUP BY p.listing_status",
            { rs, _ -> rs.getString(1) to rs.getLong(2) },
            *args.toTypedArray(),
        ).toMap()
        return ListingStatus.values().associate { it.name to (raw[it.name] ?: 0L) }
    }

    private fun submissionCounts(scope: DashScope): Map<String, Long> {
        val args = mutableListOf<Any>()
        val extra = scope.productWhere("p", "s", args)
        val raw = jdbc.query(
            "SELECT p.review_status, COUNT(*) FROM products p JOIN shops s ON s.id = p.shop_id WHERE p.review_status IS NOT NULL$extra GROUP BY p.review_status",
            { rs, _ -> rs.getString(1) to rs.getLong(2) },
            *args.toTypedArray(),
        ).toMap()
        return ReviewStatus.values().associate { it.name to (raw[it.name] ?: 0L) }
    }

    private fun productMetrics(scope: DashScope, listingCounts: Map<String, Long>): ProductMetrics {
        val args = mutableListOf<Any>()
        val extra = scope.productWhere("p", "s", args)
        val row = jdbc.query(
            """
            SELECT COUNT(*),
                   SUM(CASE WHEN p.listing_status = 'SELLING' THEN 1 ELSE 0 END),
                   SUM(CASE WHEN p.listing_status IN ('BANNED','TRASH') OR p.review_status IS NOT NULL THEN 1 ELSE 0 END),
                   SUM(CASE WHEN p.listing_status = 'SELLING' AND NVL(p.stock, 0) <= 0 THEN 1 ELSE 0 END)
            FROM products p JOIN shops s ON s.id = p.shop_id WHERE 1=1$extra
            """.trimIndent(),
            { rs, _ -> listOf(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4)) },
            *args.toTypedArray(),
        ).firstOrNull() ?: listOf(0L, 0L, 0L, 0L)
        val byKind = jdbc.query(
            "SELECT p.kind, COUNT(*) FROM products p JOIN shops s ON s.id = p.shop_id WHERE 1=1$extra GROUP BY p.kind",
            { rs, _ -> NamedCount(rs.getString(1), rs.getLong(2)) },
            *args.toTypedArray(),
        )
        val best = jdbc.query(
            """
            SELECT p.id, p.name, p.kind, p.sales, NVL(p.price, 0) * p.sales, NVL(p.stock, 0)
            FROM products p JOIN shops s ON s.id = p.shop_id
            WHERE p.listing_status = 'SELLING'$extra
            ORDER BY p.sales DESC FETCH FIRST 8 ROWS ONLY
            """.trimIndent(),
            { rs, _ -> ProductPerfView(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getBigDecimal(5) ?: BigDecimal.ZERO, rs.getInt(6)) },
            *args.toTypedArray(),
        )
        return ProductMetrics(row[0], row[1], row[2], row[3], byKind, listingCounts, best)
    }

    private fun shopMetrics(scope: DashScope, start: java.sql.Timestamp, end: java.sql.Timestamp): ShopMetrics {
        val args = mutableListOf<Any>()
        val extra = scope.shopWhere("s", args)
        val counts = jdbc.query(
            "SELECT s.status, COUNT(*) FROM shops s WHERE 1=1$extra GROUP BY s.status",
            { rs, _ -> rs.getString(1) to rs.getLong(2) },
            *args.toTypedArray(),
        ).toMap()
        val total = counts.values.sum()
        val createdArgs = args.toMutableList().apply { add(0, end); add(0, start) }
        val created = long("SELECT COUNT(*) FROM shops s WHERE s.created_at >= ? AND s.created_at < ?$extra", createdArgs)
        val orderArgs = mutableListOf<Any>(start, end)
        val orderExtra = scope.orderWhere("o", orderArgs)
        val withOrders = long("SELECT COUNT(DISTINCT o.shop_id) FROM orders o WHERE o.created_at >= ? AND o.created_at < ?$orderExtra", orderArgs)
        val revenue = money(
            "SELECT NVL(SUM(o.sales_price), 0) FROM orders o WHERE o.created_at >= ? AND o.created_at < ? AND o.status <> 'CANCELED'$orderExtra",
            orderArgs,
        )
        return ShopMetrics(total, counts["ACTIVE"] ?: 0, counts["SUSPENDED"] ?: 0, counts["CLOSED"] ?: 0, revenue, created, withOrders)
    }

    private fun newShops(scope: DashScope, start: java.sql.Timestamp, end: java.sql.Timestamp): Long {
        val args = mutableListOf<Any>(start, end)
        val extra = scope.shopWhere("s", args)
        return long("SELECT COUNT(*) FROM shops s WHERE s.created_at >= ? AND s.created_at < ?$extra", args)
    }

    private fun userMetrics(scope: DashScope, from: Instant, to: Instant): UserMetrics {
        val registered = try {
            users.stats(from, to)
        } catch (e: Exception) {
            log.debug("user-service stats unavailable", e)
            null
        }
        val args = mutableListOf<Any>()
        val extra = scope.orderWhere("o", args)
        val buyers = long("SELECT COUNT(DISTINCT o.buyer_user_id) FROM orders o WHERE o.buyer_user_id IS NOT NULL$extra", args)
        val shopArgs = mutableListOf<Any>()
        val shopExtra = scope.shopWhere("s", shopArgs)
        val owners = long("SELECT COUNT(DISTINCT s.owner_user_id) FROM shops s WHERE 1=1$shopExtra", shopArgs)
        val staffArgs = mutableListOf<Any>()
        val staffExtra = scope.shopWhere("s", staffArgs)
        // Staff live in staff-service: count those of the shops in scope (all shops when the scope has no filter).
        val staff = try {
            staffDirectory.count(if (staffExtra.isEmpty()) null else jdbc.queryForList("SELECT s.id FROM shops s WHERE 1=1$staffExtra", Long::class.java, *staffArgs.toTypedArray()))
        } catch (e: Exception) {
            log.debug("staff-service count unavailable", e)
            0L
        }
        val newBuyersArgs = mutableListOf<Any>()
        val newBuyersExtra = scope.orderWhere("o", newBuyersArgs)
        newBuyersArgs += utc(from)
        newBuyersArgs += utc(to)
        val newBuyers = long(
            """
            SELECT COUNT(*) FROM (
              SELECT o.buyer_user_id FROM orders o
              WHERE o.buyer_user_id IS NOT NULL$newBuyersExtra
              GROUP BY o.buyer_user_id HAVING MIN(o.created_at) >= ? AND MIN(o.created_at) < ?
            ) x
            """.trimIndent(),
            newBuyersArgs,
        )
        val total = registered?.total ?: (buyers + owners)
        val active = registered?.active ?: buyers
        val inactive = registered?.inactive ?: (total - active).coerceAtLeast(0)
        val created = registered?.newInPeriod ?: newBuyers
        return UserMetrics(total, active, inactive, created, buyers, owners, staff)
    }

    private fun newUsers(scope: DashScope, from: Instant, to: Instant): Long {
        try {
            return users.stats(from, to).newInPeriod
        } catch (e: Exception) {
            log.debug("user-service stats unavailable", e)
        }
        val args = mutableListOf<Any>()
        val extra = scope.orderWhere("o", args)
        args += utc(from)
        args += utc(to)
        return long(
            """
            SELECT COUNT(*) FROM (
              SELECT o.buyer_user_id FROM orders o
              WHERE o.buyer_user_id IS NOT NULL$extra
              GROUP BY o.buyer_user_id HAVING MIN(o.created_at) >= ? AND MIN(o.created_at) < ?
            ) x
            """.trimIndent(),
            args,
        )
    }

    private fun salesMetrics(scope: DashScope, start: java.sql.Timestamp, end: java.sql.Timestamp): SalesMetrics {
        val args = mutableListOf<Any>(start, end)
        val extra = scope.orderWhere("o", args)
        val sold = extra + " AND o.status <> 'CANCELED'"
        val row = jdbc.query(
            """
            SELECT COUNT(*), NVL(SUM(o.sales_price), 0), NVL(SUM(o.delivery_fee), 0),
                   NVL(SUM(NVL(o.shipping_cost, 0)), 0), NVL(SUM(o.item_count), 0)
            FROM orders o WHERE o.created_at >= ? AND o.created_at < ?$sold
            """.trimIndent(),
            { rs, _ ->
                listOf(rs.getLong(1), rs.getBigDecimal(2), rs.getBigDecimal(3), rs.getBigDecimal(4), rs.getLong(5))
            },
            *args.toTypedArray(),
        ).firstOrNull() ?: listOf(0L, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0L)
        val n = row[0] as Long
        val revenue = row[1] as BigDecimal
        val fees = row[2] as BigDecimal
        val shipping = row[3] as BigDecimal
        val items = row[4] as Long
        val cogsArgs = args.toMutableList()
        val cogs = money(
            """
            SELECT NVL(SUM(i.quantity * NVL(p.cost_price, 0)), 0)
            FROM order_items i JOIN orders o ON o.id = i.order_id LEFT JOIN products p ON p.id = i.product_id
            WHERE o.created_at >= ? AND o.created_at < ?$sold
            """.trimIndent(),
            cogsArgs,
        )
        val profit = revenue.subtract(cogs).subtract(fees).subtract(shipping)
        val avg = if (n == 0L) BigDecimal.ZERO else revenue.divide(BigDecimal(n), 2, RoundingMode.HALF_UP)
        return SalesMetrics(n, revenue, fees, shipping, cogs, profit, avg, items)
    }

    private fun priceMetrics(scope: DashScope, start: java.sql.Timestamp, end: java.sql.Timestamp): PriceMetrics {
        val args = mutableListOf<Any>()
        val extra = scope.productWhere("p", "s", args)
        val row = jdbc.query(
            """
            SELECT SUM(CASE WHEN p.price IS NOT NULL THEN 1 ELSE 0 END),
                   SUM(CASE WHEN p.min_price IS NOT NULL THEN 1 ELSE 0 END),
                   NVL(AVG(p.price), 0),
                   NVL(AVG(p.min_price), 0),
                   SUM(CASE WHEN p.price IS NOT NULL AND p.min_price IS NOT NULL AND p.price > p.min_price THEN 1 ELSE 0 END)
            FROM products p JOIN shops s ON s.id = p.shop_id WHERE 1=1$extra
            """.trimIndent(),
            { rs, _ -> listOf(rs.getLong(1), rs.getLong(2), rs.getBigDecimal(3) ?: BigDecimal.ZERO, rs.getBigDecimal(4) ?: BigDecimal.ZERO, rs.getLong(5)) },
            *args.toTypedArray(),
        ).firstOrNull() ?: listOf(0L, 0L, BigDecimal.ZERO, BigDecimal.ZERO, 0L)
        val listed = row[0] as Long
        val withMin = row[1] as Long
        val avg = row[2] as BigDecimal
        val avgMin = row[3] as BigDecimal
        val discounted = row[4] as Long
        val changeArgs = mutableListOf<Any>(start, end)
        scope.shopId?.let { changeArgs += it }
        val shopFilter = if (scope.shopId != null) " AND pc.shop_id = ?" else ""
        val changes = long("SELECT COUNT(*) FROM price_changes pc WHERE pc.created_at >= ? AND pc.created_at < ?$shopFilter", changeArgs)
        val promoArgs = mutableListOf<Any>(start, end)
        val promoExtra = scope.orderWhere("o", promoArgs)
        val promo = long("SELECT COUNT(*) FROM orders o WHERE o.created_at >= ? AND o.created_at < ? AND o.has_preferential = 1$promoExtra", promoArgs)
        return PriceMetrics(listed, withMin, avg, avgMin, discounted, changes, promo)
    }

    private fun visitorMetrics(scope: DashScope, from: LocalDate, to: LocalDate): VisitorMetrics {
        val args = mutableListOf<Any>(java.sql.Date.valueOf(from), java.sql.Date.valueOf(to))
        val shopFilter = StringBuilder()
        scope.shopId?.let { shopFilter.append(" AND v.shop_id = ?"); args += it }
        if (scope.country != null || scope.province != null || scope.city != null || scope.district != null) {
            shopFilter.append(" AND EXISTS (SELECT 1 FROM shops s WHERE s.id = v.shop_id")
            scope.country?.let { shopFilter.append(" AND s.country = ?"); args += it }
            scope.province?.let { shopFilter.append(" AND s.province = ?"); args += it }
            scope.city?.let { shopFilter.append(" AND s.city = ?"); args += it }
            scope.district?.let { shopFilter.append(" AND s.district = ?"); args += it }
            shopFilter.append(")")
        }
        val extra = shopFilter.toString()
        val shopRow = jdbc.query(
            "SELECT NVL(SUM(v.wired), 0), NVL(SUM(v.mobile), 0), COUNT(DISTINCT v.shop_id) FROM shop_daily_visits v WHERE v.day >= ? AND v.day <= ?$extra",
            { rs, _ -> Triple(rs.getLong(1), rs.getLong(2), rs.getLong(3)) },
            *args.toTypedArray(),
        ).firstOrNull() ?: Triple(0L, 0L, 0L)
        val productArgs = args.toMutableList()
        val productViews = long(
            "SELECT NVL(SUM(v.visitors), 0) FROM product_daily_visits v WHERE v.day >= ? AND v.day <= ?$extra",
            productArgs,
        )
        val productsViewed = long(
            "SELECT COUNT(DISTINCT v.product_id) FROM product_daily_visits v WHERE v.day >= ? AND v.day <= ?$extra",
            productArgs,
        )
        return VisitorMetrics(shopRow.first + shopRow.second, shopRow.first, shopRow.second, productViews, shopRow.third, productsViewed)
    }

    private fun addressMetrics(scope: DashScope): AddressMetrics {
        fun geoCounts(table: String, col: String): List<NamedCount> {
            val args = mutableListOf<Any>()
            val sql = StringBuilder("SELECT $col, COUNT(*) FROM $table t WHERE t.$col IS NOT NULL")
            scope.shopId?.let {
                if (table == "shops") { sql.append(" AND t.id = ?"); args += it }
                else if (table == "orders") { sql.append(" AND t.shop_id = ?"); args += it }
            }
            scope.country?.let { sql.append(" AND t.country = ?"); args += it }
            scope.province?.let { sql.append(" AND t.province = ?"); args += it }
            scope.city?.let { sql.append(" AND t.city = ?"); args += it }
            scope.district?.let { sql.append(" AND t.district = ?"); args += it }
            sql.append(" GROUP BY $col ORDER BY COUNT(*) DESC FETCH FIRST 12 ROWS ONLY")
            return jdbc.query(sql.toString(), { rs, _ -> NamedCount(rs.getString(1), rs.getLong(2)) }, *args.toTypedArray())
        }
        val shopArgs = mutableListOf<Any>()
        val shops = long("SELECT COUNT(*) FROM shops s WHERE s.city IS NOT NULL${scope.shopWhere("s", shopArgs)}", shopArgs)
        val orderArgs = mutableListOf<Any>()
        val ordersN = long("SELECT COUNT(*) FROM orders o WHERE o.city IS NOT NULL${scope.orderWhere("o", orderArgs)}", orderArgs)
        val buyerArgs = mutableListOf<Any>()
        val buyerN = long("SELECT COUNT(*) FROM buyer_addresses a WHERE a.city IS NOT NULL${scope.geo("a", buyerArgs)}", buyerArgs)
        return AddressMetrics(shops, ordersN, buyerN, geoCounts("orders", "country"), geoCounts("orders", "province"), geoCounts("orders", "city"))
    }

    private fun deliveryMetrics(scope: DashScope, start: java.sql.Timestamp, end: java.sql.Timestamp): DeliveryMetrics {
        val args = mutableListOf<Any>(start, end)
        val extra = scope.orderWhere("o", args)
        val row = jdbc.query(
            """
            SELECT COUNT(*),
                   SUM(CASE WHEN o.status IN ('NOT_PROCESSED','PAID','ACCEPTED') THEN 1 ELSE 0 END),
                   SUM(CASE WHEN o.status = 'PROGRESSING' THEN 1 ELSE 0 END),
                   SUM(CASE WHEN o.arrived_at IS NOT NULL THEN 1 ELSE 0 END),
                   SUM(CASE WHEN o.status = 'PROGRESSING' AND o.delivery_request_at < CURRENT_TIMESTAMP THEN 1 ELSE 0 END),
                   SUM(CASE WHEN o.status = 'CANCELED' THEN 1 ELSE 0 END)
            FROM orders o WHERE o.created_at >= ? AND o.created_at < ?$extra
            """.trimIndent(),
            { rs, _ -> listOf(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5), rs.getLong(6)) },
            *args.toTypedArray(),
        ).firstOrNull() ?: listOf(0L, 0L, 0L, 0L, 0L, 0L)
        val returned = long(
            """
            SELECT COUNT(*) FROM return_requests r JOIN orders o ON o.id = r.order_id
            WHERE r.created_at >= ? AND r.created_at < ? AND r.status = 'APPROVED'$extra
            """.trimIndent(),
            args,
        )
        return DeliveryMetrics(row[0], row[1], row[2], row[3], row[4], row[5], returned)
    }

    private fun periodCounts(scope: DashScope, start: java.sql.Timestamp, end: java.sql.Timestamp): PeriodCounts {
        val args = mutableListOf<Any>(start, end)
        val extra = scope.orderWhere("o", args)
        val row = jdbc.query(
            """
            SELECT COUNT(*),
                   SUM(CASE WHEN o.arrived_at IS NOT NULL THEN 1 ELSE 0 END),
                   SUM(CASE WHEN o.status = 'CANCELED' THEN 1 ELSE 0 END)
            FROM orders o WHERE o.created_at >= ? AND o.created_at < ?$extra
            """.trimIndent(),
            { rs, _ -> listOf(rs.getLong(1), rs.getLong(2), rs.getLong(3)) },
            *args.toTypedArray(),
        ).firstOrNull() ?: listOf(0L, 0L, 0L)
        return PeriodCounts(row[0], row[1], row[2])
    }

    private fun dashboardCharts(
        scope: DashScope,
        b: Buckets,
        start: java.sql.Timestamp,
        end: java.sql.Timestamp,
        prevStart: java.sql.Timestamp,
        prevEnd: java.sql.Timestamp,
        orderCounts: Map<String, Long>,
        deliveries: DeliveryMetrics,
        products: ProductMetrics,
        users: UserMetrics,
        shopCounts: Map<String, Long>,
        orderStats: OrderStatsView,
    ): DashboardCharts {
        fun bucketLabel(t: Instant) = b.labels.getOrNull(b.indexOf(t).coerceAtLeast(0)) ?: b.labels.lastOrNull().orEmpty()
        val salesNow = mutableMapOf<String, BigDecimal>()
        val salesPrev = mutableMapOf<String, BigDecimal>()
        b.labels.forEach { salesNow[it] = BigDecimal.ZERO; salesPrev[it] = BigDecimal.ZERO }
        val offset = java.time.Duration.between(prevStart.toInstant(), start.toInstant())
        val args = mutableListOf<Any>(start, end)
        val extra = scope.orderWhere("o", args)
        jdbc.query(
            "SELECT o.created_at, o.sales_price FROM orders o WHERE o.created_at >= ? AND o.created_at < ? AND o.status <> 'CANCELED'$extra",
            { rs, _ ->
                val label = bucketLabel(rs.instant(1)!!)
                salesNow[label] = (salesNow[label] ?: BigDecimal.ZERO).add(rs.getBigDecimal(2) ?: BigDecimal.ZERO)
            },
            *args.toTypedArray(),
        )
        val prevArgs = mutableListOf<Any>(prevStart, prevEnd)
        val prevExtra = scope.orderWhere("o", prevArgs)
        jdbc.query(
            "SELECT o.created_at, o.sales_price FROM orders o WHERE o.created_at >= ? AND o.created_at < ? AND o.status <> 'CANCELED'$prevExtra",
            { rs, _ ->
                val shifted = rs.instant(1)!!.plus(offset)
                val idx = b.indexOf(shifted)
                if (idx in b.labels.indices) {
                    val label = b.labels[idx]
                    salesPrev[label] = (salesPrev[label] ?: BigDecimal.ZERO).add(rs.getBigDecimal(2) ?: BigDecimal.ZERO)
                }
            },
            *prevArgs.toTypedArray(),
        )
        val visitNow = mutableMapOf<String, BigDecimal>()
        val visitPrev = mutableMapOf<String, BigDecimal>()
        b.labels.forEach { visitNow[it] = BigDecimal.ZERO; visitPrev[it] = BigDecimal.ZERO }
        if (b.granularity != Granularity.HOUR) {
            val vArgs = mutableListOf<Any>(java.sql.Date.valueOf(b.start.toLocalDate()), java.sql.Date.valueOf(b.end.toLocalDate().minusDays(1)))
            val shopFilter = StringBuilder()
            scope.shopId?.let { shopFilter.append(" AND v.shop_id = ?"); vArgs += it }
            jdbc.query(
                "SELECT v.day, NVL(SUM(v.wired + v.mobile), 0) FROM shop_daily_visits v WHERE v.day >= ? AND v.day <= ?$shopFilter GROUP BY v.day",
                { rs, _ ->
                    val day = rs.getDate(1).toLocalDate().atStartOfDay(b.start.zone).toInstant()
                    val idx = b.indexOf(day)
                    if (idx in b.labels.indices) visitNow[b.labels[idx]] = rs.getBigDecimal(2) ?: BigDecimal.ZERO
                },
                *vArgs.toTypedArray(),
            )
            val pvArgs = mutableListOf<Any>(
                java.sql.Date.valueOf(prevStart.toInstant().atZone(b.start.zone).toLocalDate()),
                java.sql.Date.valueOf(prevEnd.toInstant().atZone(b.start.zone).toLocalDate().minusDays(1)),
            )
            scope.shopId?.let { pvArgs += it }
            jdbc.query(
                "SELECT v.day, NVL(SUM(v.wired + v.mobile), 0) FROM shop_daily_visits v WHERE v.day >= ? AND v.day <= ?$shopFilter GROUP BY v.day",
                { rs, _ ->
                    val shifted = rs.getDate(1).toLocalDate().atStartOfDay(b.start.zone).toInstant().plus(offset)
                    val idx = b.indexOf(shifted)
                    if (idx in b.labels.indices) visitPrev[b.labels[idx]] = rs.getBigDecimal(2) ?: BigDecimal.ZERO
                },
                *pvArgs.toTypedArray(),
            )
        }
        val userGrowth = b.labels.map { NamedCount(it, 0) }.toMutableList()
        val uArgs = mutableListOf<Any>(start, end)
        val uExtra = scope.orderWhere("o", uArgs)
        jdbc.query(
            "SELECT o.created_at, o.buyer_user_id FROM orders o WHERE o.created_at >= ? AND o.created_at < ? AND o.buyer_user_id IS NOT NULL$uExtra",
            { rs, _ ->
                val idx = b.indexOf(rs.instant(1)!!)
                if (idx in userGrowth.indices) userGrowth[idx] = NamedCount(userGrowth[idx].name, userGrowth[idx].value + 1)
            },
            *uArgs.toTypedArray(),
        )
        val stacked = orderStats.points.map { p ->
            StackedPoint(p.label, mapOf("submitted" to p.submitted.toLong(), "completed" to p.completed.toLong(), "canceled" to p.canceled.toLong()))
        }
        val salesByKindArgs = mutableListOf<Any>(start, end)
        val salesByKindExtra = scope.orderWhere("o", salesByKindArgs)
        val salesByKind = jdbc.query(
            """
            SELECT i.kind, NVL(SUM(i.quantity * i.unit_price), 0)
            FROM order_items i JOIN orders o ON o.id = i.order_id
            WHERE o.created_at >= ? AND o.created_at < ? AND o.status <> 'CANCELED'$salesByKindExtra
            GROUP BY i.kind
            """.trimIndent(),
            { rs, _ -> NamedCount(rs.getString(1), rs.getBigDecimal(2)?.toLong() ?: 0L) },
            *salesByKindArgs.toTypedArray(),
        )
        return DashboardCharts(
            salesVsPrevious = b.labels.map { DualChartPoint(it, salesNow[it] ?: BigDecimal.ZERO, salesPrev[it] ?: BigDecimal.ZERO) },
            visitorsOverTime = b.labels.map { DualChartPoint(it, visitNow[it] ?: BigDecimal.ZERO, visitPrev[it] ?: BigDecimal.ZERO) },
            usersOverTime = userGrowth,
            stackedOrders = stacked,
            orderStatus = orderCounts.map { NamedCount(it.key, it.value) },
            deliveryStatus = listOf(
                NamedCount("pending", deliveries.pending),
                NamedCount("processing", deliveries.processing),
                NamedCount("delivered", deliveries.delivered),
                NamedCount("delayed", deliveries.delayed),
                NamedCount("failed", deliveries.failed),
                NamedCount("returned", deliveries.returned),
            ),
            productKinds = products.byKind,
            userTypes = listOf(
                NamedCount("buyers", users.buyers),
                NamedCount("shopOwners", users.shopOwners),
                NamedCount("staff", users.staff),
            ),
            salesByKind = salesByKind,
            shopStatus = shopCounts.map { NamedCount(it.key, it.value) },
        )
    }

    private fun long(sql: String, args: List<Any>): Long =
        jdbc.queryForObject(sql, Long::class.java, *args.toTypedArray()) ?: 0L

    private fun money(sql: String, args: List<Any>): BigDecimal =
        jdbc.queryForObject(sql, BigDecimal::class.java, *args.toTypedArray()) ?: BigDecimal.ZERO

    /**
     * Every shop's figures for the period, one row per shop (shops without orders included), filtered by name and
     * status, sorted and paged; [ShopStatsPage.totals] covers all the filtered shops.
     */
    @Cacheable(
        cacheNames = ["shopStats"],
        key = "#range + ':' + #zone + ':' + #from + ':' + #to + ':' + #q + ':' + #status + ':' + #sort + ':' + #asc + ':' + #page + ':' + #size",
    )
    fun shopStats(
        range: DateRange, zone: String, from: LocalDate?, to: LocalDate?,
        q: String?, status: ShopStatus?, sort: ShopStatsSort, asc: Boolean, page: Int, size: Int,
    ): ShopStatsPage {
        val z = zone(zone)
        val b = Buckets.of(range, ZonedDateTime.now(clock.withZone(z)), from, to)
        val start = utc(b.start.toInstant())
        val end = utc(b.end.toInstant())
        val name = q?.trim()?.takeIf { it.isNotEmpty() }?.lowercase()?.let { "%" + it.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%" }
        val filter = StringBuilder("WHERE 1 = 1")
        val filterArgs = mutableListOf<Any>()
        if (name != null) { filter.append(" AND LOWER(s.name) LIKE ? ESCAPE '\\'"); filterArgs += name }
        if (status != null) { filter.append(" AND s.status = ?"); filterArgs += status.name }
        val perShop = """
            SELECT s.id, s.name, s.status,
                   COUNT(o.id) AS submitted,
                   NVL(SUM(o.item_count), 0) AS items,
                   COUNT(CASE WHEN o.canceled_at IS NULL AND o.arrived_at IS NOT NULL THEN 1 END) AS completed,
                   COUNT(o.canceled_at) AS canceled,
                   NVL(SUM(CASE WHEN o.canceled_at IS NULL THEN o.sales_price END), 0) AS turnover,
                   NVL(SUM(CASE WHEN o.canceled_at IS NULL THEN o.delivery_fee END), 0) AS delivery_fees,
                   COUNT(CASE WHEN o.canceled_at IS NULL THEN o.id END) AS kept
            FROM shops s LEFT JOIN orders o ON o.shop_id = s.id AND o.created_at >= ? AND o.created_at < ?
            $filter
            GROUP BY s.id, s.name, s.status
        """.trimIndent()
        val dir = if (asc) "ASC" else "DESC"
        val sql = """
            SELECT x.*,
                   CASE WHEN x.submitted = 0 THEN 0 ELSE x.canceled / x.submitted END AS cancel_rate,
                   CASE WHEN x.kept = 0 THEN 0 ELSE x.turnover / x.kept END AS avg_order
            FROM ($perShop) x
        """.trimIndent()
        val safeSize = size.coerceIn(1, 500)
        val safePage = page.coerceAtLeast(1)
        val rows = jdbc.query(
            "SELECT * FROM ($sql) ORDER BY ${sort.column} $dir NULLS LAST, id OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
            { rs, _ ->
                ShopStatsRow(
                    rs.getLong("id"), rs.getString("name"), ShopStatus.valueOf(rs.getString("status")),
                    rs.getLong("submitted"), rs.getLong("items"), rs.getLong("completed"), rs.getLong("canceled"),
                    rs.getBigDecimal("cancel_rate").setScale(4, RoundingMode.HALF_UP).toDouble(),
                    rs.getBigDecimal("turnover").setScale(2, RoundingMode.HALF_UP),
                    rs.getBigDecimal("avg_order").setScale(2, RoundingMode.HALF_UP),
                    rs.getBigDecimal("delivery_fees").setScale(2, RoundingMode.HALF_UP),
                )
            },
            *(listOf<Any>(start, end) + filterArgs + listOf((safePage - 1) * safeSize, safeSize)).toTypedArray(),
        )
        val totals = jdbc.queryForObject(
            """
            SELECT COUNT(*), COUNT(CASE WHEN status = 'ACTIVE' THEN 1 END), NVL(SUM(submitted), 0), NVL(SUM(items), 0),
                   NVL(SUM(completed), 0), NVL(SUM(canceled), 0), NVL(SUM(turnover), 0), NVL(SUM(delivery_fees), 0)
            FROM ($perShop)
            """.trimIndent(),
            { rs, _ ->
                ShopStatsTotals(
                    rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5), rs.getLong(6),
                    rs.getBigDecimal(7).setScale(2, RoundingMode.HALF_UP), rs.getBigDecimal(8).setScale(2, RoundingMode.HALF_UP),
                )
            },
            *(listOf<Any>(start, end) + filterArgs).toTypedArray(),
        )!!
        return ShopStatsPage(
            rows, totals.shops, safePage, safeSize,
            totals,
            b.start.toLocalDate().toString(),
            b.end.toLocalDate().minusDays(1).toString(),
        )
    }
}
