package com.healthplus.app.domain

/** Analytical statistics → Analyze summary: the period choices of the Sale status card. */
enum class SummaryRange { TODAY, YESTERDAY, THIS_WEEK, THIS_MONTH, LAST_7_DAYS, LAST_30_DAYS }

/** How the Products sales count is grouped: one point per day or per week (single-day periods go by hour). */
enum class CountUnit { BY_DAY, BY_WEEK }

/** One round (period) of the sales count: its first and last day and the count per point. */
data class CountRound(val start: String, val end: String, val values: List<Double>)

/** Products → Data analyze → Sales count: x labels (of the current round), the current and the previous round. */
data class SalesCount(val range: SummaryRange, val unit: CountUnit, val labels: List<String>, val current: CountRound,
                      val previous: CountRound)

/** Products → Product list: one product's figures for a period. [salesAmount] is in ¥. */
data class ProductStat(val listing: Listing, val visitors: Int, val salesCount: Int, val salesAmount: Double, val orders: Int)

/** One row of a product's history: a day ("yyyy-MM-dd") or, for Today / Yesterday, an hour ("HH:00"). */
data class ProductHistoryPoint(val label: String, val visitors: Int, val salesCount: Int, val salesAmount: Double, val orders: Int)

/**
 * One round of Analyze / Earning: first and last day, number of days, orders, sale price and delivery fee totals,
 * and the sale price, delivery fee and order count per chart point.
 */
data class EarningRound(val start: String, val end: String, val days: Int, val orders: Int, val salePrice: Double,
                        val deliveryFee: Double, val saleValues: List<Double>, val feeValues: List<Double>,
                        val orderValues: List<Double>) {
    val turnover: Double get() = salePrice + deliveryFee

    // Orders page figures (example split of [orders]): cancelled ~7%, still in progress ~5%, the rest completed;
    // one client per ~1.5 orders; ~1.6 products sold per order.
    val cancelled: Int get() = orders * 7 / 100
    val completed: Int get() = orders - cancelled - orders * 5 / 100
    val clients: Int get() = if (orders == 0) 0 else orders * 2 / 3 + 1
    val saleCount: Int get() = orders * 8 / 5
}

/**
 * Which figure the chart draws: Earning has Sale price / Delivery fee; Orders has Order (count) / Circulating fluid
 * (turnover: sale price + delivery fee).
 */
enum class EarningMetric(val money: Boolean) {
    SALE_PRICE(true), DELIVERY_FEE(true), ORDERS(false), TURNOVER(true);

    fun values(r: EarningRound): List<Double> = when (this) {
        SALE_PRICE -> r.saleValues
        DELIVERY_FEE -> r.feeValues
        ORDERS -> r.orderValues
        TURNOVER -> r.saleValues.zip(r.feeValues) { a, b -> a + b }
    }

    fun total(r: EarningRound): Double = when (this) {
        SALE_PRICE -> r.salePrice
        DELIVERY_FEE -> r.deliveryFee
        ORDERS -> r.orders.toDouble()
        TURNOVER -> r.turnover
    }
}

/** Analyze / Earning in one currency: x labels (of the current round), the current and the previous round. */
data class Earnings(val range: SummaryRange, val unit: CountUnit, val currency: SaleCurrency, val labels: List<String>,
                    val current: EarningRound, val previous: EarningRound)

/** Analyze / Earning → Earning list: one day ("yyyy-MM-dd") in one currency. */
data class EarningDay(val date: String, val currency: SaleCurrency, val salePrice: Double, val completedOrders: Int,
                      val deliveryFee: Double)

/** Analyze / Orders → Order list: where an order stands (the Filter also has "Total" for all). */
enum class StatsOrderStatus { SUBMITTED, ACCEPTED, WAITING, DELIVERING, COMPLETED, CANCELED }

/** One ordered product line. */
data class StatsOrderItem(val name: String, val quantity: Int)

/** Analyze / Orders → Order list: one order. [time] is "yyyy-MM-dd HH:mm"; amounts are in [currency]. */
data class StatsOrder(val number: String, val time: String, val status: StatsOrderStatus, val client: String, val phone: String,
                      val items: List<StatsOrderItem>, val salePrice: Double, val deliveryFee: Double, val currency: SaleCurrency)

/**
 * Analyze / Search count: a search word, its rank (1 = searched most), its count in the recent 30 days and its
 * count last week.
 */
