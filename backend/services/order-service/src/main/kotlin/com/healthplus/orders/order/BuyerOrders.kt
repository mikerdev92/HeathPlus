package com.healthplus.orders.order

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.kit.Caller
import com.healthplus.kit.Queries
import com.healthplus.kit.SortBy
import com.healthplus.kit.Where
import com.healthplus.kit.containsAny
import com.healthplus.kit.pageRequest
import com.healthplus.kit.toResult
import com.healthplus.orders.clients.StockLine
import com.healthplus.orders.domain.DeliveryMethod
import com.healthplus.orders.domain.Feedback
import com.healthplus.orders.domain.FeedbackRepository
import com.healthplus.orders.domain.FeedbackSource
import com.healthplus.orders.domain.FeedbackStatus
import com.healthplus.orders.domain.HistoryReason
import com.healthplus.orders.domain.Order
import com.healthplus.orders.domain.OrderBadge
import com.healthplus.orders.domain.OrderEvent
import com.healthplus.orders.domain.OrderEventType
import com.healthplus.orders.domain.OrderItem
import com.healthplus.orders.domain.OrderRepository
import com.healthplus.orders.domain.OrderStatus
import com.healthplus.orders.domain.PaymentMethod
import com.healthplus.orders.domain.ProductKind
import com.healthplus.orders.domain.ReturnRequestRepository
import com.healthplus.orders.domain.ReturnRequestStatus
import com.healthplus.orders.domain.ScoreReason
import com.healthplus.orders.support.Auditor
import com.healthplus.orders.support.Effects
import com.healthplus.orders.support.Shops
import com.healthplus.orders.support.Stock
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ThreadLocalRandom
import javax.persistence.criteria.CriteriaBuilder
import javax.persistence.criteria.Predicate
import javax.persistence.criteria.Root
import javax.validation.constraints.Max
import javax.validation.constraints.Min
import javax.validation.constraints.NotBlank
import javax.validation.constraints.Size

// ---- Views and requests (the Android app's My orders pages) ----

data class BuyerOrderItemView(
    val productId: Long?, val name: String, val kind: ProductKind, val quantity: Int, val unitPrice: BigDecimal, val price: BigDecimal,
    /** The order line (for a return request) and how many of it went back already. */
    val itemId: Long? = null, val returnedQuantity: Int = 0,
)

data class BuyerOrderEventView(val type: OrderEventType, val at: Instant, val note: String?)

data class BuyerOrderView(
    val id: Long,
    val number: String,
    val shopId: Long,
    val shopName: String,
    val tab: BuyerTab,
    val status: OrderStatus,
    val createdAt: Instant,
    val paid: Boolean,
    val paymentMethod: PaymentMethod,
    val deliveryMethod: DeliveryMethod,
    val deliveryRequestAt: Instant,
    val acceptedAt: Instant?,
    val arrivedAt: Instant?,
    val canceledAt: Instant?,
    val reviewedAt: Instant?,
    val contactName: String,
    val contactPhone: String,
    val address: String,
    val country: String = "China",
    val province: String? = null,
    val city: String? = null,
    val district: String? = null,
    val building: String?,
    val note: String?,
    val salesPrice: BigDecimal,
    val deliveryFee: BigDecimal,
    val total: BigDecimal,
    val itemCount: Int,
    val items: List<BuyerOrderItemView>,
    val canPay: Boolean,
    val canCancel: Boolean,
    val canConfirm: Boolean,
    val canReview: Boolean,
    /** Only in the detail view. */
    val history: List<BuyerOrderEventView>?,
    /** Detail view: a return can be asked for now (delivered, within 7 days, nothing waiting). */
    val canRequestReturn: Boolean = false,
    /** Detail view: the latest return request and what the shop decided. */
    val returnRequest: ReturnRequestView? = null,
    /** Refunded after delivery. */
    val refundedAmount: BigDecimal = BigDecimal.ZERO,
)

data class BuyerOrderPageView(val page: PageResult<BuyerOrderView>, val counts: Map<String, Long>)

/** The buyer's My orders tabs. */
enum class BuyerTab { ALL, TO_PAY, TO_SHIP, TO_RECEIVE, TO_REVIEW, COMPLETED, CANCELED }

data class PayRequest(val method: PaymentMethod? = null)

data class BuyerCancelRequest(@field:Size(max = 500) val reason: String? = null)

data class ReviewRequest(
    @field:Min(1) @field:Max(5) val rating: Int = 5,
    @field:Min(1) @field:Max(5) val explainScore: Int = 5,
    @field:Min(1) @field:Max(5) val priceScore: Int = 5,
    @field:Min(1) @field:Max(5) val deliveryScore: Int = 5,
    @field:NotBlank @field:Size(max = 2000) val content: String,
)

