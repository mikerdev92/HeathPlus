package com.healthplus.shop.api

import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.shop.admin.zone
import com.healthplus.shop.consign.AssignBody
import com.healthplus.shop.consign.ConsignEntryView
import com.healthplus.shop.consign.ConsignFinanceView
import com.healthplus.shop.consign.ConsignProductView
import com.healthplus.shop.consign.ConsignRequestBody
import com.healthplus.shop.consign.ConsignRequestView
import com.healthplus.shop.consign.ConsignSummaryView
import com.healthplus.shop.consign.ConsignmentService
import com.healthplus.shop.consign.ConsignorBody
import com.healthplus.shop.consign.ConsignorMembershipView
import com.healthplus.shop.consign.ConsignorStatusBody
import com.healthplus.shop.consign.ConsignorView
import com.healthplus.shop.domain.ConsignEntryKind
import com.healthplus.shop.domain.ConsignRequestKind
import com.healthplus.shop.domain.ConsignRequestStatus
import com.healthplus.shop.domain.ReceiptStatus
import com.healthplus.shop.domain.ReturnStatus
import com.healthplus.shop.shop.ShopContext
import com.healthplus.shop.support.Caller
import com.healthplus.shop.warehouse.ReasonBody
import com.healthplus.shop.warehouse.ReceiptBody
import com.healthplus.shop.warehouse.ReceiptView
import com.healthplus.shop.warehouse.ReturnView
import com.healthplus.shop.warehouse.StockFilter
import com.healthplus.shop.warehouse.StockItemView
import com.healthplus.shop.warehouse.StorageSummaryView
import com.healthplus.shop.warehouse.WarehouseService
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
import java.time.LocalDate
import javax.validation.Valid
import javax.validation.constraints.Max
import javax.validation.constraints.Min

private const val TZ = "Asia/Shanghai"

/**
 * Warehouse (stock, Product verification, Return processing) and Consignment for the app. Shop pages act on the
 * caller's shop or, on a staff member's role page, the shop of X-Shop-Id (StaffRules decide what a role may call).
 * The /consignor pages are the signed-in consignor's own page and never acts for a shop.
 */
@RestController
@RequestMapping("/api/shop")
@Validated
@Tag(name = "Warehouse and consignment (app)")
class WarehouseController(
    private val context: ShopContext,
    private val warehouse: WarehouseService,
    private val consign: ConsignmentService,
) {
    private fun read(caller: Caller) = context.of(caller).id
    private fun write(caller: Caller) = context.writable(caller).id

    // ---- Warehouse ----

    @GetMapping("/storage/summary")
    @Operation(summary = "Warehouse figures: listings, units, low / out of stock, receipts and returns waiting")
    fun storageSummary(caller: Caller, @RequestParam(defaultValue = "10") @Min(1) @Max(10000) low: Int): ApiResponse<StorageSummaryView> =
        ApiResponse.ok(warehouse.summary(read(caller), low))

    @GetMapping("/storage/items")
    @Operation(summary = "Listings by stock, fewest first; change stock with PATCH /listings/{id}/inventory")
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
    fun receive(caller: Caller, @Valid @RequestBody body: ReceiptBody): ApiResponse<ReceiptView> =
        ApiResponse.ok(warehouse.receive(caller, write(caller), body))

    @PostMapping("/receipts/{id}/verify")
    @Operation(summary = "Verified: the quantity goes into stock (409 ALREADY_DECIDED, LISTING_GONE)")
    fun verify(caller: Caller, @PathVariable id: Long): ApiResponse<ReceiptView> = ApiResponse.ok(warehouse.verify(caller, write(caller), id))

    @PostMapping("/receipts/{id}/reject")
    fun rejectReceipt(caller: Caller, @PathVariable id: Long, @Valid @RequestBody body: ReasonBody): ApiResponse<ReceiptView> =
        ApiResponse.ok(warehouse.reject(caller, write(caller), id, body.reason))

    @GetMapping("/returns")
    fun returns(
        caller: Caller, @RequestParam(required = false) status: ReturnStatus?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<ReturnView>> = ApiResponse.ok(warehouse.returns(read(caller), status, q, page, size))

    @PostMapping("/returns/{id}/restock")
    fun restock(caller: Caller, @PathVariable id: Long, @Valid @RequestBody body: ReasonBody): ApiResponse<ReturnView> =
        ApiResponse.ok(warehouse.restock(caller, write(caller), id, body.reason))

    @PostMapping("/returns/{id}/discard")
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
    fun addConsignor(caller: Caller, @Valid @RequestBody body: ConsignorBody): ApiResponse<ConsignorView> =
        ApiResponse.ok(consign.create(caller, write(caller), body))

    @PutMapping("/consignors/{id}")
    fun editConsignor(caller: Caller, @PathVariable id: Long, @Valid @RequestBody body: ConsignorBody): ApiResponse<ConsignorView> =
        ApiResponse.ok(consign.update(caller, write(caller), id, body))

    @PatchMapping("/consignors/{id}/status")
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

    @PostMapping("/consignment/{kind:inventory|price|payment}-requests/{id}/approve")
    @Operation(summary = "Apply the request (payment: from the shop wallet; 409 INSUFFICIENT_BALANCE, MORE_THAN_OWED, NOT_ENOUGH_STOCK)")
    fun approve(caller: Caller, @PathVariable kind: String, @PathVariable id: Long): ApiResponse<ConsignRequestView> =
        ApiResponse.ok(consign.approve(caller, write(caller), kindOf(kind), id))

    @PostMapping("/consignment/{kind:inventory|price|payment}-requests/{id}/reject")
    fun rejectRequest(caller: Caller, @PathVariable kind: String, @PathVariable id: Long, @Valid @RequestBody body: ReasonBody): ApiResponse<ConsignRequestView> =
        ApiResponse.ok(consign.reject(caller, write(caller), kindOf(kind), id, body.reason))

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
    fun sendRequest(caller: Caller, @PathVariable consignorId: Long, @Valid @RequestBody body: ConsignRequestBody): ApiResponse<ConsignRequestView> =
        ApiResponse.ok(consign.request(caller, consignorId, body))

    @PostMapping("/consignor/{consignorId}/requests/{id}/cancel")
    fun cancelRequest(caller: Caller, @PathVariable consignorId: Long, @PathVariable id: Long): ApiResponse<ConsignRequestView> =
        ApiResponse.ok(consign.cancel(caller, consignorId, id))

    @GetMapping("/consignor/{consignorId}/entries")
    fun myEntries(
        caller: Caller, @PathVariable consignorId: Long, @RequestParam(required = false) kind: List<ConsignEntryKind>?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<ConsignEntryView>> = ApiResponse.ok(consign.myEntries(caller, consignorId, kind.orEmpty().toSet(), page, size))

    private fun kindOf(path: String) = ConsignRequestKind.valueOf(path.uppercase())
}
