package com.healthplus.shops.api

import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.shops.history.HistoryEntryView
import com.healthplus.shops.history.HistoryService
import com.healthplus.shops.history.HistoryType
import com.healthplus.shops.shop.ShopContext
import com.healthplus.shops.support.Caller
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate
import javax.validation.constraints.Max
import javax.validation.constraints.Min

/** History (app sidebar): read-only lists, one per HISTORY_* permission; newest first. */
@RestController
@RequestMapping("/api/shop/history")
@Validated
@Tag(name = "History", description = "Account, company, product, inventory, order item, shipping, deliverer, review, comment, file, consignor, classification, financial, discount and waste history")
class HistoryController(private val history: HistoryService, private val context: ShopContext) {

    @GetMapping("/{type}")
    @Operation(summary = "History entries of one type in the shop days from..to (default: the last 30 days), matching q; newest first")
    fun list(
        caller: Caller,
        @PathVariable type: String,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate?,
        @RequestParam(required = false) tz: String?,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int,
        @RequestParam(defaultValue = "50") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<HistoryEntryView>> =
        ApiResponse.ok(history.list(context.of(caller).id, HistoryType.ofPath(type), from, to, tz, q, page, size))
}
