package com.healthplus.statistics.stats

import com.healthplus.common.error.ApiException
import com.healthplus.statistics.support.utc
import com.healthplus.statistics.domain.ListingStatus
import com.healthplus.statistics.domain.ProductKind
import com.healthplus.statistics.domain.ProductRepository
import com.healthplus.statistics.domain.SummaryRange
import com.healthplus.statistics.support.Csv
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.io.Serializable
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** One month of Monthly total: orders placed in it (canceled apart), what they sold, fees, refunds. */
data class MonthTotalView(
    val month: Int, val orders: Int, val delivered: Int, val canceled: Int, val sales: BigDecimal, val deliveryFees: BigDecimal,
    val refunds: BigDecimal, val net: BigDecimal, val averageOrder: BigDecimal,
) : Serializable

/** Monthly total for a year, with the year's sum and last year's net sales for comparison. */
data class MonthlyView(val year: Int, val months: List<MonthTotalView>, val total: MonthTotalView, val lastYearNet: BigDecimal) : Serializable

enum class StockLevel { OUT, LOW, SLOW, OK }

/** One product in Inventory analysis. [daysOfCover]: how long the stock lasts at the last 30 days' pace (null = no sales). */
data class InventoryItemView(
    val id: Long, val number: String, val name: String, val kind: ProductKind, val imageUrl: String?, val stock: Int, val price: BigDecimal?,
    val costPrice: BigDecimal?, val stockValue: BigDecimal, val sold30: Int, val daysOfCover: Int?, val level: StockLevel,
) : Serializable

data class InventoryAnalysisView(
    val products: Int, val units: Long, val stockValue: BigDecimal, val stockCost: BigDecimal?, val out: Int, val low: Int, val slow: Int,
    val lowAt: Int, val items: List<InventoryItemView>,
) : Serializable

enum class PricePosition { ONLY, CHEAPEST, BELOW_AVERAGE, ABOVE_AVERAGE, HIGHEST }

/** One selling product next to the same product (by name) in other shops of the platform. */
data class PriceCompareItemView(
    val id: Long, val number: String, val name: String, val imageUrl: String?, val price: BigDecimal, val shops: Int,
    val lowest: BigDecimal?, val average: BigDecimal?, val highest: BigDecimal?, val position: PricePosition,
) : Serializable

data class PriceCompareView(val compared: Int, val cheapest: Int, val aboveAverage: Int, val only: Int, val items: List<PriceCompareItemView>) : Serializable

enum class AnalysisFile { MONTHLY, INVENTORY, PRICE_COMPARE, PRODUCTS }

/**
 * Analyze pages with permissions of their own — Monthly total, Inventory analysis, Price comparison — and their
 * file downloads, plus the Sales report download (Financial).
 */
