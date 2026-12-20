package com.healthplus.orders.api

import com.healthplus.kit.DecisionRequest
import com.healthplus.kit.BulkDecisionRequest
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.kit.ActingShop
import com.healthplus.kit.Caller
import com.healthplus.orders.domain.FeedbackSource
import com.healthplus.orders.domain.FeedbackStatus
import com.healthplus.orders.domain.OrderStatus
import com.healthplus.orders.domain.ProductKind
import com.healthplus.orders.feedback.FeedbackPageView
import com.healthplus.orders.feedback.FeedbackQuery
import com.healthplus.orders.feedback.FeedbackService
import com.healthplus.orders.feedback.FeedbackView
import com.healthplus.orders.order.BuyerCancelRequest
import com.healthplus.orders.order.BuyerOrderPageView
import com.healthplus.orders.order.BuyerOrderService
import com.healthplus.orders.order.BuyerOrderView
import com.healthplus.orders.order.BuyerReturnRequest
import com.healthplus.orders.order.BuyerTab
import com.healthplus.orders.order.CancelRequest
import com.healthplus.orders.order.DelivererOptionView
import com.healthplus.orders.order.DelivererRequest
import com.healthplus.orders.order.DeliveryFeeRequest
import com.healthplus.orders.order.DeliveryInfoRequest
import com.healthplus.orders.order.DeliveryStage
import com.healthplus.orders.order.DeliveryTimeRequest
import com.healthplus.orders.order.IdsRequest
import com.healthplus.orders.order.NeighboursView
import com.healthplus.orders.order.OrderEditRequest
import com.healthplus.orders.order.OrderPageView
import com.healthplus.orders.order.OrderPeriod
import com.healthplus.orders.order.OrderProcessingService
import com.healthplus.orders.order.OrderQuery
import com.healthplus.orders.order.OrderService
import com.healthplus.orders.order.OrderSort
import com.healthplus.orders.order.OrderView
import com.healthplus.orders.order.PayRequest
import com.healthplus.orders.order.PlaceOrdersRequest
import com.healthplus.orders.order.ProductsEditRequest
import com.healthplus.orders.order.RejectReturnRequest
import com.healthplus.orders.order.ReturnRequest
import com.healthplus.orders.order.ReviewRequest
import com.healthplus.orders.support.BulkReasonRequest
import com.healthplus.orders.support.BulkResult
import com.healthplus.orders.support.ReasonRequest
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.validation.Valid
import javax.validation.constraints.Max
import javax.validation.constraints.Min
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.ResponseStatus

internal const val TZ = "Asia/Shanghai"

internal fun zone(tz: String): ZoneId = try {
    ZoneId.of(tz)
} catch (e: Exception) {
    throw ApiException.badRequest("VALIDATION_FAILED", "Unknown time zone: $tz")
}

/** The shop the call acts on (the gateway resolved it and checked the caller's permissions for the path). */
internal fun read(): Long = ActingShop.require().id

/** As [read], for changes: not while the shop is suspended or the platform is under maintenance. */
internal fun write(): Long = ActingShop.require().requireWritable().id

