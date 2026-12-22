package com.healthplus.app.data.stats

import com.healthplus.app.data.remote.ApiEnvelope
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.SyncStatus
import com.healthplus.app.data.remote.Synced
import com.healthplus.app.data.remote.shop.DeliveryStatsDto
import com.healthplus.app.data.remote.shop.EarningDayDto
import com.healthplus.app.data.remote.shop.EarningRoundDto
import com.healthplus.app.data.remote.shop.EarningsDto
import com.healthplus.app.data.remote.shop.EmployeeStatsDto
import com.healthplus.app.data.remote.shop.ProductDto
import com.healthplus.app.data.remote.shop.ProductHistoryPointDto
import com.healthplus.app.data.remote.shop.ProductSaleOrderDto
import com.healthplus.app.data.remote.shop.ProductStatDto
import com.healthplus.app.data.remote.shop.SaleStatusDto
import com.healthplus.app.data.remote.shop.SearchWordDto
import com.healthplus.app.data.remote.shop.ShopFeatureApi
import com.healthplus.app.data.remote.shop.StatsClientDto
import com.healthplus.app.data.remote.shop.StatsOrderDto
import com.healthplus.app.data.remote.shop.VisitorsDto
import com.healthplus.app.data.remote.shop.CreditDto
import com.healthplus.app.data.remote.shop.CountRoundDto
import com.healthplus.app.data.remote.shop.enumOr
import com.healthplus.app.data.remote.shop.enumOrNull
import com.healthplus.app.data.shop.IsoTime
import com.healthplus.app.data.shop.toPlainListing
import com.healthplus.app.domain.CheckingStat
import com.healthplus.app.domain.CountRound
import com.healthplus.app.domain.CountUnit
import com.healthplus.app.domain.CreditInfo
import com.healthplus.app.domain.DelivererAffiliation
import com.healthplus.app.domain.DeliveryRecord
import com.healthplus.app.domain.DeliveryState
import com.healthplus.app.domain.EarningDay
import com.healthplus.app.domain.EarningRound
import com.healthplus.app.domain.Earnings
import com.healthplus.app.domain.InspectionStat
import com.healthplus.app.domain.Listing
import com.healthplus.app.domain.LookingStat
import com.healthplus.app.domain.ProductHistoryPoint
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.ProductSaleOrder
import com.healthplus.app.domain.ProductStat
import com.healthplus.app.domain.RegionRecord
import com.healthplus.app.domain.SaleCurrency
import com.healthplus.app.domain.SaleOrderKind
import com.healthplus.app.domain.SaleStatus
import com.healthplus.app.domain.SaleTotal
import com.healthplus.app.domain.SalesCount
import com.healthplus.app.domain.SearchWord
import com.healthplus.app.domain.StatsClient
import com.healthplus.app.domain.StatsDeliverer
import com.healthplus.app.domain.StatsOrder
import com.healthplus.app.domain.StatsOrderItem
import com.healthplus.app.domain.StatsOrderStatus
import com.healthplus.app.domain.SummaryRange
import com.healthplus.app.domain.VisitorNetwork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Analytical statistics from shops-service (grouped by the phone's time zone). Each figure (endpoint + arguments) is
 * fetched once per app run and saved for offline viewing; screens read it synchronously through a [Session], which
 * reloads them ([Session.changes]) as figures arrive and shows the offline strip / failure box ([Session.status]).
 */
@Singleton
class StatsRepository @Inject constructor(private val api: ShopFeatureApi, private val cached: CachedCall) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val entries = ConcurrentHashMap<String, Synced<*>>()

    private fun tz(): String = TimeZone.getDefault().id

    @Suppress("UNCHECKED_CAST")
    private fun <D, T> entry(key: String, empty: T, ser: KSerializer<D>, call: suspend () -> ApiEnvelope<D>, map: (D) -> T): Synced<T> =
        entries.getOrPut(key) {
            Synced(empty) { cached.get("stats.$key", ser, call).let { l -> com.healthplus.app.data.remote.Loaded(l.data?.let(map), l.fromCache, l.savedAt, l.failure) } }
        } as Synced<T>

    /** A screen's view of the statistics: the figures it read, their combined status, and a reload signal. */
    fun session(): Session = Session()

    inner class Session internal constructor() {
        private val used = ConcurrentHashMap<String, Synced<*>>()
        private val _changes = MutableStateFlow(0)
        private val _status = MutableStateFlow(SyncStatus())
        /** Bumped when a figure this screen read arrives: the screen reads again. */
        val changes: StateFlow<Int> = _changes.asStateFlow()
        val status: StateFlow<SyncStatus> = _status.asStateFlow()

        private fun <T> read(key: String, s: Synced<T>): T {
            if (used.putIfAbsent(key, s) == null) {
                scope.launch { s.version.collect { if (it > 0) _changes.value++ } }
                scope.launch { s.status.collect { combineStatus() } }
            }
            s.loadIfNeeded()
            return s.current
        }

        private fun combineStatus() {
            val all = used.values.map { it.status.value }
            _status.value = SyncStatus(
                loading = all.any { it.loading },
                savedAt = all.mapNotNull { it.savedAt }.minOrNull(),
                failure = all.firstOrNull { it.failure != null }?.failure,
                hasData = all.isNotEmpty() && all.all { it.hasData },
            )
        }

        /** Fetches every figure this screen read again. */
        fun refresh() { used.values.forEach { it.refresh() } }

        fun saleStatus(range: SummaryRange): SaleStatus = read("sale.$range",
            entry("sale.$range", SaleStatus(range, emptyList(), emptyMap(), emptyMap()), SaleStatusDto.serializer(),
                { api.saleStatus(range.name, tz()) }) { it.toDomain(range) })

        /** Sales count (or visitors, with [network]) for [range] by [unit], with the previous round of the same length. */
        fun salesCount(range: SummaryRange, unit: CountUnit, network: VisitorNetwork? = null): SalesCount {
            val key = "visitors.$range.$unit.${network ?: "ALL"}"
            return read(key, entry(key, SalesCount(range, unit, emptyList(), EMPTY_COUNT, EMPTY_COUNT), VisitorsDto.serializer(),
                { api.visitors(range.name, unit.name, network?.name, tz()) }) { SalesCount(range, unit, it.labels, it.current.toDomain(), it.previous.toDomain()) })
        }

        fun earnings(range: SummaryRange, unit: CountUnit, currency: SaleCurrency): Earnings {
            val key = "earnings.$range.$unit.$currency"
            return read(key, entry(key, Earnings(range, unit, currency, emptyList(), EMPTY_ROUND, EMPTY_ROUND), EarningsDto.serializer(),
                { api.earnings(range.name, unit.name, currency.name, tz()) }) { Earnings(range, unit, currency, it.labels, it.current.toDomain(), it.previous.toDomain()) })
        }

        fun earningDays(range: SummaryRange, currency: SaleCurrency): List<EarningDay> {
            val key = "earningDays.$range.$currency"
            return read(key, entry(key, emptyList(), ListSerializer(EarningDayDto.serializer()), { api.earningDays(range.name, currency.name, tz()) }) { l ->
                l.map { EarningDay(it.date, enumOr(it.currency, currency), it.salePrice, it.completedOrders, it.deliveryFee) }
            })
        }

        /** Completed orders in [range] paid in [currency], newest first. */
        fun orderList(range: SummaryRange, currency: SaleCurrency): List<StatsOrder> {
            val key = "orders.$range.$currency"
            return read(key, entry(key, emptyList(), ListSerializer(StatsOrderDto.serializer()), { api.statsOrders(range.name, currency.name, tz()) }) { l ->
                l.map { it.toDomain() }
            })
        }

        /** The most searched words (this week, with last week's count). */
        fun searchWords(): List<SearchWord> = read("searchWords", entry("searchWords", emptyList(), ListSerializer(SearchWordDto.serializer()),
            { api.searchWords(tz()) }) { l -> l.map { SearchWord(it.rank, it.word, it.count, it.lastWeek) } })

        fun clientList(range: SummaryRange): List<StatsClient> {
            val key = "clients.$range"
            return read(key, entry(key, emptyList(), ListSerializer(StatsClientDto.serializer()), { api.clients(range.name, tz()) }) { l ->
                l.map {
                    StatsClient(it.name, it.username, enumOr(it.currency, SaleCurrency.RMB), it.orders, it.salePrice, IsoTime.localMinute(it.lastVisit),
                        it.lastOrder, it.region, it.address)
                }
            })
        }

        private fun deliveries(range: SummaryRange): StatsRepositoryDeliveries {
            val key = "deliveries.$range"
            return read(key, entry(key, StatsRepositoryDeliveries(emptyList(), emptyList(), emptyList()), DeliveryStatsDto.serializer(), { api.deliveries(range.name, tz()) }) { it.toDomain() })
        }

        fun deliverers(range: SummaryRange): List<StatsDeliverer> = deliveries(range).deliverers
        fun deliveryRecords(range: SummaryRange): List<DeliveryRecord> = deliveries(range).records
        fun regionRecords(range: SummaryRange): List<RegionRecord> = deliveries(range).regions

        private fun employees(range: SummaryRange): Employees {
            val key = "employees.$range"
            return read(key, entry(key, Employees(emptyList(), emptyList(), emptyList()), EmployeeStatsDto.serializer(), { api.employees(range.name, tz()) }) { e ->
                Employees(
                    e.inspections.map { InspectionStat(it.name, it.reviews, it.inventory, it.products, it.kinds.mapNotNull { k -> enumOrNull<ProductKind>(k) }.toSet()) },
                    e.lookings.map { LookingStat(it.name, it.success, it.fail, it.workMinutes, it.refunds, it.usedSeconds) },
                    e.checkings.map { CheckingStat(it.name, it.packages, it.success, it.fail) },
                )
            })
        }

        fun inspections(range: SummaryRange): List<InspectionStat> = employees(range).inspections
        fun lookings(range: SummaryRange): List<LookingStat> = employees(range).lookings
        fun checkings(range: SummaryRange): List<CheckingStat> = employees(range).checkings

        /** Products of [kind] (null = all) whose name or number contains [query], with their figures in [range]. */
        fun productStats(range: SummaryRange, kind: ProductKind?, query: String): List<ProductStat> {
            // One fetch per range and kind; the search runs on the phone.
            val key = "products.$range.${kind ?: "ALL"}"
            val all = read(key, entry(key, emptyList(), ListSerializer(ProductStatDto.serializer()), { api.productStats(range.name, kind?.name, null, tz()) }) { l ->
                l.map { ProductStat(it.listing.toPlainListing(), it.visitors, it.salesCount, it.salesAmount, it.orders) }
            })
            val q = query.trim()
            return if (q.isEmpty()) all else all.filter {
                it.listing.product.name.contains(q, ignoreCase = true) || it.listing.product.number.contains(q, ignoreCase = true) ||
                    it.listing.inventoryId.contains(q, ignoreCase = true)
            }
        }

        fun listing(productId: Long): Listing? = read("product.$productId",
            entry("product.$productId", null as Listing?, ProductDto.serializer(), { api.statsProduct(productId) }) { it.toPlainListing() })

        fun productHistory(productId: Long, range: SummaryRange): List<ProductHistoryPoint> {
            val key = "history.$productId.$range"
            return read(key, entry(key, emptyList(), ListSerializer(ProductHistoryPointDto.serializer()), { api.productHistory(productId, range.name, tz()) }) { l ->
                l.map { ProductHistoryPoint(it.label, it.visitors, it.salesCount, it.salesAmount, it.orders) }
            })
        }

        fun productOrders(productId: Long, range: SummaryRange): List<ProductSaleOrder> {
            val key = "productOrders.$productId.$range"
            return read(key, entry(key, emptyList(), ListSerializer(ProductSaleOrderDto.serializer()), { api.productOrders(productId, range.name, tz()) }) { l ->
                l.map {
                    ProductSaleOrder(it.number, it.inventoryId, it.productName, IsoTime.localMinute(it.createdAt), it.completedAt?.let(IsoTime::localMinute),
                        it.cost ?: 0.0, it.price, it.quantity, it.refundCount, it.refundAmount)
                }
            })
        }

        /** The shop's credit level and score (null until loaded). */
        fun credit(): CreditInfo? = read("credit", entry("credit", null as CreditInfo?, CreditDto.serializer(), { api.credit() }) {
            CreditInfo(it.level, it.score, it.updatedAt?.let(IsoTime::localDay).orEmpty())
        })
    }

    private class Employees(val inspections: List<InspectionStat>, val lookings: List<LookingStat>, val checkings: List<CheckingStat>)

    private companion object {
        val EMPTY_COUNT = CountRound("", "", emptyList())
        val EMPTY_ROUND = EarningRound("", "", 0, 0, 0.0, 0.0, emptyList(), emptyList(), emptyList(), 0, 0, 0, 0)
    }
}