@Service
class Analysis(
    private val jdbc: JdbcTemplate,
    private val products: ProductRepository,
    private val stats: StatsService,
    private val clock: Clock,
) {
    @Transactional(readOnly = true)
    fun monthly(shopId: Long, year: Int, zone: ZoneId): MonthlyView {
        if (year < 2000 || year > LocalDate.now(clock).year + 1) throw ApiException.badRequest("VALIDATION_FAILED", "year is out of range")
        val months = Array(12) { Acc() }
        val last = Acc()
        jdbc.query(
            "SELECT created_at, status, sales_price, delivery_fee, refunded_amount, arrived_at FROM orders WHERE shop_id = ? AND created_at >= ? AND created_at < ?",
            { rs, _ ->
                val at = LocalDateTime.ofInstant(rs.getTimestamp(1).toLocalDateTime().toInstant(ZoneOffset.UTC), zone)
                val a = if (at.year == year) months[at.monthValue - 1] else last
                a.add(rs.getString(2) == "CANCELED", rs.getTimestamp(6) != null, rs.getBigDecimal(3), rs.getBigDecimal(4), rs.getBigDecimal(5))
            },
            shopId, utc(LocalDate.of(year - 1, 1, 1).atStartOfDay(zone).toInstant()), utc(LocalDate.of(year + 1, 1, 1).atStartOfDay(zone).toInstant()),
        )
        val total = Acc().also { t -> months.forEach { t.plus(it) } }
        return MonthlyView(year, months.mapIndexed { i, a -> a.view(i + 1) }, total.view(0), money(last.net))
    }

    @Transactional(readOnly = true)
    fun inventory(shopId: Long, lowAt: Int, zone: ZoneId): InventoryAnalysisView {
        val low = lowAt.coerceIn(1, 1000)
        val list = products.findAll(org.springframework.data.jpa.domain.Specification<com.healthplus.statistics.domain.Product> { r, _, cb ->
            cb.and(cb.equal(r.get<Long>("shopId"), shopId), r.get<ListingStatus>("listingStatus").`in`(ListingStatus.SELLING, ListingStatus.BANNED))
        })
        val since = LocalDate.now(clock.withZone(zone)).minusDays(29)
        val sold = HashMap<Long, Int>()
        jdbc.query(
            "SELECT i.product_id, i.quantity FROM order_items i JOIN orders o ON o.id = i.order_id " +
                "WHERE o.shop_id = ? AND o.created_at >= ? AND o.status <> 'CANCELED' AND i.product_id IS NOT NULL",
            { rs, _ -> sold.merge(rs.getLong(1), rs.getInt(2), Int::plus) },
            shopId, utc(since.atStartOfDay(zone).toInstant()),
        )
        val items = list.map { p ->
            val stock = p.stock ?: 0
            val s = sold[p.id] ?: 0
            val cover = if (s > 0) (stock * 30.0 / s).toInt() else null
            val level = when {
                stock <= 0 -> StockLevel.OUT
                stock <= low -> StockLevel.LOW
                s == 0 -> StockLevel.SLOW
                else -> StockLevel.OK
            }
            InventoryItemView(p.id, p.productNo, p.name, p.kind, p.imageUrl, stock, p.price, p.costPrice,
                money((p.price ?: BigDecimal.ZERO).multiply(BigDecimal(stock))), s, cover, level)
        }.sortedWith(compareBy<InventoryItemView> { it.level.ordinal }.thenBy { it.stock })
        val withCost = list.filter { it.costPrice != null }
        return InventoryAnalysisView(
            items.size, items.sumOf { it.stock.toLong() }, money(items.fold(BigDecimal.ZERO) { a, i -> a + i.stockValue }),
            if (withCost.isEmpty()) null else money(withCost.fold(BigDecimal.ZERO) { a, p -> a + p.costPrice!!.multiply(BigDecimal(p.stock ?: 0)) }),
            items.count { it.level == StockLevel.OUT }, items.count { it.level == StockLevel.LOW }, items.count { it.level == StockLevel.SLOW }, low, items,
        )
    }

    /** The shop's selling products against the same product (same name) selling in other shops. */
    @Transactional(readOnly = true)
    fun priceCompare(shopId: Long, q: String?): PriceCompareView {
        val text = q?.trim().orEmpty()
        val mine = products.findAll(org.springframework.data.jpa.domain.Specification<com.healthplus.statistics.domain.Product> { r, _, cb ->
            cb.and(cb.equal(r.get<Long>("shopId"), shopId), cb.equal(r.get<ListingStatus>("listingStatus"), ListingStatus.SELLING), cb.isNotNull(r.get<BigDecimal>("price")))
        }).filter { text.isEmpty() || it.name.contains(text, true) || it.productNo.contains(text, true) }
        val others = HashMap<String, Array<Any>>()
        mine.map { key(it.name) }.distinct().chunked(500).forEach { names ->
            val marks = names.joinToString(",") { "?" }
            jdbc.query(
                "SELECT LOWER(TRIM(name)), MIN(price), AVG(price), MAX(price), COUNT(DISTINCT shop_id) FROM products " +
                    "WHERE listing_status = 'SELLING' AND shop_id <> ? AND price IS NOT NULL AND LOWER(TRIM(name)) IN ($marks) GROUP BY LOWER(TRIM(name))",
                { rs, _ -> others[rs.getString(1)] = arrayOf(rs.getBigDecimal(2), rs.getBigDecimal(3), rs.getBigDecimal(4), rs.getInt(5)) },
                *(listOf<Any>(shopId) + names).toTypedArray(),
            )
        }
        val items = mine.map { p ->
            val o = others[key(p.name)]
            val price = p.price!!
            if (o == null) PriceCompareItemView(p.id, p.productNo, p.name, p.imageUrl, price, 0, null, null, null, PricePosition.ONLY)
            else {
                val (lo, avg, hi) = Triple(o[0] as BigDecimal, money(o[1] as BigDecimal), o[2] as BigDecimal)
                val pos = when {
                    price <= lo -> PricePosition.CHEAPEST
                    price >= hi -> PricePosition.HIGHEST
                    price <= avg -> PricePosition.BELOW_AVERAGE
                    else -> PricePosition.ABOVE_AVERAGE
                }
                PriceCompareItemView(p.id, p.productNo, p.name, p.imageUrl, price, o[3] as Int, lo, avg, hi, pos)
            }
        }.sortedWith(compareBy<PriceCompareItemView> { if (it.position == PricePosition.ONLY) 1 else 0 }.thenByDescending { it.position.ordinal }.thenBy { it.name })
        return PriceCompareView(items.count { it.position != PricePosition.ONLY }, items.count { it.position == PricePosition.CHEAPEST },
            items.count { it.position == PricePosition.ABOVE_AVERAGE || it.position == PricePosition.HIGHEST }, items.count { it.position == PricePosition.ONLY }, items)
    }

    /** File download (Analyze): one analysis as CSV. */
    fun export(shopId: Long, file: AnalysisFile, year: Int?, range: SummaryRange?, zone: ZoneId): Pair<ByteArray, String> = when (file) {
        AnalysisFile.MONTHLY -> {
            val y = year ?: LocalDate.now(clock.withZone(zone)).year
            val m = monthly(shopId, y, zone)
            val csv = Csv(listOf("Month", "Orders", "Delivered", "Canceled", "Sales", "Delivery fees", "Refunds", "Net sales", "Average order"))
            (m.months + m.total).forEach { t ->
                csv.row(listOf(if (t.month == 0) "Total" else "%d-%02d".format(y, t.month), t.orders, t.delivered, t.canceled, t.sales, t.deliveryFees, t.refunds, t.net, t.averageOrder))
            }
            csv.bytes() to "monthly-$y.csv"
        }
        AnalysisFile.INVENTORY -> {
            val v = inventory(shopId, DEFAULT_LOW, zone)
            val csv = Csv(listOf("No.", "Name", "Kind", "Stock", "Price", "Cost price", "Stock value", "Sold (30 days)", "Days of cover", "Level"))
            v.items.forEach { csv.row(listOf(it.number, it.name, it.kind.name, it.stock, it.price, it.costPrice, it.stockValue, it.sold30, it.daysOfCover, it.level.name)) }
            csv.bytes() to "inventory-analysis.csv"
        }
        AnalysisFile.PRICE_COMPARE -> {
            val v = priceCompare(shopId, null)
            val csv = Csv(listOf("No.", "Name", "My price", "Other shops", "Lowest", "Average", "Highest", "Position"))
            v.items.forEach { csv.row(listOf(it.number, it.name, it.price, it.shops, it.lowest, it.average, it.highest, it.position.name)) }
            csv.bytes() to "price-comparison.csv"
        }
        AnalysisFile.PRODUCTS -> {
            val r = range ?: SummaryRange.LAST_30_DAYS
            productsCsv(shopId, r, null, zone, onlySold = false) to "products-${r.name.lowercase()}.csv"
        }
    }

    /** Sales report download (Financial): the products sold in [range], most sales first. */
    fun salesExport(shopId: Long, range: SummaryRange, kind: ProductKind?, zone: ZoneId): ByteArray = productsCsv(shopId, range, kind, zone, onlySold = true)

    private fun productsCsv(shopId: Long, range: SummaryRange, kind: ProductKind?, zone: ZoneId, onlySold: Boolean): ByteArray {
        val csv = Csv(listOf("No.", "Name", "Kind", "Price", "Visitors", "Sold", "Sales amount", "Orders"))
        stats.productStats(shopId, range, kind, null, zone)
            .filter { !onlySold || it.salesCount > 0 }
            .sortedByDescending { it.salesAmount }
            .forEach { s -> csv.row(listOf(s.listing.number, s.listing.name, s.listing.kind.name, s.listing.price, s.visitors, s.salesCount, s.salesAmount, s.orders)) }
        return csv.bytes()
    }

    private class Acc {
        var orders = 0; var delivered = 0; var canceled = 0
        var sales: BigDecimal = BigDecimal.ZERO; var fees: BigDecimal = BigDecimal.ZERO; var refunds: BigDecimal = BigDecimal.ZERO
        val net: BigDecimal get() = sales - refunds

        fun add(isCanceled: Boolean, isDelivered: Boolean, sale: BigDecimal?, fee: BigDecimal?, refund: BigDecimal?) {
            if (isCanceled) { canceled++; return }
            orders++
            if (isDelivered) delivered++
            sales += sale ?: BigDecimal.ZERO; fees += fee ?: BigDecimal.ZERO; refunds += refund ?: BigDecimal.ZERO
        }

        fun plus(o: Acc) { orders += o.orders; delivered += o.delivered; canceled += o.canceled; sales += o.sales; fees += o.fees; refunds += o.refunds }

        fun view(month: Int) = MonthTotalView(month, orders, delivered, canceled, money(sales), money(fees), money(refunds), money(net),
            if (orders == 0) money(BigDecimal.ZERO) else sales.divide(BigDecimal(orders), 2, RoundingMode.HALF_UP))
    }

    companion object {
        const val DEFAULT_LOW = 5
        private fun money(v: BigDecimal): BigDecimal = v.setScale(2, RoundingMode.HALF_UP)
        private fun key(name: String) = name.trim().lowercase()
    }
}
