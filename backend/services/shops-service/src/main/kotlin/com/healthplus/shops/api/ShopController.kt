package com.healthplus.shops.api

import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.shops.admin.zone
import com.healthplus.shops.domain.DateRange
import com.healthplus.shops.domain.FeedbackSource
import com.healthplus.shops.domain.FeedbackStatus
import com.healthplus.shops.domain.HistoryPeriod
import com.healthplus.shops.domain.HistoryReason
import com.healthplus.shops.domain.ListingStatus
import com.healthplus.shops.domain.MessageSender
import com.healthplus.shops.domain.OrderStatus
import com.healthplus.shops.domain.ProductKind
import com.healthplus.shops.domain.ReviewStatus
import com.healthplus.shops.domain.ThreadChannel
import com.healthplus.shops.domain.ThreadStatus
import com.healthplus.shops.product.DraftRequest
import com.healthplus.shops.product.InventoryHistoryView
import com.healthplus.shops.product.InventoryRequest
import com.healthplus.shops.product.ListingDetailView
import com.healthplus.shops.product.ListingDetailsRequest
import com.healthplus.shops.product.PriceHistoryView
import com.healthplus.shops.product.PriceRequest
import com.healthplus.shops.product.ProductView
import com.healthplus.shops.product.TabbedPage
import com.healthplus.shops.shop.DashboardService
import com.healthplus.shops.shop.ShopContext
import com.healthplus.shops.shop.ShopOverviewView
import com.healthplus.shops.support.Caller
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.HttpStatus
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.math.BigDecimal
import java.time.LocalDate
import javax.validation.Valid
import javax.validation.constraints.Max
import javax.validation.constraints.Min

private const val TZ = "Asia/Shanghai"

/**
 * The app's shop API. Every call works on the signed-in user's shop (found from X-User-Id, set by the gateway);
 * a suspended shop can read but not change. Lists page from 1, at most 100 a page.
 */
@RestController
@RequestMapping("/api/shop")
@Validated
@Tag(name = "Shop (app)", description = "Seller-side API used by the Android app")
class ShopController(
    private val context: ShopContext,
    private val dashboard: DashboardService,
    private val settings: com.healthplus.shops.settings.SettingsService,
    private val operations: com.healthplus.shops.shop.ShopOperationService,
    private val jdbc: org.springframework.jdbc.core.JdbcTemplate,
) {
    // ---- Home ----

    @GetMapping("/me")
    @Operation(summary = "Home header and Shop info: name, balance, products, stock status, visitors today")
    fun me(caller: Caller, @RequestParam(defaultValue = TZ) tz: String): ApiResponse<ShopOverviewView> =
        ApiResponse.ok(dashboard.overview(context.of(caller).id, tz))

    // Products ask (questions) is notification-service's.

    // ---- Listings, the Under review page and product history are products-service's ----

    // ---- Orders ----

    @GetMapping("/operations")
    @Operation(summary = "Orders page notice: whether the shop is running, and its overdue and soon-overdue orders")
    fun operations(caller: Caller): ApiResponse<com.healthplus.shops.shop.OperationView> = ApiResponse.ok(operations.state(context.of(caller).id))

    @PostMapping("/operations/actions/resume")
    @Operation(summary = "Return to Operations: runs a stopped shop again; 409 ORDERS_OVERDUE while overdue orders are left")
    fun resumeOperations(caller: Caller): ApiResponse<com.healthplus.shops.shop.OperationView> =
        ApiResponse.ok(operations.resume(caller, context.writable(caller).id))

    // Orders, Service of an Order and Product feedback are order-service's.

    // ---- Suggestion Box ----
    // The Suggestion Box is notification-service's.
}

