package com.healthplus.orders.api

import com.healthplus.common.api.ApiResponse
import com.healthplus.orders.order.ShippingCostOrderView
import com.healthplus.orders.order.ShippingCostRequest
import com.healthplus.orders.order.ShippingCosts
import com.healthplus.orders.order.ShippingCostsView
import com.healthplus.kit.Caller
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
import java.time.LocalDate
import javax.validation.Valid
import javax.validation.constraints.Max
import javax.validation.constraints.Min

/** Total shipping cost (Delivery): delivery fees customers paid against what delivering cost the shop. */
@RestController
@RequestMapping("/api/shop")
@Validated
@Tag(name = "Shipping costs", description = "Total shipping cost per delivered order")
class ShippingCostController(private val costs: ShippingCosts) {
    @GetMapping("/shipping-costs")
    @Operation(summary = "Orders delivered from..to (shop days in tz): totals, per delivery method, and one page of orders")
    fun list(
        caller: Caller,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate,
        @RequestParam(defaultValue = "Asia/Shanghai") tz: String, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "50") @Min(1) @Max(100) size: Int,
    ): ApiResponse<ShippingCostsView> = ApiResponse.ok(costs.list(read(), from, to, zone(tz), q, page, size))

    @PutMapping("/shipping-costs/{id:\\d+}")
    @Operation(summary = "What delivering a delivered order cost (NOT_DELIVERED)")
    fun setCost(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ShippingCostRequest): ApiResponse<ShippingCostOrderView> =
        ApiResponse.ok(costs.setCost(caller, write(), id, req.cost!!))
}
