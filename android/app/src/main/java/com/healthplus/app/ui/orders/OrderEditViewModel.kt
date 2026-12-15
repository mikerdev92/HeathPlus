package com.healthplus.app.ui.orders

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.healthplus.app.data.order.OrderRepository
import com.healthplus.app.domain.DeliveryMethod
import com.healthplus.app.domain.Order
import com.healthplus.app.domain.OrderBadge
import com.healthplus.app.ui.products.LowestPriceViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.abs

/**
 * Edit Order Product: the typed unit prices and amounts (by inventory ID), the delivery fee, the exception state
 * and the change reason. Kept in the saved state, so rotation and process death keep what was typed.
 */
@HiltViewModel
class OrderEditViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: OrderRepository,
) : ViewModel() {
    val orderId: Long = saved.get<Long>(OrderEditFragment.ARG_ID) ?: -1
    val order: Order? get() = repo.order(orderId)

    private val prices: HashMap<String, String> = saved.get<HashMap<String, String>>(KEY_PRICES)
        ?: HashMap(order?.items?.associate { it.inventoryId to LowestPriceViewModel.format(it.unitPrice) }.orEmpty())
    private val amounts: HashMap<String, Int> = saved.get<HashMap<String, Int>>(KEY_AMOUNTS)
        ?: HashMap(order?.items?.associate { it.inventoryId to it.quantity }.orEmpty())
    var method: DeliveryMethod = saved.get<String>(KEY_METHOD)?.let(DeliveryMethod::valueOf) ?: order?.deliveryMethod ?: DeliveryMethod.EXPRESS
        set(v) { field = v; saved[KEY_METHOD] = v.name }
    var deliveryFee: Double = saved.get<Double>(KEY_FEE) ?: order?.deliveryFee ?: 0.0
        set(v) { field = v; saved[KEY_FEE] = v }
    var exception: Boolean = saved.get<Boolean>(KEY_EXCEPTION) ?: (order?.badges?.contains(OrderBadge.EXCEPTION) == true)
        set(v) { field = v; saved[KEY_EXCEPTION] = v }
    var reason: String = saved.get<String>(KEY_REASON).orEmpty()
        set(v) { field = v; saved[KEY_REASON] = v }

    fun price(inventoryId: String): String = prices[inventoryId].orEmpty()
    fun setPrice(inventoryId: String, text: String) { prices[inventoryId] = text; saved[KEY_PRICES] = HashMap(prices) }

    fun amount(inventoryId: String): Int = amounts[inventoryId] ?: 1
    fun setAmount(inventoryId: String, n: Int) { amounts[inventoryId] = n.coerceIn(AMOUNT_MIN, AMOUNT_MAX); saved[KEY_AMOUNTS] = HashMap(amounts) }

    /** A price that is not a number, zero or below, or too large. */
    fun invalidPrice(inventoryId: String): Boolean = LowestPriceViewModel.parse(price(inventoryId)).let { it == null || it.isNaN() }

    fun hasInvalid(): Boolean = order?.items?.any { invalidPrice(it.inventoryId) } == true

    /** The new products' price (invalid prices count as the current one). */
    fun newSalesPrice(): Double = order?.items?.sumOf { item ->
        val p = LowestPriceViewModel.parse(price(item.inventoryId))?.takeIf { !it.isNaN() } ?: item.unitPrice
        p * amount(item.inventoryId)
    } ?: 0.0

    fun newTotal(): Double = newSalesPrice() + deliveryFee

    /** Anything differs from the order as it is. */
    fun changed(): Boolean {
        val o = order ?: return false
        val itemsChanged = o.items.any { item ->
            val p = LowestPriceViewModel.parse(price(item.inventoryId))
            p == null || p.isNaN() || abs(p - item.unitPrice) >= 0.005 || amount(item.inventoryId) != item.quantity
        }
        return itemsChanged || method != o.deliveryMethod || abs(deliveryFee - o.deliveryFee) >= 0.005 || exception != (OrderBadge.EXCEPTION in o.badges)
    }

    /** Sends the edit; the result says whether the server accepted it. */
    suspend fun save(): com.healthplus.app.core.ApiResult<Unit> {
        val o = order ?: return com.healthplus.app.core.ApiResult.Failure(com.healthplus.app.core.ApiResult.Kind.UNKNOWN, "NOT_FOUND")
        return repo.editProducts(
            id = o.id,
            prices = o.items.associate { it.inventoryId to LowestPriceViewModel.parse(price(it.inventoryId))!! },
            amounts = o.items.associate { it.inventoryId to amount(it.inventoryId) },
            method = method,
            deliveryFee = deliveryFee,
            exception = exception,
            reason = reason.trim(),
        )
    }

    companion object {
        const val AMOUNT_MIN = 1
        const val AMOUNT_MAX = 99
        private const val KEY_PRICES = "prices"
        private const val KEY_AMOUNTS = "amounts"
        private const val KEY_FEE = "fee"
        private const val KEY_METHOD = "method"
        private const val KEY_EXCEPTION = "exception"
        private const val KEY_REASON = "reason"
    }
}
