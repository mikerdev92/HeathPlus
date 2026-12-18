package com.healthplus.shop.api

import com.healthplus.shop.people.ShopPeople
import com.healthplus.shop.people.UserShopLink
import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.shop.admin.AuditQueryService
import com.healthplus.shop.admin.AuditView
import com.healthplus.shop.admin.PlatformDashboardService
import com.healthplus.shop.admin.PlatformDashboardView
import com.healthplus.shop.admin.ShopStatsSort
import com.healthplus.shop.admin.ShopStatsPage
import com.healthplus.shop.admin.ProductAdminService
import com.healthplus.shop.admin.ShopAdminService
import com.healthplus.shop.admin.ShopAdminView
import com.healthplus.shop.admin.ShopStatusRequest
import com.healthplus.shop.admin.ShopUpdateRequest
import com.healthplus.shop.admin.zone
import com.healthplus.shop.domain.DateRange
import com.healthplus.shop.geo.Locations
import com.healthplus.shop.domain.FeedbackSource
import com.healthplus.shop.domain.FeedbackStatus
import com.healthplus.shop.domain.ListingStatus
import com.healthplus.shop.domain.MessageReview
import com.healthplus.shop.domain.OrderStatus
import com.healthplus.shop.domain.ProductKind
import com.healthplus.shop.domain.ReviewStatus
import com.healthplus.shop.domain.ShopStatus
import com.healthplus.shop.domain.ThreadChannel
import com.healthplus.shop.domain.ThreadStatus
import com.healthplus.shop.feedback.FeedbackPageView
import com.healthplus.shop.feedback.FeedbackQuery
import com.healthplus.shop.feedback.FeedbackService
import com.healthplus.shop.feedback.FeedbackView
import com.healthplus.shop.order.OrderPageView
import com.healthplus.shop.order.OrderQuery
import com.healthplus.shop.order.OrderService
import com.healthplus.shop.order.OrderSort
import com.healthplus.shop.order.OrderView
import com.healthplus.shop.product.BulkReasonRequest
import com.healthplus.shop.product.BulkResult
import com.healthplus.shop.product.ListingQuery
import com.healthplus.shop.product.ListingService
import com.healthplus.shop.product.ListingSort
import com.healthplus.shop.product.ProductView
import com.healthplus.shop.product.ReasonRequest
import com.healthplus.shop.product.SubmissionQuery
import com.healthplus.shop.product.SubmissionService
import com.healthplus.shop.product.TabbedPage
import com.healthplus.shop.staff.Permissions
import com.healthplus.shop.support.Caller
import com.healthplus.shop.thread.MessageRequest
import com.healthplus.shop.thread.MessageView
import com.healthplus.shop.thread.QueueItemView
import com.healthplus.shop.thread.ThreadPageView
import com.healthplus.shop.thread.ThreadQuery
import com.healthplus.shop.thread.ThreadService
import com.healthplus.shop.thread.ThreadStatusRequest
import com.healthplus.shop.thread.ThreadView
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.time.LocalDate
import javax.validation.Valid
import javax.validation.constraints.Max
import javax.validation.constraints.Min

private const val TZ = "Asia/Shanghai"

/**
 * Admin panel API over every shop. The gateway lets only ADMIN / OPERATOR through the admin paths; each call checks
 * again here. Operators moderate and view; status changes of whole shops need ADMIN.
 */