data class SearchWord(val rank: Int, val word: String, val count: Int, val lastWeek: Int)

/**
 * Analyze / Clients → Client list: one client's figures for a period. [salePrice] is in [currency]; times are
 * "yyyy-MM-dd HH:mm", [lastOrder] is "yyyy-MM-dd".
 */
data class StatsClient(val name: String, val username: String, val currency: SaleCurrency, val orders: Int, val salePrice: Double,
                       val lastVisit: String, val lastOrder: String, val region: String, val address: String)

/** Analyze / Visitors: which visitors the chart counts. */
enum class VisitorNetwork { FIXED, MOBILE }

/** Analyze / Deliverers: who a deliverer works for. */
enum class DelivererAffiliation { SHOP, SF_EXPRESS, JD_LOGISTICS, DADA, MEITUAN }

/** Analyze / Deliverers: delivery states the Status select filters by. */
enum class DeliveryState { IN_PROGRESS, COMPLETED, CANCELED }

/** One deliverer's deliveries in a period, by state. [onTime] counts the completed ones delivered on time. */
data class StatsDeliverer(val id: Int, val name: String, val phone: String, val affiliation: DelivererAffiliation,
                          val inProgress: Int, val completed: Int, val canceled: Int, val onTime: Int) {
    val total: Int get() = inProgress + completed + canceled
    fun count(state: DeliveryState?): Int = when (state) {
        null -> total
        DeliveryState.IN_PROGRESS -> inProgress
        DeliveryState.COMPLETED -> completed
        DeliveryState.CANCELED -> canceled
    }
}

/**
 * Analyze / Deliverers → Deliverer list: one deliverer's deliveries on one day ("yyyy-MM-dd"). [paid] / [free] count
 * the deliveries with and without a delivery fee; [acceptedFee] is the fee taken from clients and [outputFee] what
 * was paid out for the deliveries (¥). [status]: in progress while any delivery is on the road, canceled when all
 * were, otherwise completed.
 */
data class DeliveryRecord(val deliverer: StatsDeliverer, val date: String, val status: DeliveryState, val paid: Int, val free: Int,
                          val acceptedFee: Double, val outputFee: Double, val canceled: Int = 0)

/** Analyze / Region → list: deliveries to one region position on one day ("yyyy-MM-dd"). */
data class RegionRecord(val region: String, val date: String, val count: Int)

/** Analyze / Employee → Warehouse inspection: one reviewer's reviews, the stock they reviewed and its product types. */
data class InspectionStat(val name: String, val reviews: Int, val inventory: Int, val products: Int, val kinds: Set<ProductKind>)

/** Analyze / Employee → Product looking: one warehouse worker's picks. [usedSeconds] is the time all picks took. */
data class LookingStat(val name: String, val success: Int, val fail: Int, val workMinutes: Int, val refunds: Int, val usedSeconds: Int) {
    val total: Int get() = success + fail
    val failedRate: Double get() = if (total == 0) 0.0 else fail * 100.0 / total
}

/** Analyze / Employee → Product checking: one reviewer's package checks. */
data class CheckingStat(val name: String, val packages: Int, val success: Int, val fail: Int) {
    val total: Int get() = success + fail
    val failedRate: Double get() = if (total == 0) 0.0 else fail * 100.0 / total
}

/** Currencies a shop is paid in; each has its own orders and amounts. */
enum class SaleCurrency(val symbol: String) { USD("$"), RMB("¥") }

/** Order outcomes shown under the chart. */
enum class SaleOrderKind { SUBMITTED, COMPLETED, REJECTED }

/** One currency's orders of one kind in the period. */
data class SaleTotal(val orders: Int, val products: Int, val amount: Double)

/**
 * Sale status for [range]: x labels, the sales amount per label for each currency, and the totals per order kind
 * and currency.
 */
data class SaleStatus(
    val range: SummaryRange,
    val labels: List<String>,
    val amounts: Map<SaleCurrency, List<Double>>,
    val totals: Map<SaleOrderKind, Map<SaleCurrency, SaleTotal>>,
)

/** The shop's current credit: creditworthiness out of [CreditInfo.MAX_LEVEL] and the score (0–100). */
data class CreditInfo(val level: Int, val score: Int, val updatedAt: String) {
    companion object {
        const val MAX_LEVEL = 4
    }
}
