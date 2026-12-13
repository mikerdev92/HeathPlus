package com.healthplus.app.data.order

import com.healthplus.app.domain.Order
import com.healthplus.app.data.shop.ShopRepository
import com.healthplus.app.domain.DeliveryInfo
import com.healthplus.app.domain.DeliveryMethod
import com.healthplus.app.domain.DeliveryStage
import com.healthplus.app.domain.deliveryStage
import com.healthplus.app.domain.ListingStatus
import com.healthplus.app.domain.deliveryFee
import com.healthplus.app.domain.OrderBadge
import com.healthplus.app.domain.OrderFilter
import com.healthplus.app.domain.OrderPayment
import com.healthplus.app.domain.OrderSort
import com.healthplus.app.domain.PaymentMethod
import com.healthplus.app.domain.OrderEvent
import com.healthplus.app.domain.OrderEventType
import com.healthplus.app.domain.OrderItem
import com.healthplus.app.domain.OrderPage
import com.healthplus.app.domain.OrderStatus
import com.healthplus.app.domain.Page
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil
import kotlin.math.max

/** The shop's orders: in-memory example data until the order API exists. */
@Singleton
class OrderRepository @Inject constructor() {
    private val orders = ORDERS.toMutableList()
    private val _changes = MutableStateFlow(0)
    /** Bumped when an order changes (cancelled, awaiting service): lists reload. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    /**
     * Orders with [status] whose number contains [query], [pageSize] a page; and the count of each tab. Sorted by
     * [sort] ([ascending] or not) and narrowed by [filter].
     */
    fun orders(
        status: OrderStatus, query: String, page: Int, pageSize: Int = PAGE_SIZE,
        sort: OrderSort = OrderSort.CREATED, ascending: Boolean = false, filter: OrderFilter = OrderFilter(),
    ): OrderPage {
        val q = query.trim()
        val matching = orders.filter { q.isEmpty() || it.number.contains(q, ignoreCase = true) }
        val counts = OrderStatus.entries.associateWith { s -> matching.count { it.status == s } }
        // Creation period: from the start of today, or of n days before it.
        val from = filter.period.days?.let { d ->
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(System.currentTimeMillis() - d * 86_400_000L))
        }
        val product = filter.product.trim()
        val filtered = matching.filter { o ->
            o.status == status &&
                (from == null || o.createdAt >= from) &&
                (product.isEmpty() || o.items.any { it.name.contains(product, ignoreCase = true) || it.product.number.contains(product, ignoreCase = true) }) &&
                (!filter.preferentialOnly || o.items.any { it.preferential }) &&
                (!filter.bundledOnly || o.items.any { it.bundled })
        }
        val sorted = sortOrders(filtered, sort, ascending)
        val totalPages = max(1, ceil(sorted.size / pageSize.toDouble()).toInt())
        val p = page.coerceIn(1, totalPages)
        val items = sorted.drop((p - 1) * pageSize).take(pageSize)
        return OrderPage(Page(items, p, totalPages, sorted.size), counts, orders.count { it.status == OrderStatus.NOT_PROCESSED })
    }

    fun order(id: Long): Order? = orders.firstOrNull { it.id == id }

    /**
     * Service of an Order: the orders in delivery [stage] whose number contains [query], sorted by [sort]
     * ([ascending] or not); [onlyPaid] keeps those with a delivery fee.
     */
    fun deliveries(stage: DeliveryStage, query: String, sort: OrderSort, ascending: Boolean, onlyPaid: Boolean): List<Order> {
        val q = query.trim()
        return sortOrders(orders.filter { o ->
            o.deliveryStage == stage && (q.isEmpty() || o.number.contains(q, ignoreCase = true)) && (!onlyPaid || o.deliveryFee > 0.0)
        }, sort, ascending)
    }

    /** Edit delivery fee (from Service of an Order): the total follows. */
    fun editDeliveryFee(id: Long, fee: Double) = editDeliveryFees(listOf(id), fee)

    /** The same delivery fee for several orders at once (each total follows; each history gets the edit). */
    fun editDeliveryFees(ids: Collection<Long>, fee: Double) {
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        var changed = false
        ids.forEach { id ->
            val i = orders.indexOfFirst { it.id == id }
            if (i < 0) return@forEach
            val o = orders[i]
            orders[i] = o.copy(deliveryFee = fee, price = o.salesPrice + fee, history = o.history + OrderEvent(OrderEventType.ORDER_EDITED, now))
            changed = true
        }
        if (changed) _changes.value++
    }

    /** The orders before and after [id] in its tab's list (same [query]), for Previous / Next. */
    fun neighbours(id: Long, query: String): Pair<Long?, Long?> {
        val o = order(id) ?: return null to null
        val q = query.trim()
        val list = orders.filter { it.status == o.status && (q.isEmpty() || it.number.contains(q, ignoreCase = true)) }
        val i = list.indexOfFirst { it.id == id }
        return list.getOrNull(i - 1)?.id to list.getOrNull(i + 1)?.id
    }

    /** Cancel order: it leaves the order lists. */
    fun cancel(id: Long) {
        orders.removeAll { it.id == id }
        _changes.value++
    }

    /** Awaiting Service: the order is accepted (if not yet) and moves to Progressing. */
    fun awaitService(id: Long) {
        val i = orders.indexOfFirst { it.id == id }
        if (i < 0) return
        val o = orders[i]
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        val events = o.history.toMutableList()
        if (o.acceptedAt == null) events += OrderEvent(OrderEventType.ACCEPTED, now)
        events += OrderEvent(OrderEventType.AWAITING_SERVICE, now)
        orders[i] = o.copy(
            status = OrderStatus.PROGRESSING,
            acceptedAt = o.acceptedAt ?: now,
            badges = o.badges - OrderBadge.URGENT,
            history = events,
        )
        _changes.value++
    }

    /** Order edit: the additional info and the delivery method. */
    fun editOrder(id: Long, additionalInfo: String?, method: DeliveryMethod) = update(id, OrderEventType.ORDER_EDITED) {
        // A new delivery method can change the delivery fee, and so the total.
        val fee = deliveryFee(method, it.salesPrice)
        it.copy(additionalInfo = additionalInfo?.takeIf(String::isNotBlank), deliveryMethod = method, deliveryFee = fee, price = it.salesPrice + fee)
    }

    /** Edit delivery info: contact, address, special building, two phones and the admin's note (blank = none). */
    fun editDelivery(id: Long, info: DeliveryInfo) = update(id, OrderEventType.DELIVERY_INFO_EDITED) {
        it.copy(
            contactName = info.name, address = info.address, building = info.building?.takeIf(String::isNotBlank),
            contactPhone = info.phone, contactPhone2 = info.phone2?.takeIf(String::isNotBlank),
            adminInfo = info.adminInfo?.takeIf(String::isNotBlank),
        )
    }

    /**
     * Edit Order Product: new unit [prices] and [amounts] (by inventory ID), the delivery [method] and [deliveryFee], whether the order
     * is in an exception state, and why. The total follows; the reason goes into the history.
     */
    fun editProducts(
        id: Long, prices: Map<String, Double>, amounts: Map<String, Int>, method: DeliveryMethod, deliveryFee: Double,
        exception: Boolean, reason: String,
    ) {
        val i = orders.indexOfFirst { it.id == id }
        if (i < 0) return
        val o = orders[i]
        val items = o.items.map { item ->
            item.copy(unitPrice = prices[item.inventoryId] ?: item.unitPrice, quantity = amounts[item.inventoryId] ?: item.quantity)
        }
        val badges = if (exception) listOf(OrderBadge.EXCEPTION) + (o.badges - OrderBadge.EXCEPTION) else o.badges - OrderBadge.EXCEPTION
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        val sales = items.sumOf { it.price }
        orders[i] = o.copy(
            items = items, deliveryMethod = method, deliveryFee = deliveryFee, price = sales + deliveryFee, badges = badges,
            history = o.history + OrderEvent(OrderEventType.PRODUCTS_EDITED, now, reason),
        )
        _changes.value++
    }

    /** Delivery time edit: the new requested delivery time ("yyyy-MM-dd HH:mm"). */
    fun editDeliveryTime(id: Long, at: String) {
        val i = orders.indexOfFirst { it.id == id }
        if (i < 0) return
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        val o = orders[i]
        orders[i] = o.copy(deliveryRequestAt = at, history = o.history + OrderEvent(OrderEventType.DELIVERY_CHANGED, now, at))
        _changes.value++
    }

    /** Times are "yyyy-MM-dd HH:mm", so text order is time order. */
    private fun sortOrders(list: List<Order>, sort: OrderSort, ascending: Boolean): List<Order> = when (sort) {
        OrderSort.CREATED -> list.sortedBy { it.createdAt }
        // Updated: the latest step in the order's history.
        OrderSort.UPDATED -> list.sortedBy { o -> o.history.maxOfOrNull { it.at } ?: o.createdAt }
        OrderSort.ARRIVAL -> list.sortedBy { it.arrivedAt ?: it.deliveryRequestAt }
    }.let { if (ascending) it else it.asReversed() }

    private fun update(id: Long, event: OrderEventType, change: (Order) -> Order) {
        val i = orders.indexOfFirst { it.id == id }
        if (i < 0) return
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        val changed = change(orders[i])
        orders[i] = changed.copy(history = changed.history + OrderEvent(event, now))
        _changes.value++
    }

    companion object {
        const val PAGE_SIZE = 50

        private val NAMES = listOf("Li Wei", "Zhang Min", "Wang Fang", "Chen Jie", "Liu Yang", "Zhao Lei", "Huang Li", "Zhou Ning", "Wu Hao", "Sun Yue")
        private val ADDRESSES = listOf(
            "Room 1203, Building 5, 88 Jianguo Road, Chaoyang District, Beijing",
            "12 Nanjing West Road, Jing'an District, Shanghai",
            "Unit 402, 7 Tianhe North Road, Tianhe District, Guangzhou",
            "3F, 56 Keyuan Road, Nanshan District, Shenzhen",
            "21 Wensan Road, Xihu District, Hangzhou",
            "Apartment 9B, 101 Renmin South Road, Wuhou District, Chengdu",
        )
        private val BUILDINGS = listOf(null, "Office building: leave it at the reception desk.", "Gate code 1203#, north entrance.",
            null, "Hospital ward 3, nurses' station.", "No lift: 6th floor.", null)
        private val ADDITIONAL = listOf(null, "Gift wrapping, please.", "Need an invoice for my company.", null,
            "Fragile: please handle with care.", null, "Please use a plain box.")

        /** Products that can be ordered: approved listings on sale with a price. */
        private val PRODUCTS = ShopRepository.LISTINGS.filter { it.status == ListingStatus.SELLING && it.price != null }

        private val NOTES = listOf(
            "Please leave it at the front desk.", "Call before delivery.", null, "Deliver after 6 pm.", null,
            "Need the receipt in the box.", null, null,
        )
        private val MESSAGES = listOf(
            "Can you deliver it earlier?", "Please add a receipt.", "Is the product in stock?",
            "I will not be home until 7 pm.", "Please call me when you arrive.",
        )
        private val REQUEST_REASONS = listOf(
            "Ordered the wrong size.", "Package arrived damaged.", "Changed my mind.", "Delivery is too late.",
            "Received a different product.",
        )

        /** 160 example orders over the last ten days, newest first. */
        private val ORDERS: List<Order> = (0 until 160).map { i ->
            val items = (0 until 1 + i % 3).map { k ->
                val l = PRODUCTS[(i * 37 + k * 11) % PRODUCTS.size]
                val listPrice = l.price!!.filter { it.isDigit() || it == '.' }.toDouble()
                // Some lines are sold at a preferential price (10% off).
                val preferential = (i + k) % 4 == 0
                OrderItem(l.product, l.inventoryId, 1 + (i + k) % 3,
                    if (preferential) Math.round(listPrice * 90) / 100.0 else listPrice, preferential)
            }
            val status = when (i % 9) {
                0, 1, 2 -> OrderStatus.NOT_PROCESSED
                3 -> OrderStatus.PAID
                4 -> OrderStatus.ACCEPTED
                5, 6 -> OrderStatus.PROGRESSING
                else -> OrderStatus.REQUEST
            }
            val minutesAgo = 17 + i * 89
            val created = time(minutesAgo)
            // Paid orders are paid but not accepted yet.
            val accepted = if (status == OrderStatus.NOT_PROCESSED || status == OrderStatus.PAID) null else time(minutesAgo - 12 - i % 25)
            val deliveryBy = time(minutesAgo - 60 * (24 + i % 3 * 24))
            val badges = buildList {
                if (status == OrderStatus.NOT_PROCESSED && i % 4 == 0) add(OrderBadge.URGENT)
                if (status != OrderStatus.REQUEST && minutesAgo > 60 * 72 && i % 5 == 1) add(OrderBadge.OVERDUE)
                if (i % 6 == 2) add(OrderBadge.CASH_ON_DELIVERY)
                if (i % 11 == 3) add(OrderBadge.FIRST_ORDER)
                if (status == OrderStatus.REQUEST) add(if (i % 2 == 0) OrderBadge.CANCEL_REQUEST else OrderBadge.RETURN_REQUEST)
            }
            val history = buildList {
                add(OrderEvent(OrderEventType.CREATED, created))
                if (status != OrderStatus.NOT_PROCESSED) add(OrderEvent(OrderEventType.PAID, time(minutesAgo - 3)))
                if (accepted != null) add(OrderEvent(OrderEventType.ACCEPTED, accepted))
                if (status == OrderStatus.PROGRESSING) add(OrderEvent(OrderEventType.AWAITING_SERVICE, time(minutesAgo - 60)))
                // Some orders have a long history: customer messages and delivery time changes.
                if (i % 3 == 0) {
                    (1..(2 + i % 5)).forEach { k ->
                        add(if (k % 2 == 1) OrderEvent(OrderEventType.MESSAGE, time(minutesAgo - 20 * k), MESSAGES[(i + k) % MESSAGES.size])
                        else OrderEvent(OrderEventType.DELIVERY_CHANGED, time(minutesAgo - 20 * k), deliveryBy))
                    }
                }
                if (status == OrderStatus.REQUEST) {
                    add(OrderEvent(OrderEventType.REQUESTED, time(minutesAgo - 180), REQUEST_REASONS[i % REQUEST_REASONS.size]))
                }
            }.sortedBy { it.at }
            val cod = OrderBadge.CASH_ON_DELIVERY in badges
            val payMethod = if (cod) PaymentMethod.CASH_ON_DELIVERY else PaymentMethod.entries[i % 3]
            val contact = NAMES[i % NAMES.size]
            val method = DeliveryMethod.entries[i % 5 % 3]
            val sales = items.sumOf { it.price }
            val fee = deliveryFee(method, sales)
            Order(
                id = i + 1L,
                number = "HP" + (20261214000L - i * 37).toString().takeLast(11),
                status = status,
                createdAt = created,
                acceptedAt = accepted,
                price = sales + fee,
                deliveryRequestAt = deliveryBy,
                reason = if (status == OrderStatus.REQUEST) REQUEST_REASONS[i % REQUEST_REASONS.size] else NOTES[i % NOTES.size],
                badges = badges,
                items = items,
                history = history,
                contactName = contact,
                contactPhone = "1" + (3 + i % 7) + "%09d".format((i * 7_654_321L + 23_456_789L) % 1_000_000_000L),
                contactPhone2 = if (i % 5 == 2) "1" + (5 + i % 4) + "%09d".format((i * 3_141_593L + 98_765_432L) % 1_000_000_000L) else null,
                address = ADDRESSES[i % ADDRESSES.size],
                building = BUILDINGS[i % BUILDINGS.size],
                adminInfo = if (i % 6 == 4) "Regular customer: double-check the address." else null,
                additionalInfo = ADDITIONAL[i % ADDITIONAL.size],
                // Sometimes the order is placed for someone else.
                clientName = if (i % 4 == 1) NAMES[(i + 3) % NAMES.size] else contact,
                payment = OrderPayment(payMethod, paid = !cod && status != OrderStatus.NOT_PROCESSED),
                deliveryMethod = method,
                // Requests (return, exchange …) come after the delivery arrived.
                // Returned requests arrived; so did older progressing orders (Service of an Order → Completed).
                arrivedAt = when {
                    status == OrderStatus.REQUEST -> time(minutesAgo - 150)
                    status == OrderStatus.PROGRESSING && i % 9 == 6 && minutesAgo > 60 * 30 -> time(minutesAgo - 60 * 24)
                    else -> null
                },
                deliveryFee = fee,
            )
        }

        /** "yyyy-MM-dd HH:mm", [minutesAgo] before 2026-12-14 14:00 (negative = later). */
        private fun time(minutesAgo: Int): String {
            val base = 14 * 24 * 60 + 14 * 60 // minutes since 2026-12-00 00:00
            var t = base - minutesAgo
            var month = 12
            var day = Math.floorDiv(t, 24 * 60)
            t = Math.floorMod(t, 24 * 60)
            if (day < 1) { month = 11; day += 30 }
            if (day > 31) { month = 1; day -= 31 }
            val year = if (month == 1) 2027 else 2026
            return "%04d-%02d-%02d %02d:%02d".format(year, month, day, t / 60, t % 60)
        }
    }
}
