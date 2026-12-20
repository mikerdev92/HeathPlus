package com.healthplus.warehouse.api

import com.healthplus.kit.DecisionRequest
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.kit.ActingShop
import com.healthplus.kit.Caller
import com.healthplus.warehouse.consign.AssignBody
import com.healthplus.warehouse.consign.ConsignEntryView
import com.healthplus.warehouse.consign.ConsignFinanceView
import com.healthplus.warehouse.consign.ConsignProductView
import com.healthplus.warehouse.consign.ConsignRequestBody
import com.healthplus.warehouse.consign.ConsignRequestView
import com.healthplus.warehouse.consign.ConsignSummaryView
import com.healthplus.warehouse.consign.ConsignmentService
import com.healthplus.warehouse.consign.ConsignorBody
import com.healthplus.warehouse.consign.ConsignorMembershipView
import com.healthplus.warehouse.consign.ConsignorStatusBody
import com.healthplus.warehouse.consign.ConsignorView
import com.healthplus.warehouse.consign.OrderEffects
import com.healthplus.warehouse.consign.WarehouseEffect
import com.healthplus.warehouse.domain.ConsignEntryKind
import com.healthplus.warehouse.domain.ConsignRequestKind
import com.healthplus.warehouse.domain.ConsignRequestStatus
import com.healthplus.warehouse.domain.ReceiptStatus
import com.healthplus.warehouse.domain.ReturnStatus
import com.healthplus.warehouse.stock.ReasonBody
import com.healthplus.warehouse.stock.ReceiptBody
import com.healthplus.warehouse.stock.ReceiptView
import com.healthplus.warehouse.stock.ReturnView
import com.healthplus.warehouse.stock.StockFilter
import com.healthplus.warehouse.stock.StockItemView
import com.healthplus.warehouse.stock.StorageSummaryView
import com.healthplus.warehouse.stock.WarehouseService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.DateTimeException
import java.time.LocalDate
import java.time.ZoneId
import javax.validation.Valid
import javax.validation.constraints.Max
import javax.validation.constraints.Min
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.ResponseStatus

private const val TZ = "Asia/Shanghai"

private fun zone(tz: String): ZoneId = try {
    ZoneId.of(tz)
} catch (e: DateTimeException) {
    throw ApiException.badRequest("VALIDATION_FAILED", "tz: unknown time zone")
}

/**
 * Warehouse (stock, Product verification, Return processing) and Consignment for the app. Shop pages act on the shop
 * the gateway resolved (the caller's own, or X-Shop-Id on a staff member's role page; StaffRules decide what a role
 * may call). The /consignor pages are the signed-in consignor's own page and never act for a shop.
 */
