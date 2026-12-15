package com.healthplus.app.ui.finance

import android.app.Dialog
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.healthplus.app.R
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.drop
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.data.stats.StatsRepository
import com.healthplus.app.domain.Listing
import com.healthplus.app.domain.ProductSaleOrder
import com.healthplus.app.domain.SummaryRange
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.kit.LazyList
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
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.tinted
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.PageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteHeader
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.ui.products.productImage
import com.healthplus.app.ui.stats.label
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import javax.inject.Inject

/**
 * Sales report → one product's details. Product card (image; product No., name, total amount, total price), then
 * the period text button with a Reset icon button and the search box (order No.), then one card per order.
 * Back button in the header; no sidebar and no bottom navigation.
 */
@AndroidEntryPoint
class SalesProductFragment : PageFragment() {
    override val withDrawer get() = false
    override val showBottomArea get() = false
    private val vm: SalesProductViewModel by viewModels()
    private lateinit var lazy: LazyList
    private lateinit var rangeButton: TextView
    private lateinit var field: android.widget.EditText
    private var lastKey: Any? = null
    private var sheetOpen = false
    private var built = false

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(ctx.whiteHeader(getString(R.string.sp_title), onMenu = {}, onBack = { nav.back() }).view)
        val listing = vm.listing
        if (listing == null) {
            // Wait for the product (or the saved copy offline); it may also be gone.
            val empty = ctx.text(getString(R.string.sr_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; visibility = View.GONE }
            frame.setBody(ctx.vertical {
                addView(syncStatusView(vm.sync) { vm.retry() })
                addView(empty, lp(MATCH, 0, 1f))
            })
            collect(vm.sync) { st ->
                if (view == null || built) return@collect
                if (vm.listing != null) build(frame, savedInstanceState)
                else empty.visibility = if (st.hasData && !st.loading) View.VISIBLE else View.GONE
            }
            return
        }
        built = true
        rangeButton = ctx.text("", 15, UiColors.Title, bold = true, maxLines = 1) {
            background = selectable(ctx)
            gravity = Gravity.CENTER_VERTICAL
            padDp(4, 8, 4, 8)
            setCompoundDrawables(null, null, ctx.tinted(R.drawable.ic_tb_chevron_down, UiColors.Title, 18), null)
            compoundDrawablePadding = ctx.dp(2)
            onClick { showRangeSheet() }
        }
        field = ctx.plainField(getString(R.string.sp_search_hint), 14, onChange = { vm.setQuery(it) }).apply {
            setText(vm.state.value.query)
        }
        lazy = LazyList(ctx, dividers = false)
        lazy.view.clipToPadding = false
        lazy.view.setPadding(ctx.dp(12), 0, ctx.dp(12), ctx.dp(24))
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(syncStatusView(vm.sync) { vm.retry() })
            addView(productCard(listing), lp().apply { setMargins(ctx.dp(12), ctx.dp(12), ctx.dp(12), 0) })
            addView(ctx.vertical {
                padDp(12, 8, 12, 4)
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(rangeButton, lp(WRAP, WRAP))
                    addView(View(ctx), lp(0, 1, 1f))
                    // Reset: the period the page opened with, and no search.
                    addView(ctx.horizontal {
                        gravity = Gravity.CENTER_VERTICAL
                        background = selectable(ctx)
                        padDp(8, 8)
                        onClick { field.setText(""); vm.reset() }
                        addView(ctx.icon(R.drawable.ic_tb_refresh, UiColors.Blue, 16), lp(ctx.dp(16), ctx.dp(16)))
                        addView(ctx.text(getString(R.string.reset), 14, UiColors.Blue, bold = true), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(4) })
                    })
                })
                addView(ctx.inputBox(field, 40) {
                    gravity = Gravity.CENTER_VERTICAL
                    background = ctx.roundedDp(UiColors.White, 20, UiColors.Border)
                    padDp(14, 6)
                    addView(ctx.icon(R.drawable.ic_tb_search, UiColors.Grey, 18), 0, lp(ctx.dp(18), ctx.dp(18)).apply { rightMargin = ctx.dp(8) })
                }, lp(MATCH, WRAP).apply { topMargin = ctx.dp(4) })
            })
            addView(lazy.view, lp(MATCH, 0, 1f))
        })
        collect(vm.state) { render(it) }
        if (savedInstanceState?.getBoolean(KEY_SHEET) == true) showRangeSheet()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_SHEET, sheetOpen)
    }

    private lateinit var totalAmount: TextView
    private lateinit var totalPrice: TextView

    /** Image on the left; product No., name, total amount and total price (for the chosen period) on the right. */
    private fun productCard(l: Listing): View {
        val ctx = requireContext()
        fun line(@StringRes label: Int, value: TextView) = ctx.horizontal {
            padDp(0, 2)
            addView(ctx.text(getString(label), 13, UiColors.Grey), lp(0, WRAP, 1f))
            addView(value)
        }
        totalAmount = ctx.text("", 14, UiColors.Title, bold = true, maxLines = 1)
        totalPrice = ctx.text("", 14, UiColors.Price, bold = true, maxLines = 1)
        return ctx.horizontal {
            background = ctx.roundedDp(UiColors.White, 12)
            padDp(12, 12)
            addView(ctx.productImage(l.product, 80), lp(ctx.dp(80), ctx.dp(80)))
            addView(ctx.vertical {
                addView(ctx.text(l.product.number, 12, UiColors.Grey, maxLines = 1))
                addView(ctx.text(l.product.name, 15, UiColors.Title, bold = true, maxLines = 2), lp().apply { bottomMargin = ctx.dp(4) })
                addView(line(R.string.sp_total_amount, totalAmount))
                addView(line(R.string.sp_total_price, totalPrice))
            }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(12) })
        }
    }

    private fun render(s: SalesProductViewModel.State) {
        val ctx = requireContext()
        rangeButton.text = getString(s.range.label())
        totalAmount.text = "%,d".format(Locale.US, s.orders.sumOf { it.quantity })
        totalPrice.text = yuan(s.orders.sumOf { it.price * it.quantity })
        val key = listOf(s.range, s.query)
        val same = key == lastKey
        lastKey = key
        val q = s.query.trim()
        val list = s.orders.filter { q.isEmpty() || it.number.contains(q, ignoreCase = true) }
        val head = listOf<() -> View>({
            ctx.text(resources.getQuantityString(R.plurals.sp_orders, list.size, list.size), 13, UiColors.Grey) { padDp(4, 6, 4, 0) }
        })
        val tail = if (list.isEmpty()) listOf<() -> View>({
            ctx.text(getString(R.string.sp_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) }
        }) else emptyList()
        lazy.submit(head, list.map { o -> { orderRow(o) } }, tail, same)
    }

    /** One order's lines; the product image sits at the bottom right. */
    private fun orderRow(o: ProductSaleOrder): View {
        val ctx = requireContext()
        fun line(@StringRes label: Int, value: String, color: Int = UiColors.Title, bold: Boolean = false) = ctx.horizontal {
            padDp(0, 2)
            addView(ctx.text(getString(label), 13, UiColors.Grey), lp(ctx.dp(118), WRAP))
            addView(ctx.text(value, 13, color, bold = bold, maxLines = 2), lp(0, WRAP, 1f))
        }
        val product = vm.listing!!.product
        return ctx.frame { padDp(0, 10, 0, 0) }.apply {
            addView(ctx.vertical {
                background = ctx.roundedDp(UiColors.White, 10)
                padDp(14, 12)
                addView(line(R.string.sp_order_no, o.number, bold = true))
                addView(line(R.string.sp_inventory_id, o.inventoryId))
                addView(line(R.string.sp_product_name, o.productName))
                addView(line(R.string.sp_created, o.createdAt))
                addView(line(R.string.sp_completed, o.completedAt ?: getString(R.string.sp_not_completed),
                    if (o.completedAt == null) UiColors.Amber else UiColors.Title))
                addView(ctx.horizontal {
                    gravity = Gravity.BOTTOM
                    addView(ctx.vertical {
                        addView(line(R.string.sp_cost_price, yuan(o.cost) + " / " + yuan(o.price)))
                        addView(line(R.string.sp_amount, "%,d".format(Locale.US, o.quantity), bold = true))
                        addView(line(R.string.sp_refund_price, "${o.refundCount} / " + yuan(o.refundAmount),
                            if (o.refundCount > 0) UiColors.Price else UiColors.Title))
                    }, lp(0, WRAP, 1f))
                    addView(ctx.productImage(product, 48), lp(ctx.dp(48), ctx.dp(48)).apply { leftMargin = ctx.dp(8) })
                })
            }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun yuan(v: Double) = "¥" + "%,.2f".format(Locale.US, v)

    private fun showRangeSheet() {
        val ctx = requireContext()
        sheetOpen = true
        lateinit var sheet: Dialog
        val current = vm.state.value.range
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            addView(ctx.text(getString(R.string.sr_date), 17, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            RANGES.forEach { r ->
                addView(ctx.divider())
                val on = r == current
                addView(ctx.horizontal {
                    padDp(16, 14)
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectable(ctx)
                    onClick { vm.setRange(r); sheet.dismiss() }
                    addView(ctx.text(getString(r.label()), 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                })
            }
        }
        sheet = track(ctx.bottomSheet(ctx.vScroll(content)) { sheetOpen = false })
    }

    companion object {
        const val ARG_ID = "id"
        const val ARG_RANGE = "range"
        private const val KEY_SHEET = "sp_sheet"
        /** Same order as the Sales report's Date select. */
        private val RANGES = listOf(SummaryRange.TODAY, SummaryRange.THIS_WEEK, SummaryRange.YESTERDAY, SummaryRange.THIS_MONTH,
            SummaryRange.LAST_7_DAYS, SummaryRange.LAST_30_DAYS)
    }
}

@HiltViewModel
class SalesProductViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    stats: StatsRepository,
) : ViewModel() {
    private val repo = stats.session()
    /** Offline strip / failure box for the figures this page shows. */
    val sync = repo.status

    /** Fetches this page's figures again (Retry). */
    fun retry() = repo.refresh()

    data class State(val range: SummaryRange, val query: String, val orders: List<ProductSaleOrder>)

    private val id: Long = saved[SalesProductFragment.ARG_ID] ?: 0L
    /** The period the page was opened with (Reset goes back to it). */
    private val startRange: SummaryRange =
        saved.get<String>(SalesProductFragment.ARG_RANGE)?.let { runCatching { SummaryRange.valueOf(it) }.getOrNull() } ?: SummaryRange.TODAY
    val listing: Listing? get() = repo.listing(id)

    private val _state = MutableStateFlow(load(
        saved.get<String>(KEY_RANGE)?.let { runCatching { SummaryRange.valueOf(it) }.getOrNull() } ?: startRange, saved[KEY_QUERY] ?: ""))
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        // Figures arrive (or are fetched again): show them.
        viewModelScope.launch { repo.changes.drop(1).collect { _state.value = _state.value.let { it.copy(orders = repo.productOrders(id, it.range)) } } }
    }

    private fun load(range: SummaryRange, query: String): State {
        saved[KEY_RANGE] = range.name
        saved[KEY_QUERY] = query
        return State(range, query, repo.productOrders(id, range))
    }

    fun setRange(r: SummaryRange) = _state.value.let { if (it.range != r) _state.value = load(r, it.query) }
    fun setQuery(q: String) = _state.value.let { if (it.query != q) { saved[KEY_QUERY] = q; _state.value = it.copy(query = q) } }
    fun reset() { _state.value = load(startRange, "") }

    private companion object {
        const val KEY_RANGE = "sp_range"
        const val KEY_QUERY = "sp_query"
    }
}
