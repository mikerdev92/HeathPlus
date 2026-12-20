package com.healthplus.statistics.api

import com.healthplus.common.api.ApiResponse
import com.healthplus.kit.ActingShop
import com.healthplus.statistics.dashboard.OrderStatsView
import com.healthplus.statistics.dashboard.SalesStatsView
import com.healthplus.statistics.dashboard.ShopCharts
import com.healthplus.statistics.domain.CountUnit
import com.healthplus.statistics.domain.Currency
import com.healthplus.statistics.domain.DateRange
import com.healthplus.statistics.domain.ProductKind
import com.healthplus.statistics.domain.SummaryRange
import com.healthplus.statistics.domain.VisitorNetwork
import com.healthplus.statistics.stats.*
import com.healthplus.statistics.support.Csv
import com.healthplus.statistics.support.DEFAULT_TZ
import com.healthplus.statistics.support.zone
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate

private const val TZ = DEFAULT_TZ

/**
 * The shop's Analyze pages, their downloads, the Sales report download and the Home order and sales charts. The
 * gateway checks the acting shop's permissions for each path (StaffRules) and sends the shop in X-Acting-Shop-Id.
 */
@RestController
@RequestMapping("/api/shop")
@Tag(name = "Statistics", description = "Analyze pages, analysis and sales downloads, Home charts")
class StatsController(private val stats: StatsService, private val analysis: Analysis, private val charts: ShopCharts) {
    private fun shop(): Long = ActingShop.require().id

    // ---- Analyze ----

    @GetMapping("/stats/sale-status")
    fun saleStatus(@RequestParam range: SummaryRange, @RequestParam(defaultValue = TZ) tz: String): ApiResponse<SaleStatusView> =
        ApiResponse.ok(stats.saleStatus(shop(), range, zone(tz)))

    @GetMapping("/stats/credit")
    fun credit(): ApiResponse<CreditView> = ApiResponse.ok(stats.credit(shop()))

    @GetMapping("/stats/visitors")
    fun visitors(@RequestParam range: SummaryRange, @RequestParam(defaultValue = "BY_DAY") unit: CountUnit,
        @RequestParam(required = false) network: VisitorNetwork?, @RequestParam(defaultValue = TZ) tz: String,
    ): ApiResponse<VisitorsView> = ApiResponse.ok(stats.visitors(shop(), range, unit, network, zone(tz)))

    @GetMapping("/stats/earnings")
    fun earnings(@RequestParam range: SummaryRange, @RequestParam(defaultValue = "BY_DAY") unit: CountUnit,
        @RequestParam(defaultValue = "RMB") currency: Currency, @RequestParam(defaultValue = TZ) tz: String,
    ): ApiResponse<EarningsView> = ApiResponse.ok(stats.earnings(shop(), range, unit, currency, zone(tz)))

    @GetMapping("/stats/earning-days")
    fun earningDays(@RequestParam range: SummaryRange, @RequestParam(defaultValue = "RMB") currency: Currency, @RequestParam(defaultValue = TZ) tz: String,
    ): ApiResponse<List<EarningDayView>> = ApiResponse.ok(stats.earningDays(shop(), range, currency, zone(tz)))

    @GetMapping("/stats/orders")
    fun statsOrders(@RequestParam range: SummaryRange, @RequestParam(required = false) currency: Currency?, @RequestParam(defaultValue = TZ) tz: String,
    ): ApiResponse<List<StatsOrderView>> = ApiResponse.ok(stats.orderList(shop(), range, currency, zone(tz)))

    @GetMapping("/stats/clients")
    fun clients(@RequestParam range: SummaryRange, @RequestParam(defaultValue = TZ) tz: String): ApiResponse<List<StatsClientView>> =
        ApiResponse.ok(stats.clients(shop(), range, zone(tz)))

    @GetMapping("/stats/deliveries")
    fun deliveries(@RequestParam range: SummaryRange, @RequestParam(defaultValue = TZ) tz: String): ApiResponse<DeliveryStatsView> =
        ApiResponse.ok(stats.deliveries(shop(), range, zone(tz)))

    @GetMapping("/stats/employees")
    fun employees(@RequestParam range: SummaryRange, @RequestParam(defaultValue = TZ) tz: String): ApiResponse<EmployeeStatsView> =
        ApiResponse.ok(stats.employees(shop(), range, zone(tz)))