// ---- Placing orders (store-service's checkout checks the cart and stock, then sends the orders here) ----

data class PlaceLine(
    val productId: Long, val variantId: Long?, val productNo: String, val productName: String, val kind: ProductKind,
    val inventoryId: String, val quantity: Int, val unitPrice: BigDecimal,
)

data class PlaceGroup(val shopId: Long, val shopName: String, val lines: List<PlaceLine>)

data class PlaceAddress(
    val name: String, val phone: String, val address: String, val country: String, val province: String?, val city: String?,
    val district: String?, val building: String?,
)

data class PlaceOrdersRequest(
    val buyerUserId: Long,
    val buyerRoles: String,
    val buyerName: String,
    val address: PlaceAddress,
    val deliveryMethod: DeliveryMethod,
    val paymentMethod: PaymentMethod,
    val note: String?,
    val groups: List<PlaceGroup>,
)

/**
 * The shopper's side of orders: My orders (tabs and counts), online payment, cancel before the shop accepts, confirm
 * receipt, one review per order, and return requests. Orders are placed by shops-service's checkout ([place]).
 */
@Service
class BuyerOrderService(
    private val orders: OrderRepository,
    private val orderService: OrderService,
    private val feedbackRows: FeedbackRepository,
    private val returnRequests: ReturnRequestService,
    private val returnRows: ReturnRequestRepository,
    private val stock: Stock,
    private val effects: Effects,
    private val shops: Shops,
    private val queries: Queries,
    private val audit: Auditor,
    private val clock: Clock,
) {
    /** One order per shop; stock leaves each shop at once (all lines or none: a later failure undoes the moves). */
    @Transactional
    fun place(req: PlaceOrdersRequest): List<BuyerOrderView> {
        val caller = Caller(req.buyerUserId, req.buyerRoles.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet())
        val userId = req.buyerUserId
        val now = Instant.now(clock)
        val a = req.address
        return req.groups.map { g ->
            val sales = g.lines.fold(BigDecimal.ZERO) { acc, l -> acc + l.unitPrice.times(l.quantity) }
            val firstOrder = queries.count(Order::class.java) { r, _, cb ->
                listOf(cb.equal(r.get<Long>("shopId"), g.shopId), cb.equal(r.get<Long>("buyerUserId"), userId))
            } == 0L
            val o = Order(
                shopId = g.shopId, orderNo = newOrderNo(), status = OrderStatus.NOT_PROCESSED,
                clientName = req.buyerName.take(100), contactName = a.name, contactPhone = a.phone,
                address = a.address, country = a.country, province = a.province, city = a.city, district = a.district,
                building = a.building, additionalInfo = req.note?.trim()?.ifEmpty { null },
                paymentMethod = req.paymentMethod, paid = false, deliveryMethod = req.deliveryMethod, salesPrice = sales,
                deliveryFee = OrderService.deliveryFee(req.deliveryMethod, sales), itemCount = g.lines.sumOf { it.quantity },
                createdAt = now, updatedAt = now, deliveryRequestAt = now.plus(deliveryWindow(req.deliveryMethod)),
            )
            o.badgeSet = buildSet {
                if (req.paymentMethod == PaymentMethod.CASH_ON_DELIVERY) add(OrderBadge.CASH_ON_DELIVERY)
                if (firstOrder) add(OrderBadge.FIRST_ORDER)
            }
            o.buyerUserId = userId
            g.lines.forEach { l -> o.items += OrderItem(l.productId, l.productNo, l.productName.take(200), l.kind, l.inventoryId, l.quantity, l.unitPrice) }
            stock.move(
                "order:${o.orderNo}:place", g.shopId, HistoryReason.REQUEST, "Order ${o.orderNo}",
                g.lines.map { StockLine(it.productId, it.variantId, -it.quantity, it.quantity) },
            )
            o.events += OrderEvent(OrderEventType.CREATED, null, now)
            val saved = orders.save(o)
            audit.record(caller, "STORE_ORDER_PLACE", "Order", saved.id, g.shopId, "${saved.orderNo} total=${saved.total}")
            saved.buyerView(g.shopName, withHistory = false)
        }
    }

    @Transactional(readOnly = true)
    fun orders(caller: Caller, tab: BuyerTab, q: String?, page: Int, size: Int): BuyerOrderPageView {
        val userId = caller.requireUser()
        val where: Where<Order> = { r, _, cb ->
            listOfNotNull(cb.equal(r.get<Long>("buyerUserId"), userId), q?.takeIf { it.isNotBlank() }?.let { cb.containsAny(r, it, "orderNo") }) +
                tabPredicates(tab, r, cb)
        }
        val result = queries.page(Order::class.java, where, listOf(SortBy("createdAt", false), SortBy("id", false)), pageRequest(page, size))
        val withItems = if (result.content.isEmpty()) emptyMap() else orders.findWithItems(result.content.map { it.id!! }).associateBy { it.id }
        val names = shops.names(result.content.map { it.shopId }.toSet())
        return BuyerOrderPageView(result.toResult { (withItems[it.id] ?: it).buyerView(names[it.shopId].orEmpty(), withHistory = false) }, counts(userId))
    }

    /** The My orders tab counts (also shown on the store's Me page). */
    @Transactional(readOnly = true)
    fun counts(userId: Long): Map<String, Long> =
        BuyerTab.values().filter { it != BuyerTab.ALL }.associate { tab ->
            tab.name to queries.count(Order::class.java) { r, _, cb -> listOf(cb.equal(r.get<Long>("buyerUserId"), userId)) + tabPredicates(tab, r, cb) }
        }

    @Transactional(readOnly = true)
    fun order(caller: Caller, id: Long): BuyerOrderView {
        val o = mine(caller, id)
        return o.buyerView(shops.name(o.shopId), withHistory = true)
    }

    /** Online payment (simulated: the app has no payment provider yet), only for unpaid online orders. */
    @Transactional
    fun pay(caller: Caller, id: Long, req: PayRequest): BuyerOrderView = change(caller, id, "STORE_ORDER_PAY") { o, now ->
        if (tabOf(o) != BuyerTab.TO_PAY) conflict("This order does not wait for payment")
        req.method?.takeIf { it != PaymentMethod.CASH_ON_DELIVERY }?.let { o.paymentMethod = it }
        o.paid = true
        o.status = OrderStatus.PAID
        o.events += OrderEvent(OrderEventType.PAID, null, now)
    }

    /** Cancel before the shop accepts: stock goes back, a paid order is refunded. */
    @Transactional
    fun cancel(caller: Caller, id: Long, reason: String?): BuyerOrderView {
        val o = mine(caller, id)
        if (!canCancel(o)) conflict("The shop has already accepted this order; contact the shop to cancel it")
        val note = listOfNotNull("Canceled by the buyer", reason?.trim()?.ifEmpty { null }).joinToString(": ")
        orderService.cancel(caller, o.shopId, id, note)
        if (o.paid) o.events += OrderEvent(OrderEventType.MESSAGE, "Payment refunded to the buyer", Instant.now(clock))
        return o.buyerView(shops.name(o.shopId), withHistory = true)
    }

    /** Ask the shop to take products back; the shop approves (and refunds) or rejects. */
    @Transactional
    fun requestReturn(caller: Caller, id: Long, req: BuyerReturnRequest): BuyerOrderView {
        returnRequests.request(caller, id, req)
        val o = mine(caller, id)
        return o.buyerView(shops.name(o.shopId), withHistory = true)
    }

    @Transactional
    fun withdrawReturn(caller: Caller, id: Long): BuyerOrderView {
        returnRequests.withdraw(caller, id)
        val o = mine(caller, id)
        return o.buyerView(shops.name(o.shopId), withHistory = true)
    }

    /** Confirm receipt of a delivered order (the shop's delivery completes). */
    @Transactional
    fun confirmReceipt(caller: Caller, id: Long): BuyerOrderView {
        val o = mine(caller, id)
        if (tabOf(o) != BuyerTab.TO_RECEIVE) conflict("Only orders on their way can be confirmed")
        orderService.arrive(caller, o.shopId, id)
        return o.buyerView(shops.name(o.shopId), withHistory = true)
    }

    /** One review per order: each product in it gets the review in the shop's Product feedback (after moderation). */
    @Transactional
    fun review(caller: Caller, id: Long, req: ReviewRequest): BuyerOrderView = change(caller, id, "STORE_ORDER_REVIEW") { o, now ->
        if (tabOf(o) != BuyerTab.TO_REVIEW) conflict("Only received orders that are not reviewed yet can be reviewed")
        o.items.forEach { item ->
            feedbackRows.save(
                Feedback(
                    shopId = o.shopId, source = FeedbackSource.PRODUCT, productId = item.productId, productNo = item.productNo,
                    productName = item.productName, kind = item.kind, orderNo = o.orderNo, userName = o.clientName, rating = req.rating,
                    explainScore = req.explainScore, priceScore = req.priceScore, deliveryScore = req.deliveryScore,
                    content = req.content.trim(), paidPrice = item.unitPrice.times(item.quantity), status = FeedbackStatus.UNDER_REVIEW, createdAt = now,
                ),
            )
        }
        o.reviewedAt = now
        effects.score(o, ScoreReason.REVIEW, now)
    }

    // ---- helpers ----

    private fun tabPredicates(tab: BuyerTab, r: Root<Order>, cb: CriteriaBuilder): List<Predicate> {
        val status = r.get<OrderStatus>("status")
        val arrived = r.get<Instant>("arrivedAt")
        val reviewed = r.get<Instant>("reviewedAt")
        val unpaidOnline = cb.and(cb.equal(status, OrderStatus.NOT_PROCESSED), cb.isFalse(r.get<Boolean>("paid")), cb.notEqual(r.get<PaymentMethod>("paymentMethod"), PaymentMethod.CASH_ON_DELIVERY))
        return when (tab) {
            BuyerTab.ALL -> emptyList()
            BuyerTab.TO_PAY -> listOf(unpaidOnline)
            BuyerTab.TO_SHIP -> listOf(status.`in`(OrderStatus.NOT_PROCESSED, OrderStatus.PAID, OrderStatus.ACCEPTED, OrderStatus.REQUEST), cb.not(unpaidOnline))
            BuyerTab.TO_RECEIVE -> listOf(cb.equal(status, OrderStatus.PROGRESSING), cb.isNull(arrived))
            BuyerTab.TO_REVIEW -> listOf(cb.notEqual(status, OrderStatus.CANCELED), cb.isNotNull(arrived), cb.isNull(reviewed))
            BuyerTab.COMPLETED -> listOf(cb.notEqual(status, OrderStatus.CANCELED), cb.isNotNull(arrived), cb.isNotNull(reviewed))
            BuyerTab.CANCELED -> listOf(cb.equal(status, OrderStatus.CANCELED))
        }
    }

    private fun tabOf(o: Order): BuyerTab = when {
        o.status == OrderStatus.CANCELED -> BuyerTab.CANCELED
        o.arrivedAt != null -> if (o.reviewedAt == null) BuyerTab.TO_REVIEW else BuyerTab.COMPLETED
        o.status == OrderStatus.PROGRESSING -> BuyerTab.TO_RECEIVE
        o.status == OrderStatus.NOT_PROCESSED && !o.paid && o.paymentMethod != PaymentMethod.CASH_ON_DELIVERY -> BuyerTab.TO_PAY
        else -> BuyerTab.TO_SHIP
    }

    private fun canCancel(o: Order) = o.status in setOf(OrderStatus.NOT_PROCESSED, OrderStatus.PAID) && o.acceptedAt == null

    private fun Order.buyerView(shopName: String, withHistory: Boolean): BuyerOrderView {
        val tab = tabOf(this)
        val request = if (withHistory) returnRows.findFirstByOrderIdOrderByCreatedAtDescIdDesc(id!!) else null
        return BuyerOrderView(
            id!!, orderNo, shopId, shopName, tab, status, createdAt, paid, paymentMethod, deliveryMethod, deliveryRequestAt, acceptedAt,
            arrivedAt, canceledAt, reviewedAt, contactName, contactPhone, address, country, province, city, district, building, additionalInfo, salesPrice, deliveryFee, total, itemCount,
            items.map { BuyerOrderItemView(it.productId, it.productName, it.kind, it.quantity, it.unitPrice, it.unitPrice.times(it.quantity), it.id, it.returnedQuantity) },
            canPay = tab == BuyerTab.TO_PAY, canCancel = canCancel(this), canConfirm = tab == BuyerTab.TO_RECEIVE, canReview = tab == BuyerTab.TO_REVIEW,
            history = if (withHistory) events.map { BuyerOrderEventView(it.type, it.createdAt, it.note) } else null,
            canRequestReturn = withHistory && returnRequests.canRequest(this, Instant.now(clock)) && request?.status != ReturnRequestStatus.PENDING,
            returnRequest = request?.view(),
            refundedAmount = refundedAmount,
        )
    }

    private fun change(caller: Caller, id: Long, action: String, block: (Order, Instant) -> Unit): BuyerOrderView {
        val o = mine(caller, id)
        val now = Instant.now(clock)
        block(o, now)
        o.updatedAt = now
        audit.record(caller, action, "Order", id, o.shopId, o.status.name)
        return o.buyerView(shops.name(o.shopId), withHistory = true)
    }

    private fun mine(caller: Caller, id: Long): Order {
        val userId = caller.requireUser()
        return orders.findById(id).orElse(null)?.takeIf { it.buyerUserId == userId } ?: throw ApiException.notFound("Order")
    }

    private fun newOrderNo(): String = "W" + Instant.now(clock).toEpochMilli() + ThreadLocalRandom.current().nextInt(100, 1000)

    private fun deliveryWindow(method: DeliveryMethod): Duration = when (method) {
        DeliveryMethod.SAME_DAY -> Duration.ofHours(6)
        DeliveryMethod.EXPRESS -> Duration.ofDays(2)
        DeliveryMethod.PICKUP -> Duration.ofDays(1)
    }

    private fun conflict(message: String): Nothing = throw ApiException.conflict("INVALID_ORDER_STATE", message)
}

private fun BigDecimal.times(n: Int): BigDecimal = multiply(BigDecimal(n))
