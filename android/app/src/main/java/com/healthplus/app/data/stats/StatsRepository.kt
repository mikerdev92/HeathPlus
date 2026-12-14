package com.healthplus.app.data.stats

import com.healthplus.app.domain.CountRound
import com.healthplus.app.domain.CountUnit
import com.healthplus.app.data.delivery.DeliveryRepository
import com.healthplus.app.data.shop.ShopRepository
import com.healthplus.app.domain.CreditInfo
import com.healthplus.app.domain.DelivererAffiliation
import com.healthplus.app.domain.DeliveryRecord
import com.healthplus.app.domain.DeliveryState
import com.healthplus.app.domain.CheckingStat
import com.healthplus.app.domain.EarningDay
import com.healthplus.app.domain.InspectionStat
import com.healthplus.app.domain.LookingStat
import com.healthplus.app.domain.EarningRound
import com.healthplus.app.domain.Earnings
import com.healthplus.app.domain.Listing
import com.healthplus.app.domain.ListingStatus
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.ProductHistoryPoint
import com.healthplus.app.domain.ProductSaleOrder
import com.healthplus.app.domain.ProductStat
import com.healthplus.app.domain.SaleCurrency
import com.healthplus.app.domain.SaleOrderKind
import com.healthplus.app.domain.SaleStatus
import com.healthplus.app.domain.RegionRecord
import com.healthplus.app.domain.SaleTotal
import com.healthplus.app.domain.SearchWord
import com.healthplus.app.domain.StatsClient
import com.healthplus.app.domain.StatsDeliverer
import com.healthplus.app.domain.StatsOrder
import com.healthplus.app.domain.StatsOrderItem
import com.healthplus.app.domain.StatsOrderStatus
import com.healthplus.app.domain.SalesCount
import com.healthplus.app.domain.SummaryRange
import com.healthplus.app.domain.VisitorNetwork
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/** Analytical statistics (offline example data; the same range always gives the same figures). */
@Singleton
class StatsRepository @Inject constructor() {

    fun saleStatus(range: SummaryRange): SaleStatus {
        val labels = labels(range)
        val seed = range.ordinal + 1
        // Day ranges sell more per point than the hourly ones.
        val scale = if (range == SummaryRange.TODAY || range == SummaryRange.YESTERDAY) 1.0 else 6.0
        val amounts = SaleCurrency.entries.associateWith { c ->
            val base = if (c == SaleCurrency.USD) 40.0 else 260.0
            labels.indices.map { i ->
                val wave = 0.55 + 0.45 * kotlin.math.sin((i + seed * 3 + c.ordinal * 2) * 0.9)
                val noise = ((i * 37 + seed * 11 + c.ordinal * 7) % 23) / 23.0
                round2(base * scale * (wave + 0.4 * noise))
            }
        }
        val totals = SaleOrderKind.entries.associateWith { k ->
            SaleCurrency.entries.associateWith { c ->
                val sum = amounts.getValue(c).sum()
                val share = when (k) {
                    SaleOrderKind.SUBMITTED -> 1.0
                    SaleOrderKind.COMPLETED -> 0.78
                    SaleOrderKind.REJECTED -> 0.06
                }
                val avg = if (c == SaleCurrency.USD) 18.0 else 120.0
                val orders = ((sum * share) / avg).roundToInt().coerceAtLeast(if (k == SaleOrderKind.REJECTED) 0 else 1)
                SaleTotal(orders, orders + orders * (seed + k.ordinal) % 5 + orders / 2, round2(sum * share))
            }
        }
        return SaleStatus(range, labels, amounts, totals)
    }