    @GetMapping("/stats/search-words")
    fun searchWords(@RequestParam(defaultValue = TZ) tz: String): ApiResponse<List<SearchWordView>> =
        ApiResponse.ok(stats.searchWords(shop(), zone(tz)))

    @GetMapping("/stats/products")
    fun productStats(@RequestParam range: SummaryRange, @RequestParam(required = false) kind: ProductKind?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = TZ) tz: String,
    ): ApiResponse<List<ProductStatView>> = ApiResponse.ok(stats.productStats(shop(), range, kind, q?.trim()?.ifEmpty { null }, zone(tz)))

    @GetMapping("/stats/products/{id}")
    fun statsProduct( @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(stats.product(shop(), id))

    @GetMapping("/stats/products/{id}/history")
    fun productHistory(@PathVariable id: Long, @RequestParam range: SummaryRange, @RequestParam(defaultValue = TZ) tz: String): ApiResponse<List<ProductHistoryPointView>> =
        ApiResponse.ok(stats.productHistory(shop(), id, range, zone(tz)))

    @GetMapping("/stats/products/{id}/orders")
    fun productOrders(@PathVariable id: Long, @RequestParam range: SummaryRange, @RequestParam(defaultValue = TZ) tz: String): ApiResponse<List<ProductSaleOrderView>> =
        ApiResponse.ok(stats.productOrders(shop(), id, range, zone(tz)))

    @GetMapping("/stats/monthly")
    @Operation(summary = "Orders, sales, delivery fees and refunds per month of [year] (shop months in tz), with last year's net sales")
    fun monthly(@RequestParam(required = false) year: Int?, @RequestParam(defaultValue = TZ) tz: String): ApiResponse<MonthlyView> {
        val z = zone(tz)
        return ApiResponse.ok(analysis.monthly(shop(), year ?: LocalDate.now(z).year, z))
    }

    @GetMapping("/stats/inventory")
    @Operation(summary = "Stock per product: value, last 30 days' sales, days of cover and level (OUT, LOW at or below lowAt, SLOW: no sales)")
    fun inventory(@RequestParam(defaultValue = "5") lowAt: Int, @RequestParam(defaultValue = TZ) tz: String): ApiResponse<InventoryAnalysisView> =
        ApiResponse.ok(analysis.inventory(shop(), lowAt, zone(tz)))

    @GetMapping("/stats/price-compare")
    @Operation(summary = "Selling products against the same product (same name) selling in other shops")
    fun priceCompare(@RequestParam(required = false) q: String?): ApiResponse<PriceCompareView> =
        ApiResponse.ok(analysis.priceCompare(shop(), q))

    @GetMapping("/stats/export/{file}", produces = ["text/csv"])
    @Operation(summary = "File download: MONTHLY (year), INVENTORY, PRICE_COMPARE or PRODUCTS (range) as CSV")
    fun export(@PathVariable file: AnalysisFile, @RequestParam(required = false) year: Int?,
        @RequestParam(required = false) range: SummaryRange?, @RequestParam(defaultValue = TZ) tz: String,
    ): ResponseEntity<ByteArray> {
        val (bytes, name) = analysis.export(shop(), file, year, range, zone(tz))
        return Csv.download(bytes, name)
    }

    @GetMapping("/sales-report/export", produces = ["text/csv"])
    @Operation(summary = "Sales report download: products sold in the range (of a kind), most sales first, as CSV")
    fun salesExport(@RequestParam range: SummaryRange, @RequestParam(required = false) kind: ProductKind?, @RequestParam(defaultValue = TZ) tz: String,
    ): ResponseEntity<ByteArray> = Csv.download(analysis.salesExport(shop(), range, kind, zone(tz)), "sales-${range.name.lowercase()}.csv")

    // ---- Home ----

    @GetMapping("/dashboard/orders")
    @Operation(summary = "Order status section: chart points and totals for a date range")
    fun orderStats(
        @RequestParam range: DateRange,
        @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: java.time.LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: java.time.LocalDate?,
    ): ApiResponse<OrderStatsView> =
        ApiResponse.ok(charts.orderStats(shop(), range, tz, from, to))

    @GetMapping("/dashboard/sales")
    @Operation(summary = "Sales status section: sales chart, period and turnover")
    fun salesStats(
        @RequestParam range: DateRange,
        @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: java.time.LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: java.time.LocalDate?,
    ): ApiResponse<SalesStatsView> =
        ApiResponse.ok(charts.salesStats(shop(), range, tz, from, to))
}
