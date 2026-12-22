package com.healthplus.shops.api

import com.healthplus.kit.DecisionRequest
import com.healthplus.kit.BulkDecisionRequest
import com.healthplus.shops.people.ShopPeople
import com.healthplus.shops.people.UserShopLink
import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.shops.admin.ShopAdminService
import com.healthplus.shops.admin.ShopAdminView
import com.healthplus.shops.admin.ShopStatusRequest
import com.healthplus.shops.admin.ShopUpdateRequest
import com.healthplus.shops.admin.zone
import com.healthplus.shops.domain.DateRange
import com.healthplus.shops.geo.Locations
import com.healthplus.shops.domain.FeedbackSource
import com.healthplus.shops.domain.FeedbackStatus
import com.healthplus.shops.domain.ListingStatus
import com.healthplus.shops.domain.MessageReview
import com.healthplus.shops.domain.OrderStatus
import com.healthplus.shops.domain.ProductKind
import com.healthplus.shops.domain.ReviewStatus
import com.healthplus.shops.domain.ShopStatus
import com.healthplus.shops.domain.ThreadChannel
import com.healthplus.shops.domain.ThreadStatus
import com.healthplus.shops.product.BulkReasonRequest
import com.healthplus.shops.product.BulkResult
import com.healthplus.shops.product.ProductView
import com.healthplus.shops.product.ReasonRequest
import com.healthplus.shops.product.TabbedPage
import com.healthplus.shops.support.Caller
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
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
    private val changeRequests: com.healthplus.shops.change.ChangeRequestService,
    private val userShops: com.healthplus.shops.people.UserShops,
) {

    @GetMapping("/locations")
    @Operation(summary = "China province → city → district catalog for address pickers and dashboard filters")
    fun locations(caller: Caller): ApiResponse<com.healthplus.shops.geo.LocationCatalog> {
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

    @PutMapping("/shops/{id:\\d+}/status")
    @Operation(summary = "Suspend / close / reactivate a shop (ADMIN only)")
    fun shopStatus(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ShopStatusRequest): ApiResponse<ShopAdminView> =
        ApiResponse.ok(shops.setStatus(caller.requireAdmin(), id, req.status!!, req.reason))

    // ---- Products (listings, the review queue, moderation) are products-service's ----

    // ---- Orders and review moderation are order-service's ----

    // ---- Settings, FAQ and the audit trail are admin-service's ----

    // The Suggestion Box and product questions are notification-service's.

    @GetMapping("/changes")
    @Operation(summary = "Shop add/change/delete requests waiting for Administration Department approval")
    fun changes(
        caller: Caller, @RequestParam(required = false) review: MessageReview?, @RequestParam(required = false) kind: com.healthplus.shops.change.ChangeKind?,
        @RequestParam(required = false) q: String?,
        /** Leaves one kind out: the Changes page hides order service requests, which have a page of their own. */
        @RequestParam(required = false) exceptKind: com.healthplus.shops.change.ChangeKind?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<com.healthplus.shops.change.AdminChangeView>> {
        caller.requireStaff()
        return ApiResponse.ok(changeRequests.adminPage(review, kind, q, page, size, exceptKind))
    }

    @PutMapping("/changes/{id:\\d+}/decision")
    @Operation(summary = "APPROVED runs the shop's change in the service that owns it; REJECTED turns it down")
    fun decideChange(
        caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: DecisionRequest,
    ): ApiResponse<com.healthplus.shops.change.AdminChangeView> =
        ApiResponse.ok(changeRequests.decide(caller.requireStaff(), id, req.approved, req.reason))

    @PutMapping("/changes/decisions")
    @Operation(summary = "The same decision for up to 200 change requests")
    fun decideChanges(caller: Caller, @Valid @RequestBody req: BulkDecisionRequest): ApiResponse<BulkResult> =
        ApiResponse.ok(changeRequests.bulkDecide(caller.requireStaff(), req.ids, req.approved, req.reason?.trim()))


}
