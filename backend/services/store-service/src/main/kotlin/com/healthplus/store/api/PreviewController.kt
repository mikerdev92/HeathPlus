package com.healthplus.store.api

import com.healthplus.common.api.ApiResponse
import com.healthplus.kit.ActingShop
import com.healthplus.kit.Caller
import com.healthplus.store.store.StoreProductDetailView
import com.healthplus.store.store.StoreService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** The shop's listing as customers see it in the store (the gateway checks PRODUCT_PREVIEW for the acting shop). */
@RestController
@RequestMapping("/api/shop")
@Tag(name = "Product preview", description = "A listing as customers see it in the store")
class PreviewController(private val store: StoreService) {
    @GetMapping("/listings/{id:\\d+}/preview")
    @Operation(summary = "The listing as customers see it in the store, whatever its state (NO_PRICE)")
    fun preview(caller: Caller, @PathVariable id: Long): ApiResponse<StoreProductDetailView> =
        ApiResponse.ok(store.preview(caller, ActingShop.require().id, id))
}