@RestController
@RequestMapping("/api/shop")
@Validated
@Tag(name = "Orders (app)", description = "The shop's Orders page, Service of an Order and Product feedback")
class ShopOrderController(private val orders: OrderService, private val feedback: FeedbackService) {
    @GetMapping("/orders")
    @Operation(summary = "Orders page: one status tab plus every tab's count and the shop's not-processed total")
    fun orders(
        caller: Caller,
        @RequestParam(defaultValue = "NOT_PROCESSED") status: OrderStatus,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "CREATED") sort: OrderSort, @RequestParam(defaultValue = "false") asc: Boolean,
        @RequestParam(defaultValue = "ALL") period: OrderPeriod, @RequestParam(required = false) product: String?,
        @RequestParam(defaultValue = "false") preferentialOnly: Boolean, @RequestParam(defaultValue = "false") bundledOnly: Boolean,
        @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "10") @Min(1) @Max(100) size: Int,
    ): ApiResponse<OrderPageView> =
        ApiResponse.ok(orders.page(OrderQuery(status, q, sort, asc, period, product, preferentialOnly, bundledOnly, read()), zone(tz), page, size))

    @GetMapping("/orders/{id:\\d+}")
    fun order(caller: Caller, @PathVariable id: Long): ApiResponse<OrderView> = ApiResponse.ok(orders.detail(read(), id))

    @GetMapping("/orders/{id:\\d+}/neighbours")
    fun neighbours(caller: Caller, @PathVariable id: Long, @RequestParam(required = false) q: String?): ApiResponse<NeighboursView> =
        ApiResponse.ok(orders.neighbours(read(), id, q))

    @GetMapping("/deliveries")
    @Operation(summary = "Service of an Order: orders in a delivery stage")
    fun deliveries(
        caller: Caller, @RequestParam stage: DeliveryStage, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "CREATED") sort: OrderSort, @RequestParam(defaultValue = "false") asc: Boolean,
        @RequestParam(defaultValue = "false") onlyPaid: Boolean,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<OrderView>> = ApiResponse.ok(orders.deliveries(read(), stage, q, sort, asc, onlyPaid, page, size))

    @PostMapping("/orders/{id:\\d+}/actions/accept")
    fun accept(caller: Caller, @PathVariable id: Long): ApiResponse<OrderView> = ApiResponse.ok(orders.accept(caller, write(), id))

    @PostMapping("/orders/{id:\\d+}/actions/await-service")
    fun awaitService(caller: Caller, @PathVariable id: Long): ApiResponse<OrderView> = ApiResponse.ok(orders.awaitService(caller, write(), id))

    @PutMapping("/orders/{id:\\d+}/deliverer")
    fun deliverer(caller: Caller, @PathVariable id: Long, @RequestBody req: DelivererRequest): ApiResponse<OrderView> =
        ApiResponse.ok(orders.setDeliverer(caller, write(), id, req.delivererId))

    @GetMapping("/orders/deliverer-options")
    fun delivererOptions(caller: Caller): ApiResponse<List<DelivererOptionView>> = ApiResponse.ok(orders.delivererOptions(read()))

    @PostMapping("/orders/{id:\\d+}/actions/arrive")
    fun arrive(caller: Caller, @PathVariable id: Long): ApiResponse<OrderView> = ApiResponse.ok(orders.arrive(caller, write(), id))

    @PostMapping("/orders/{id:\\d+}/actions/cancel")
    fun cancel(caller: Caller, @PathVariable id: Long, @Valid @RequestBody(required = false) req: CancelRequest?): ApiResponse<OrderView> =
        ApiResponse.ok(orders.cancel(caller, write(), id, req?.reason))

    @PutMapping("/orders/{id:\\d+}")
    fun editOrder(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: OrderEditRequest): ApiResponse<OrderView> =
        ApiResponse.ok(orders.edit(caller, write(), id, req))

    @PutMapping("/orders/{id:\\d+}/delivery-info")
    fun editDelivery(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: DeliveryInfoRequest): ApiResponse<OrderView> =
        ApiResponse.ok(orders.editDelivery(caller, write(), id, req))

    @PutMapping("/orders/{id:\\d+}/products")
    fun editProducts(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ProductsEditRequest): ApiResponse<OrderView> =
        ApiResponse.ok(orders.editProducts(caller, write(), id, req))

    @PutMapping("/orders/{id:\\d+}/delivery-time")
    fun editDeliveryTime(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: DeliveryTimeRequest): ApiResponse<OrderView> =
        ApiResponse.ok(orders.editDeliveryTime(caller, write(), id, req.at!!))

    @PutMapping("/orders/delivery-fee")
    @Operation(summary = "Same delivery fee for several orders (all or nothing)")
    fun deliveryFees(caller: Caller, @Valid @RequestBody req: DeliveryFeeRequest): ApiResponse<List<OrderView>> =
        ApiResponse.ok(orders.editDeliveryFees(caller, write(), req.ids, req.fee!!))

    @GetMapping("/feedback")
    @Operation(summary = "Product / Company feedback: tab, filters, counts and rating summary")
    fun feedback(
        caller: Caller,
        @RequestParam(defaultValue = "PRODUCT") source: FeedbackSource, @RequestParam(required = false) status: FeedbackStatus?,
        @RequestParam(required = false) q: String?, @RequestParam(required = false) @Min(1) @Max(5) stars: Int?,
        @RequestParam(required = false) kind: ProductKind?, @RequestParam(required = false) reviewer: String?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate?,
        @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<FeedbackPageView> =
        ApiResponse.ok(feedback.page(FeedbackQuery(source, status, q, stars, kind, reviewer, from, to, read()), zone(tz), page, size))
}