    /**
     * Sales count for [range] grouped by [unit], with the previous round of the same length: yesterday for today,
     * the day before for yesterday, the same days of last week / last month for this week / this month, and the
     * days just before for the recent 7 / 30 days.
     */
    fun salesCount(range: SummaryRange, unit: CountUnit, network: VisitorNetwork? = null): SalesCount {
        // Visitors per network: their own figures, mobile about twice the fixed network.
        val saltOffset = when (network) { null -> 0; VisitorNetwork.FIXED -> 10; VisitorNetwork.MOBILE -> 20 }
        val scale = if (network == VisitorNetwork.MOBILE) 2.0 else 1.0
        val iso = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val short = SimpleDateFormat("MM-dd", Locale.US)
        fun day(offset: Int) = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, offset) }
        val now = Calendar.getInstance()
        val (cur, prev) = rounds(range)
        val singleDay = cur.first == cur.second
        fun series(r: Pair<Int, Int>, salt: Int): Pair<List<String>, List<Double>> {
            if (singleDay) {
                val hours = if (r.first == 0) now.get(Calendar.HOUR_OF_DAY) + 1 else 24
                return (0 until hours).map { "%02d:00".format(it) } to (0 until hours).map { h -> count(h + r.first * 31, salt + saltOffset, scale) }
            }
            val days = (r.first..r.second).toList()
            val daily = days.map { count(it, salt + saltOffset, scale) }
            return if (unit == CountUnit.BY_DAY) days.map { short.format(day(it).time) } to daily
            else days.chunked(7).map { short.format(day(it.first()).time) } to daily.chunked(7).map { it.sum() }
        }
        val (labels, curValues) = series(cur, 1)
        val (_, prevValues) = series(prev, 2)
        return SalesCount(range, unit, labels,
            CountRound(iso.format(day(cur.first).time), iso.format(day(cur.second).time), curValues),
            CountRound(iso.format(day(prev.first).time), iso.format(day(prev.second).time), prevValues))
    }

    /**
     * Earnings for [range] in [currency], grouped by [unit] (by hour for Today / Yesterday), with the previous
     * round chosen as for [salesCount].
     */
    fun earnings(range: SummaryRange, unit: CountUnit, currency: SaleCurrency): Earnings {
        val iso = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val short = SimpleDateFormat("MM-dd", Locale.US)
        fun day(offset: Int) = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, offset) }
        val (cur, prev) = rounds(range)
        val singleDay = cur.first == cur.second
        fun slot(key: Int, hourly: Boolean) = earningSlot(key, hourly, currency)
        fun round(r: Pair<Int, Int>): Pair<List<String>, EarningRound> {
            val slots: List<Pair<String, Triple<Int, Double, Double>>>
            val grouped: List<List<Pair<String, Triple<Int, Double, Double>>>>
            if (singleDay) {
                val hours = if (r.first == 0) Calendar.getInstance().get(Calendar.HOUR_OF_DAY) + 1 else 24
                slots = (0 until hours).map { h -> "%02d:00".format(h) to slot(r.first * 24 + h, true) }
                grouped = slots.map { listOf(it) }
            } else {
                val days = (r.first..r.second).toList()
                slots = days.map { short.format(day(it).time) to slot(it, false) }
                grouped = if (unit == CountUnit.BY_DAY) slots.map { listOf(it) } else slots.chunked(7)
            }
            // Each point is labelled with its first slot.
            val labels = grouped.map { it.first().first }
            return labels to EarningRound(iso.format(day(r.first).time), iso.format(day(r.second).time), r.second - r.first + 1,
                slots.sumOf { it.second.first }, round2(slots.sumOf { it.second.second }), round2(slots.sumOf { it.second.third }),
                grouped.map { g -> round2(g.sumOf { it.second.second }) }, grouped.map { g -> round2(g.sumOf { it.second.third }) },
                grouped.map { g -> g.sumOf { it.second.first }.toDouble() })
        }
        val (labels, current) = round(cur)
        val (_, previous) = round(prev)
        return Earnings(range, unit, currency, labels, current, previous)
    }

    private fun avgOrder(c: SaleCurrency) = if (c == SaleCurrency.USD) 18.0 else 120.0
    private fun deliveryFee(c: SaleCurrency) = if (c == SaleCurrency.USD) 1.5 else 10.0

    /** One slot (an hour, or a day) in [c]: (orders, sale price, delivery fee). */
    private fun earningSlot(key: Int, hourly: Boolean, c: SaleCurrency): Triple<Int, Double, Double> {
        val k = (key * 53 + c.ordinal * 29).let { if (it < 0) -it else it }
        val orders = if (hourly) k % 4 else 4 + k % 17
        val sale = round2(orders * avgOrder(c) * (0.8 + (k % 9) / 20.0))
        // Some orders have free delivery.
        val paid = orders - orders * (k % 4) / 10
        return Triple(orders, sale, round2(paid * deliveryFee(c)))
    }

    /**
     * Analyze / Earning → Earning list: one entry per day of the current round of [range] in [currency], newest
     * first. The days add up to the Analyze data figures (Today / Yesterday add up their hours).
     */
    fun earningDays(range: SummaryRange, currency: SaleCurrency): List<EarningDay> {
        val (cur, _) = rounds(range)
        val iso = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val hourly = cur.first == cur.second
        return (cur.second downTo cur.first).map { off ->
            val slots = if (hourly) {
                val hours = if (off == 0) Calendar.getInstance().get(Calendar.HOUR_OF_DAY) + 1 else 24
                (0 until hours).map { h -> earningSlot(off * 24 + h, true, currency) }
            } else listOf(earningSlot(off, false, currency))
            EarningDay(iso.format(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, off) }.time), currency,
                round2(slots.sumOf { it.second }), slots.sumOf { it.first }, round2(slots.sumOf { it.third }))
        }
    }

    /**
     * Analyze / Orders → Order list: every order of the current round of [range] in [currency], newest first. The
     * orders add up to the Analyze data figures: the same count, sale price and delivery fee, and the same number
     * cancelled (~7%) and still in progress (~5%, the newest ones).
     */
    fun orderList(range: SummaryRange, currency: SaleCurrency): List<StatsOrder> {
        val (cur, _) = rounds(range)
        val hourly = cur.first == cur.second
        val now = Calendar.getInstance()
        val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val numFmt = SimpleDateFormat("yyMMdd", Locale.US)
        val products = ShopRepository.LISTINGS.filter { it.price != null && it.status != ListingStatus.TRASH }.map { it.product.name }
        fun abs(v: Int) = if (v < 0) -v else v
        val out = mutableListOf<StatsOrder>()
        for (off in cur.first..cur.second) {
            val date = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, off) }.time
            val lastHour = if (off == 0) now.get(Calendar.HOUR_OF_DAY) else 23
            val slots = if (hourly) (0..lastHour).map { h -> h to earningSlot(off * 24 + h, true, currency) }
            else listOf(-1 to earningSlot(off, false, currency))
            var seq = 0
            slots.forEach { (hour, s) ->
                val (orders, sale, fees) = s
                if (orders == 0) return@forEach
                val paid = Math.round(fees / deliveryFee(currency)).toInt()
                val weights = (0 until orders).map { 3 + abs(off * 7 + it * 5 + currency.ordinal) % 6 }
                var left = sale
                (0 until orders).forEach { i ->
                    val part = if (i == orders - 1) round2(left) else round2(sale * weights[i] / weights.sum())
                    left -= part
                    seq++
                    val h = if (hour >= 0) hour else (8 + abs(i * 13 + off) % 14).coerceAtMost(lastHour)
                    val m = abs(i * 17 + currency.ordinal * 7 + off * 3) % 60
                    val k = abs(off * 31 + seq * 7 + currency.ordinal * 3)
                    val lines = 1 + k % 3
                    val items = (0 until lines).map { n ->
                        StatsOrderItem(products[abs(k + n * 11) % products.size], 1 + abs(k + n) % 3)
                    }.distinctBy { it.name }
                    out += StatsOrder("OD${numFmt.format(date)}${if (currency == SaleCurrency.USD) "U" else "R"}%03d".format(seq),
                        "${dayFmt.format(date)} %02d:%02d".format(h, m), StatsOrderStatus.COMPLETED,
                        CLIENTS[k % CLIENTS.size], "1%02d****%04d".format(30 + k % 60, abs(k * 97) % 10000),
                        items, part, if (i < paid) deliveryFee(currency) else 0.0, currency)
                }
            }
        }
        out.sortByDescending { it.time }
        // Same split as the Analyze data card: the newest ~5% are still in progress; ~7% are cancelled.
        val total = out.size
        val inProgress = total * 5 / 100
        val cancelled = total * 7 / 100
        val progress = listOf(StatsOrderStatus.SUBMITTED, StatsOrderStatus.ACCEPTED, StatsOrderStatus.WAITING, StatsOrderStatus.DELIVERING)
        for (i in 0 until inProgress) out[i] = out[i].copy(status = progress[i % progress.size])
        if (cancelled > 0) {
            val step = (total - inProgress) / cancelled
            for (n in 0 until cancelled) {
                val i = inProgress + n * step + step / 2
                if (i < total) out[i] = out[i].copy(status = StatsOrderStatus.CANCELED)
            }
        }
        return out
    }

    /** Analyze / Search count: every word searched in the recent 30 days, most searched first. */
    fun searchWords(): List<SearchWord> {
        val words = (SEARCH_TERMS + ShopRepository.LISTINGS.map { it.product.name }).distinctBy { it.lowercase() }
        return words.mapIndexed { i, w ->
            val k = (w.hashCode() and 0x7fffffff) % 997
            // A long tail: a few words are searched a lot, most only a little.
            val count = 2 + 4000 / (3 + i % 37 + k % 23) + k % 17
            w to (count to (count * (12 + k % 18) / 100))
        }.sortedWith(compareByDescending<Pair<String, Pair<Int, Int>>> { it.second.first }.thenBy { it.first })
            .mapIndexed { i, (w, c) -> SearchWord(i + 1, w, c.first, c.second) }
    }

    /**
     * Analyze / Clients → Client list: the clients who ordered in the current round of [range], most orders first.
     * Per currency, the clients, their orders and their sale price add up to the Analyze data figures.
     */
    fun clientList(range: SummaryRange): List<StatsClient> {
        val (cur, _) = rounds(range)
        val now = Calendar.getInstance()
        val iso = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val regions = DeliveryRepository.REGIONS
        fun abs(v: Int) = if (v < 0) -v else v
        val out = mutableListOf<StatsClient>()
        var n = 0
        SaleCurrency.entries.forEach { c ->
            val round = earnings(range, CountUnit.BY_DAY, c).current
            val clients = round.clients
            if (clients == 0) return@forEach
            // Everyone has one order; the rest go to the regulars.
            val orders = IntArray(clients) { 1 }
            for (extra in 0 until round.orders - clients) orders[abs(extra * 7 + c.ordinal * 3) % maxOf(1, (clients + 2) / 3)]++
            var left = round.salePrice
            (0 until clients).forEach { i ->
                val k = n * 37 + 11
                n++
                val part = if (i == clients - 1) round2(left) else round2(round.salePrice * orders[i] / round.orders)
                left -= part
                val surname = SURNAMES[k % SURNAMES.size]
                val given = GIVEN[(k / SURNAMES.size + n) % GIVEN.size]
                val lastOff = cur.second - abs(k) % (cur.second - cur.first + 1)
                val orderDay = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, lastOff) }
                // Visited on or after the last order, never in the future.
                val visit = (orderDay.clone() as Calendar).apply {
                    add(Calendar.DAY_OF_YEAR, minOf(-lastOff, abs(k) % 3))
                    set(Calendar.HOUR_OF_DAY, 8 + abs(k * 5) % 14)
                    set(Calendar.MINUTE, abs(k * 13) % 60)
                    if (after(now)) time = now.time
                }
                val region = regions[abs(k * 3) % regions.size]
                out += StatsClient("$surname $given", "${given.lowercase()}_${surname.lowercase()}${10 + n}", c, orders[i], part,
                    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(visit.time), iso.format(orderDay.time), region,
                    "$region, ${STREETS[abs(k) % STREETS.size]} ${1 + abs(k * 7) % 300}, Room ${100 + abs(k * 11) % 900}")
            }
        }
        return out.sortedWith(compareByDescending<StatsClient> { it.orders }.thenByDescending { it.lastOrder })
    }

    /** Analyze / Deliverers: every deliverer with their deliveries in the current round of [range]; most first. */
    fun deliverers(range: SummaryRange): List<StatsDeliverer> =
        deliveryDays(range).map { it.first }.sortedByDescending { it.total }

    /** Analyze / Deliverers → Deliverer list: one record per deliverer and day with deliveries; newest first. */
    fun deliveryRecords(range: SummaryRange): List<DeliveryRecord> =
        deliveryDays(range).flatMap { it.second }.sortedWith(compareByDescending<DeliveryRecord> { it.date }.thenBy { it.deliverer.name })

    /**
     * Analyze / Region → list: each day's deliveries (all deliverers, canceled included) split over the region
     * positions; newest first, busiest first within a day. They add up to the Region total delivery count.
     */
    fun regionRecords(range: SummaryRange): List<RegionRecord> {
        fun abs(v: Int) = if (v < 0) -v else v
        return deliveryRecords(range).groupBy { it.date }.toSortedMap(reverseOrder()).flatMap { (date, recs) ->
            val total = recs.sumOf { it.paid + it.free + it.canceled }
            val seed = date.hashCode()
            val weights = REGION_POSITIONS.indices.map { 1 + abs(seed + it * 31) % 6 }
            val sum = weights.sum()
            var left = total
            REGION_POSITIONS.indices.map { i ->
                val n = if (i == REGION_POSITIONS.lastIndex) left else total * weights[i] / sum
                left -= n
                RegionRecord(REGION_POSITIONS[i], date, n)
            }.filter { it.count > 0 }.sortedByDescending { it.count }
        }
    }

    /** Each deliverer (their totals) with their day records; the totals are the sums of the records. */
    private fun deliveryDays(range: SummaryRange): List<Pair<StatsDeliverer, List<DeliveryRecord>>> {
        val (cur, _) = rounds(range)
        val iso = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val hourShare = (Calendar.getInstance().get(Calendar.HOUR_OF_DAY) + 1) / 24.0
        fun abs(v: Int) = if (v < 0) -v else v
        return (0 until 24).map { i ->
            val aff = DelivererAffiliation.entries[i % DelivererAffiliation.entries.size]
            // Fee per paid delivery taken from the client, and what each delivery costs the shop.
            val fee = 8.0
            val payout = when (aff) { DelivererAffiliation.SHOP -> 5.0; DelivererAffiliation.DADA, DelivererAffiliation.MEITUAN -> 6.5; else -> 7.5 }
            val base = StatsDeliverer(i + 1, "${SURNAMES[(i * 7) % SURNAMES.size]} ${GIVEN[(i * 5 + 3) % GIVEN.size]}",
                "1%02d****%04d".format(30 + abs(i * 41 + 3) % 60, abs(i * 397) % 10000), aff, 0, 0, 0, 0)
            val days = (cur.second downTo cur.first).mapNotNull { off ->
                val k = abs(i * 41 + off * 13 + 7)
                // One deliverer in eleven is off duty; the others have a few rest days.
                if (i % 11 == 10 || k % 7 == 0) return@mapNotNull null
                val n = Math.round((1 + k % 8) * (if (off == 0) hourShare else 1.0)).toInt()
                if (n == 0) return@mapNotNull null
                val canceled = if (k % 5 == 0) 1 else 0
                val inProgress = if (off == 0) minOf(n - canceled, k % 3) else 0
                val completed = n - canceled - inProgress
                val delivered = completed + inProgress
                val free = delivered * (k % 4) / 10
                val status = when {
                    inProgress > 0 -> DeliveryState.IN_PROGRESS
                    completed == 0 -> DeliveryState.CANCELED
                    else -> DeliveryState.COMPLETED
                }
                Triple(Triple(inProgress, completed, canceled), completed - (if (k % 9 == 0) 1 else 0).coerceAtMost(completed),
                    DeliveryRecord(base, iso.format(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, off) }.time), status,
                        delivered - free, free, round2((delivered - free) * fee), round2(completed * payout), canceled))
            }
            val total = base.copy(inProgress = days.sumOf { it.first.first }, completed = days.sumOf { it.first.second },
                canceled = days.sumOf { it.first.third }, onTime = days.sumOf { it.second })
            total to days.map { it.third.copy(deliverer = total) }
        }
    }

    /** Days in the current round of [range] (Today counts the part of the day gone so far). */
    private fun workDays(range: SummaryRange): Double {
        val (cur, _) = rounds(range)
        val days = cur.second - cur.first + 1
        return if (cur.second == 0 && days == 1) (Calendar.getInstance().get(Calendar.HOUR_OF_DAY) + 1) / 24.0 else days.toDouble()
    }

    private fun employee(i: Int, salt: Int) = "${SURNAMES[(i * 3 + salt) % SURNAMES.size]} ${GIVEN[(i * 7 + salt * 5) % GIVEN.size]}"

    /** Analyze / Employee → Warehouse inspection: every reviewer; most reviews first. */
    fun inspections(range: SummaryRange): List<InspectionStat> {
        val d = workDays(range)
        return (0 until 12).map { i ->
            val k = i * 29 + range.ordinal * 3 + 5
            val reviews = Math.round((2 + k % 6) * d).toInt()
            val kinds = ProductKind.entries.filterIndexed { n, _ -> (k + n * 3) % 4 != 0 }.toSet().ifEmpty { setOf(ProductKind.CARE) }
            val products = Math.round(reviews * (3 + k % 5) * 0.8).toInt()
            InspectionStat(employee(i, 1), reviews, products * (10 + k % 30), products, kinds)
        }.sortedByDescending { it.reviews }
    }

    /** Analyze / Employee → Product looking: every warehouse worker; most picks first. */
    fun lookings(range: SummaryRange): List<LookingStat> {
        val d = workDays(range)
        return (0 until 14).map { i ->
            val k = i * 37 + range.ordinal * 5 + 11
            val total = Math.round((20 + k % 40) * d).toInt()
            val fail = total * (1 + k % 6) / 100
            val minutes = Math.round((300 + k % 180) * d).toInt()
            LookingStat(employee(i, 2), total - fail, fail, minutes, Math.round((k % 4) * d / 3).toInt(), total * (60 + k % 120))
        }.sortedByDescending { it.total }
    }

    /** Analyze / Employee → Product checking: every reviewer; most packages first. */
    fun checkings(range: SummaryRange): List<CheckingStat> {
        val d = workDays(range)
        return (0 until 10).map { i ->
            val k = i * 43 + range.ordinal * 7 + 17
            val packages = Math.round((15 + k % 35) * d).toInt()
            val total = packages + packages * (k % 3) / 10
            val fail = total * (k % 5) / 100
            CheckingStat(employee(i, 3), packages, total - fail, fail)
        }.sortedByDescending { it.packages }
    }

    /** (start, end) of the current and the previous round of [range], as day offsets from today. */
    private fun rounds(range: SummaryRange): Pair<Pair<Int, Int>, Pair<Int, Int>> {
        val now = Calendar.getInstance()
        return when (range) {
            SummaryRange.TODAY -> (0 to 0) to (-1 to -1)
            SummaryRange.YESTERDAY -> (-1 to -1) to (-2 to -2)
            SummaryRange.THIS_WEEK -> {
                val n = (now.get(Calendar.DAY_OF_WEEK) + 5) % 7
                (-n to 0) to (-n - 7 to -7)
            }
            SummaryRange.THIS_MONTH -> {
                val n = now.get(Calendar.DAY_OF_MONTH) - 1
                val lastMonth = (now.clone() as Calendar).apply { add(Calendar.MONTH, -1) }
                val lastStart = (lastMonth.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
                val lastEnd = (lastMonth.clone() as Calendar).apply {
                    set(Calendar.DAY_OF_MONTH, minOf(now.get(Calendar.DAY_OF_MONTH), getActualMaximum(Calendar.DAY_OF_MONTH)))
                }
                (-n to 0) to (daysBetween(now, lastStart) to daysBetween(now, lastEnd))
            }
            SummaryRange.LAST_7_DAYS -> (-6 to 0) to (-13 to -7)
            SummaryRange.LAST_30_DAYS -> (-29 to 0) to (-59 to -30)
        }
    }

    private fun count(i: Int, salt: Int, scale: Double): Double {
        val k = (i * 53 + salt * 17).let { if (it < 0) -it else it }
        return ((8 + k % 29 + (k / 7) % 11) * scale).toDouble()
    }

    private fun daysBetween(from: Calendar, to: Calendar): Int {
        fun midnight(c: Calendar) = (c.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        return ((midnight(to) - midnight(from)) / 86_400_000L).toInt()
    }

    /**
     * Products → Product list: products on sale (not trashed), of [kind] (all when null), whose name, number or
     * inventory ID contains [query], with their figures for [range]; most visited first.
     */
    fun productStats(range: SummaryRange, kind: ProductKind?, query: String): List<ProductStat> {
        val q = query.trim()
        return ShopRepository.LISTINGS.asSequence()
            .filter { it.status != ListingStatus.TRASH }
            .filter { kind == null || it.product.kind == kind }
            .filter {
                q.isEmpty() || it.product.name.contains(q, true) || it.product.number.contains(q, true) || it.inventoryId.contains(q, true)
            }
            .map { l ->
                // The list's figures are the totals of the product's history, so the two pages agree.
                val h = history(l, range)
                ProductStat(l, h.sumOf { it.visitors }, h.sumOf { it.salesCount }, round2(h.sumOf { it.salesAmount }), h.sumOf { it.orders })
            }
            .sortedByDescending { it.visitors }
            .toList()
    }

    fun listing(productId: Long): Listing? = ShopRepository.LISTINGS.firstOrNull { it.product.id == productId }

    /** [productId]'s history in [range], newest first: one row per day, or per hour for Today / Yesterday. */
    fun productHistory(productId: Long, range: SummaryRange): List<ProductHistoryPoint> =
        listing(productId)?.let { history(it, range).asReversed() } ?: emptyList()

    /**
     * Sales report → product details: [productId]'s orders in [range], newest first. Their quantities and amounts
     * add up to the product's sale count and sale price on the Sales report.
     */
    fun productOrders(productId: Long, range: SummaryRange): List<ProductSaleOrder> {
        val l = listing(productId) ?: return emptyList()
        val id = l.product.id.toInt()
        val price = l.price?.filter { it.isDigit() || it == '.' }?.toDoubleOrNull() ?: return emptyList()
        val cost = round2(price * (0.55 + id % 20 / 100.0))
        val (cur, _) = rounds(range)
        val hourly = cur.first == cur.second
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val now = Calendar.getInstance()
        fun abs(v: Int) = if (v < 0) -v else v
        val out = mutableListOf<ProductSaleOrder>()
        history(l, range).forEachIndexed { slot, p ->
            if (p.orders == 0) return@forEachIndexed
            val day = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, if (hourly) cur.first else cur.first + slot) }
            repeat(p.orders) { n ->
                val k = abs(id * 31 + slot * 17 + n * 7)
                val qty = p.salesCount / p.orders + if (n < p.salesCount % p.orders) 1 else 0
                val created = (day.clone() as Calendar).apply {
                    set(Calendar.HOUR_OF_DAY, if (hourly) slot else 8 + k % 14)
                    set(Calendar.MINUTE, (k * 13 + n * 5) % 60)
                    if (after(now)) time = now.time
                }
                // Completed one to three days later; not yet when that is still ahead.
                val done = (created.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1 + k % 3); add(Calendar.HOUR_OF_DAY, k % 6) }
                val refund = if (k % 12 == 0 && qty > 0) 1 else 0
                out += ProductSaleOrder("SO" + SimpleDateFormat("yyyyMMdd", Locale.US).format(created.time) + "%04d".format((id * 97 + slot * 31 + n) % 10000),
                    l.inventoryId, l.product.name, stamp.format(created.time), if (done.after(now)) null else stamp.format(done.time),
                    cost, price, qty, refund, round2(refund * price))
            }
        }
        return out.sortedByDescending { it.createdAt }
    }

    /** Oldest first. */
    private fun history(l: Listing, range: SummaryRange): List<ProductHistoryPoint> {
        val id = l.product.id.toInt()
        val price = l.price?.filter { it.isDigit() || it == '.' }?.toDoubleOrNull()
        fun point(label: String, visitors: Int): ProductHistoryPoint {
            val sold = if (price == null) 0 else visitors * (2 + id % 7) / 40
            val orders = if (sold == 0) 0 else ((sold * 4 + 4) / 5).coerceAtLeast(1)
            return ProductHistoryPoint(label, visitors, sold, round2(sold * (price ?: 0.0)), orders)
        }
        fun hash(key: Int) = (id * 37 + key * 11).let { if (it < 0) -it else it }
        val (cur, _) = rounds(range)
        if (cur.first == cur.second) {
            val hours = if (cur.first == 0) Calendar.getInstance().get(Calendar.HOUR_OF_DAY) + 1 else 24
            return (0 until hours).map { h -> point("%02d:00".format(h), hash(cur.first * 24 + h) % 7 + (if (h in 9..21) 2 else 0)) }
        }
        val iso = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return (cur.first..cur.second).map { off ->
            point(iso.format(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, off) }.time), 6 + hash(off) % 45)
        }
    }

    fun credit(): CreditInfo = CreditInfo(level = 3, score = 86, updatedAt = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time))

    private fun labels(range: SummaryRange): List<String> {
        val day = SimpleDateFormat("MM-dd", Locale.US)
        fun days(n: Int, endOffset: Int = 0) = (n - 1 downTo 0).map { back ->
            day.format(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -back - endOffset) }.time)
        }
        val now = Calendar.getInstance()
        return when (range) {
            SummaryRange.TODAY -> (0..now.get(Calendar.HOUR_OF_DAY)).map { "%02d:00".format(it) }
            SummaryRange.YESTERDAY -> (0..23).map { "%02d:00".format(it) }
            SummaryRange.THIS_WEEK -> {
                // Monday to today.
                val sinceMonday = (now.get(Calendar.DAY_OF_WEEK) + 5) % 7
                days(sinceMonday + 1)
            }
            SummaryRange.THIS_MONTH -> days(now.get(Calendar.DAY_OF_MONTH))
            SummaryRange.LAST_7_DAYS -> days(7)
            SummaryRange.LAST_30_DAYS -> days(30)
        }
    }

    private companion object {
        /** Example delivery areas of the shop. */
        val REGION_POSITIONS = listOf("Beijing · Chaoyang", "Beijing · Haidian", "Shanghai · Pudong", "Shanghai · Xuhui",
            "Guangdong · Tianhe", "Zhejiang · Xihu", "Jiangsu · Gulou")
        val SURNAMES = listOf("Li", "Wang", "Zhang", "Liu", "Chen", "Yang", "Zhao", "Huang", "Zhou", "Wu", "Xu", "Sun", "Ma", "Zhu",
            "Hu", "Guo", "He", "Lin", "Gao", "Luo")
        val GIVEN = listOf("Wei", "Fang", "Min", "Yang", "Jing", "Lei", "Li", "Tao", "Na", "Qiang", "Hui", "Hao", "Lin", "Yan", "Jun",
            "Mei", "Xin", "Bo", "Ying", "Peng", "Ning", "Chao")
        val STREETS = listOf("Renmin Road", "Jiefang Road", "Zhongshan Road", "Heping Street", "Xinhua Road", "Jianshe Road",
            "Changjiang Road", "Wenhua Street", "Dongfeng Road", "Yingbin Avenue")
        val SEARCH_TERMS = listOf("mask", "vitamin c", "blood pressure monitor", "thermometer", "cold medicine", "hand sanitizer",
            "fish oil", "calcium", "probiotics", "face mask n95", "glucose meter", "eye drops", "sunscreen", "baby lotion",
            "pain relief", "cough syrup", "multivitamin", "zinc", "melatonin", "collagen", "protein powder", "first aid kit",
            "bandage", "allergy", "heating pad", "knee brace", "massage gun", "humidifier", "oximeter", "nebulizer",
            "vitamin d", "folic acid", "iron supplement", "omega 3", "hair loss", "acne cream", "moisturizer", "lip balm",
            "contact lens solution", "hearing aid", "wheelchair", "walking cane", "adult diapers", "denture cleaner")
        val CLIENTS = listOf("Li Wei", "Wang Fang", "Zhang Min", "Liu Yang", "Chen Jing", "Yang Lei", "Zhao Li", "Huang Tao",
            "Zhou Na", "Wu Qiang", "Xu Hui", "Sun Hao", "Ma Lin", "Zhu Yan", "Hu Jun", "Guo Mei")
    }

    private fun round2(v: Double) = (v * 100).roundToInt() / 100.0
}
