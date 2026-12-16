package com.healthplus.app.ui.store

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import androidx.fragment.app.viewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.SyncStatus
import com.healthplus.app.data.remote.shop.CartDto
import com.healthplus.app.data.remote.shop.CartLineDto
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
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.loadFailedBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.offlineStrip
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.showOffline
import com.healthplus.app.ui.kit.spring
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.messageRes
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class CartViewModel @Inject constructor(private val store: StoreRepository) : ViewModel() {
    val cart: StateFlow<CartDto?> = store.cart
    val status = MutableStateFlow(SyncStatus(loading = true))
    val busy = MutableStateFlow(false)

    init { load() }

    fun load() {
        status.value = status.value.copy(loading = true)
        viewModelScope.launch {
            val l = store.loadCart()
            status.value = SyncStatus(savedAt = if (l.fromCache) l.savedAt else null, failure = l.failure, hasData = l.data != null)
        }
    }

    fun change(call: suspend StoreRepository.() -> ApiResult<*>, done: (ApiResult<*>) -> Unit = {}) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            val r = store.call()
            busy.value = false
            done(r)
        }
    }
}

/** Cart (bottom tab): lines by shop, tick to buy, quantity, remove; total and Checkout at the bottom. */
@AndroidEntryPoint
class CartFragment : MainPageFragment() {
    private val vm: CartViewModel by viewModels()
    override val selectedUserTab get() = UserTab.CART
    override val selectedUserItem get() = UserDrawerItem.CART

