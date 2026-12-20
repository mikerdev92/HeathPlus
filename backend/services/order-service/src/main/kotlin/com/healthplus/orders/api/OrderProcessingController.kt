package com.healthplus.orders.api

import com.healthplus.common.error.ApiException
import org.springframework.web.bind.annotation.PutMapping
import com.healthplus.kit.DecisionRequest
import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.orders.domain.OrderStatus
import com.healthplus.orders.order.IdsRequest
import com.healthplus.orders.order.OrderProcessingService
import com.healthplus.orders.order.OrderView
import com.healthplus.orders.order.PackFilter
import com.healthplus.orders.order.PrintFilter
import com.healthplus.orders.order.PrintStatusRequest
import com.healthplus.orders.order.ProcessingSummaryView
import com.healthplus.orders.order.RefundView
import com.healthplus.orders.order.ReturnRequest
import com.healthplus.orders.order.ShipmentGroupView
import com.healthplus.kit.Caller
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.GetMapping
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
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.ResponseStatus

/** Order processing (app sidebar): print, packing, ship together, returns after delivery, download. */
@RestController
@RequestMapping("/api/shop")
@Validated
@Tag(name = "Order processing", description = "Print documents, packing, shipping orders together, returns after delivery, CSV download")
class OrderProcessingController(
    private val processing: OrderProcessingService,
) {
    @GetMapping("/order-processing/summary")
    @Operation(summary = "Orders to print, to pack, groups that could ship together, delivered orders that can take returns; whether packing is required")
    fun summary(caller: Caller): ApiResponse<ProcessingSummaryView> = ApiResponse.ok(processing.summary(read()))

    @GetMapping("/orders/print-queue")
    @Operation(summary = "Accepted and on-the-way orders (with products) by printed mark, earliest delivery time first")
    fun printQueue(
        caller: Caller, @RequestParam(defaultValue = "NOT_PRINTED") filter: PrintFilter, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "50") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<OrderView>> = ApiResponse.ok(processing.printQueue(read(), filter, q, page, size))

    @PostMapping("/orders/actions/print")
    @Operation(summary = "The orders' documents were sent to the printer: marks them printed (one more print each)")
    fun printed(caller: Caller, @Valid @RequestBody req: IdsRequest): ApiResponse<List<OrderView>> =
        ApiResponse.ok(processing.markPrinted(caller, write(), req.ids))

    @PutMapping("/orders/print-status")
    @Operation(summary = "Set or clear the printed mark by hand")
    fun printStatus(caller: Caller, @Valid @RequestBody req: PrintStatusRequest): ApiResponse<List<OrderView>> =
        ApiResponse.ok(processing.setPrintStatus(caller, write(), req.ids, req.printed))

    @GetMapping("/orders/packing")
    @Operation(summary = "Accepted orders (with products) to pack, or packed")
    fun packQueue(
        caller: Caller, @RequestParam(defaultValue = "TO_PACK") filter: PackFilter, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "50") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<OrderView>> = ApiResponse.ok(processing.packQueue(read(), filter, q, page, size))

    @PostMapping("/orders/{id:\\d+}/actions/pack")
    fun pack(caller: Caller, @PathVariable id: Long): ApiResponse<OrderView> = ApiResponse.ok(processing.pack(caller, write(), id))

    @PostMapping("/orders/{id:\\d+}/actions/unpack")
    fun unpack(caller: Caller, @PathVariable id: Long): ApiResponse<OrderView> = ApiResponse.ok(processing.unpack(caller, write(), id))

    @GetMapping("/orders/shipments")
    @Operation(summary = "Open orders to one phone and address that could ship together, and the shipments already made")
    fun shipments(caller: Caller): ApiResponse<List<ShipmentGroupView>> = ApiResponse.ok(processing.candidateGroups(read()))

    @PostMapping("/orders/shipments")
    @Operation(summary = "Ship the orders together (same phone, address and delivery method; none out for delivery)")
    fun shipTogether(caller: Caller, @Valid @RequestBody req: IdsRequest): ApiResponse<ShipmentGroupView> =
        ApiResponse.ok(processing.shipTogether(caller, write(), req.ids))

    @PostMapping("/orders/{id:\\d+}/actions/leave-shipment")
    fun leaveShipment(caller: Caller, @PathVariable id: Long): ApiResponse<OrderView> =
        ApiResponse.ok(processing.leaveShipment(caller, write(), id))

    @GetMapping("/orders/returnable")
    @Operation(summary = "Delivered orders (with products and what was already returned) that can take returns")
    fun returnable(
        caller: Caller, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "50") @Min(1) @Max(100) size: Int,
        @RequestParam(defaultValue = "false") requested: Boolean,
    ): ApiResponse<PageResult<OrderView>> = ApiResponse.ok(processing.returnable(read(), q, page, size, requested))

    @PutMapping("/orders/{id:\\d+}/return-request/decision")
    @Operation(summary = "REJECTED (reason required) turns down the shopper's waiting return request; approve it by taking the products back (POST /orders/{id}/returns)")
    fun decideReturn(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: DecisionRequest): ApiResponse<OrderView> {
        if (req.approved) throw ApiException.badRequest("APPROVE_BY_RETURN", "Approve a return request by taking the products back")
        return ApiResponse.ok(processing.rejectReturn(caller, write(), id, com.healthplus.orders.order.RejectReturnRequest(requireReason(req.reason))))
    }

    @PostMapping("/orders/{id:\\d+}/returns")
    @Operation(summary = "Take products of a delivered order back with a refund (TOO_MANY_RETURNED, REFUND_TOO_HIGH)")
    @ResponseStatus(HttpStatus.CREATED)
    fun returnItems(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ReturnRequest): ApiResponse<OrderView> =
        ApiResponse.ok(processing.returnItems(caller, write(), id, req))

    @GetMapping("/orders/refunds")
    @Operation(summary = "Returns taken after delivery, newest first")
    fun refunds(
        caller: Caller, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "50") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<RefundView>> = ApiResponse.ok(processing.refundList(read(), q, page, size))

    @GetMapping("/orders/export", produces = ["text/csv"])
    @Operation(summary = "Orders created from..to (shop days in tz) as CSV (UTF-8, at most 10,000 rows, at most a year)")
    fun export(
        caller: Caller,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate,
        @RequestParam(defaultValue = "Asia/Shanghai") tz: String,
        @RequestParam(required = false) status: OrderStatus?,
    ): ResponseEntity<ByteArray> {
        val body = processing.export(read(), from, to, zone(tz), status)
        return ResponseEntity.ok()
            .contentType(MediaType("text", "csv", Charsets.UTF_8))
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("orders-$from-$to.csv").build().toString())
            .body(body)
    }

    private fun zone(tz: String): ZoneId = runCatching { ZoneId.of(tz) }.getOrDefault(ZoneId.of("Asia/Shanghai"))
}
