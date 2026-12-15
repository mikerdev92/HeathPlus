package com.healthplus.app.ui.store

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.remote.shop.LineDto
import com.healthplus.app.data.remote.shop.StoreProductDetailDto
import com.healthplus.app.data.store.StoreRepository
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
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class StoreProductViewModel @Inject constructor(private val store: StoreRepository, handle: SavedStateHandle) : ViewModel() {
    val id: Long = handle.get<Long>("id") ?: 0L
    val loaded = MutableStateFlow<Loaded<StoreProductDetailDto>?>(null)
    val variantId = MutableStateFlow<Long?>(null)
    val quantity = MutableStateFlow(1)
    val busy = MutableStateFlow(false)
    val cartCount: StateFlow<com.healthplus.app.data.remote.shop.StoreMeDto?> = store.me

    init { load() }

    fun load() {
        viewModelScope.launch {
            val l = store.product(id)
            loaded.value = l
            l.data?.let { d ->
                if (variantId.value == null) variantId.value = d.variants.firstOrNull { it.stock > 0 }?.id ?: d.variants.firstOrNull()?.id
                quantity.value = quantity.value.coerceAtLeast(d.minBuyCount)
            }
        }
    }

    fun addToCart(done: (ApiResult<*>) -> Unit) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            val r = store.addToCart(id, variantId.value, quantity.value)
            busy.value = false
            done(r)
        }
    }

    fun toggleFavorite(done: (ApiResult<*>) -> Unit) {
        val d = loaded.value?.data ?: return
        val on = !d.product.favorite
        viewModelScope.launch {
            val r = store.setFavorite(id, on)
            if (r is ApiResult.Success) loaded.value = loaded.value?.copy(data = d.copy(product = d.product.copy(favorite = on)))
            done(r)
        }
    }
}

/**
 * A product in the store: picture, price, sales and rating, shop, options with their own price and stock, quantity,
 * description and the latest reviews. Footer: favourite, cart, Add to cart and Buy now.
 */
@AndroidEntryPoint
class StoreProductFragment : MainPageFragment() {
    private val vm: StoreProductViewModel by viewModels()
    override val showBottomArea get() = false

