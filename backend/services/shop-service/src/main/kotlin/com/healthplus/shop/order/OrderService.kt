package com.healthplus.shop.order

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.common.validation.Patterns
import com.healthplus.shop.domain.DeliveryMethod
import com.healthplus.shop.domain.HistoryReason
import com.healthplus.shop.domain.Order
import com.healthplus.shop.domain.OrderBadge
import com.healthplus.shop.domain.OrderEvent
import com.healthplus.shop.domain.OrderEventType
import com.healthplus.shop.domain.OrderItem
import com.healthplus.shop.domain.OrderRepository
import com.healthplus.shop.domain.OrderStatus
import com.healthplus.shop.domain.PaymentMethod
import com.healthplus.shop.domain.ProductKind
import com.healthplus.shop.domain.ProductRepository
import com.healthplus.shop.product.ListingService
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import com.healthplus.shop.support.Queries
import com.healthplus.shop.support.SortBy
import com.healthplus.shop.support.Where
import com.healthplus.shop.support.containsAny
import com.healthplus.shop.support.likePattern
import com.healthplus.shop.support.pageRequest
import com.healthplus.shop.support.toResult
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.persistence.criteria.Predicate
import javax.validation.Valid
import javax.validation.constraints.DecimalMin
import javax.validation.constraints.Digits
import javax.validation.constraints.Min
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Pattern
import javax.validation.constraints.Size

// ---- Views (android domain/Order.kt) ----

data class OrderItemView(
    val id: Long, val productId: Long?, val productNo: String, val name: String, val kind: ProductKind, val inventoryId: String,
    val quantity: Int, val unitPrice: BigDecimal, val price: BigDecimal, val preferential: Boolean,
)

data class OrderEventView(val type: OrderEventType, val at: Instant, val note: String?)

data class OrderView(
    val id: Long,
    val shopId: Long,
    val number: String,
    val status: OrderStatus,
    val badges: List<OrderBadge>,
    val createdAt: Instant,
    val updatedAt: Instant,
    val acceptedAt: Instant?,
    val deliveryRequestAt: Instant,
    val arrivedAt: Instant?,
    val canceledAt: Instant?,
    val reason: String?,
    val clientName: String,
    val contactName: String,
    val contactPhone: String,
    val contactPhone2: String?,
    val address: String,
    val building: String?,
    val adminInfo: String?,
    val additionalInfo: String?,
    val paymentMethod: PaymentMethod,
    val paid: Boolean,
    val deliveryMethod: DeliveryMethod,
    val salesPrice: BigDecimal,
    val deliveryFee: BigDecimal,
    val price: BigDecimal,
    val itemCount: Int,
    val items: List<OrderItemView>,
    /** Only in the detail view. */
    val history: List<OrderEventView>?,
)

data class OrderPageView(val page: PageResult<OrderView>, val counts: Map<String, Long>, val notProcessed: Long)

data class NeighboursView(val previous: Long?, val next: Long?)

enum class OrderSort { CREATED, UPDATED, ARRIVAL }

/** Paid order filter: creation period (days back from today; null = all time), product, preferential / bundled. */
enum class OrderPeriod(val days: Long?) { ALL(null), TODAY(0), DAYS_3(2), DAYS_7(6), DAYS_30(29) }

enum class DeliveryStage { WAITING, PROGRESSING, COMPLETED }

data class OrderQuery(
    val status: OrderStatus? = null,
    val q: String? = null,
    val sort: OrderSort = OrderSort.CREATED,
    val ascending: Boolean = false,
    val period: OrderPeriod = OrderPeriod.ALL,
    val product: String? = null,
    val preferentialOnly: Boolean = false,
    val bundledOnly: Boolean = false,
    val shopId: Long? = null,
    val from: Instant? = null,
    val to: Instant? = null,
)

// ---- Requests ----

data class OrderEditRequest(@field:Size(max = 500) val additionalInfo: String? = null, @field:NotNull val deliveryMethod: DeliveryMethod?)

data class DeliveryInfoRequest(
    @field:NotBlank @field:Size(max = 100) val name: String,
    @field:NotBlank @field:Size(max = 300) val address: String,
    @field:Size(max = 200) val building: String? = null,
    @field:NotBlank @field:Pattern(regexp = Patterns.MOBILE, message = "must be 11 digits starting with 199 or 197") val phone: String,
    @field:Pattern(regexp = "^$|" + Patterns.MOBILE, message = "must be 11 digits starting with 199 or 197") val phone2: String? = null,
    @field:Size(max = 500) val adminInfo: String? = null,
)