/** The shopper's My orders (placing an order goes through shops-service's checkout, which checks the cart and stock). */
@RestController
@RequestMapping("/api/shop/store")
@Validated
@Tag(name = "My orders (app)", description = "Buyer-side orders used by the Android app's Normal user pages")
class BuyerOrderController(private val buyers: BuyerOrderService) {
    @GetMapping("/orders")
    fun orders(
        caller: Caller,
        @RequestParam(defaultValue = "ALL") tab: BuyerTab,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int,
        @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<BuyerOrderPageView> = ApiResponse.ok(buyers.orders(caller, tab, q, page, size))

    @GetMapping("/orders/{id:\\d+}")
    fun order(caller: Caller, @PathVariable id: Long): ApiResponse<BuyerOrderView> = ApiResponse.ok(buyers.order(caller, id))

    @PostMapping("/orders/{id:\\d+}/return-request")
    @Operation(summary = "Ask for a return within 7 days of delivery (RETURN_NOT_ALLOWED, RETURN_PENDING, TOO_MANY_RETURNED)")
    @ResponseStatus(HttpStatus.CREATED)
    fun requestReturn(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: BuyerReturnRequest): ApiResponse<BuyerOrderView> =
        ApiResponse.ok(buyers.requestReturn(caller, id, req))

    @DeleteMapping("/orders/{id:\\d+}/return-request")
    @Operation(summary = "Withdraw the waiting return request")
    fun withdrawReturn(caller: Caller, @PathVariable id: Long): ApiResponse<BuyerOrderView> = ApiResponse.ok(buyers.withdrawReturn(caller, id))

    @PostMapping("/orders/{id:\\d+}/actions/pay")
    fun pay(caller: Caller, @PathVariable id: Long, @RequestBody(required = false) req: PayRequest?): ApiResponse<BuyerOrderView> =
        ApiResponse.ok(buyers.pay(caller, id, req ?: PayRequest()))

    @PostMapping("/orders/{id:\\d+}/actions/cancel")
    fun cancel(caller: Caller, @PathVariable id: Long, @Valid @RequestBody(required = false) req: BuyerCancelRequest?): ApiResponse<BuyerOrderView> =
        ApiResponse.ok(buyers.cancel(caller, id, req?.reason))

    @PostMapping("/orders/{id:\\d+}/actions/receive")
    fun receive(caller: Caller, @PathVariable id: Long): ApiResponse<BuyerOrderView> = ApiResponse.ok(buyers.confirmReceipt(caller, id))

    @PostMapping("/orders/{id:\\d+}/review")
    @ResponseStatus(HttpStatus.CREATED)
    fun review(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ReviewRequest): ApiResponse<BuyerOrderView> =
        ApiResponse.ok(buyers.review(caller, id, req))
}

@RestController
@RequestMapping("/api/admin")
@Validated
@Tag(name = "Orders (admin)", description = "Admin panel: orders (read) and review moderation")
class AdminOrderController(private val orders: OrderService, private val feedback: FeedbackService) {
    @GetMapping("/orders")
    fun orders(
        caller: Caller, @RequestParam(required = false) shopId: Long?, @RequestParam(required = false) status: OrderStatus?,
        @RequestParam(required = false) q: String?, @RequestParam(defaultValue = "CREATED") sort: OrderSort,
        @RequestParam(defaultValue = "false") asc: Boolean,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) from: Instant?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) to: Instant?,
        @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<OrderPageView> {
        caller.requireStaff()
        return ApiResponse.ok(orders.page(OrderQuery(status = status, q = q, sort = sort, ascending = asc, shopId = shopId, from = from, to = to), zone(tz), page, size))
    }

