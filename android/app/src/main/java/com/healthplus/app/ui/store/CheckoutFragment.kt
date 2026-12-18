package com.healthplus.app.ui.store

import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.healthplus.app.ui.kit.ShimmerKind
import com.healthplus.app.ui.kit.shimmer
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.shop.AddressDto
import com.healthplus.app.data.remote.shop.BuyerOrderDto
import com.healthplus.app.data.remote.shop.LineDto
import com.healthplus.app.data.remote.shop.QuoteDto
import com.healthplus.app.data.store.Checkout
import com.healthplus.app.data.store.StoreRepository
import com.healthplus.app.ui.common.confirmPopup
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.loadFailedBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.spring
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class DeliveryChoice(val label: Int, val hint: Int) {
    EXPRESS(R.string.co_express, R.string.co_express_hint),
    SAME_DAY(R.string.co_same_day, R.string.co_same_day_hint),
    PICKUP(R.string.co_pickup, R.string.co_pickup_hint),
}

enum class PaymentChoice(val label: Int) {
    WECHAT(R.string.co_wechat), ALIPAY(R.string.co_alipay), CARD(R.string.co_card), CASH_ON_DELIVERY(R.string.co_cod)
}

@HiltViewModel
class CheckoutViewModel @Inject constructor(private val store: StoreRepository, handle: SavedStateHandle) : ViewModel() {
    val checkout = Checkout(
        (handle.get<Long>("product") ?: 0L).takeIf { it > 0 }?.let { LineDto(it, (handle.get<Long>("variant") ?: 0L).takeIf { v -> v > 0 }, handle.get<Int>("qty") ?: 1) },
    )
    val addresses = MutableStateFlow<List<AddressDto>?>(null)
    val chosenAddress = store.checkoutAddressId
    val delivery = MutableStateFlow(DeliveryChoice.EXPRESS)
    val payment = MutableStateFlow(PaymentChoice.WECHAT)
    val quote = MutableStateFlow<ApiResult<QuoteDto>?>(null)
    val placing = MutableStateFlow(false)
    var note: String = ""

    init {
        store.checkoutAddressId.value = null
        loadAddresses()
        requote()
    }

    fun loadAddresses() {
        viewModelScope.launch { addresses.value = store.addresses().data ?: addresses.value ?: emptyList() }
    }

    fun setDelivery(d: DeliveryChoice) { delivery.value = d; requote() }

    fun requote() {
        viewModelScope.launch { quote.value = store.quote(checkout, delivery.value.name) }
    }

    fun address(): AddressDto? {
        val list = addresses.value.orEmpty()
        return list.firstOrNull { it.id == chosenAddress.value } ?: list.firstOrNull { it.isDefault } ?: list.firstOrNull()
    }

    fun place(done: (ApiResult<List<BuyerOrderDto>>) -> Unit) {
        val a = address() ?: return
        if (placing.value) return
        placing.value = true
        viewModelScope.launch {
            val r = store.placeOrders(checkout, a.id, delivery.value.name, payment.value.name, note)
            placing.value = false
            done(r)
        }
    }

    /** Online payment of the orders just placed (the app has no payment provider yet: the store marks them paid). */
    fun payAll(orders: List<BuyerOrderDto>, done: (Boolean) -> Unit) {
        viewModelScope.launch {
            var ok = true
            orders.forEach { if (store.pay(it.id, payment.value.name) !is ApiResult.Success) ok = false }
            done(ok)
        }
    }
}

/**
 * Checkout (Buy now or the cart's ticked lines): delivery address, delivery method, payment method, a note, the lines
 * by shop with their delivery fee, and the total. Place order makes one order per shop; online payment follows.
 */
@AndroidEntryPoint
class CheckoutFragment : MainPageFragment() {
    private val vm: CheckoutViewModel by viewModels()
    override val showBottomArea get() = false