    private lateinit var body: LinearLayout
    private lateinit var footer: LinearLayout

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(R.string.sp_detail_title), onBack = { nav.back() }).view)
        body = ctx.vertical { setBackgroundColor(UiColors.PageGrey) }
        footer = ctx.horizontal { setBackgroundColor(UiColors.White); padDp(8, 8, 12, 8) }
        val spinner = ProgressBar(ctx)
        val content = ctx.frame {
            addView(ctx.vScroll(body).apply { setBackgroundColor(UiColors.PageGrey) }, flp())
            addView(spinner, flp(ctx.dp(40), ctx.dp(40), Gravity.CENTER))
        }
        frame.setBody(ctx.vertical {
            addView(content, lp(MATCH, 0, 1f))
            addView(ctx.divider())
            addView(footer, lp(MATCH, WRAP))
        })
        collect(kotlinx.coroutines.flow.combine(vm.loaded, vm.variantId, vm.quantity, vm.busy) { l, v, q, b -> listOf(l, v, q, b) }) {
            val l = vm.loaded.value
            spinner.visibility = if (l == null) View.VISIBLE else View.GONE
            render(l)
        }
        collect(vm.cartCount) { renderFooter(vm.loaded.value?.data) }
    }

    private fun render(l: Loaded<StoreProductDetailDto>?) {
        val ctx = requireContext()
        body.removeAllViews()
        footer.visibility = View.GONE
        if (l == null) return
        val d = l.data
        if (d == null) {
            val f = l.failure
            body.addView(ctx.loadFailedBox(getString(f?.let { if (it.code == "NOT_FOUND") R.string.se_not_available else it.messageRes() } ?: R.string.load_failed), vm::load),
                lp(MATCH, WRAP).apply { topMargin = ctx.dp(80) })
            return
        }
        if (l.fromCache) body.addView(ctx.offlineStrip(vm::load).apply { showOffline(l.savedAt) })
        val p = d.product
        val variant = d.variants.firstOrNull { it.id == vm.variantId.value }
        val price = variant?.price ?: p.price
        val stock = variant?.stock ?: p.stock

        body.addView(ctx.storeImage(p.kind, p.imageUrl, 80, 0), lp(MATCH, ctx.dp(240)))
        body.addView(ctx.vertical {
            setBackgroundColor(UiColors.White)
            padDp(16, 14)
            addView(ctx.text(money(price), 24, UiColors.Price, bold = true))
            addView(ctx.text(p.name, 17, UiColors.Title, bold = true), lp().apply { topMargin = ctx.dp(4) })
            addView(ctx.text(listOfNotNull(
                getString(R.string.sp_sold, p.sales),
                p.rating?.let { String.format(Locale.ROOT, "★ %.1f (%d)", it, p.reviews) },
                getString(kindLabel(p.kind)),
            ).joinToString("  ·  "), 12, UiColors.Grey), lp().apply { topMargin = ctx.dp(6) })
            addView(ctx.horizontal {
                addView(ctx.icon(R.drawable.ic_tb_building_store, UiColors.Grey, 16))
                addView(ctx.text(p.shopName, 13, UiColors.Title, maxLines = 1), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(6) })
            }, lp().apply { topMargin = ctx.dp(10) })
        })

        body.addView(ctx.card {
            if (d.variants.isNotEmpty()) {
                addView(ctx.text(getString(R.string.sp_options), 14, UiColors.Title, bold = true))
                addView(ctx.flowRows(d.variants.map { v ->
                    ctx.choiceChip("${v.spec}  ${money(v.price)}", v.id == vm.variantId.value, enabled = v.stock > 0) {
                        vm.variantId.value = v.id
                        vm.quantity.value = vm.quantity.value.coerceIn(d.minBuyCount, v.stock.coerceAtLeast(d.minBuyCount))
                    }
                }, perRow = 2), lp().apply { topMargin = ctx.dp(8); bottomMargin = ctx.dp(12) })
            }
            addView(ctx.horizontal {
                addView(ctx.vertical {
                    addView(ctx.text(getString(R.string.sp_quantity), 14, UiColors.Title, bold = true))
                    addView(ctx.text(
                        if (stock > 0) getString(R.string.sp_in_stock, stock) else getString(R.string.sp_out_of_stock),
                        12, if (stock > 0) UiColors.Grey else UiColors.Price,
                    ))
                    if (d.minBuyCount > 1) addView(ctx.text(getString(R.string.sp_min_buy, d.minBuyCount), 12, UiColors.Amber))
                }, lp(0, WRAP, 1f))
                addView(ctx.stepper(vm.quantity.value, d.minBuyCount, stock.coerceAtLeast(d.minBuyCount), enabled = stock > 0 && !d.ownShop) { vm.quantity.value = it })
            })
        }, lp().apply { topMargin = ctx.dp(10); leftMargin = ctx.dp(12); rightMargin = ctx.dp(12) })

        if (!d.description.isNullOrBlank() || !d.additionalInfo.isNullOrBlank()) {
            body.addView(ctx.card {
                addView(ctx.text(getString(R.string.sp_description), 14, UiColors.Title, bold = true))
                d.description?.takeIf { it.isNotBlank() }?.let { addView(ctx.text(it, 13, UiColors.Title), lp().apply { topMargin = ctx.dp(6) }) }
                d.additionalInfo?.takeIf { it.isNotBlank() }?.let { addView(ctx.text(it, 13, UiColors.Grey), lp().apply { topMargin = ctx.dp(6) }) }
            }, lp().apply { topMargin = ctx.dp(10); leftMargin = ctx.dp(12); rightMargin = ctx.dp(12) })
        }

        body.addView(ctx.card {
            addView(ctx.text(getString(R.string.sp_reviews_count, p.reviews), 14, UiColors.Title, bold = true))
            if (d.latestReviews.isEmpty()) addView(ctx.text(getString(R.string.sp_no_reviews), 13, UiColors.Grey), lp().apply { topMargin = ctx.dp(6) })
            d.latestReviews.forEachIndexed { i, r ->
                if (i > 0) addView(ctx.divider(verticalMarginDp = 8)) else addView(ctx.vertical(), lp(MATCH, ctx.dp(8)))
                addView(ctx.horizontal {
                    addView(ctx.text(r.userName, 13, UiColors.Title, bold = true, maxLines = 1), lp(0, WRAP, 1f))
                    addView(ctx.text("★".repeat(r.rating) + "☆".repeat(5 - r.rating), 12, UiColors.Amber))
                })
                addView(ctx.text(r.content, 13, UiColors.Title, maxLines = 4), lp().apply { topMargin = ctx.dp(2) })
                addView(ctx.text(shortTime(r.createdAt), 11, UiColors.Grey))
            }
        }, lp().apply { topMargin = ctx.dp(10); leftMargin = ctx.dp(12); rightMargin = ctx.dp(12); bottomMargin = ctx.dp(16) })

        renderFooter(d)
    }

    private fun renderFooter(d: StoreProductDetailDto?) {
        val ctx = requireContext()
        footer.removeAllViews()
        if (d == null) { footer.visibility = View.GONE; return }
        footer.visibility = View.VISIBLE
        val p = d.product
        footer.addView(ctx.iconButton(if (p.favorite) R.drawable.ic_tb_heart_filled else R.drawable.ic_tb_heart, if (p.favorite) UiColors.Price else UiColors.Title,
            getString(R.string.mp_favorites)) { vm.toggleFavorite { r -> if (r is ApiResult.Success) ctx.toast(if (d.product.favorite) R.string.sp_unfavorited else R.string.sp_favorited) else ctx.toastFailure(r) } })
        footer.addView(ctx.frame {
            addView(ctx.iconButton(R.drawable.ic_tb_shopping_cart, UiColors.Title, getString(R.string.mp_cart)) { nav.openUserTab(UserTab.CART) }, flp(ctx.dp(48), ctx.dp(48)))
            val count = vm.cartCount.value?.cartCount ?: 0
            if (count > 0) addView(ctx.text(count.toString(), 9, UiColors.White, bold = true, maxLines = 1) {
                gravity = Gravity.CENTER; minWidth = ctx.dp(16); padDp(4, 0)
                background = ctx.roundedDp(UiColors.Price, 8)
            }, FrameLayout.LayoutParams(WRAP, ctx.dp(16), Gravity.TOP or Gravity.END).apply { topMargin = ctx.dp(4); rightMargin = ctx.dp(4) })
        }, lp(ctx.dp(48), ctx.dp(48)))
        val variant = d.variants.firstOrNull { it.id == vm.variantId.value }
        val stock = variant?.stock ?: p.stock
        if (d.ownShop || stock <= 0) {
            footer.addView(ctx.text(getString(if (d.ownShop) R.string.se_own_shop else R.string.sp_out_of_stock), 14, UiColors.Grey, maxLines = 2) {
                gravity = Gravity.CENTER
            }, lp(0, WRAP, 1f))
            return
        }
        val busy = vm.busy.value
        footer.addView(ctx.text(getString(R.string.sp_add_to_cart), 15, if (busy) UiColors.Disabled else UiColors.Blue, bold = true, maxLines = 1) {
            gravity = Gravity.CENTER
            background = ctx.pressable(UiColors.White, 20, UiColors.Blue)
            if (!busy) onClick { vm.addToCart { r -> if (r is ApiResult.Success) ctx.toast(R.string.sp_added) else ctx.toastFailure(r) } }
        }, lp(0, ctx.dp(42), 1f).apply { leftMargin = ctx.dp(4) })
        footer.addView(ctx.text(getString(R.string.sp_buy_now), 15, UiColors.White, bold = true, maxLines = 1) {
            gravity = Gravity.CENTER
            background = ctx.pressable(UiColors.Blue, 20)
            onClick { nav.openCheckout(LineDto(p.id, vm.variantId.value, vm.quantity.value)) }
        }, lp(0, ctx.dp(42), 1f).apply { leftMargin = ctx.dp(8) })
    }
}
