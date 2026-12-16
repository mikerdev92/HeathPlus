package com.healthplus.shop.api

import com.healthplus.common.api.ApiResponse
import com.healthplus.shop.consign.ConsignSummaryView
import com.healthplus.shop.consign.ConsignmentService
import com.healthplus.shop.consign.ConsignorView
import com.healthplus.shop.support.Caller
import com.healthplus.shop.warehouse.StorageSummaryView
import com.healthplus.shop.warehouse.WarehouseService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

data class AdminWarehouseView(
    val storage: StorageSummaryView,
    val consignment: ConsignSummaryView,
    val consignors: List<ConsignorView>,
)

/** Admin panel, read only: one shop's stock figures and its consignors (shop staff run them in the app). */
@RestController
@RequestMapping("/api/admin")
@Tag(name = "Commerce (admin)")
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
