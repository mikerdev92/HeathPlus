package com.healthplus.shop.api

import com.healthplus.shop.people.ShopPeople
import com.healthplus.shop.people.UserShopLink
import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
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
import com.healthplus.shop.product.BulkReasonRequest
import com.healthplus.shop.product.BulkResult
import com.healthplus.shop.product.ProductView
import com.healthplus.shop.product.ReasonRequest
import com.healthplus.shop.product.TabbedPage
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
    private val shops: ShopAdminService,
    private val threads: ThreadService,
    private val questions: com.healthplus.shop.qa.QuestionService,
    private val changeRequests: com.healthplus.shop.change.ChangeRequestService,
    private val userShops: com.healthplus.shop.people.UserShops,
) {
    @GetMapping("/locations")
    @Operation(summary = "China province → city → district catalog for address pickers and dashboard filters")
    fun locations(caller: Caller): ApiResponse<com.healthplus.shop.geo.LocationCatalog> {
        caller.requireStaff()
        return ApiResponse.ok(Locations.CATALOG)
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

    // ---- Products (listings, the review queue, moderation) are products-service's ----

    // ---- Orders and review moderation are order-service's ----

    // ---- Settings, FAQ and the audit trail are admin-service's ----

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


}