    @GetMapping("/orders/{id:\\d+}")
    fun order(caller: Caller, @PathVariable id: Long): ApiResponse<OrderView> {
        caller.requireStaff()
        return ApiResponse.ok(orders.detail(null, id))
    }

    @GetMapping("/reviews")
    fun reviews(
        caller: Caller, @RequestParam(required = false) shopId: Long?, @RequestParam(required = false) source: FeedbackSource?,
        @RequestParam(required = false) status: FeedbackStatus?, @RequestParam(required = false) q: String?,
        @RequestParam(required = false) @Min(1) @Max(5) stars: Int?, @RequestParam(required = false) kind: ProductKind?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate?,
        @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<FeedbackPageView> {
        caller.requireStaff()
        return ApiResponse.ok(feedback.page(FeedbackQuery(source, status, q, stars, kind, null, from, to, shopId), zone(tz), page, size))
    }

    @PutMapping("/reviews/{id:\\d+}/decision")
    @Operation(summary = "APPROVED publishes the review; REJECTED (reason required) hides it")
    fun decideReview(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: DecisionRequest): ApiResponse<FeedbackView> {
        val staff = caller.requireStaff()
        if (req.approved) return ApiResponse.ok(feedback.approve(staff, id))
        return ApiResponse.ok(feedback.reject(staff, id, requireReason(req.reason)))
    }

    @PutMapping("/reviews/decisions")
    @Operation(summary = "The same decision for up to 200 reviews")
    fun decideReviews(caller: Caller, @Valid @RequestBody req: BulkDecisionRequest): ApiResponse<BulkResult> {
        val status = if (req.approved) FeedbackStatus.APPROVED else FeedbackStatus.REJECTED
        return ApiResponse.ok(feedback.bulk(caller.requireStaff(), req.ids, status, req.reason?.trim()))
    }
}

data class ApplyChangeRequest(
    val shopId: Long, val kind: String, val entityId: Long?, val payload: JsonNode?, val actorId: Long?, val actorRoles: String = "",
)

data class ProductRating(val productId: Long, val average: Double?, val total: Long)

data class ReviewFacts(val userName: String, val rating: Int, val content: String, val createdAt: java.time.Instant)

/** Internal API for the other shop-side services (not routed by the gateway). */
@RestController
@RequestMapping("/internal")
class InternalOrderController(
    private val orders: OrderService,
    private val processing: OrderProcessingService,
    private val buyers: BuyerOrderService,
    private val json: ObjectMapper,
    private val feedback: com.healthplus.orders.domain.FeedbackRepository,
) {
    /** Approved product reviews' average and count per product (store-service's product cards). */
    @GetMapping("/reviews/ratings")
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    fun ratings(@RequestParam ids: List<Long>): List<ProductRating> =
        if (ids.isEmpty()) emptyList() else ids.distinct().chunked(900).flatMap { c -> feedback.ratings(c) }.map { ProductRating(it.productId, it.average, it.total) }

    /** A product's latest approved reviews, newest first (the store's product page). */
    @GetMapping("/reviews/latest")
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    fun latestReviews(@RequestParam productId: Long, @RequestParam(defaultValue = "3") limit: Int): List<ReviewFacts> =
        feedback.latest(productId, org.springframework.data.domain.PageRequest.of(0, limit.coerceIn(1, 20)))
            .map { ReviewFacts(it.userName, it.rating, it.content, it.createdAt) }

    /** store-service's checkout: the cart and stock are checked, these become orders (one per shop). */
    @PostMapping("/orders")
    fun place(@RequestBody req: PlaceOrdersRequest): List<BuyerOrderView> = buyers.place(req)

    /** The My orders tab counts of a shopper (the store's Me page). */
    @GetMapping("/orders/counts")
    fun buyerCounts(@RequestParam buyerId: Long): Map<String, Long> = buyers.counts(buyerId)

    /** An order change the Administration Department approved (shops-service's change queue). */
    @PostMapping("/changes/actions/apply")
    fun applyChange(@RequestBody req: ApplyChangeRequest) {
        val caller = Caller.of(req.actorId, req.actorRoles)
        val shopId = req.shopId
        val id = req.entityId
        val body: JsonNode = req.payload ?: json.createObjectNode()
        fun <T> of(type: Class<T>): T = json.treeToValue(body, type)
        when (req.kind) {
            "ORDER_ACCEPT" -> orders.accept(caller, shopId, id!!, true)
            "ORDER_AWAIT_SERVICE" -> orders.awaitService(caller, shopId, id!!, true)
            "ORDER_ARRIVED" -> orders.arrive(caller, shopId, id!!, true)
            "ORDER_CANCEL" -> orders.cancel(caller, shopId, id!!, of(CancelRequest::class.java).reason, true)
            "ORDER_EDIT" -> orders.edit(caller, shopId, id!!, of(OrderEditRequest::class.java), true)
            "ORDER_DELIVERY_INFO" -> orders.editDelivery(caller, shopId, id!!, of(DeliveryInfoRequest::class.java), true)
            "ORDER_PRODUCTS" -> orders.editProducts(caller, shopId, id!!, of(ProductsEditRequest::class.java), true)
            "ORDER_DELIVERY_TIME" -> orders.editDeliveryTime(caller, shopId, id!!, of(DeliveryTimeRequest::class.java).at!!, true)
            "ORDER_DELIVERY_FEES" -> of(DeliveryFeeRequest::class.java).let { orders.editDeliveryFees(caller, shopId, it.ids, it.fee!!, true) }
            "ORDER_DELIVERER" -> orders.setDeliverer(caller, shopId, id!!, of(DelivererRequest::class.java).delivererId, true)
            "ORDER_PRINT" -> {
                val ids = body.path("ids").map { it.asLong() }
                if (body.has("printed")) processing.setPrintStatus(caller, shopId, ids, body.get("printed").asBoolean(), true)
                else processing.markPrinted(caller, shopId, ids, true)
            }
            "ORDER_PACK" -> processing.pack(caller, shopId, id!!, true)
            "ORDER_UNPACK" -> processing.unpack(caller, shopId, id!!, true)
            "ORDER_SHIP" -> processing.shipTogether(caller, shopId, of(IdsRequest::class.java).ids, true)
            "ORDER_LEAVE_SHIPMENT" -> processing.leaveShipment(caller, shopId, id!!, true)
            "ORDER_RETURN" -> processing.returnItems(caller, shopId, id!!, of(ReturnRequest::class.java), true)
            "ORDER_REJECT_RETURN" -> processing.rejectReturn(caller, shopId, id!!, of(RejectReturnRequest::class.java), true)
            else -> throw ApiException.badRequest("UNKNOWN_CHANGE", "order-service does not run ${req.kind}")
        }
    }
}

/** A rejection needs its reason (API conventions §3: the reason travels in the decision). */
internal fun requireReason(reason: String?): String {
    val r = reason?.trim()
    if (r.isNullOrEmpty()) throw ApiException.badRequest("VALIDATION_FAILED", "reason: required to reject")
    return r
}