@RestController
@RequestMapping("/api/shop")
@Validated
@Tag(name = "Warehouse and consignment (app)")
class WarehouseController(
    private val warehouse: WarehouseService,
    private val consign: ConsignmentService,
) {
    private fun read(caller: Caller): Long {
        caller.requireUser()
        return ActingShop.require().id
    }

    private fun write(caller: Caller): Long {
        caller.requireUser()
        return ActingShop.require().requireWritable().id
    }

    // ---- Warehouse ----

    @GetMapping("/storage/summary")
    @Operation(summary = "Warehouse figures: listings, units, low / out of stock, receipts and returns waiting")
    fun storageSummary(caller: Caller, @RequestParam(defaultValue = "10") @Min(1) @Max(10000) low: Int): ApiResponse<StorageSummaryView> =
        ApiResponse.ok(warehouse.summary(read(caller), low))

    @GetMapping("/storage/items")
    @Operation(summary = "Listings by stock, fewest first; change stock with PUT /listings/{id}/inventory")
    fun storageItems(
        caller: Caller, @RequestParam(defaultValue = "ALL") filter: StockFilter, @RequestParam(defaultValue = "10") @Min(1) @Max(10000) low: Int,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<StockItemView>> = ApiResponse.ok(warehouse.items(read(caller), filter, low, q, page, size))

    @GetMapping("/receipts")
    fun receipts(
        caller: Caller, @RequestParam(required = false) status: ReceiptStatus?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<ReceiptView>> = ApiResponse.ok(warehouse.receipts(read(caller), status, q, page, size))

    @PostMapping("/receipts")
    @Operation(summary = "Goods received: waits for verification before it counts as stock")
    @ResponseStatus(HttpStatus.CREATED)
    fun receive(caller: Caller, @Valid @RequestBody body: ReceiptBody): ApiResponse<ReceiptView> =
        ApiResponse.ok(warehouse.receive(caller, write(caller), body))

    @PutMapping("/receipts/{id}/decision")
    @Operation(summary = "APPROVED (verified): the quantity goes into stock; REJECTED (reason required) (409 ALREADY_DECIDED, LISTING_GONE)")
    fun decideReceipt(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: DecisionRequest): ApiResponse<ReceiptView> {
        val shop = write(caller)
        return ApiResponse.ok(if (req.approved) warehouse.verify(caller, shop, id) else warehouse.reject(caller, shop, id, requireReason(req.reason)))
    }

    @GetMapping("/returns")
    fun returns(
        caller: Caller, @RequestParam(required = false) status: ReturnStatus?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<ReturnView>> = ApiResponse.ok(warehouse.returns(read(caller), status, q, page, size))

    @PostMapping("/returns/{id}/actions/restock")
    fun restock(caller: Caller, @PathVariable id: Long, @Valid @RequestBody body: ReasonBody): ApiResponse<ReturnView> =
        ApiResponse.ok(warehouse.restock(caller, write(caller), id, body.reason))

    @PostMapping("/returns/{id}/actions/discard")
    fun discard(caller: Caller, @PathVariable id: Long, @Valid @RequestBody body: ReasonBody): ApiResponse<ReturnView> =
        ApiResponse.ok(warehouse.discard(caller, write(caller), id, body.reason))

    // ---- Consignment (shop side) ----

    @GetMapping("/consignment/summary")
    fun consignSummary(caller: Caller): ApiResponse<ConsignSummaryView> = ApiResponse.ok(consign.summary(read(caller)))

    @GetMapping("/consignors")
    fun consignors(caller: Caller, @RequestParam(required = false) q: String?): ApiResponse<List<ConsignorView>> =
        ApiResponse.ok(consign.list(read(caller), q))

    @PostMapping("/consignors")
    @Operation(summary = "Add a consignor by Net ID (409 CONSIGNOR_EXISTS)")
    @ResponseStatus(HttpStatus.CREATED)
    fun addConsignor(caller: Caller, @Valid @RequestBody body: ConsignorBody): ApiResponse<ConsignorView> =
        ApiResponse.ok(consign.create(caller, write(caller), body))

    @PutMapping("/consignors/{id}")
    fun editConsignor(caller: Caller, @PathVariable id: Long, @Valid @RequestBody body: ConsignorBody): ApiResponse<ConsignorView> =
        ApiResponse.ok(consign.update(caller, write(caller), id, body))

    @PutMapping("/consignors/{id}/status")
    fun consignorStatus(caller: Caller, @PathVariable id: Long, @Valid @RequestBody body: ConsignorStatusBody): ApiResponse<ConsignorView> =
        ApiResponse.ok(consign.setStatus(caller, write(caller), id, body.status!!))

    @GetMapping("/consignment/products")
    @Operation(summary = "Listings with their consignor; consignorId 0 = the shop's own")
    fun consignProducts(
        caller: Caller, @RequestParam(required = false) consignorId: Long?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<ConsignProductView>> = ApiResponse.ok(consign.products(read(caller), consignorId, q, page, size))

    @PutMapping("/consignment/products/{id}")
    @Operation(summary = "Make a listing a consignor's goods (consignorId null = the shop's own)")
    fun assign(caller: Caller, @PathVariable id: Long, @RequestBody body: AssignBody): ApiResponse<ConsignProductView> =
        ApiResponse.ok(consign.assign(caller, write(caller), id, body.consignorId))

    @GetMapping("/consignment/{kind:inventory|price|payment}-requests")
    fun consignRequests(
        caller: Caller, @PathVariable kind: String, @RequestParam(required = false) status: ConsignRequestStatus?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<ConsignRequestView>> = ApiResponse.ok(consign.requests(read(caller), kindOf(kind), status, q, page, size))

    @PutMapping("/consignment/{kind:inventory|price|payment}-requests/{id}/decision")
    @Operation(summary = "APPROVED applies the request (payment: from the shop wallet; 409 INSUFFICIENT_BALANCE, MORE_THAN_OWED, NOT_ENOUGH_STOCK); REJECTED needs a reason")
    fun decideRequest(caller: Caller, @PathVariable kind: String, @PathVariable id: Long, @Valid @RequestBody req: DecisionRequest): ApiResponse<ConsignRequestView> {
        val shop = write(caller)
        return ApiResponse.ok(
            if (req.approved) consign.approve(caller, shop, kindOf(kind), id) else consign.reject(caller, shop, kindOf(kind), id, requireReason(req.reason)),
        )
    }

    @GetMapping("/consignment/finance")
    fun consignFinance(
        caller: Caller, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate, @RequestParam(defaultValue = TZ) tz: String,
    ): ApiResponse<ConsignFinanceView> = ApiResponse.ok(consign.finance(read(caller), minOf(from, to), maxOf(from, to), zone(tz)))

    @GetMapping("/consignment/entries")
    @Operation(summary = "Consignor account entries (sales, refunds, payouts), newest first")
    fun consignEntries(
        caller: Caller, @RequestParam(required = false) consignorId: Long?, @RequestParam(required = false) kind: List<ConsignEntryKind>?,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<ConsignEntryView>> = ApiResponse.ok(consign.entries(read(caller), consignorId, kind.orEmpty().toSet(), q, page, size))

    @GetMapping("/consignment/refunds")
    @Operation(summary = "Canceled orders of consigned goods (Refund history)")
    fun consignRefunds(
        caller: Caller, @RequestParam(required = false) consignorId: Long?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<ConsignEntryView>> =
        ApiResponse.ok(consign.entries(read(caller), consignorId, setOf(ConsignEntryKind.REFUND), q, page, size))

    // ---- The consignor's own page ----

    @GetMapping("/consignor/shops")
    @Operation(summary = "Shops the signed-in user consigns goods to (by their Net ID)")
    fun myShops(caller: Caller): ApiResponse<List<ConsignorMembershipView>> = ApiResponse.ok(consign.memberships(caller.requireUser()).orEmpty())

    @GetMapping("/consignor/{consignorId}/products")
    fun myProducts(caller: Caller, @PathVariable consignorId: Long): ApiResponse<List<ConsignProductView>> =
        ApiResponse.ok(consign.myProducts(caller, consignorId))

    @GetMapping("/consignor/{consignorId}/requests")
    fun myRequests(
        caller: Caller, @PathVariable consignorId: Long,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<ConsignRequestView>> = ApiResponse.ok(consign.myRequests(caller, consignorId, page, size))

    @PostMapping("/consignor/{consignorId}/requests")
    @Operation(summary = "Ask the shop for a stock, price or payment change")
    @ResponseStatus(HttpStatus.CREATED)
    fun sendRequest(caller: Caller, @PathVariable consignorId: Long, @Valid @RequestBody body: ConsignRequestBody): ApiResponse<ConsignRequestView> =
        ApiResponse.ok(consign.request(caller, consignorId, body))

    @PostMapping("/consignor/{consignorId}/requests/{id}/actions/cancel")
    fun cancelRequest(caller: Caller, @PathVariable consignorId: Long, @PathVariable id: Long): ApiResponse<ConsignRequestView> =
        ApiResponse.ok(consign.cancel(caller, consignorId, id))

    @GetMapping("/consignor/{consignorId}/entries")
    fun myEntries(
        caller: Caller, @PathVariable consignorId: Long, @RequestParam(required = false) kind: List<ConsignEntryKind>?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<ConsignEntryView>> = ApiResponse.ok(consign.myEntries(caller, consignorId, kind.orEmpty().toSet(), page, size))

    private fun kindOf(path: String) = ConsignRequestKind.valueOf(path.uppercase())
}

data class AdminWarehouseView(
    val storage: StorageSummaryView,
    val consignment: ConsignSummaryView,
    val consignors: List<ConsignorView>,
)

/** Admin panel, read only: one shop's stock figures and its consignors (shop staff run them in the app). */
@RestController
@RequestMapping("/api/admin")
@Tag(name = "Warehouse (admin)")
class AdminWarehouseController(
    private val warehouse: WarehouseService,
    private val consignment: ConsignmentService,
) {
    @GetMapping("/shops/{id}/warehouse")
    @Operation(summary = "A shop's stock summary (low = 10 units or fewer), consignment summary and consignors with what they are owed")
    fun warehouse(caller: Caller, @PathVariable id: Long): ApiResponse<AdminWarehouseView> {
        caller.requireStaff()
        return ApiResponse.ok(AdminWarehouseView(warehouse.summary(id, LOW_STOCK), consignment.summary(id), consignment.list(id, null)))
    }

    private companion object {
        const val LOW_STOCK = 10
    }
}

data class ApplyChange(
    val shopId: Long, val kind: String, val entityId: Long?, val payload: JsonNode?, val actorId: Long?, val actorRoles: String?,
)

/** Internal API for the other services (not routed by the gateway). */
@RestController
@RequestMapping("/internal")
class InternalWarehouseController(
    private val warehouse: WarehouseService,
    private val consign: ConsignmentService,
    private val effects: OrderEffects,
    private val json: ObjectMapper,
) {
    /** For store-service ("To my consignor page"): the shops [userId] consigns goods to; 503 when their Net ID cannot be checked now. */
    @GetMapping("/consignors/memberships")
    fun memberships(@RequestParam userId: Long): List<ConsignorMembershipView> =
        consign.memberships(userId) ?: throw ApiException(503, "USER_SERVICE_UNAVAILABLE", "Cannot check the account right now")

    /** order-service: consignment sales and refunds, returns to hold; each applied once. */
    @PostMapping("/order-effects")
    fun orderEffect(@RequestBody effect: WarehouseEffect) = effects.apply(effect)

    /** A warehouse or consignment change the Administration Department approved (shops-service's change queue). */
    @PostMapping("/changes/actions/apply")
    fun applyChange(@RequestBody req: ApplyChange): Any? {
        val caller = Caller.of(req.actorId, req.actorRoles)
        val shopId = req.shopId
        val id = req.entityId
        return when (req.kind) {
            "RECEIPT_VERIFY" -> warehouse.verify(caller, shopId, id!!, true)
            "RECEIPT_REJECT" -> warehouse.reject(caller, shopId, id!!, body<ReasonBody>(req).reason, true)
            "RETURN_RESTOCK" -> warehouse.restock(caller, shopId, id!!, body<ReasonBody>(req).reason, true)
            "RETURN_DISCARD" -> warehouse.discard(caller, shopId, id!!, body<ReasonBody>(req).reason, true)
            "CONSIGNOR_CREATE" -> consign.create(caller, shopId, body(req), true)
            "CONSIGNOR_UPDATE" -> consign.update(caller, shopId, id!!, body(req), true)
            "CONSIGNOR_STATUS" -> consign.setStatus(caller, shopId, id!!, body<ConsignorStatusBody>(req).status!!, true)
            "CONSIGN_ASSIGN" -> consign.assign(caller, shopId, id!!, body<AssignBody>(req).consignorId, true)
            "CONSIGN_APPROVE" -> consign.approve(caller, shopId, requestKind(req), id!!, true)
            "CONSIGN_REJECT" -> consign.reject(caller, shopId, requestKind(req), id!!, req.payload?.path("reason")?.asText(null), true)
            else -> throw ApiException.badRequest("UNKNOWN_CHANGE", "warehouse-service does not apply ${req.kind}")
        }
    }

    private fun requestKind(req: ApplyChange) = ConsignRequestKind.valueOf(req.payload?.path("kind")?.asText("INVENTORY") ?: "INVENTORY")

    private inline fun <reified T> body(req: ApplyChange): T = json.treeToValue(req.payload ?: json.createObjectNode(), T::class.java)
}

/** A rejection needs its reason (API conventions §3: the reason travels in the decision). */
internal fun requireReason(reason: String?): String {
    val r = reason?.trim()
    if (r.isNullOrEmpty()) throw com.healthplus.common.error.ApiException.badRequest("VALIDATION_FAILED", "reason: required to reject")
    return r
}
