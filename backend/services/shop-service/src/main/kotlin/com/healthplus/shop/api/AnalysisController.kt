package com.healthplus.shop.api

import com.healthplus.common.api.ApiResponse
import com.healthplus.shop.admin.zone
import com.healthplus.shop.domain.ProductKind
import com.healthplus.shop.domain.SummaryRange
import com.healthplus.shop.shop.ShopContext
import com.healthplus.shop.stats.Analysis
import com.healthplus.shop.stats.AnalysisFile
import com.healthplus.shop.stats.InventoryAnalysisView
import com.healthplus.shop.stats.MonthlyView
import com.healthplus.shop.stats.PriceCompareView
import com.healthplus.shop.support.Caller
import com.healthplus.shop.support.Csv
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate

/** Analyze: Monthly total, Inventory analysis, Price comparison, File download; and the Sales report download. */
@RestController
@RequestMapping("/api/shop")
@Validated
@Tag(name = "Analysis", description = "Monthly total, inventory analysis, price comparison, analysis and sales downloads")
class AnalysisController(private val analysis: Analysis, private val context: ShopContext) {
    @GetMapping("/stats/monthly")
    @Operation(summary = "Orders, sales, delivery fees and refunds per month of [year] (shop months in tz), with last year's net sales")
    fun monthly(caller: Caller, @RequestParam(required = false) year: Int?, @RequestParam(defaultValue = TZ) tz: String): ApiResponse<MonthlyView> {
        val z = zone(tz)
        return ApiResponse.ok(analysis.monthly(context.of(caller).id, year ?: LocalDate.now(z).year, z))
    }

    @GetMapping("/stats/inventory")
    @Operation(summary = "Stock per product: value, last 30 days' sales, days of cover and level (OUT, LOW at or below lowAt, SLOW: no sales)")
    fun inventory(caller: Caller, @RequestParam(defaultValue = "5") lowAt: Int, @RequestParam(defaultValue = TZ) tz: String): ApiResponse<InventoryAnalysisView> =
        ApiResponse.ok(analysis.inventory(context.of(caller).id, lowAt, zone(tz)))

    @GetMapping("/stats/price-compare")
    @Operation(summary = "Selling products against the same product (same name) selling in other shops")
    fun priceCompare(caller: Caller, @RequestParam(required = false) q: String?): ApiResponse<PriceCompareView> =
        ApiResponse.ok(analysis.priceCompare(context.of(caller).id, q))

    @GetMapping("/stats/export/{file}", produces = ["text/csv"])
    @Operation(summary = "File download: MONTHLY (year), INVENTORY, PRICE_COMPARE or PRODUCTS (range) as CSV")
    fun export(
        caller: Caller, @PathVariable file: AnalysisFile, @RequestParam(required = false) year: Int?,
        @RequestParam(required = false) range: SummaryRange?, @RequestParam(defaultValue = TZ) tz: String,
    ): ResponseEntity<ByteArray> {
        val (bytes, name) = analysis.export(context.of(caller).id, file, year, range, zone(tz))
        return Csv.download(bytes, name)
    }

    @GetMapping("/sales-report/export", produces = ["text/csv"])
    @Operation(summary = "Sales report download: products sold in the range (of a kind), most sales first, as CSV")
    fun salesExport(
        caller: Caller, @RequestParam range: SummaryRange, @RequestParam(required = false) kind: ProductKind?, @RequestParam(defaultValue = TZ) tz: String,
    ): ResponseEntity<ByteArray> = Csv.download(analysis.salesExport(context.of(caller).id, range, kind, zone(tz)), "sales-${range.name.lowercase()}.csv")

    private companion object { const val TZ = "Asia/Shanghai" }
}