@RestController
@RequestMapping("/api/admin")
@Validated
@Tag(name = "Commerce (admin)", description = "Admin panel: dashboard, shops, moderation, orders, Suggestion Box, audit")
class AdminController(
    private val dashboard: PlatformDashboardService,
    private val shops: ShopAdminService,
    private val productsAdmin: ProductAdminService,
    private val listings: ListingService,
    private val submissions: SubmissionService,
    private val orders: OrderService,
    private val feedback: FeedbackService,
    private val threads: ThreadService,
    private val questions: com.healthplus.shop.qa.QuestionService,
    private val changeRequests: com.healthplus.shop.change.ChangeRequestService,
    private val audit: AuditQueryService,
    private val settings: com.healthplus.shop.settings.SettingsService,
    private val userShops: com.healthplus.shop.people.UserShops,
) {
    @GetMapping("/locations")
    @Operation(summary = "China province → city → district catalog for address pickers and dashboard filters")
    fun locations(caller: Caller): ApiResponse<com.healthplus.shop.geo.LocationCatalog> {
        caller.requireStaff()
        return ApiResponse.ok(Locations.CATALOG)
    }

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

    // ---- Shops ----

    @GetMapping("/shops")
    fun shops(
        caller: Caller, @RequestParam(required = false) q: String?, @RequestParam(required = false) status: ShopStatus?,
        @RequestParam(defaultValue = "id") sort: String, @RequestParam(defaultValue = "false") asc: Boolean,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
        @RequestParam(required = false) stopped: Boolean?,
    ): ApiResponse<PageResult<ShopAdminView>> {
        caller.requireStaff()
        return ApiResponse.ok(shops.page(q, status, sort, asc, page, size, stopped))
    }

    @GetMapping("/shops/user-links")
    @Operation(summary = "Shops of the given users: shops they own (userIds) and shops whose staff use their Net ID (netIds)")
    fun userShopLinks(
        caller: Caller,
        @RequestParam(required = false) userIds: List<Long>?,
        @RequestParam(required = false) netIds: List<String>?,
    ): ApiResponse<List<UserShopLink>> {
        caller.requireStaff()
        return ApiResponse.ok(userShops.links(userIds.orEmpty(), netIds.orEmpty()))
    }

    @GetMapping("/shops/{id:\\d+}/people")
    @Operation(summary = "A shop's owner and staff Net IDs (the admin Users page's shop filter)")
    fun shopPeople(caller: Caller, @PathVariable id: Long): ApiResponse<ShopPeople> {
        caller.requireStaff()
        return ApiResponse.ok(userShops.people(id))
    }

    @GetMapping("/shops/{id:\\d+}")
    fun shop(caller: Caller, @PathVariable id: Long): ApiResponse<ShopAdminView> {
        caller.requireStaff()
        return ApiResponse.ok(shops.get(id))
    }

    @PutMapping("/shops/{id:\\d+}")
    fun updateShop(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ShopUpdateRequest): ApiResponse<ShopAdminView> =
        ApiResponse.ok(shops.update(caller.requireStaff(), id, req))

    @PatchMapping("/shops/{id:\\d+}/status")
    @Operation(summary = "Suspend / close / reactivate a shop (ADMIN only)")
    fun shopStatus(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ShopStatusRequest): ApiResponse<ShopAdminView> =
        ApiResponse.ok(shops.setStatus(caller.requireAdmin(), id, req.status!!, req.reason))

    // ---- Products: listings and the review queue ----

    @GetMapping("/listings")
    fun listings(
        caller: Caller, @RequestParam(required = false) shopId: Long?, @RequestParam(required = false) status: ListingStatus?,
        @RequestParam(required = false) kind: ProductKind?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "LATEST") sort: ListingSort, @RequestParam(defaultValue = "false") asc: Boolean,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<TabbedPage<ProductView>> {
        caller.requireStaff()
        return ApiResponse.ok(listings.page(shopId, ListingQuery(status, kind, q, sort, asc), page, size))
    }

    @GetMapping("/submissions")
    @Operation(summary = "Review queue: products shops sent for review (status=REVIEWING)")
    fun submissions(
        caller: Caller, @RequestParam(required = false) shopId: Long?, @RequestParam(defaultValue = "REVIEWING") status: ReviewStatus?,
        @RequestParam(required = false) kind: ProductKind?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<TabbedPage<ProductView>> {
        caller.requireStaff()
        return ApiResponse.ok(submissions.page(shopId, SubmissionQuery(status, kind, q), page, size))
    }

    @GetMapping("/products/{id:\\d+}")
    fun product(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> {
        caller.requireStaff()
        return ApiResponse.ok(productsAdmin.get(id))
    }

    @PostMapping("/products/{id:\\d+}/approve")
    fun approve(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(productsAdmin.approve(caller.requireStaff(), id))

    @PostMapping("/products/{id:\\d+}/reject")
    fun reject(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ReasonRequest): ApiResponse<ProductView> =
        ApiResponse.ok(productsAdmin.reject(caller.requireStaff(), id, req.reason))

    @PostMapping("/products/{id:\\d+}/ban")
    fun ban(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ReasonRequest): ApiResponse<ProductView> =
        ApiResponse.ok(productsAdmin.ban(caller.requireStaff(), id, req.reason))

    @PostMapping("/products/{id:\\d+}/unban")
    fun unban(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(productsAdmin.unban(caller.requireStaff(), id))

    @PostMapping("/products/bulk/{action}")
    @Operation(summary = "Bulk approve / reject / ban / unban (up to 200; reason required for reject and ban)")
    fun bulkProducts(caller: Caller, @PathVariable action: String, @Valid @RequestBody req: BulkReasonRequest): ApiResponse<BulkResult> =
        ApiResponse.ok(productsAdmin.bulk(caller.requireStaff(), action, req.ids, req.reason?.trim()?.ifEmpty { null }))

    // ---- Orders (read) ----

    @GetMapping("/orders")
    fun orders(
        caller: Caller, @RequestParam(required = false) shopId: Long?, @RequestParam(required = false) status: OrderStatus?,
        @RequestParam(required = false) q: String?, @RequestParam(defaultValue = "CREATED") sort: OrderSort,
        @RequestParam(defaultValue = "false") asc: Boolean,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: Instant?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: Instant?,
        @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<OrderPageView> {
        caller.requireStaff()
        return ApiResponse.ok(orders.page(OrderQuery(status = status, q = q, sort = sort, ascending = asc, shopId = shopId, from = from, to = to), zone(tz), page, size))
    }

    @GetMapping("/orders/{id:\\d+}")
    fun order(caller: Caller, @PathVariable id: Long): ApiResponse<OrderView> {
        caller.requireStaff()
        return ApiResponse.ok(orders.detail(null, id))
    }

    // ---- Reviews moderation ----

    @GetMapping("/reviews")
    fun reviews(
        caller: Caller, @RequestParam(required = false) shopId: Long?, @RequestParam(required = false) source: FeedbackSource?,
        @RequestParam(required = false) status: FeedbackStatus?, @RequestParam(required = false) q: String?,
        @RequestParam(required = false) @Min(1) @Max(5) stars: Int?, @RequestParam(required = false) kind: ProductKind?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate?,
        @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<FeedbackPageView> {
        caller.requireStaff()
        return ApiResponse.ok(feedback.page(FeedbackQuery(source, status, q, stars, kind, null, from, to, shopId), zone(tz), page, size))
    }

    @PostMapping("/reviews/{id:\\d+}/approve")
    fun approveReview(caller: Caller, @PathVariable id: Long): ApiResponse<FeedbackView> = ApiResponse.ok(feedback.approve(caller.requireStaff(), id))

    @PostMapping("/reviews/{id:\\d+}/reject")
    fun rejectReview(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ReasonRequest): ApiResponse<FeedbackView> =
        ApiResponse.ok(feedback.reject(caller.requireStaff(), id, req.reason))

    @PostMapping("/reviews/bulk/{action}")
    fun bulkReviews(caller: Caller, @PathVariable action: String, @Valid @RequestBody req: BulkReasonRequest): ApiResponse<BulkResult> {
        val status = when (action) {
            "approve" -> FeedbackStatus.APPROVED
            "reject" -> FeedbackStatus.REJECTED
            else -> throw com.healthplus.common.error.ApiException.badRequest("UNKNOWN_ACTION", "Unknown bulk action: $action")
        }
        return ApiResponse.ok(feedback.bulk(caller.requireStaff(), req.ids, status, req.reason?.trim()))
    }

    // ---- Suggestion Box: Administration Department ----

    @GetMapping("/messages")
    @Operation(summary = "Approval queue: messages of the Users and Petition boxes waiting for approval (oldest first)")
    fun messageQueue(
        caller: Caller, @RequestParam(required = false) channel: ThreadChannel?, @RequestParam(required = false) review: MessageReview?,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<QueueItemView>> {
        caller.requireStaff()
        return ApiResponse.ok(threads.queue(channel, review ?: MessageReview.PENDING, q, page, size))
    }

    @PostMapping("/messages/{id:\\d+}/approve")
    fun approveMessage(caller: Caller, @PathVariable id: Long): ApiResponse<MessageView> =
        ApiResponse.ok(threads.review(caller.requireStaff(), id, true))

    @PostMapping("/messages/{id:\\d+}/reject")
    fun rejectMessage(caller: Caller, @PathVariable id: Long): ApiResponse<MessageView> =
        ApiResponse.ok(threads.review(caller.requireStaff(), id, false))

    @PostMapping("/messages/bulk/{action}")
    fun bulkMessages(caller: Caller, @PathVariable action: String, @Valid @RequestBody req: BulkReasonRequest): ApiResponse<BulkResult> {
        val approve = when (action) {
            "approve" -> true
            "reject" -> false
            else -> throw com.healthplus.common.error.ApiException.badRequest("UNKNOWN_ACTION", "Unknown bulk action: $action")
        }
        return ApiResponse.ok(threads.bulkReview(caller.requireStaff(), req.ids, approve))
    }

    @GetMapping("/questions")
    @Operation(summary = "Product questions waiting for, or already given, Administration Department approval")
    fun questionList(
        caller: Caller, @RequestParam(required = false) review: MessageReview?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<com.healthplus.shop.qa.AdminQuestionView>> {
        caller.requireStaff()
        return ApiResponse.ok(questions.adminPage(review, q, page, size))
    }

    @PostMapping("/questions/{id:\\d+}/decide")
    @Operation(summary = "Approve a product question so the shop can answer it, or reject it with a reason")
    fun decideQuestion(
        caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: com.healthplus.shop.media.MediaDecisionRequest,
    ): ApiResponse<com.healthplus.shop.qa.AdminQuestionView> =
        ApiResponse.ok(questions.decide(caller.requireStaff(), id, req.approved!!, req.reason))

    @PostMapping("/questions/bulk/{action}")
    fun bulkQuestions(caller: Caller, @PathVariable action: String, @Valid @RequestBody req: BulkReasonRequest): ApiResponse<BulkResult> {
        val approve = when (action) {
            "approve" -> true
            "reject" -> false
            else -> throw com.healthplus.common.error.ApiException.badRequest("UNKNOWN_ACTION", "Unknown bulk action: $action")
        }
        return ApiResponse.ok(questions.bulkDecide(caller.requireStaff(), req.ids, approve, req.reason?.trim()))
    }

    @GetMapping("/changes")
    @Operation(summary = "Shop add/change/delete requests waiting for Administration Department approval")
    fun changes(
        caller: Caller, @RequestParam(required = false) review: MessageReview?, @RequestParam(required = false) kind: com.healthplus.shop.change.ChangeKind?,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<com.healthplus.shop.change.AdminChangeView>> {
        caller.requireStaff()
        return ApiResponse.ok(changeRequests.adminPage(review, kind, q, page, size))
    }

    @PostMapping("/changes/{id:\\d+}/decide")
    fun decideChange(
        caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: com.healthplus.shop.media.MediaDecisionRequest,
    ): ApiResponse<com.healthplus.shop.change.AdminChangeView> =
        ApiResponse.ok(changeRequests.decide(caller.requireStaff(), id, req.approved!!, req.reason))

    @PostMapping("/changes/bulk/{action}")
    fun bulkChanges(caller: Caller, @PathVariable action: String, @Valid @RequestBody req: BulkReasonRequest): ApiResponse<BulkResult> {
        val approve = when (action) {
            "approve" -> true
            "reject" -> false
            else -> throw com.healthplus.common.error.ApiException.badRequest("UNKNOWN_ACTION", "Unknown bulk action: $action")
        }
        return ApiResponse.ok(changeRequests.bulkDecide(caller.requireStaff(), req.ids, approve, req.reason?.trim()))
    }

    @GetMapping("/threads")
    fun threads(
        caller: Caller, @RequestParam(required = false) shopId: Long?, @RequestParam(required = false) channel: ThreadChannel?,
        @RequestParam(required = false) status: ThreadStatus?, @RequestParam(required = false) q: String?, @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<ThreadPageView> {
        caller.requireStaff()
        return ApiResponse.ok(threads.page(ThreadQuery(channel = channel, status = status, q = q, shopId = shopId), zone(tz), page, size))
    }

    @GetMapping("/threads/{id:\\d+}/messages")
    fun threadMessages(
        caller: Caller, @PathVariable id: Long, @RequestParam(required = false) before: Long?, @RequestParam(required = false) after: Long?,
        @RequestParam(defaultValue = "50") @Min(1) @Max(100) limit: Int,
    ): ApiResponse<List<MessageView>> {
        caller.requireStaff()
        return ApiResponse.ok(threads.messages(null, id, before, after, limit))
    }

    @PostMapping("/threads/{id:\\d+}/messages")
    @Operation(summary = "Reply as the Administration Department (Company ↔ Administration Department box)")
    fun reply(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: MessageRequest): ApiResponse<MessageView> =
        ApiResponse.ok(threads.adminReply(caller.requireStaff(), id, req.text, "Administration Department"))

    @PatchMapping("/threads/{id:\\d+}/status")
    fun threadStatus(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ThreadStatusRequest): ApiResponse<ThreadView> =
        ApiResponse.ok(threads.setStatus(caller.requireStaff(), id, req.status!!))

    // ---- Audit and reference ----

    @GetMapping("/audit")
    fun audit(
        caller: Caller, @RequestParam(required = false) actorId: Long?, @RequestParam(required = false) action: String?,
        @RequestParam(required = false) entityType: String?, @RequestParam(required = false) entityId: String?,
        @RequestParam(required = false) shopId: Long?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: Instant?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: Instant?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<AuditView>> {
        caller.requireStaff()
        return ApiResponse.ok(audit.page(actorId, action, entityType, entityId, shopId, from, to, page, size))
    }

    @GetMapping("/settings")
    fun settings(caller: Caller): ApiResponse<com.healthplus.shop.settings.SettingsView> {
        caller.requireStaff()
        return ApiResponse.ok(settings.current())
    }

    @PutMapping("/settings")
    @Operation(summary = "Change platform settings (ADMIN only)")
    fun updateSettings(caller: Caller, @Valid @RequestBody req: com.healthplus.shop.settings.SettingsRequest): ApiResponse<com.healthplus.shop.settings.SettingsView> =
        ApiResponse.ok(settings.update(caller.requireAdmin(), req))

    @GetMapping("/permissions")
    fun permissions(caller: Caller): ApiResponse<Map<String, List<String>>> {
        caller.requireStaff()
        return ApiResponse.ok(Permissions.GROUPS)
    }
}
