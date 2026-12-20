package com.healthplus.statistics.admin

import com.healthplus.common.api.ApiResponse
import com.healthplus.kit.Caller
import com.healthplus.statistics.domain.DateRange
import com.healthplus.statistics.domain.OrderStatus
import com.healthplus.statistics.domain.ProductKind
import com.healthplus.statistics.domain.ShopStatus
import com.healthplus.statistics.support.DEFAULT_TZ
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

private const val TZ = DEFAULT_TZ

/** Admin panel statistics over every shop. The gateway lets only ADMIN / OPERATOR through; each call checks again. */
@RestController
@RequestMapping("/api/admin")
@Tag(name = "Statistics (admin)", description = "Admin panel dashboard and per-shop figures")
class AdminStatsController(private val dashboard: PlatformDashboardService) {
    @GetMapping("/dashboard")
    @Operation(summary = "Platform (or one shop's) KPIs, charts, period comparison and filters (cached ~1 min). range=CUSTOM takes from/to")
    fun dashboard(
        caller: Caller,
        @RequestParam(defaultValue = "LAST_30_DAYS") range: DateRange,
        @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(required = false) shopId: Long?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: java.time.LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: java.time.LocalDate?,
        @RequestParam(required = false) country: String?,
        @RequestParam(required = false) province: String?,
        @RequestParam(required = false) city: String?,
        @RequestParam(required = false) district: String?,
        @RequestParam(required = false) productId: Long?,
        @RequestParam(required = false) kind: ProductKind?,
        @RequestParam(required = false) orderStatus: OrderStatus?,
        @RequestParam(required = false) deliveryStatus: String?,
        @RequestParam(required = false) userType: String?,
    ): ApiResponse<PlatformDashboardView> {
        caller.requireStaff()
        return ApiResponse.ok(
            dashboard.dashboard(range, tz, shopId, from, to, country, province, city, district, productId, kind, orderStatus, deliveryStatus, userType),
        )
    }

    @GetMapping("/stats/shops")
    @Operation(summary = "Per-shop figures for a period: orders, items, completed, canceled, cancel rate, turnover, average order, delivery fees")
    fun shopStats(
        caller: Caller,
        @RequestParam(defaultValue = "LAST_30_DAYS") range: DateRange,
        @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: java.time.LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: java.time.LocalDate?,
        @RequestParam(required = false) q: String?,
        @RequestParam(required = false) status: ShopStatus?,
        @RequestParam(defaultValue = "TURNOVER") sort: ShopStatsSort,
        @RequestParam(defaultValue = "false") asc: Boolean,
        @RequestParam(defaultValue = "1") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ApiResponse<ShopStatsPage> {
        caller.requireStaff()
        return ApiResponse.ok(dashboard.shopStats(range, tz, from, to, q, status, sort, asc, page, size))
    }
}