/**
 * The server sends only the currencies (and order kinds) that have sales; every currency and kind is filled in here
 * (zero line, zero totals) so the Analyze summary can show both currency checks without missing keys.
 */
private fun SaleStatusDto.toDomain(range: SummaryRange): SaleStatus {
    val zeroLine = List(labels.size) { 0.0 }
    val sent = amounts.mapNotNull { (k, v) -> enumOrNull<SaleCurrency>(k)?.let { it to v } }.toMap()
    val sentTotals = totals.mapNotNull { (k, m) ->
        enumOrNull<SaleOrderKind>(k)?.let { kind ->
            kind to m.mapNotNull { (c, t) -> enumOrNull<SaleCurrency>(c)?.let { it to SaleTotal(t.orders, t.products, t.amount) } }.toMap()
        }
    }.toMap()
    return SaleStatus(
        range = range,
        labels = labels,
        amounts = SaleCurrency.entries.associateWith { sent[it] ?: zeroLine },
        totals = SaleOrderKind.entries.associateWith { kind ->
            SaleCurrency.entries.associateWith { sentTotals[kind]?.get(it) ?: SaleTotal(0, 0, 0.0) }
        },
    )
}

private fun CountRoundDto.toDomain() = CountRound(start, end, values)

private fun EarningRoundDto.toDomain() = EarningRound(
    start, end, days, orders, salePrice, deliveryFee, saleValues, feeValues, orderValues, cancelled, completed, clients, saleCount,
)

private fun StatsOrderDto.toDomain() = StatsOrder(
    number, IsoTime.localMinute(time), enumOr(status, StatsOrderStatus.COMPLETED), client, phone,
    items.map { StatsOrderItem(it.name, it.quantity) }, salePrice, deliveryFee, enumOr(currency, SaleCurrency.RMB),
)

private fun DeliveryStatsDto.toDomain(): StatsRepositoryDeliveries {
    val byId = deliverers.associate {
        it.id to StatsDeliverer(it.id.toInt(), it.name, it.phone, enumOr(it.affiliation, DelivererAffiliation.SHOP), it.inProgress, it.completed, it.canceled, it.onTime)
    }
    return StatsRepositoryDeliveries(
        byId.values.toList(),
        records.mapNotNull { r ->
            byId[r.delivererId]?.let { DeliveryRecord(it, r.date, enumOr(r.status, DeliveryState.COMPLETED), r.paid, r.free, r.acceptedFee, r.outputFee, r.canceled) }
        },
        regions.map { RegionRecord(it.region, it.date, it.count) },
    )
}

internal class StatsRepositoryDeliveries(val deliverers: List<StatsDeliverer>, val records: List<DeliveryRecord>, val regions: List<RegionRecord>)