    private lateinit var list: LinearLayout
    private lateinit var bar: LinearLayout

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(R.string.mp_cart)).view)
        list = ctx.vertical { setBackgroundColor(UiColors.PageGrey); padDp(12) }
        bar = ctx.horizontal { setBackgroundColor(UiColors.White); padDp(12, 8) }
        val offline = ctx.offlineStrip(vm::load)
        val spinner = ProgressBar(ctx)
        val scroll = ctx.vScroll(ctx.vertical {
            addView(offline, lp())
            addView(list, lp())
        }).apply { setBackgroundColor(UiColors.PageGrey) }
        frame.setBody(ctx.vertical {
            addView(ctx.frame {
                addView(scroll, flp())
                addView(spinner, flp(ctx.dp(40), ctx.dp(40), Gravity.CENTER))
            }, lp(MATCH, 0, 1f))
            addView(ctx.divider())
            addView(bar, lp(MATCH, WRAP))
        })
        collect(kotlinx.coroutines.flow.combine(vm.cart, vm.status, vm.busy) { c, s, b -> Triple(c, s, b) }) { (c, s, _) ->
            spinner.visibility = if (c == null && s.loading) View.VISIBLE else View.GONE
            offline.showOffline(s.savedAt)
            render(c, s)
        }
    }

    private fun render(c: CartDto?, s: SyncStatus) {
        val ctx = requireContext()
        list.removeAllViews()
        bar.removeAllViews()
        val f = s.failure
        if (c == null) {
            bar.visibility = View.GONE
            if (f != null && !s.loading) list.addView(ctx.loadFailedBox(getString(f.messageRes()), vm::load), lp(MATCH, WRAP).apply { topMargin = ctx.dp(60) })
            return
        }
        if (c.lines.isEmpty()) {
            bar.visibility = View.GONE
            list.addView(ctx.vertical {
                gravity = Gravity.CENTER_HORIZONTAL
                padDp(0, 60)
                addView(ctx.icon(R.drawable.ic_tb_shopping_cart, UiColors.Disabled, 56))
                addView(ctx.text(getString(R.string.cart_empty), 15, UiColors.Grey), lp(WRAP, WRAP).apply { topMargin = ctx.dp(12) })
                addView(ctx.text(getString(R.string.cart_go_shopping), 14, UiColors.OnColor, bold = true) {
                    gravity = Gravity.CENTER; padDp(24, 0)
                    background = ctx.pressable(UiColors.Blue, 20)
                    onClick { nav.openUserTab(UserTab.HOME) }
                }, lp(WRAP, ctx.dp(40)).apply { topMargin = ctx.dp(16) })
            })
            return
        }
        // One card per shop, in the order the lines were last changed.
        c.lines.groupBy { it.shopId }.values.forEachIndexed { i, lines ->
            list.addView(ctx.card {
                addView(ctx.horizontal {
                    addView(ctx.icon(R.drawable.ic_tb_building_store, UiColors.Title, 18))
                    addView(ctx.text(lines.first().shopName, 14, UiColors.Title, bold = true, maxLines = 1), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(8) })
                })
                lines.forEach { l -> addView(line(l), lp().apply { topMargin = ctx.dp(12) }) }
            }, lp().apply { if (i > 0) topMargin = ctx.dp(10) })
        }
        list.addView(ctx.text(getString(R.string.cart_hint), 12, UiColors.Grey), lp().apply { topMargin = ctx.dp(10) })

        bar.visibility = View.VISIBLE
        val available = c.lines.filter { it.available }
        val all = available.isNotEmpty() && available.all { it.selected }
        bar.addView(ctx.horizontal {
            onClick { vm.change({ selectAll(!all) }) { requireContext().toastFailure(it) } }
            addView(ctx.icon(if (all) R.drawable.ic_tb_square_check else R.drawable.ic_tb_square, if (all) UiColors.Blue else UiColors.Grey, 22))
            addView(ctx.text(getString(R.string.cart_select_all), 13, UiColors.Title, maxLines = 1), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(6) })
        })
        bar.addView(ctx.spring())
        bar.addView(ctx.vertical {
            gravity = Gravity.END
            addView(ctx.text(getString(R.string.cart_total), 11, UiColors.Grey), lp(WRAP, WRAP))
            addView(ctx.text(money(c.selectedTotal), 17, UiColors.Price, bold = true, maxLines = 1), lp(WRAP, WRAP))
        })
        val can = c.selectedCount > 0
        bar.addView(ctx.text(getString(R.string.cart_checkout, c.selectedCount), 15, UiColors.OnColor, bold = true, maxLines = 1) {
            gravity = Gravity.CENTER; padDp(18, 0)
            background = if (can) ctx.pressable(UiColors.Blue, 20) else ctx.roundedDp(UiColors.Disabled, 20)
            if (can) onClick { nav.openCheckout(null) }
        }, lp(WRAP, ctx.dp(42)).apply { leftMargin = ctx.dp(12) })
    }

    private fun line(l: CartLineDto): View {
        val ctx = requireContext()
        val alpha = if (l.available) 1f else 0.5f
        return ctx.horizontal {
            gravity = Gravity.TOP
            addView(ctx.frame {
                if (l.available) onClick { vm.change({ setSelected(l.id, !l.selected) }) { ctx.toastFailure(it) } }
                addView(ctx.icon(if (l.selected) R.drawable.ic_tb_square_check else R.drawable.ic_tb_square,
                    if (!l.available) UiColors.Disabled else if (l.selected) UiColors.Blue else UiColors.Grey, 22), flp(ctx.dp(22), ctx.dp(22), Gravity.CENTER))
            }, lp(ctx.dp(32), ctx.dp(72)))
            addView(ctx.storeImage(l.kind, l.imageUrl, 28).apply {
                this.alpha = alpha
                onClick { nav.openStoreProduct(l.productId) }
            }, lp(ctx.dp(72), ctx.dp(72)))
            addView(ctx.vertical {
                this.alpha = alpha
                addView(ctx.text(l.name, 13, UiColors.Title, maxLines = 2) { onClick { nav.openStoreProduct(l.productId) } })
                l.spec?.let { addView(ctx.text(it, 12, UiColors.Grey, maxLines = 1) { padDp(6, 1); background = ctx.roundedDp(UiColors.PageGrey, 4) }, lp(WRAP, WRAP).apply { topMargin = ctx.dp(2) }) }
                if (!l.available) addView(ctx.text(getString(R.string.cart_unavailable), 12, UiColors.Price, bold = true))
                addView(ctx.text(money(l.unitPrice), 15, UiColors.Price, bold = true, maxLines = 1), lp().apply { topMargin = ctx.dp(2) })
                addView(ctx.horizontal {
                    gravity = Gravity.END
                    if (l.available) addView(ctx.stepper(l.quantity, 1, l.stock.coerceAtLeast(1)) { q -> vm.change({ setQuantity(l.id, q) }) { ctx.toastFailure(it) } })
                    else addView(ctx.text("×${l.quantity}", 13, UiColors.Grey))
                }, lp().apply { topMargin = ctx.dp(4) })
            }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(10) })
            addView(ctx.iconButton(R.drawable.ic_tb_trash, UiColors.Grey, getString(R.string.delete), 18) {
                track(ctx.confirmPopup(R.drawable.ic_tb_trash, getString(R.string.cart_remove_q), getString(R.string.delete), getString(R.string.cancel), onConfirm = {
                    vm.change({ removeFromCart(l.id) }) { ctx.toastFailure(it) }
                }))
            }, lp(ctx.dp(36), ctx.dp(36)))
        }
    }
}
