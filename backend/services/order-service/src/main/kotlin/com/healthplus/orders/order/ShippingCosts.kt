package com.healthplus.orders.order

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.orders.domain.DeliveryMethod
import com.healthplus.orders.domain.Order
import com.healthplus.orders.domain.OrderRepository
import com.healthplus.orders.domain.OrderStatus
import com.healthplus.orders.support.Auditor
import com.healthplus.kit.Caller
import org.springframework.data.jpa.domain.Specification
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.validation.constraints.DecimalMax
import javax.validation.constraints.DecimalMin
import javax.validation.constraints.Digits
import javax.validation.constraints.NotNull

data class ShippingCostRequest(@field:NotNull @field:DecimalMin("0.00") @field:DecimalMax("9999.99") @field:Digits(integer = 4, fraction = 2) val cost: BigDecimal?)

/** One delivered order: what the customer paid for delivery and what it cost the shop. [estimated]: from the settings, not entered. */
data class ShippingCostOrderView(
    val id: Long, val orderNo: String, val arrivedAt: Instant, val deliveryMethod: DeliveryMethod, val region: String?, val deliverer: String?,
    val charged: BigDecimal, val cost: BigDecimal, val estimated: Boolean,
)

data class ShippingCostMethodView(val method: DeliveryMethod, val orders: Int, val charged: BigDecimal, val cost: BigDecimal)

data class ShippingCostsView(
    val orders: Int, val charged: BigDecimal, val cost: BigDecimal, val balance: BigDecimal, val averageCost: BigDecimal,
    val methods: List<ShippingCostMethodView>, val page: PageResult<ShippingCostOrderView>,
)

/**
 * Total shipping cost: each delivered order's delivery cost to the shop — set when it is delivered from the
 * delivery company fee in the settings (the region's own fee first), and editable — against the delivery fees
 * customers paid.
 */
@Service
class ShippingCosts(
    private val orders: OrderRepository,
    private val shops: com.healthplus.orders.support.Shops,
    private val audit: Auditor,
) {
    /**
     * The cost the shop's delivery settings ([settings], from shops-service) give for [o]: store pickup costs nothing;
     * same-day uses the paid option's company fee.
     */
    fun estimate(o: Order, settings: com.healthplus.orders.clients.OrderSettings): BigDecimal {
        if (o.deliveryMethod == DeliveryMethod.PICKUP) return BigDecimal.ZERO
        val paid = o.deliveryMethod == DeliveryMethod.SAME_DAY
        val region = o.region?.let { place -> settings.regions.firstOrNull { r -> !r.noDelivery && place in r.places } }
        val fromRegion = region?.let { if (paid) it.paidCompany else it.normalCompany }
        val fromShop = if (paid) settings.paidCompany else settings.normalCompany
        return (fromRegion ?: fromShop ?: BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
    }

    @Transactional(readOnly = true)
    fun list(shopId: Long, from: LocalDate, to: LocalDate, zone: ZoneId, q: String?, page: Int, size: Int): ShippingCostsView {
        if (to.isBefore(from)) throw ApiException.badRequest("END_BEFORE_START", "to must not be before from")
        if (from.plusDays(366).isBefore(to)) throw ApiException.badRequest("TOO_LONG", "At most one year at a time")
        val start = from.atStartOfDay(zone).toInstant()
        val end = to.plusDays(1).atStartOfDay(zone).toInstant()
        val text = q?.trim().orEmpty()
        val delivered = orders.findAll(Specification<Order> { r, _, cb ->
            cb.and(cb.equal(r.get<Long>("shopId"), shopId), cb.notEqual(r.get<OrderStatus>("status"), OrderStatus.CANCELED),
                cb.greaterThanOrEqualTo(r.get("arrivedAt"), start), cb.lessThan(r.get("arrivedAt"), end))
        }).filter { text.isEmpty() || it.orderNo.contains(text, true) || (it.delivererName?.contains(text, true) ?: false) || (it.region?.contains(text, true) ?: false) }
            .sortedByDescending { it.arrivedAt }
        val settings = if (delivered.any { it.shippingCost == null }) shops.settings(shopId) else com.healthplus.orders.clients.OrderSettings()
        val rows = delivered.map { o ->
            ShippingCostOrderView(o.id!!, o.orderNo, o.arrivedAt!!, o.deliveryMethod, o.region, o.delivererName, o.deliveryFee,
                o.shippingCost ?: estimate(o, settings), !o.shippingCostEntered)
        }
        val charged = rows.fold(BigDecimal.ZERO) { a, r -> a + r.charged }
        val cost = rows.fold(BigDecimal.ZERO) { a, r -> a + r.cost }
        val methods = rows.groupBy { it.deliveryMethod }.map { (m, l) ->
            ShippingCostMethodView(m, l.size, l.fold(BigDecimal.ZERO) { a, r -> a + r.charged }, l.fold(BigDecimal.ZERO) { a, r -> a + r.cost })
        }.sortedBy { it.method.ordinal }
        val p = page.coerceAtLeast(1)
        val s = size.coerceIn(1, 100)
        val slice = rows.drop((p - 1) * s).take(s)
        return ShippingCostsView(
            rows.size, charged, cost, charged - cost,
            if (rows.isEmpty()) BigDecimal.ZERO.setScale(2) else cost.divide(BigDecimal(rows.size), 2, RoundingMode.HALF_UP),
            methods, PageResult(slice, rows.size.toLong(), p, s),
        )
    }

    /** Enter what delivering a delivered order really cost. */
    @Transactional
    fun setCost(caller: Caller, shopId: Long, id: Long, cost: BigDecimal): ShippingCostOrderView {
        val o = orders.findByIdAndShopId(id, shopId) ?: throw ApiException.notFound("Order")
        if (o.arrivedAt == null || o.status == OrderStatus.CANCELED) throw ApiException.conflict("NOT_DELIVERED", "Only delivered orders have a shipping cost")
        o.shippingCost = cost.setScale(2, RoundingMode.HALF_UP)
        o.shippingCostEntered = true
        audit.record(caller, "SHIPPING_COST", "Order", id, shopId, o.shippingCost!!.toPlainString())
        return ShippingCostOrderView(o.id!!, o.orderNo, o.arrivedAt!!, o.deliveryMethod, o.region, o.delivererName, o.deliveryFee, o.shippingCost!!, false)
    }
}
