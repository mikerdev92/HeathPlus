package com.healthplus.shop.api

import com.healthplus.common.api.ApiResponse
import com.healthplus.shop.product.ProductView
import com.healthplus.shop.shop.ShopContext
import com.healthplus.shop.store.StoreProductDetailView
import com.healthplus.shop.store.StoreService
import com.healthplus.shop.support.Caller
import com.healthplus.shop.support.Csv
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import javax.validation.Valid

/** The listing as customers see it (the store's view). Featured, hints, reset and downloads are products-service's. */
@RestController
@RequestMapping("/api/shop")
@Validated
@Tag(name = "Product preview", description = "A listing as customers see it in the store")
class ProductPreviewController(private val store: StoreService, private val context: ShopContext) {
    @GetMapping("/listings/{id:\\d+}/preview")
    @Operation(summary = "The listing as customers see it in the store, whatever its state (NO_PRICE)")
    fun preview(caller: Caller, @PathVariable id: Long): ApiResponse<StoreProductDetailView> =
        ApiResponse.ok(store.preview(caller, context.of(caller).id, id))
}
