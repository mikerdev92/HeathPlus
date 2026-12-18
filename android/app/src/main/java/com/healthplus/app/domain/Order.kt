package com.healthplus.app.domain

/** Where an order stands; one tab each on the Orders page. */
/** Order flow: Not processed → Paid order → Accepted → Progressing; Request holds cancel / return requests. */
enum class OrderStatus { NOT_PROCESSED, PAID, ACCEPTED, PROGRESSING, REQUEST }

/** Extra badges shown next to an order's status. */
enum class OrderBadge { EXCEPTION, URGENT, OVERDUE, CASH_ON_DELIVERY, FIRST_ORDER, CANCEL_REQUEST, RETURN_REQUEST }

/**
 * One order. Times are "yyyy-MM-dd HH:mm"; [acceptedAt] is null until the shop accepts it. [reason] is the
 * customer's note or, for a request, why they asked. [price] is the total: [salesPrice] plus [deliveryFee].
 */
data class Order(
    val id: Long,
    val number: String,
    val status: OrderStatus,
    val createdAt: String,
    val acceptedAt: String?,
    val price: Double,
    val deliveryRequestAt: String,
    val reason: String?,
    val badges: List<OrderBadge>,
    val items: List<OrderItem>,
    val history: List<OrderEvent>,
    /** Who receives the delivery. */
    val contactName: String,
    val contactPhone: String,
    /** A second phone number, if any. */
    val contactPhone2: String?,
    val address: String,
    val country: String? = null,
    val province: String? = null,
    val city: String? = null,
    val district: String? = null,
    /** Special building: building, unit, floor, room or how to get in. */
    val building: String?,
    /** The shop's own note about the delivery (not shown to the customer). */
    val adminInfo: String?,
    /** Extra wishes of the customer (gift wrap, invoice …). */
    val additionalInfo: String?,
    /** Who placed the order (may differ from the contact person). */
    val clientName: String,
    val payment: OrderPayment,
    val deliveryMethod: DeliveryMethod,
    /** When the delivery arrived; null until then. */
    val arrivedAt: String?,
    val deliveryFee: Double,
    /** Order processing: when the document was last printed and how often; packed (by whom, null = owner); shipment; refunds. */
    val printedAt: String? = null,
    val printCount: Int = 0,
    val packedAt: String? = null,
    val packedBy: String? = null,
    val shipmentNo: String? = null,
    val refundedAmount: Double = 0.0,
    /** The assigned deliverer; null = none yet. */
    val delivererId: Long? = null,
    val delivererName: String? = null,
    /** What delivering it cost the shop (Total shipping cost); null until delivered. */
    val shippingCost: Double? = null,
    val pending: Boolean = false,
) {
    /** The products' price, before the delivery fee. */
    val salesPrice: Double get() = items.sumOf { it.price }
}

/** Delivery fee: express is free from ¥99, same-day costs ¥15, store pickup is free. */
fun deliveryFee(method: DeliveryMethod, salesPrice: Double): Double = when (method) {
    DeliveryMethod.EXPRESS -> if (salesPrice >= 99.0) 0.0 else 8.0
    DeliveryMethod.SAME_DAY -> 15.0
    DeliveryMethod.PICKUP -> 0.0
}

/** What Edit delivery info changes. Optional fields are null or blank when empty. */
data class DeliveryInfo(
    val name: String,
    val address: String,
    val building: String?,
    val phone: String,
    val phone2: String?,
    val adminInfo: String?,
    val country: String? = null,
    val province: String? = null,
    val city: String? = null,
    val district: String? = null,
)

enum class PaymentMethod { WECHAT, ALIPAY, CARD, CASH_ON_DELIVERY }

data class OrderPayment(val method: PaymentMethod, val paid: Boolean)

enum class DeliveryMethod { EXPRESS, SAME_DAY, PICKUP }

/** A step in an order's history, oldest first. [note] is e.g. the reason of a request. */
data class OrderEvent(val type: OrderEventType, val at: String, val note: String? = null)

enum class OrderEventType {
    CREATED, PAID, ACCEPTED, AWAITING_SERVICE, REQUESTED, MESSAGE, DELIVERY_CHANGED, ORDER_EDITED, DELIVERY_INFO_EDITED, PRODUCTS_EDITED,
    ARRIVED, CANCELED, PRINTED, PACKED, SHIPMENT, RETURNED, DELIVERER, RETURN_REQUESTED, RETURN_REJECTED, RETURN_WITHDRAWN,
}

/** One product line of an order: the product, its inventory ID, the amount ordered and the price of one. */
data class OrderItem(
    val product: ShopProduct,
    val inventoryId: String,
    val quantity: Int,
    val unitPrice: Double,
    /** Sold at a preferential (discounted) price. */
    val preferential: Boolean = false,
    /** Taken back after delivery. */
    val returnedQuantity: Int = 0,
) {
    val name: String get() = product.name
    val price: Double get() = unitPrice * quantity
    /** A bundle: a pack of several of one product ("… × 6"). */
    val bundled: Boolean get() = BUNDLE.containsMatchIn(product.name)

    private companion object {
        val BUNDLE = Regex(" × \\d+$")
    }
}

/** When orders were created, for the Paid order filter. */
enum class OrderPeriod(val days: Int?) { ALL(null), TODAY(0), DAYS_3(2), DAYS_7(6), DAYS_30(29) }

/** Paid order filter: creation period, a product (name or number), and preferential / bundled products only. */
data class OrderFilter(
    val period: OrderPeriod = OrderPeriod.ALL,
    val product: String = "",
    val preferentialOnly: Boolean = false,
    val bundledOnly: Boolean = false,
) {
    val active: Boolean get() = period != OrderPeriod.ALL || product.isNotBlank() || preferentialOnly || bundledOnly
}

/** Delivery stages on Service of an Order: accepted, on the way, arrived. Other orders have none. */
enum class DeliveryStage { WAITING, PROGRESSING, COMPLETED }

val Order.deliveryStage: DeliveryStage?
    get() = when {
        status == OrderStatus.ACCEPTED -> DeliveryStage.WAITING
        status == OrderStatus.PROGRESSING && arrivedAt == null -> DeliveryStage.PROGRESSING
        status == OrderStatus.PROGRESSING -> DeliveryStage.COMPLETED
        else -> null
    }

/** Sort orders on the Orders page. */
enum class OrderSort { CREATED, UPDATED, ARRIVAL }

/** [notProcessed]: the shop's not processed orders, whatever the search. */
data class OrderPage(val page: Page<Order>, val counts: Map<OrderStatus, Int>, val notProcessed: Int = 0)

/**
 * Orders page notice. A shop that leaves orders unaccepted longer than [processHours] is stopped by the platform
 * ([running] false, since [stoppedAt], with [stoppedWithOrders] overdue then); it returns to operations itself once
 * no order is overdue. [dueSoon]: orders that become overdue within 2 hours. [suspended]: the platform suspended
 * the shop, which only the platform can lift.
 */
data class ShopOperation(
    val running: Boolean,
    val stoppedAt: String?,
    val stoppedWithOrders: Int,
    val overdueOrders: Int,
    val dueSoon: Int,
    val processHours: Int,
    val suspended: Boolean,
)
