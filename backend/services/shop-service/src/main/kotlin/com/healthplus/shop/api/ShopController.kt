package com.healthplus.shop.api

import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.shop.admin.zone
import com.healthplus.shop.domain.DateRange
import com.healthplus.shop.domain.FeedbackSource
import com.healthplus.shop.domain.FeedbackStatus
import com.healthplus.shop.domain.HistoryPeriod
import com.healthplus.shop.domain.HistoryReason
import com.healthplus.shop.domain.JoinDevice
import com.healthplus.shop.domain.ListingStatus
import com.healthplus.shop.domain.MessageSender
import com.healthplus.shop.domain.OrderStatus
import com.healthplus.shop.domain.ProductKind
import com.healthplus.shop.domain.ReviewStatus
import com.healthplus.shop.domain.StaffKind
import com.healthplus.shop.domain.ThreadChannel
import com.healthplus.shop.domain.ThreadStatus
import com.healthplus.shop.feedback.FeedbackPageView
import com.healthplus.shop.feedback.FeedbackQuery
import com.healthplus.shop.feedback.FeedbackService
import com.healthplus.shop.order.CancelRequest
import com.healthplus.shop.order.DelivererOptionView
import com.healthplus.shop.order.DelivererRequest
import com.healthplus.shop.order.DeliveryFeeRequest
import com.healthplus.shop.order.DeliveryInfoRequest
import com.healthplus.shop.order.DeliveryStage
import com.healthplus.shop.order.DeliveryTimeRequest
import com.healthplus.shop.order.NeighboursView
import com.healthplus.shop.order.OrderEditRequest
import com.healthplus.shop.order.OrderPageView
import com.healthplus.shop.order.OrderPeriod
import com.healthplus.shop.order.OrderQuery
import com.healthplus.shop.order.OrderService
import com.healthplus.shop.order.OrderSort
import com.healthplus.shop.order.OrderView
import com.healthplus.shop.order.ProductsEditRequest
import com.healthplus.shop.product.DraftRequest
import com.healthplus.shop.product.InventoryHistoryView
import com.healthplus.shop.product.InventoryRequest
import com.healthplus.shop.product.ListingDetailView
import com.healthplus.shop.product.ListingDetailsRequest
import com.healthplus.shop.product.ListingQuery
import com.healthplus.shop.product.ListingService
import com.healthplus.shop.product.ListingSort
import com.healthplus.shop.product.PriceHistoryView
import com.healthplus.shop.product.PriceRequest
import com.healthplus.shop.product.ProductView
import com.healthplus.shop.product.SubmissionQuery
import com.healthplus.shop.product.SubmissionService
import com.healthplus.shop.product.TabbedPage
import com.healthplus.shop.shop.DashboardService
import com.healthplus.shop.shop.OrderStatsView
import com.healthplus.shop.shop.QuestionView
import com.healthplus.shop.shop.SalesStatsView
import com.healthplus.shop.shop.ShopContext
import com.healthplus.shop.shop.ShopOverviewView
import com.healthplus.shop.staff.PasswordRequest
import com.healthplus.shop.staff.Permissions
import com.healthplus.shop.staff.RoleRequest
import com.healthplus.shop.staff.RoleView
import com.healthplus.shop.staff.StaffCreateRequest
import com.healthplus.shop.staff.StaffQuery
import com.healthplus.shop.staff.StaffService
import com.healthplus.shop.staff.StaffUpdateRequest
import com.healthplus.shop.staff.StaffView
import com.healthplus.shop.staff.StatusRequest
import com.healthplus.shop.support.Caller
import com.healthplus.shop.thread.MessageRequest
import com.healthplus.shop.thread.MessageView
import com.healthplus.shop.thread.NewThreadRequest
import com.healthplus.shop.thread.ThreadPageView
import com.healthplus.shop.thread.ThreadQuery
import com.healthplus.shop.thread.ThreadService
import com.healthplus.shop.thread.ThreadView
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
    private val listings: ListingService,
    private val submissions: SubmissionService,
    private val orders: OrderService,
    private val feedback: FeedbackService,
    private val staff: StaffService,
    private val threads: ThreadService,
    private val settings: com.healthplus.shop.settings.SettingsService,
    private val operations: com.healthplus.shop.shop.ShopOperationService,
    private val jdbc: org.springframework.jdbc.core.JdbcTemplate,
    private val qa: com.healthplus.shop.qa.QuestionService,
) {
    // ---- Home ----

    @GetMapping("/config")
    @Operation(summary = "App start-up configuration: default language and maintenance banner")
    fun config(caller: Caller): ApiResponse<com.healthplus.shop.settings.AppConfigView> {
        caller.requireUser()
        return ApiResponse.ok(settings.appConfig())
    }

    @GetMapping("/me")
    @Operation(summary = "Home header and Shop info: name, balance, products, stock status, visitors today")
    fun me(caller: Caller, @RequestParam(defaultValue = TZ) tz: String): ApiResponse<ShopOverviewView> =
        ApiResponse.ok(dashboard.overview(context.of(caller).id, tz))

    @GetMapping("/dashboard/orders")
    @Operation(summary = "Order status section: chart points and totals for a date range")
    fun orderStats(
        caller: Caller,
        @RequestParam range: DateRange,
        @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: java.time.LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: java.time.LocalDate?,
    ): ApiResponse<OrderStatsView> =
        ApiResponse.ok(dashboard.orderStats(context.of(caller).id, range, tz, from, to))

    @GetMapping("/dashboard/sales")
    @Operation(summary = "Sales status section: sales chart, period and turnover")
    fun salesStats(
        caller: Caller,
        @RequestParam range: DateRange,
        @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: java.time.LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: java.time.LocalDate?,
    ): ApiResponse<SalesStatsView> =
        ApiResponse.ok(dashboard.salesStats(context.of(caller).id, range, tz, from, to))

    @GetMapping("/questions")
    @Operation(summary = "Product questions (Products ask), newest first")
    fun questions(
        caller: Caller, @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
        @RequestParam(defaultValue = "false") open: Boolean,
    ): ApiResponse<PageResult<QuestionView>> = ApiResponse.ok(dashboard.questions(context.of(caller).id, page, size, open))

    @PostMapping("/questions/{id:\\d+}/answer")
    @Operation(summary = "Answer a shopper's product question (or change the answer); it becomes RESOLVED and shows on the product page")
    fun answerQuestion(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: AnswerRequest): ApiResponse<QuestionView> =
        ApiResponse.ok(qa.answer(caller, context.writable(caller).id, id, req.answer))

    @PatchMapping("/questions/{id:\\d+}/status")
    @Operation(summary = "Mark a question ACCEPTED (taken on) or DISCUSSING before answering (ANSWER_FIRST, ALREADY_ANSWERED)")
    fun questionStatus(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: QuestionStatusRequest): ApiResponse<QuestionView> =
        ApiResponse.ok(qa.setStatus(caller, context.writable(caller).id, id, req.status!!))

    // ---- Approved listings ----

    @GetMapping("/listings")
    @Operation(summary = "Approved listings: one page of a status tab, plus each tab's count. Filters match ANY ticked box.")
    fun listings(
        caller: Caller,
        @RequestParam(required = false) status: ListingStatus?,
        @RequestParam(required = false) kind: ProductKind?,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "LATEST") sort: ListingSort,
        @RequestParam(defaultValue = "false") asc: Boolean,
        @RequestParam(defaultValue = "false") outOfStock: Boolean,
        @RequestParam(defaultValue = "false") noInventory: Boolean,
        @RequestParam(defaultValue = "false") noPrice: Boolean,
        @RequestParam(defaultValue = "1") @Min(1) page: Int,
        @RequestParam(defaultValue = "10") @Min(1) @Max(100) size: Int,
    ): ApiResponse<TabbedPage<ProductView>> = ApiResponse.ok(
        listings.page(context.of(caller).id, ListingQuery(status, kind, q, sort, asc, outOfStock, noInventory, noPrice), page, size),
    )

    @GetMapping("/listings/{id:\\d+}")
    fun listing(caller: Caller, @PathVariable id: Long): ApiResponse<ListingDetailView> = ApiResponse.ok(listings.detail(context.of(caller).id, id))

    @PatchMapping("/listings/{id:\\d+}/price")
    @Operation(summary = "Price modal (a product with options sets each option)")
    fun setPrice(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: PriceRequest): ApiResponse<ProductView> =
        ApiResponse.ok(listings.setPrice(caller, context.writable(caller).id, id, req))

    @PatchMapping("/listings/{id:\\d+}/inventory")
    @Operation(summary = "Inventory modal; reason required")
    fun setInventory(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: InventoryRequest): ApiResponse<ProductView> =
        ApiResponse.ok(listings.setInventory(caller, context.writable(caller).id, id, req))

    @PutMapping("/listings/{id:\\d+}")
    @Operation(summary = "Product Edit page save")
    fun saveListing(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ListingDetailsRequest): ApiResponse<ListingDetailView> =
        ApiResponse.ok(listings.saveDetails(caller, context.writable(caller).id, id, req))

    @PostMapping("/listings/{id:\\d+}/trash")
    fun trashListing(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(listings.trash(caller, context.writable(caller).id, id))

    @PostMapping("/listings/{id:\\d+}/restore")
    fun restoreListing(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(listings.restore(caller, context.writable(caller).id, id))

    @PostMapping("/listings/{id:\\d+}/unban")
    @Operation(summary = "Ask to put a banned listing back on sale")
    fun unbanListing(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(listings.unban(caller, context.writable(caller).id, id))

    @DeleteMapping("/listings/{id:\\d+}")
    @Operation(summary = "Delete a listing in Trash for good")
    fun deleteListing(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> =
        ApiResponse.ok(listings.delete(caller, context.writable(caller).id, id))

    @GetMapping("/listings/{id:\\d+}/inventory-history")
    fun inventoryHistory(
        caller: Caller, @PathVariable id: Long,
        @RequestParam(defaultValue = "ALL") period: HistoryPeriod, @RequestParam(required = false) reason: HistoryReason?,
        @RequestParam(required = false) q: String?, @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<InventoryHistoryView> = ApiResponse.ok(listings.inventoryHistory(context.of(caller).id, id, period, reason, q, zone(tz), page, size))

    @GetMapping("/listings/{id:\\d+}/price-history")
    fun priceHistory(
        caller: Caller, @PathVariable id: Long,
        @RequestParam(defaultValue = "ALL") period: HistoryPeriod, @RequestParam(required = false) reason: HistoryReason?,
        @RequestParam(required = false) q: String?, @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
        @Parameter(description = "PRICE (sale price) or MIN_PRICE (the platform's minimum price)")
        @RequestParam(defaultValue = "PRICE") kind: com.healthplus.shop.domain.PriceKind,
    ): ApiResponse<PriceHistoryView> = ApiResponse.ok(listings.priceHistory(context.of(caller).id, id, period, reason, q, zone(tz), page, size, kind))

    // ---- Under review ----

    @GetMapping("/submissions")
    fun submissions(
        caller: Caller,
        @RequestParam(required = false) status: ReviewStatus?, @RequestParam(required = false) kind: ProductKind?,
        @RequestParam(required = false) q: String?, @RequestParam(defaultValue = "false") scheduledOnly: Boolean,
        @RequestParam(defaultValue = "LATEST") sort: ListingSort, @RequestParam(defaultValue = "false") asc: Boolean,
        @RequestParam(defaultValue = "false") outOfStock: Boolean, @RequestParam(defaultValue = "false") noInventory: Boolean,
        @RequestParam(defaultValue = "false") noPrice: Boolean,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "10") @Min(1) @Max(100) size: Int,
    ): ApiResponse<TabbedPage<ProductView>> = ApiResponse.ok(
        submissions.page(context.of(caller).id, SubmissionQuery(status, kind, q, scheduledOnly, sort, asc, outOfStock, noInventory, noPrice), page, size),
    )

    @GetMapping("/submissions/{id:\\d+}")
    fun submission(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(submissions.get(context.of(caller).id, id))

    @PostMapping("/submissions")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create draft")
    fun createDraft(caller: Caller, @Valid @RequestBody req: DraftRequest): ApiResponse<ProductView> =
        ApiResponse.ok(submissions.createDraft(caller, context.writable(caller).id, req))

    @PutMapping("/submissions/{id:\\d+}")
    fun updateDraft(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: DraftRequest): ApiResponse<ProductView> =
        ApiResponse.ok(submissions.updateDraft(caller, context.writable(caller).id, id, req))

    @PatchMapping("/submissions/{id:\\d+}/price")
    @Operation(summary = "Under review: set the price, or each option's price")
    fun setSubmissionPrice(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: PriceRequest): ApiResponse<ProductView> =
        ApiResponse.ok(submissions.setPrice(caller, context.writable(caller).id, id, req))

    @PatchMapping("/submissions/{id:\\d+}/inventory")
    @Operation(summary = "Under review: set inventory (reason required), or each option's inventory")
    fun setSubmissionInventory(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: InventoryRequest): ApiResponse<ProductView> =
        ApiResponse.ok(submissions.setInventory(caller, context.writable(caller).id, id, req))

    @PostMapping("/submissions/{id:\\d+}/submit")
    fun submit(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(submissions.submit(caller, context.writable(caller).id, id))

    @PostMapping("/submissions/{id:\\d+}/withdraw")
    fun withdraw(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(submissions.withdraw(caller, context.writable(caller).id, id))

    @PostMapping("/submissions/{id:\\d+}/trash")
    fun trashSubmission(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(submissions.trash(caller, context.writable(caller).id, id))

    @PostMapping("/submissions/{id:\\d+}/restore")
    fun restoreSubmission(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(submissions.restore(caller, context.writable(caller).id, id))

    @DeleteMapping("/submissions/{id:\\d+}")
    fun deleteSubmission(caller: Caller, @PathVariable id: Long): ApiResponse<Unit> {
        submissions.delete(caller, context.writable(caller).id, id)
        return ApiResponse.ok(Unit)
    }

    // ---- Orders ----

    @GetMapping("/operations")
    @Operation(summary = "Orders page notice: whether the shop is running, and its overdue and soon-overdue orders")
    fun operations(caller: Caller): ApiResponse<com.healthplus.shop.shop.OperationView> = ApiResponse.ok(operations.state(context.of(caller).id))

    @PostMapping("/operations/resume")
    @Operation(summary = "Return to Operations: runs a stopped shop again; 409 ORDERS_OVERDUE while overdue orders are left")
    fun resumeOperations(caller: Caller): ApiResponse<com.healthplus.shop.shop.OperationView> =
        ApiResponse.ok(operations.resume(caller, context.writable(caller).id))

    @GetMapping("/orders")
    @Operation(summary = "Orders page: one status tab plus every tab's count and the shop's not-processed total")
    fun orders(
        caller: Caller,
        @RequestParam(defaultValue = "NOT_PROCESSED") status: OrderStatus,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "CREATED") sort: OrderSort, @RequestParam(defaultValue = "false") asc: Boolean,
        @RequestParam(defaultValue = "ALL") period: OrderPeriod, @RequestParam(required = false) product: String?,
        @RequestParam(defaultValue = "false") preferentialOnly: Boolean, @RequestParam(defaultValue = "false") bundledOnly: Boolean,
        @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "10") @Min(1) @Max(100) size: Int,
    ): ApiResponse<OrderPageView> {
        val shopId = context.of(caller).id
        return ApiResponse.ok(orders.page(OrderQuery(status, q, sort, asc, period, product, preferentialOnly, bundledOnly, shopId), zone(tz), page, size))
    }

    @GetMapping("/orders/{id:\\d+}")
    fun order(caller: Caller, @PathVariable id: Long): ApiResponse<OrderView> = ApiResponse.ok(orders.detail(context.of(caller).id, id))

    @GetMapping("/orders/{id:\\d+}/neighbours")
    fun neighbours(caller: Caller, @PathVariable id: Long, @RequestParam(required = false) q: String?): ApiResponse<NeighboursView> =
        ApiResponse.ok(orders.neighbours(context.of(caller).id, id, q))

    @GetMapping("/deliveries")
    @Operation(summary = "Service of an Order: orders in a delivery stage")
    fun deliveries(
        caller: Caller, @RequestParam stage: DeliveryStage, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "CREATED") sort: OrderSort, @RequestParam(defaultValue = "false") asc: Boolean,
        @RequestParam(defaultValue = "false") onlyPaid: Boolean,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<OrderView>> = ApiResponse.ok(orders.deliveries(context.of(caller).id, stage, q, sort, asc, onlyPaid, page, size))

    @PostMapping("/orders/{id:\\d+}/accept")
    fun accept(caller: Caller, @PathVariable id: Long): ApiResponse<OrderView> = ApiResponse.ok(orders.accept(caller, context.writable(caller).id, id))

    @PostMapping("/orders/{id:\\d+}/await-service")
    fun awaitService(caller: Caller, @PathVariable id: Long): ApiResponse<OrderView> = ApiResponse.ok(orders.awaitService(caller, context.writable(caller).id, id))

    @PutMapping("/orders/{id:\\d+}/deliverer")
    fun deliverer(caller: Caller, @PathVariable id: Long, @RequestBody req: DelivererRequest): ApiResponse<OrderView> =
        ApiResponse.ok(orders.setDeliverer(caller, context.writable(caller).id, id, req.delivererId))

    @GetMapping("/orders/deliverer-options")
    fun delivererOptions(caller: Caller): ApiResponse<List<DelivererOptionView>> = ApiResponse.ok(orders.delivererOptions(context.of(caller).id))

    @PostMapping("/orders/{id:\\d+}/arrive")
    fun arrive(caller: Caller, @PathVariable id: Long): ApiResponse<OrderView> = ApiResponse.ok(orders.arrive(caller, context.writable(caller).id, id))

    @PostMapping("/orders/{id:\\d+}/cancel")
    fun cancel(caller: Caller, @PathVariable id: Long, @Valid @RequestBody(required = false) req: CancelRequest?): ApiResponse<OrderView> =
        ApiResponse.ok(orders.cancel(caller, context.writable(caller).id, id, req?.reason))

    @PutMapping("/orders/{id:\\d+}")
    fun editOrder(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: OrderEditRequest): ApiResponse<OrderView> =
        ApiResponse.ok(orders.edit(caller, context.writable(caller).id, id, req))

    @PutMapping("/orders/{id:\\d+}/delivery-info")
    fun editDelivery(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: DeliveryInfoRequest): ApiResponse<OrderView> =
        ApiResponse.ok(orders.editDelivery(caller, context.writable(caller).id, id, req))

    @PutMapping("/orders/{id:\\d+}/products")
    fun editProducts(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ProductsEditRequest): ApiResponse<OrderView> =
        ApiResponse.ok(orders.editProducts(caller, context.writable(caller).id, id, req))

    @PutMapping("/orders/{id:\\d+}/delivery-time")
    fun editDeliveryTime(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: DeliveryTimeRequest): ApiResponse<OrderView> =
        ApiResponse.ok(orders.editDeliveryTime(caller, context.writable(caller).id, id, req.at!!))

    @PatchMapping("/orders/delivery-fee")
    @Operation(summary = "Same delivery fee for several orders (all or nothing)")
    fun deliveryFees(caller: Caller, @Valid @RequestBody req: DeliveryFeeRequest): ApiResponse<List<OrderView>> =
        ApiResponse.ok(orders.editDeliveryFees(caller, context.writable(caller).id, req.ids, req.fee!!))

    // ---- Feedback (view only) ----

    @GetMapping("/feedback")
    @Operation(summary = "Product / Company feedback: tab, filters, counts and rating summary")
    fun feedback(
        caller: Caller,
        @RequestParam(defaultValue = "PRODUCT") source: FeedbackSource, @RequestParam(required = false) status: FeedbackStatus?,
        @RequestParam(required = false) q: String?, @RequestParam(required = false) @Min(1) @Max(5) stars: Int?,
        @RequestParam(required = false) kind: ProductKind?, @RequestParam(required = false) reviewer: String?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate?,
        @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<FeedbackPageView> = ApiResponse.ok(
        feedback.page(FeedbackQuery(source, status, q, stars, kind, reviewer, from, to, context.of(caller).id), zone(tz), page, size),
    )

    // ---- Employee management ----

    @GetMapping("/employees")
    fun employees(
        caller: Caller, @RequestParam(required = false) q: String?, @RequestParam(required = false) role: Long?,
        @RequestParam(required = false) device: JoinDevice?, @RequestParam(defaultValue = "false") bannedOnly: Boolean,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<StaffView>> =
        ApiResponse.ok(staff.page(context.of(caller).id, StaffQuery(StaffKind.EMPLOYEE, q, role, device, bannedOnly), page, size))

    @GetMapping("/deliverers")
    fun deliverers(
        caller: Caller, @RequestParam(required = false) q: String?, @RequestParam(required = false) role: Long?,
        @RequestParam(required = false) device: JoinDevice?, @RequestParam(defaultValue = "false") bannedOnly: Boolean,
        @RequestParam(required = false) minScore: BigDecimal?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<StaffView>> =
        ApiResponse.ok(staff.page(context.of(caller).id, StaffQuery(StaffKind.DELIVERER, q, role, device, bannedOnly, minScore), page, size))

    @PostMapping("/staff")
    @ResponseStatus(HttpStatus.CREATED)
    fun addStaff(caller: Caller, @Valid @RequestBody req: StaffCreateRequest): ApiResponse<StaffView> =
        ApiResponse.ok(staff.create(caller, context.writable(caller).id, req))

    @PutMapping("/staff/{id:\\d+}")
    fun editStaff(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: StaffUpdateRequest): ApiResponse<StaffView> =
        ApiResponse.ok(staff.update(caller, context.writable(caller).id, id, req))

    @PostMapping("/staff/{id:\\d+}/password")
    fun resetPassword(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: PasswordRequest): ApiResponse<StaffView> =
        ApiResponse.ok(staff.resetPassword(caller, context.writable(caller).id, id, req.password))

    @PatchMapping("/staff/{id:\\d+}/status")
    fun staffStatus(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: StatusRequest): ApiResponse<StaffView> =
        ApiResponse.ok(staff.setStatus(caller, context.writable(caller).id, id, req.status!!))

    @DeleteMapping("/staff/{id:\\d+}")
    fun deleteStaff(caller: Caller, @PathVariable id: Long): ApiResponse<StaffView> =
        ApiResponse.ok(staff.delete(caller, context.writable(caller).id, id))

    @GetMapping("/roles")
    fun roles(caller: Caller): ApiResponse<List<RoleView>> = ApiResponse.ok(staff.roles(context.of(caller).id))

    @GetMapping("/permissions")
    @Operation(summary = "Permission areas and their permissions (Add role page)")
    fun permissions(): ApiResponse<Map<String, List<String>>> = ApiResponse.ok(Permissions.GROUPS)

    @PostMapping("/roles")
    @ResponseStatus(HttpStatus.CREATED)
    fun addRole(caller: Caller, @Valid @RequestBody req: RoleRequest): ApiResponse<RoleView> =
        ApiResponse.ok(staff.createRole(caller, context.writable(caller).id, req))

    @PutMapping("/roles/{roleId}")
    fun editRole(caller: Caller, @PathVariable roleId: Long, @Valid @RequestBody req: RoleRequest): ApiResponse<RoleView> =
        ApiResponse.ok(staff.updateRole(caller, context.writable(caller).id, roleId, req))

    @DeleteMapping("/roles/{roleId}")
    fun deleteRole(caller: Caller, @PathVariable roleId: Long): ApiResponse<RoleView> =
        ApiResponse.ok(staff.deleteRole(caller, context.writable(caller).id, roleId))

    // ---- Suggestion Box ----

    @GetMapping("/threads")
    fun threads(
        caller: Caller, @RequestParam channel: ThreadChannel, @RequestParam(required = false) status: ThreadStatus?,
        @RequestParam(required = false) q: String?, @RequestParam(required = false) sender: MessageSender?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate?,
        @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<ThreadPageView> =
        ApiResponse.ok(threads.page(ThreadQuery(channel, status, q, sender, from, to, context.of(caller).id), zone(tz), page, size))

    @GetMapping("/threads/{id:\\d+}")
    fun thread(caller: Caller, @PathVariable id: Long): ApiResponse<ThreadView> = ApiResponse.ok(threads.get(context.of(caller).id, id))

    @GetMapping("/threads/{id:\\d+}/messages")
    @Operation(summary = "Chat page: latest messages, or older than `before`, or newer than `after`")
    fun messages(
        caller: Caller, @PathVariable id: Long,
        @Parameter(description = "Message id: page back from it") @RequestParam(required = false) before: Long?,
        @Parameter(description = "Message id: check for newer ones") @RequestParam(required = false) after: Long?,
        @RequestParam(defaultValue = "15") @Min(1) @Max(100) limit: Int,
    ): ApiResponse<List<MessageView>> = ApiResponse.ok(threads.messages(context.of(caller).id, id, before, after, limit))

    @PostMapping("/threads")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "New conversation (default: with the Administration Department; Users / Petition boxes await approval)")
    fun newThread(caller: Caller, @Valid @RequestBody req: NewThreadRequest): ApiResponse<ThreadView> =
        ApiResponse.ok(threads.create(caller, context.writable(caller).id, req))

    @GetMapping("/threads/{id:\\d+}/items")
    @Operation(summary = "Show more items: the products the conversation's customer ordered here (Users conversations)")
    fun threadItems(caller: Caller, @PathVariable id: Long): ApiResponse<List<com.healthplus.shop.thread.CustomerItemView>> =
        ApiResponse.ok(threads.customerItems(context.of(caller).id, id, jdbc))

    @PostMapping("/threads/{id:\\d+}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    fun send(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: MessageRequest): ApiResponse<MessageView> =
        ApiResponse.ok(threads.send(caller, context.writable(caller).id, id, req.text))
}

data class AnswerRequest(
    @field:javax.validation.constraints.NotBlank @field:javax.validation.constraints.Size(min = 2, max = 2000) val answer: String,
)

data class QuestionStatusRequest(@field:javax.validation.constraints.NotNull val status: com.healthplus.shop.domain.QuestionStatus?)
