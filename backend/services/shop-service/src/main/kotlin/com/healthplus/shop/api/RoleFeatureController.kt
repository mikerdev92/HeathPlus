package com.healthplus.shop.api

import com.healthplus.common.api.ApiResponse
import com.healthplus.shop.product.FeaturedRequest
import com.healthplus.shop.product.HintsRequest
import com.healthplus.shop.product.ProductExtras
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

/** Product actions with permissions of their own: Featured, Preview, Manage hints, Reset changes, downloads. */
@RestController
@RequestMapping("/api/shop")
@Validated
@Tag(name = "Product extras", description = "Featured, preview, hints, reset changes, product and inventory downloads")
class ProductExtrasController(private val extras: ProductExtras, private val store: StoreService, private val context: ShopContext) {
    @PutMapping("/listings/{id:\\d+}/featured")
    @Operation(summary = "Featured (recommended) in the store on or off")
    fun featured(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: FeaturedRequest): ApiResponse<ProductView> =
        ApiResponse.ok(extras.setFeatured(caller, context.writable(caller).id, id, req.featured!!))

    @PutMapping("/listings/{id:\\d+}/hints")
    @Operation(summary = "Hints customers see on the product (at most 5, each at most 60 characters; TOO_MANY_HINTS, HINT_TOO_LONG)")
    fun hints(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: HintsRequest): ApiResponse<ProductView> =
        ApiResponse.ok(extras.setHints(caller, context.writable(caller).id, id, req.hints!!))

    @PostMapping("/listings/{id:\\d+}/reset")
    @Operation(summary = "Put the details and price back as they were before the last edit (NOTHING_TO_RESET)")
    fun reset(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> =
        ApiResponse.ok(extras.reset(caller, context.writable(caller).id, id))

    @GetMapping("/listings/{id:\\d+}/preview")
    @Operation(summary = "The listing as customers see it in the store, whatever its state (NO_PRICE)")
    fun preview(caller: Caller, @PathVariable id: Long): ApiResponse<StoreProductDetailView> =
        ApiResponse.ok(store.preview(caller, context.of(caller).id, id))

    @GetMapping("/listings/export", produces = ["text/csv"])
    @Operation(summary = "Every approved listing as CSV")
    fun exportProducts(caller: Caller): ResponseEntity<ByteArray> =
        Csv.download(extras.exportProducts(context.of(caller).id), "products.csv")

    @GetMapping("/listings/inventory-export", produces = ["text/csv"])
    @Operation(summary = "Stock per product and option, with its value at price and at cost, as CSV")
    fun exportInventory(caller: Caller): ResponseEntity<ByteArray> =
        Csv.download(extras.exportInventory(context.of(caller).id), "inventory.csv")
}
