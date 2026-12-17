package com.healthplus.shop.api

import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.shop.domain.OrderStatus
import com.healthplus.shop.order.IdsRequest
import com.healthplus.shop.order.OrderProcessingService
import com.healthplus.shop.order.OrderView
import com.healthplus.shop.order.PackFilter
import com.healthplus.shop.order.PrintFilter
import com.healthplus.shop.order.PrintStatusRequest
import com.healthplus.shop.order.ProcessingSummaryView
import com.healthplus.shop.order.RefundView
import com.healthplus.shop.order.ReturnRequest
import com.healthplus.shop.order.ShipmentGroupView
import com.healthplus.shop.shop.ShopContext
import com.healthplus.shop.support.Caller
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate
import java.time.ZoneId
import javax.validation.Valid
import javax.validation.constraints.Max
import javax.validation.constraints.Min

/** Order processing (app sidebar): print, packing, ship together, returns after delivery, download. */
@RestController
@RequestMapping("/api/shop")
@Validated
@Tag(name = "Order processing", description = "Print documents, packing, shipping orders together, returns after delivery, CSV download")
class OrderProcessingController(
    private val processing: OrderProcessingService,
    private val context: ShopContext,
) {
    @GetMapping("/order-processing/summary")
    @Operation(summary = "Orders to print, to pack, groups that could ship together, delivered orders that can take returns; whether packing is required")
    fun summary(caller: Caller): ApiResponse<ProcessingSummaryView> = ApiResponse.ok(processing.summary(context.of(caller).id))

    @GetMapping("/orders/print-queue")
    @Operation(summary = "Accepted and on-the-way orders (with products) by printed mark, earliest delivery time first")
    fun printQueue(
        caller: Caller, @RequestParam(defaultValue = "NOT_PRINTED") filter: PrintFilter, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "50") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<OrderView>> = ApiResponse.ok(processing.printQueue(context.of(caller).id, filter, q, page, size))

    @PostMapping("/orders/print")
    @Operation(summary = "The orders' documents were sent to the printer: marks them printed (one more print each)")
    fun printed(caller: Caller, @Valid @RequestBody req: IdsRequest): ApiResponse<List<OrderView>> =
        ApiResponse.ok(processing.markPrinted(caller, context.writable(caller).id, req.ids))

    @PatchMapping("/orders/print-status")
    @Operation(summary = "Set or clear the printed mark by hand")
    fun printStatus(caller: Caller, @Valid @RequestBody req: PrintStatusRequest): ApiResponse<List<OrderView>> =
        ApiResponse.ok(processing.setPrintStatus(caller, context.writable(caller).id, req.ids, req.printed))

    @GetMapping("/orders/packing")
    @Operation(summary = "Accepted orders (with products) to pack, or packed")
    fun packQueue(
        caller: Caller, @RequestParam(defaultValue = "TO_PACK") filter: PackFilter, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "50") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<OrderView>> = ApiResponse.ok(processing.packQueue(context.of(caller).id, filter, q, page, size))

    @PostMapping("/orders/{id:\\d+}/pack")
    fun pack(caller: Caller, @PathVariable id: Long): ApiResponse<OrderView> = ApiResponse.ok(processing.pack(caller, context.writable(caller).id, id))

    @PostMapping("/orders/{id:\\d+}/unpack")
    fun unpack(caller: Caller, @PathVariable id: Long): ApiResponse<OrderView> = ApiResponse.ok(processing.unpack(caller, context.writable(caller).id, id))

    @GetMapping("/orders/shipments")
    @Operation(summary = "Open orders to one phone and address that could ship together, and the shipments already made")
    fun shipments(caller: Caller): ApiResponse<List<ShipmentGroupView>> = ApiResponse.ok(processing.candidateGroups(context.of(caller).id))

    @PostMapping("/orders/shipments")
    @Operation(summary = "Ship the orders together (same phone, address and delivery method; none out for delivery)")
    fun shipTogether(caller: Caller, @Valid @RequestBody req: IdsRequest): ApiResponse<ShipmentGroupView> =
        ApiResponse.ok(processing.shipTogether(caller, context.writable(caller).id, req.ids))

    @PostMapping("/orders/{id:\\d+}/leave-shipment")
    fun leaveShipment(caller: Caller, @PathVariable id: Long): ApiResponse<OrderView> =
        ApiResponse.ok(processing.leaveShipment(caller, context.writable(caller).id, id))

    @GetMapping("/orders/returnable")
    @Operation(summary = "Delivered orders (with products and what was already returned) that can take returns")
    fun returnable(
        caller: Caller, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "50") @Min(1) @Max(100) size: Int,
        @RequestParam(defaultValue = "false") requested: Boolean,
    ): ApiResponse<PageResult<OrderView>> = ApiResponse.ok(processing.returnable(context.of(caller).id, q, page, size, requested))

    @PostMapping("/orders/{id:\\d+}/return-request/reject")
    @Operation(summary = "Reject the shopper's waiting return request with a note (approve it by taking the products back)")
    fun rejectReturn(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: com.healthplus.shop.order.RejectReturnRequest): ApiResponse<OrderView> =
        ApiResponse.ok(processing.rejectReturn(caller, context.writable(caller).id, id, req))

    @PostMapping("/orders/{id:\\d+}/return")
    @Operation(summary = "Take products of a delivered order back with a refund (TOO_MANY_RETURNED, REFUND_TOO_HIGH)")
    fun returnItems(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ReturnRequest): ApiResponse<OrderView> =
        ApiResponse.ok(processing.returnItems(caller, context.writable(caller).id, id, req))

    @GetMapping("/orders/refunds")
    @Operation(summary = "Returns taken after delivery, newest first")
    fun refunds(
        caller: Caller, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "50") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<RefundView>> = ApiResponse.ok(processing.refundList(context.of(caller).id, q, page, size))

    @GetMapping("/orders/export", produces = ["text/csv"])
    @Operation(summary = "Orders created from..to (shop days in tz) as CSV (UTF-8, at most 10,000 rows, at most a year)")
    fun export(
        caller: Caller,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate,
        @RequestParam(defaultValue = "Asia/Shanghai") tz: String,
        @RequestParam(required = false) status: OrderStatus?,
    ): ResponseEntity<ByteArray> {
        val body = processing.export(context.of(caller).id, from, to, zone(tz), status)
        return ResponseEntity.ok()
            .contentType(MediaType("text", "csv", Charsets.UTF_8))
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("orders-$from-$to.csv").build().toString())
            .body(body)
    }

    private fun zone(tz: String): ZoneId = runCatching { ZoneId.of(tz) }.getOrDefault(ZoneId.of("Asia/Shanghai"))
}