data class ProductsEditRequest(
    /** New unit prices and amounts by inventory id. */
    val prices: Map<String, BigDecimal> = emptyMap(),
    val amounts: Map<String, Int> = emptyMap(),
    @field:NotNull val deliveryMethod: DeliveryMethod?,
    @field:NotNull @field:DecimalMin("0.00") @field:Digits(integer = 8, fraction = 2) val deliveryFee: BigDecimal?,
    val exception: Boolean = false,
    @field:NotBlank @field:Size(max = 500) val reason: String,
)

data class DeliveryTimeRequest(@field:NotNull val at: Instant?)

data class DeliveryFeeRequest(
    @field:Size(min = 1, max = 200) val ids: List<Long>,
    @field:NotNull @field:DecimalMin("0.00") @field:Digits(integer = 8, fraction = 2) val fee: BigDecimal?,
)

data class CancelRequest(@field:Size(max = 500) val reason: String? = null)

@Service
class OrderService(
    private val orders: OrderRepository,
    private val products: ProductRepository,
    private val listings: ListingService,
    private val queries: Queries,
    private val audit: Auditor,
    private val score: com.healthplus.shop.score.ScoreService,
    private val clock: Clock,
) {
    /** One tab of the Orders page plus the count of every tab (CANCELED orders are not in the app's tabs). */
    @Transactional(readOnly = true)
    fun page(query: OrderQuery, zone: ZoneId, page: Int, size: Int): OrderPageView {
        val searched: Where<Order> = { r, cq, cb ->
            val p = mutableListOf<Predicate>()
            query.shopId?.let { p += cb.equal(r.get<Long>("shopId"), it) }
            query.q?.takeIf { it.isNotBlank() }?.let { p += cb.containsAny(r, it, "orderNo", "clientName", "contactName") }
            query.from?.let { p += cb.greaterThanOrEqualTo(r.get("createdAt"), it) }
            query.to?.let { p += cb.lessThan(r.get("createdAt"), it) }
            p
        }
        val filtered: Where<Order> = { r, cq, cb ->
            val p = searched(r, cq, cb).toMutableList()
            query.period.days?.let { d ->
                val start = ZonedDateTime.now(clock.withZone(zone)).toLocalDate().minusDays(d).atStartOfDay(zone).toInstant()
                p += cb.greaterThanOrEqualTo(r.get("createdAt"), start)
            }
            if (query.preferentialOnly) p += cb.isTrue(r.get("hasPreferential"))
            if (query.bundledOnly) p += cb.isTrue(r.get("hasBundle"))
            query.product?.takeIf { it.isNotBlank() }?.let { text ->
                // EXISTS (an item whose name or number matches): one indexed probe per order, no join fan-out.
                val sub = cq.subquery(Long::class.javaObjectType)
                val so = sub.from(Order::class.java)
                val item = so.join<Order, OrderItem>("items")
                sub.select(so.get("id")).where(
                    cb.equal(so.get<Long>("id"), r.get<Long>("id")),
                    cb.or(cb.like(cb.lower(item.get("productName")), likePattern(text), '\\'), cb.like(cb.lower(item.get("productNo")), likePattern(text), '\\')),
                )
                p += cb.exists(sub)
            }
            p
        }
        val tab: Where<Order> = { r, cq, cb ->
            filtered(r, cq, cb) + if (query.status == null) cb.notEqual(r.get<OrderStatus>("status"), OrderStatus.CANCELED)
            else cb.equal(r.get<OrderStatus>("status"), query.status)
        }
        val sort = when (query.sort) {
            OrderSort.CREATED -> listOf(SortBy("createdAt", query.ascending))
            OrderSort.UPDATED -> listOf(SortBy("updatedAt", query.ascending))
            OrderSort.ARRIVAL -> listOf(SortBy("arrivedAt", query.ascending, fallback = "deliveryRequestAt"))
        } + SortBy("id", query.ascending)
        val result = queries.page(Order::class.java, tab, sort, pageRequest(page, size))
        val withItems = if (result.content.isEmpty()) emptyMap() else orders.findWithItems(result.content.map { it.id!! }).associateBy { it.id }
        val counts = queries.countBy(Order::class.java, "status", searched)
        val notProcessed = query.shopId?.let { id ->
            queries.count(Order::class.java) { r, cq, cb -> listOf(cb.equal(r.get<Long>("shopId"), id), cb.equal(r.get<OrderStatus>("status"), OrderStatus.NOT_PROCESSED)) }
        } ?: (counts[OrderStatus.NOT_PROCESSED.name] ?: 0L)
        return OrderPageView(
            result.toResult { (withItems[it.id] ?: it).view(withHistory = false) },
            OrderStatus.values().associate { it.name to (counts[it.name] ?: 0L) },
            notProcessed,
        )
    }

    @Transactional(readOnly = true)
    fun detail(shopId: Long?, id: Long): OrderView = order(shopId, id).view(withHistory = true)

    /** Previous / Next on the order page: the orders around [id] in its tab, newest first, same search. */
    @Transactional(readOnly = true)
    fun neighbours(shopId: Long, id: Long, q: String?): NeighboursView {
        val o = order(shopId, id)
        fun near(newer: Boolean): Long? {
            val where: Where<Order> = { r, cq, cb ->
                listOfNotNull(
                    cb.equal(r.get<Long>("shopId"), shopId),
                    cb.equal(r.get<OrderStatus>("status"), o.status),
                    q?.takeIf { it.isNotBlank() }?.let { cb.containsAny(r, it, "orderNo", "clientName", "contactName") },
                    if (newer) cb.or(cb.greaterThan(r.get("createdAt"), o.createdAt), cb.and(cb.equal(r.get<Instant>("createdAt"), o.createdAt), cb.greaterThan(r.get("id"), id)))
                    else cb.or(cb.lessThan(r.get("createdAt"), o.createdAt), cb.and(cb.equal(r.get<Instant>("createdAt"), o.createdAt), cb.lessThan(r.get("id"), id))),
                )
            }
            val sort = listOf(SortBy("createdAt", newer), SortBy("id", newer))
            return queries.page(Order::class.java, where, sort, pageRequest(1, 1)).content.firstOrNull()?.id
        }
        return NeighboursView(previous = near(newer = true), next = near(newer = false))
    }

    /** Service of an Order: orders in a delivery stage. */
    @Transactional(readOnly = true)
    fun deliveries(shopId: Long, stage: DeliveryStage, q: String?, sort: OrderSort, ascending: Boolean, onlyPaid: Boolean, page: Int, size: Int): PageResult<OrderView> {
        val where: Where<Order> = { r, cq, cb ->
            val p = mutableListOf<Predicate>(cb.equal(r.get<Long>("shopId"), shopId))
            when (stage) {
                DeliveryStage.WAITING -> p += cb.equal(r.get<OrderStatus>("status"), OrderStatus.ACCEPTED)
                DeliveryStage.PROGRESSING -> { p += cb.equal(r.get<OrderStatus>("status"), OrderStatus.PROGRESSING); p += cb.isNull(r.get<Instant>("arrivedAt")) }
                DeliveryStage.COMPLETED -> { p += cb.equal(r.get<OrderStatus>("status"), OrderStatus.PROGRESSING); p += cb.isNotNull(r.get<Instant>("arrivedAt")) }
            }
            q?.takeIf { it.isNotBlank() }?.let { p += cb.containsAny(r, it, "orderNo") }
            if (onlyPaid) p += cb.greaterThan(r.get("deliveryFee"), BigDecimal.ZERO)
            p
        }
        val order = when (sort) {
            OrderSort.CREATED -> SortBy("createdAt", ascending)
            OrderSort.UPDATED -> SortBy("updatedAt", ascending)
            OrderSort.ARRIVAL -> SortBy("arrivedAt", ascending, fallback = "deliveryRequestAt")
        }
        val result = queries.page(Order::class.java, where, listOf(order, SortBy("id", ascending)), pageRequest(page, size))
        val withItems = if (result.content.isEmpty()) emptyMap() else orders.findWithItems(result.content.map { it.id!! }).associateBy { it.id }
        return result.toResult { (withItems[it.id] ?: it).view(withHistory = false) }
    }

    // ---- Changes. Each writes the order's history in the same transaction. ----

    @Transactional
    fun accept(caller: Caller, shopId: Long, id: Long): OrderView = change(caller, shopId, id, "ORDER_ACCEPT") { o, now ->
        if (o.status !in setOf(OrderStatus.NOT_PROCESSED, OrderStatus.PAID)) conflict("Only new or paid orders can be accepted")
        o.status = OrderStatus.ACCEPTED
        o.acceptedAt = now
        o.events += OrderEvent(OrderEventType.ACCEPTED, null, now)
    }

    /** Awaiting Service: accepted (if not yet) and on to Progressing. */
    @Transactional
    fun awaitService(caller: Caller, shopId: Long, id: Long): OrderView = change(caller, shopId, id, "ORDER_AWAIT_SERVICE") { o, now ->
        if (o.status == OrderStatus.CANCELED || o.status == OrderStatus.PROGRESSING) conflict("The order cannot be moved to Progressing")
        if (o.acceptedAt == null) {
            o.acceptedAt = now
            o.events += OrderEvent(OrderEventType.ACCEPTED, null, now)
        }
        o.status = OrderStatus.PROGRESSING
        o.badgeSet = o.badgeSet - OrderBadge.URGENT
        o.events += OrderEvent(OrderEventType.AWAITING_SERVICE, null, now)
    }

    /** Delivery completed: arrived, and cash on delivery is now paid. */
    @Transactional
    fun arrive(caller: Caller, shopId: Long, id: Long): OrderView = change(caller, shopId, id, "ORDER_ARRIVED") { o, now ->
        if (o.status != OrderStatus.PROGRESSING || o.arrivedAt != null) conflict("Only orders being delivered can be completed")
        o.arrivedAt = now
        o.paid = true
        o.events += OrderEvent(OrderEventType.ARRIVED, null, now)
        score.record(o, com.healthplus.shop.domain.ScoreReason.ORDER, now)
    }

    /** Cancel: the order leaves the lists and its products go back into stock (inventory history: Cancel). */
    @Transactional
    fun cancel(caller: Caller, shopId: Long, id: Long, reason: String?): OrderView = change(caller, shopId, id, "ORDER_CANCEL") { o, now ->
        if (o.status == OrderStatus.CANCELED) conflict("The order is already canceled")
        if (o.arrivedAt != null) conflict("A delivered order cannot be canceled; use a return instead")
        // Cancelling an accepted order costs the shop score; an unaccepted one does not.
        if (o.acceptedAt != null) score.record(o, com.healthplus.shop.domain.ScoreReason.CANCEL, now)
        o.status = OrderStatus.CANCELED
        o.canceledAt = now
        o.events += OrderEvent(OrderEventType.CANCELED, reason?.trim()?.ifEmpty { null }, now)
        restock(o)
    }

    @Transactional
    fun edit(caller: Caller, shopId: Long, id: Long, req: OrderEditRequest): OrderView = change(caller, shopId, id, "ORDER_EDIT") { o, now ->
        editable(o)
        o.additionalInfo = req.additionalInfo?.trim()?.ifEmpty { null }
        o.deliveryMethod = req.deliveryMethod!!
        o.deliveryFee = deliveryFee(o.deliveryMethod, o.salesPrice)
        o.events += OrderEvent(OrderEventType.ORDER_EDITED, null, now)
    }

    @Transactional
    fun editDelivery(caller: Caller, shopId: Long, id: Long, req: DeliveryInfoRequest): OrderView = change(caller, shopId, id, "ORDER_DELIVERY_INFO") { o, now ->
        editable(o)
        o.contactName = req.name.trim()
        o.address = req.address.trim()
        o.building = req.building?.trim()?.ifEmpty { null }
        o.contactPhone = req.phone
        o.contactPhone2 = req.phone2?.ifEmpty { null }
        o.adminInfo = req.adminInfo?.trim()?.ifEmpty { null }
        o.events += OrderEvent(OrderEventType.DELIVERY_INFO_EDITED, null, now)
    }

    /** Edit Order Product: unit prices, amounts (by inventory id), delivery method and fee, exception flag. */
    @Transactional
    fun editProducts(caller: Caller, shopId: Long, id: Long, req: ProductsEditRequest): OrderView = change(caller, shopId, id, "ORDER_PRODUCTS") { o, now ->
        editable(o)
        val known = o.items.map { it.inventoryId }.toSet()
        (req.prices.keys + req.amounts.keys).firstOrNull { it !in known }?.let {
            throw ApiException.badRequest("UNKNOWN_ITEM", "Inventory ID $it is not part of this order")
        }
        // Map values are checked here: Kotlin does not emit type-use annotations for Bean Validation.
        req.prices.entries.firstOrNull { it.value.signum() < 0 || it.value.scale() > 2 }?.let {
            throw ApiException.badRequest("VALIDATION_FAILED", "prices.${it.key}: must be at least 0 with at most 2 decimals")
        }
        req.amounts.entries.firstOrNull { it.value < 1 }?.let {
            throw ApiException.badRequest("VALIDATION_FAILED", "amounts.${it.key}: must be at least 1")
        }
        o.items.forEach { item ->
            req.prices[item.inventoryId]?.let { item.unitPrice = it }
            req.amounts[item.inventoryId]?.let { item.quantity = it }
        }
        o.salesPrice = o.items.fold(BigDecimal.ZERO) { acc, i -> acc + i.unitPrice * BigDecimal(i.quantity) }
        o.itemCount = o.items.sumOf { it.quantity }
        o.deliveryMethod = req.deliveryMethod!!
        o.deliveryFee = req.deliveryFee!!
        o.badgeSet = if (req.exception) o.badgeSet + OrderBadge.EXCEPTION else o.badgeSet - OrderBadge.EXCEPTION
        o.events += OrderEvent(OrderEventType.PRODUCTS_EDITED, req.reason.trim(), now)
    }

    @Transactional
    fun editDeliveryTime(caller: Caller, shopId: Long, id: Long, at: Instant): OrderView = change(caller, shopId, id, "ORDER_DELIVERY_TIME") { o, now ->
        editable(o)
        o.deliveryRequestAt = at
        o.events += OrderEvent(OrderEventType.DELIVERY_CHANGED, at.toString(), now)
    }

    /** The same delivery fee for several orders (Service of an Order). All or nothing. */
    @Transactional
    fun editDeliveryFees(caller: Caller, shopId: Long, ids: List<Long>, fee: BigDecimal): List<OrderView> {
        val now = Instant.now(clock)
        return ids.distinct().map { id ->
            val o = order(shopId, id)
            editable(o)
            o.deliveryFee = fee
            o.updatedAt = now
            o.events += OrderEvent(OrderEventType.ORDER_EDITED, "Delivery fee ¥$fee", now)
            audit.record(caller, "ORDER_DELIVERY_FEE", "Order", id, shopId, "fee=$fee")
            o.view(withHistory = false)
        }
    }

    // ---- helpers ----

    fun order(shopId: Long?, id: Long): Order =
        (if (shopId == null) orders.findById(id).orElse(null) else orders.findByIdAndShopId(id, shopId)) ?: throw ApiException.notFound("Order")

    private fun change(caller: Caller, shopId: Long, id: Long, action: String, block: (Order, Instant) -> Unit): OrderView {
        val o = order(shopId, id)
        val now = Instant.now(clock)
        block(o, now)
        o.updatedAt = now
        audit.record(caller, action, "Order", id, shopId, o.status.name)
        return o.view(withHistory = true)
    }

    private fun editable(o: Order) {
        if (o.status == OrderStatus.CANCELED) conflict("A canceled order cannot be changed")
        if (o.arrivedAt != null) conflict("A delivered order cannot be changed")
    }

    private fun restock(o: Order) {
        val ids = o.items.mapNotNull { it.productId }.distinct()
        if (ids.isEmpty()) return
        val byId = products.findAllById(ids).associateBy { it.id }
        o.items.forEach { item ->
            val p = byId[item.productId] ?: return@forEach
            if (p.listingStatus == null) return@forEach
            listings.changeStock(p, (p.stock ?: 0) + item.quantity, HistoryReason.CANCEL, "Order ${o.orderNo} canceled")
        }
    }

    private fun conflict(message: String): Nothing = throw ApiException.conflict("INVALID_ORDER_STATE", message)

    companion object {
        /** Express is free from ¥99, same-day costs ¥15, pickup is free (android domain/Order.kt deliveryFee). */
        fun deliveryFee(method: DeliveryMethod, salesPrice: BigDecimal): BigDecimal = when (method) {
            DeliveryMethod.EXPRESS -> if (salesPrice >= BigDecimal(99)) BigDecimal.ZERO else BigDecimal("8.00")
            DeliveryMethod.SAME_DAY -> BigDecimal("15.00")
            DeliveryMethod.PICKUP -> BigDecimal.ZERO
        }
    }
}

fun Order.view(withHistory: Boolean) = OrderView(
    id!!, shopId, orderNo, status, badgeSet.sortedBy { it.ordinal }, createdAt, updatedAt, acceptedAt, deliveryRequestAt, arrivedAt,
    canceledAt, reason, clientName, contactName, contactPhone, contactPhone2, address, building, adminInfo, additionalInfo,
    paymentMethod, paid, deliveryMethod, salesPrice, deliveryFee, total, itemCount,
    items.map { OrderItemView(it.id!!, it.productId, it.productNo, it.productName, it.kind, it.inventoryId, it.quantity, it.unitPrice, it.unitPrice * BigDecimal(it.quantity), it.preferential) },
    if (withHistory) events.map { OrderEventView(it.type, it.createdAt, it.note) } else null,
)
