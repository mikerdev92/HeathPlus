package com.healthplus.shop.store

import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.shop.domain.ProductKind
import com.healthplus.shop.support.Caller
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import javax.validation.Valid
import javax.validation.constraints.Max
import javax.validation.constraints.Min

/**
 * The store for app users with the Normal user role (buyers). Under /api/shop so the gateway routes it to
 * shop-service, but nothing here needs or creates a shop: every signed-in app user can use it.
 */
@RestController
@RequestMapping("/api/shop/store")
@Validated
@Tag(name = "Store (app)", description = "Buyer-side API used by the Android app's Normal user pages")
class StoreController(private val store: StoreService, private val qa: com.healthplus.shop.qa.QuestionService) {

    @GetMapping("/me")
    @Operation(summary = "The caller in the store: whether they also own a shop, cart / favourite / address counts, My orders counts")
    fun me(caller: Caller): ApiResponse<StoreMeView> = ApiResponse.ok(store.me(caller))

    @GetMapping("/products")
    @Operation(summary = "Products on sale in open shops")
    fun products(
        caller: Caller,
        @RequestParam(required = false) q: String?,
        @RequestParam(required = false) kind: ProductKind?,
        @RequestParam(required = false) shopId: Long?,
        @RequestParam(defaultValue = "LATEST") sort: StoreSort,
        @RequestParam(defaultValue = "1") @Min(1) page: Int,
        @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<StoreProductView>> = ApiResponse.ok(store.products(caller, q, kind, shopId, sort, page, size))

    @GetMapping("/products/{id:\\d+}")
    fun product(caller: Caller, @PathVariable id: Long): ApiResponse<StoreProductDetailView> = ApiResponse.ok(store.product(caller, id))

    @GetMapping("/products/{id:\\d+}/questions")
    @Operation(summary = "Questions on a product: answered ones (askers' names masked) and the caller's own still waiting")
    fun productQuestions(
        caller: Caller, @PathVariable id: Long,
        @RequestParam(defaultValue = "1") @Min(1) page: Int,
        @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<com.healthplus.common.api.PageResult<com.healthplus.shop.qa.StoreQuestionView>> = ApiResponse.ok(qa.onProduct(caller, id, page, size))

    @PostMapping("/products/{id:\\d+}/questions")
    @Operation(summary = "Ask the shop about a product (OWN_SHOP, TOO_MANY_QUESTIONS: 20 a day)")
    fun ask(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: AskRequest): ApiResponse<com.healthplus.shop.qa.StoreQuestionView> =
        ApiResponse.ok(qa.ask(caller, id, req.content))

    // ---- Cart ----

    @GetMapping("/cart")
    fun cart(caller: Caller): ApiResponse<CartView> = ApiResponse.ok(store.cart(caller))

    @PostMapping("/cart")
    @Operation(summary = "Add to cart (adds to the quantity when the product / option is already there)")
    fun addToCart(caller: Caller, @Valid @RequestBody req: CartAddRequest): ApiResponse<CartView> = ApiResponse.ok(store.addToCart(caller, req))

    @PatchMapping("/cart/{id:\\d+}")
    fun changeCart(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: CartChangeRequest): ApiResponse<CartView> =
        ApiResponse.ok(store.changeCart(caller, id, req))

    @PatchMapping("/cart/select")
    fun selectAll(caller: Caller, @RequestBody req: CartSelectRequest): ApiResponse<CartView> = ApiResponse.ok(store.selectAll(caller, req.selected))

    @DeleteMapping("/cart/{id:\\d+}")
    fun removeFromCart(caller: Caller, @PathVariable id: Long): ApiResponse<CartView> = ApiResponse.ok(store.removeFromCart(caller, id))

    // ---- Addresses ----

    @GetMapping("/locations")
    @Operation(summary = "Country → province → city catalog for address pickers")
    fun locations(caller: Caller): ApiResponse<com.healthplus.shop.geo.LocationCatalog> =
        ApiResponse.ok(com.healthplus.shop.geo.Locations.CATALOG)

    @GetMapping("/addresses")
    fun addresses(caller: Caller): ApiResponse<List<AddressView>> = ApiResponse.ok(store.addresses(caller))

    @PostMapping("/addresses")
    fun addAddress(caller: Caller, @Valid @RequestBody req: AddressRequest): ApiResponse<AddressView> = ApiResponse.ok(store.addAddress(caller, req))

    @PutMapping("/addresses/{id:\\d+}")
    fun editAddress(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: AddressRequest): ApiResponse<AddressView> =
        ApiResponse.ok(store.editAddress(caller, id, req))

    @DeleteMapping("/addresses/{id:\\d+}")
    fun deleteAddress(caller: Caller, @PathVariable id: Long): ApiResponse<Boolean> {
        store.deleteAddress(caller, id)
        return ApiResponse.ok(true)
    }

    // ---- Favorites ----

    @GetMapping("/favorites")
    fun favorites(
        caller: Caller,
        @RequestParam(defaultValue = "1") @Min(1) page: Int,
        @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<StoreProductView>> = ApiResponse.ok(store.favorites(caller, page, size))

    @PutMapping("/favorites/{productId:\\d+}")
    fun addFavorite(caller: Caller, @PathVariable productId: Long): ApiResponse<Boolean> = ApiResponse.ok(store.setFavorite(caller, productId, true))

    @DeleteMapping("/favorites/{productId:\\d+}")
    fun removeFavorite(caller: Caller, @PathVariable productId: Long): ApiResponse<Boolean> = ApiResponse.ok(store.setFavorite(caller, productId, false))

    // ---- Checkout and My orders ----

    @PostMapping("/quote")
    @Operation(summary = "Checkout summary: lines by shop, delivery fee and total (items empty = the cart's selected lines)")
    fun quote(caller: Caller, @Valid @RequestBody req: QuoteRequest): ApiResponse<QuoteView> = ApiResponse.ok(store.quote(caller, req))

    @PostMapping("/orders")
    @Operation(summary = "Place the order: one order per shop (items empty = the cart's selected lines, which leave the cart)")
    fun placeOrders(caller: Caller, @Valid @RequestBody req: PlaceOrderRequest): ApiResponse<List<BuyerOrderView>> =
        ApiResponse.ok(store.placeOrders(caller, req))

    @GetMapping("/orders")
    fun orders(
        caller: Caller,
        @RequestParam(defaultValue = "ALL") tab: BuyerTab,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int,
        @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<BuyerOrderPageView> = ApiResponse.ok(store.orders(caller, tab, q, page, size))

    @GetMapping("/orders/{id:\\d+}")
    fun order(caller: Caller, @PathVariable id: Long): ApiResponse<BuyerOrderView> = ApiResponse.ok(store.order(caller, id))

    @PostMapping("/orders/{id:\\d+}/return-request")
    @Operation(summary = "Ask for a return within 7 days of delivery (RETURN_NOT_ALLOWED, RETURN_PENDING, TOO_MANY_RETURNED)")
    fun requestReturn(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: com.healthplus.shop.order.BuyerReturnRequest): ApiResponse<BuyerOrderView> =
        ApiResponse.ok(store.requestReturn(caller, id, req))

    @DeleteMapping("/orders/{id:\\d+}/return-request")
    @Operation(summary = "Withdraw the waiting return request")
    fun withdrawReturn(caller: Caller, @PathVariable id: Long): ApiResponse<BuyerOrderView> = ApiResponse.ok(store.withdrawReturn(caller, id))

    @PostMapping("/orders/{id:\\d+}/pay")
    fun pay(caller: Caller, @PathVariable id: Long, @RequestBody(required = false) req: PayRequest?): ApiResponse<BuyerOrderView> =
        ApiResponse.ok(store.pay(caller, id, req ?: PayRequest()))

    @PostMapping("/orders/{id:\\d+}/cancel")
    fun cancel(caller: Caller, @PathVariable id: Long, @Valid @RequestBody(required = false) req: BuyerCancelRequest?): ApiResponse<BuyerOrderView> =
        ApiResponse.ok(store.cancel(caller, id, req?.reason))

    @PostMapping("/orders/{id:\\d+}/receive")
    fun receive(caller: Caller, @PathVariable id: Long): ApiResponse<BuyerOrderView> = ApiResponse.ok(store.confirmReceipt(caller, id))

    @PostMapping("/orders/{id:\\d+}/review")
    fun review(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ReviewRequest): ApiResponse<BuyerOrderView> =
        ApiResponse.ok(store.review(caller, id, req))
}

data class AskRequest(
    @field:javax.validation.constraints.NotBlank @field:javax.validation.constraints.Size(min = 2, max = 500) val content: String,
)