    private lateinit var body: LinearLayout
    private lateinit var bar: LinearLayout

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(R.string.co_title), onBack = { nav.back() }).view)
        body = ctx.vertical { setBackgroundColor(UiColors.PageGrey); padDp(12) }
        bar = ctx.horizontal { setBackgroundColor(UiColors.White); padDp(16, 8) }
        frame.setBody(ctx.vertical {
            addView(ctx.vScroll(body).apply { setBackgroundColor(UiColors.PageGrey) }, lp(MATCH, 0, 1f))
            addView(ctx.divider())
            addView(bar, lp(MATCH, WRAP))
        })
        collect(kotlinx.coroutines.flow.combine(vm.addresses, vm.chosenAddress, vm.delivery, vm.payment, vm.quote) { a, _, _, _, q -> a to q }) { render() }
        collect(vm.placing) { renderBar() }
    }

    override fun onResume() {
        super.onResume()
        // Back from the Addresses page (an address added or chosen).
        vm.loadAddresses()
    }

    private fun render() {
        val ctx = requireContext()
        body.removeAllViews()
        val addresses = vm.addresses.value
        val q = vm.quote.value
        if (addresses == null || q == null) {
            body.addView(ctx.shimmer(ShimmerKind.FORM, 5))
            renderBar()
            return
        }
        // Address
        val a = vm.address()
        body.addView(ctx.horizontal {
            background = ctx.pressable(UiColors.White, 14)
            padDp(14, 14)
            onClick { nav.openAddresses(pick = true) }
            addView(ctx.icon(R.drawable.ic_tb_map_pin, UiColors.Blue, 22))
            addView(ctx.vertical {
                if (a == null) {
                    addView(ctx.text(getString(R.string.co_add_address), 15, UiColors.Blue, bold = true))
                    addView(ctx.text(getString(R.string.co_add_address_hint), 12, UiColors.Grey))
                } else {
                    addView(ctx.text("${a.name}  ${a.phone}", 15, UiColors.Title, bold = true, maxLines = 1))
                    addView(ctx.text(listOfNotNull(listOfNotNull(a.province, a.city, a.district).joinToString(" / ").ifEmpty { null }, a.address, a.building).joinToString(", "), 13, UiColors.Grey, maxLines = 2))
                }
            }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(12) })
            addView(ctx.icon(R.drawable.ic_tb_chevron_right, UiColors.Grey, 18))
        })

        if (q is ApiResult.Failure) {
            body.addView(ctx.loadFailedBox(getString(q.storeMessage()), vm::requote), lp(MATCH, WRAP).apply { topMargin = ctx.dp(24) })
            renderBar()
            return
        }
        val quote = (q as ApiResult.Success).data

        // Lines by shop
        quote.groups.forEach { g ->
            body.addView(ctx.card {
                addView(ctx.horizontal {
                    addView(ctx.icon(R.drawable.ic_tb_building_store, UiColors.Title, 18))
                    addView(ctx.text(g.shopName, 14, UiColors.Title, bold = true, maxLines = 1), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(8) })
                })
                g.lines.forEach { l ->
                    addView(ctx.horizontal {
                        gravity = Gravity.TOP
                        addView(ctx.storeImage(l.kind, l.imageUrl, 24), lp(ctx.dp(56), ctx.dp(56)))
                        addView(ctx.vertical {
                            addView(ctx.text(l.name, 13, UiColors.Title, maxLines = 2))
                            l.spec?.let { addView(ctx.text(it, 12, UiColors.Grey, maxLines = 1)) }
                        }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(10) })
                        addView(ctx.vertical {
                            gravity = Gravity.END
                            addView(ctx.text(money(l.unitPrice), 13, UiColors.Title, maxLines = 1), lp(WRAP, WRAP))
                            addView(ctx.text("×${l.quantity}", 12, UiColors.Grey), lp(WRAP, WRAP))
                        })
                    }, lp().apply { topMargin = ctx.dp(10) })
                }
                addView(ctx.divider(verticalMarginDp = 10))
                addView(amountRow(R.string.co_subtotal, money(g.subtotal)))
                addView(amountRow(R.string.co_delivery_fee, if (g.deliveryFee == 0.0) getString(R.string.co_free) else money(g.deliveryFee)))
            }, lp().apply { topMargin = ctx.dp(10) })
        }

        // Delivery and payment
        body.addView(ctx.card {
            addView(ctx.text(getString(R.string.co_delivery), 14, UiColors.Title, bold = true))
            addView(ctx.flowRows(DeliveryChoice.entries.map { d -> ctx.choiceChip(getString(d.label), vm.delivery.value == d) { vm.setDelivery(d) } }, perRow = 3),
                lp().apply { topMargin = ctx.dp(8) })
            addView(ctx.text(getString(vm.delivery.value.hint), 12, UiColors.Grey), lp().apply { topMargin = ctx.dp(6) })
            addView(ctx.text(getString(R.string.co_payment), 14, UiColors.Title, bold = true), lp().apply { topMargin = ctx.dp(14) })
            addView(ctx.flowRows(PaymentChoice.entries.map { p -> ctx.choiceChip(getString(p.label), vm.payment.value == p) { vm.payment.value = p } }, perRow = 3),
                lp().apply { topMargin = ctx.dp(8) })
            addView(ctx.text(getString(if (vm.payment.value == PaymentChoice.CASH_ON_DELIVERY) R.string.co_cod_hint else R.string.co_online_hint), 12, UiColors.Grey),
                lp().apply { topMargin = ctx.dp(6) })
            addView(ctx.text(getString(R.string.co_note), 14, UiColors.Title, bold = true), lp().apply { topMargin = ctx.dp(14) })
            val field = ctx.plainField(getString(R.string.co_note_hint), inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, singleLine = false) {
                vm.note = it.take(500)
            }.apply { setText(vm.note); filters = arrayOf(android.text.InputFilter.LengthFilter(500)) }
            addView(ctx.inputBox(field, 64), lp().apply { topMargin = ctx.dp(8) })
        }, lp().apply { topMargin = ctx.dp(10) })

        body.addView(ctx.card {
            addView(amountRow(R.string.co_items, quote.itemCount.toString()))
            addView(amountRow(R.string.co_subtotal, money(quote.subtotal)))
            addView(amountRow(R.string.co_delivery_fee, money(quote.deliveryFee)))
            if (quote.groups.size > 1) addView(ctx.text(getString(R.string.co_split, quote.groups.size), 12, UiColors.Amber), lp().apply { topMargin = ctx.dp(6) })
        }, lp().apply { topMargin = ctx.dp(10); bottomMargin = ctx.dp(16) })
        renderBar()
    }

    private fun amountRow(label: Int, value: String): View {
        val ctx = requireContext()
        return ctx.horizontal {
            padDp(0, 3)
            addView(ctx.text(getString(label), 13, UiColors.Grey), lp(0, WRAP, 1f))
            addView(ctx.text(value, 13, UiColors.Title, maxLines = 1))
        }
    }

    private fun renderBar() {
        val ctx = requireContext()
        bar.removeAllViews()
        val quote = (vm.quote.value as? ApiResult.Success)?.data
        bar.addView(ctx.vertical {
            addView(ctx.text(getString(R.string.cart_total), 11, UiColors.Grey))
            addView(ctx.text(quote?.let { money(it.total) } ?: "-", 18, UiColors.Price, bold = true, maxLines = 1))
        })
        bar.addView(ctx.spring())
        val can = quote != null && vm.address() != null && !vm.placing.value
        bar.addView(ctx.text(getString(if (vm.placing.value) R.string.co_placing else R.string.co_place), 15, UiColors.OnColor, bold = true, maxLines = 1) {
            gravity = Gravity.CENTER; padDp(22, 0)
            background = if (can) ctx.pressable(UiColors.Blue, 20) else ctx.roundedDp(UiColors.Disabled, 20)
            if (can) onClick(::place)
            else if (quote != null && vm.address() == null) onClick { nav.openAddresses(pick = true) }
        }, lp(WRAP, ctx.dp(44)))
    }

    private fun place() {
        val ctx = requireContext()
        vm.place { r ->
            if (r !is ApiResult.Success) {
                ctx.toastFailure(r)
                vm.requote()
                return@place
            }
            val orders = r.data
            if (vm.payment.value == PaymentChoice.CASH_ON_DELIVERY) {
                ctx.toast(R.string.co_placed)
                nav.openBuyerOrders(BuyerTab.TO_SHIP)
                return@place
            }
            val total = orders.sumOf { it.total }
            var paying = false
            track(ctx.confirmPopup(
                R.drawable.ic_tb_wallet, getString(R.string.co_pay_now, money(total)), getString(R.string.co_pay), getString(R.string.co_pay_later),
                onConfirm = {
                    paying = true
                    vm.payAll(orders) { ok ->
                        ctx.toast(if (ok) R.string.co_paid else R.string.se_pay_failed)
                        nav.openBuyerOrders(if (ok) BuyerTab.TO_SHIP else BuyerTab.TO_PAY)
                    }
                },
                detail = getString(PaymentChoice.valueOf(vm.payment.value.name).label),
                accent = UiColors.Blue,
                // "Pay later" (or Back): the orders wait in To pay.
                onDismiss = { if (!paying && view != null) nav.openBuyerOrders(BuyerTab.TO_PAY) },
            ))
        }
    }
}
