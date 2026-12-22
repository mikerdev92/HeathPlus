package com.healthplus.app.ui.stats

import android.app.Dialog
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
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
import com.healthplus.app.domain.ProductHistoryPoint
import com.healthplus.app.domain.SummaryRange
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.home.ChartLine
import com.healthplus.app.ui.home.LineChartView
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
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.tinted
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.PageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteHeader
import com.healthplus.app.ui.products.label
import com.healthplus.app.ui.products.productImage
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import javax.inject.Inject

/**
 * Analyze / Products → one product's history. No sidebar and no bottom bar; the header has the back arrow and the
 * product name with its product number under it.
 * Body: product card, period select (bottom sheet), totals, Visitors / Sales count chart, then one row per day (per
 * hour for Today / Yesterday), newest first.
 */
@AndroidEntryPoint
class ProductHistoryFragment : PageFragment() {
    override val withDrawer get() = false
    override val showBottomArea get() = false
    private val vm: ProductHistoryViewModel by viewModels()
    private lateinit var lazy: LazyList
    private var sheetOpen = false
    private var lastRange: SummaryRange? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        val l = vm.listing
        val header = ctx.whiteHeader("", onMenu = {}, onBack = { nav.back() })
        header.title?.apply {
            maxLines = 2
            text = if (l == null) getString(R.string.phis_missing) else titleOf(l)
        }
        frame.setHeader(header.view)
        lazy = LazyList(ctx, dividers = false).apply { view.padDp(12, 0, 12, 20) }
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(syncStatusView(vm.sync) { vm.retry() })
            addView(lazy.view, lp(MATCH, 0, 1f))
        })
        // The title shows the product once it has loaded.
        if (l == null) collect(vm.sync) { _ ->
            val now = vm.listing
            header.title?.text = if (now == null) getString(R.string.phis_missing) else titleOf(now)
        }
        if (l == null) return
        collect(vm.state) { render(l, it) }
        if (savedInstanceState?.getBoolean(KEY_SHEET) == true) showRangeSheet()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_SHEET, sheetOpen)
    }

    /** Product name (bold) with the product number under it, in smaller grey type. */
    private fun titleOf(l: Listing): CharSequence {
        val ctx = requireContext()
        return SpannableStringBuilder().apply {
            // append(text, span, flags) needs API 21.
            append(l.product.name)
            setSpan(com.healthplus.app.ui.kit.BoldSpan(requireContext()), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append("\n")
            val start = length
            append(l.product.number)
            setSpan(AbsoluteSizeSpan(ctx.dp(12)), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(UiColors.Grey), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun render(l: Listing, s: ProductHistoryViewModel.State) {
        val ctx = requireContext()
        val same = s.range == lastRange
        lastRange = s.range
        val head = listOf<() -> View>(
            { productCard(l) },
            { rangeSelect(s.range) },
            { totals(s.points) },
            { chartCard(s) },
            { ctx.text(getString(if (s.points.firstOrNull()?.label?.contains(':') == true) R.string.phis_by_hour else R.string.phis_by_day),
                15, UiColors.Title, bold = true) { padDp(4, 16, 4, 6) } },
        )
        val rows = s.points.map { p -> { historyRow(p) } }
        val tail = if (s.points.isEmpty()) listOf<() -> View>({
            ctx.text(getString(R.string.phis_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 32) }
        }) else emptyList()
        lazy.submit(head, rows, tail, same)
    }

    private fun card(block: LinearLayout.() -> Unit): View {
        val ctx = requireContext()
        return ctx.frame { padDp(0, 12, 0, 0) }.apply {
            addView(ctx.vertical {
                background = ctx.roundedDp(UiColors.White, 16)
                padDp(14, 12)
                block()
            }, flp(MATCH, android.widget.FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun productCard(l: Listing): View {
        val ctx = requireContext()
        fun line(@StringRes label: Int, value: String, color: Int = UiColors.Title) = ctx.horizontal {
            padDp(0, 2)
            addView(ctx.text(getString(label), 13, UiColors.Grey), lp(ctx.dp(96), WRAP))
            addView(ctx.text(value, 13, color, maxLines = 1), lp(0, WRAP, 1f))
        }
        return card {
            addView(ctx.horizontal {
                addView(ctx.productImage(l.product, 64), lp(ctx.dp(64), ctx.dp(64)))
                addView(ctx.vertical {
                    addView(line(R.string.phis_inventory_id, l.inventoryId))
                    addView(line(R.string.pst_sale_price, l.price ?: "-", UiColors.Price))
                    addView(line(R.string.pst_type, getString(l.product.kind.label())))
                    addView(line(R.string.pst_inventory, l.stock?.toString() ?: "-"))
                }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(12) })
            })
        }
    }

    private fun rangeSelect(range: SummaryRange): View {
        val ctx = requireContext()
        return ctx.frame { padDp(0, 12, 0, 0) }.apply {
            addView(ctx.text(getString(range.label()), 14, UiColors.Title, maxLines = 1) {
                background = ctx.roundedDp(UiColors.White, 8, UiColors.Border)
                gravity = Gravity.CENTER_VERTICAL
                minHeight = ctx.dp(42)
                padDp(12, 0, 8, 0)
                setCompoundDrawables(null, null, ctx.tinted(R.drawable.ic_tb_chevron_down, UiColors.Grey, 18), null)
                onClick { showRangeSheet() }
            }, flp(MATCH, android.widget.FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    /** Four totals for the period: visitors, sales count, sales amount, orders. */
    private fun totals(points: List<ProductHistoryPoint>): View {
        val ctx = requireContext()
        val amount = points.sumOf { it.salesAmount }
        val items = listOf(
            R.string.pst_visitors to points.sumOf { it.visitors }.toString(),
            R.string.pst_sales_count to points.sumOf { it.salesCount }.toString(),
            R.string.pst_sales_amount to "¥" + "%,.2f".format(Locale.US, amount),
            R.string.orders_count to points.sumOf { it.orders }.toString(),
        )
        return card {
            items.chunked(2).forEachIndexed { r, pair ->
                addView(ctx.horizontal {
                    if (r > 0) padDp(0, 10, 0, 0)
                    pair.forEach { (label, value) ->
                        addView(ctx.vertical {
                            addView(ctx.text(getString(label), 12, UiColors.Grey))
                            addView(ctx.text(value, 17, UiColors.Title, bold = true, maxLines = 1))
                        }, lp(0, WRAP, 1f))
                    }
                })
            }
        }
    }

    private fun chartCard(s: ProductHistoryViewModel.State): View {
        val ctx = requireContext()
        val oldest = s.points.asReversed()
        return card {
            addView(ctx.text(getString(R.string.phis_trend), 15, UiColors.Title, bold = true))
            val lines = buildList {
                if (s.showVisitors) add(ChartLine(UiColors.Blue, oldest.map { it.visitors.toDouble() }))
                if (s.showSales) add(ChartLine(UiColors.Amber, oldest.map { it.salesCount.toDouble() }))
            }
            addView(LineChartView(ctx).apply {
                set(oldest.map { if (it.label.length == 10) it.label.substring(5) else it.label }, lines,
                    "Product history: visitors ${oldest.sumOf { it.visitors }}, sales ${oldest.sumOf { it.salesCount }}")
            }, lp(MATCH, ctx.dp(180)).apply { topMargin = ctx.dp(10) })
            addView(ctx.horizontal {
                addView(check(R.string.pst_visitors, UiColors.Blue, s.showVisitors) { vm.toggleVisitors() })
                addView(check(R.string.pst_sales_count, UiColors.Amber, s.showSales) { vm.toggleSales() },
                    lp(WRAP, WRAP).apply { leftMargin = ctx.dp(20) })
            })
        }
    }

    private fun check(@StringRes label: Int, color: Int, on: Boolean, onTap: () -> Unit): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(0, 8)
            addView(ctx.frame {
                background = ctx.roundedDp(if (on) color else UiColors.White, 4, color, 1.5f)
                if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.OnColor, 14), flp(ctx.dp(14), ctx.dp(14), Gravity.CENTER))
            }, lp(ctx.dp(18), ctx.dp(18)))
            addView(ctx.text(getString(label), 14, UiColors.Title), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(6) })
            contentDescription = getString(label)
            onClick { onTap() }
        }
    }

    /** Date (or hour) on the left; visitors, sales count, orders and amount. */
    private fun historyRow(p: ProductHistoryPoint): View {
        val ctx = requireContext()
        fun figure(@StringRes label: Int, value: String) = ctx.vertical {
            addView(ctx.text(getString(label), 11, UiColors.Grey, maxLines = 1))
            addView(ctx.text(value, 14, UiColors.Title, bold = true, maxLines = 1))
        }
        return ctx.frame { padDp(0, 0, 0, 8) }.apply {
            addView(ctx.vertical {
                background = ctx.roundedDp(UiColors.White, 14)
                padDp(14, 10)
                addView(ctx.horizontal {
                    addView(ctx.text(p.label, 14, UiColors.Title, bold = true), lp(0, WRAP, 1f))
                    addView(ctx.text("¥" + "%,.2f".format(Locale.US, p.salesAmount), 14,
                        if (p.salesAmount > 0) UiColors.Price else UiColors.Grey, bold = true))
                })
                addView(ctx.horizontal {
                    padDp(0, 6, 0, 0)
                    addView(figure(R.string.pst_visitors, p.visitors.toString()), lp(0, WRAP, 1f))
                    addView(figure(R.string.pst_sales_count, p.salesCount.toString()), lp(0, WRAP, 1f))
                    addView(figure(R.string.orders_count, p.orders.toString()), lp(0, WRAP, 1f))
                })
            }, flp(MATCH, android.widget.FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun showRangeSheet() {
        val ctx = requireContext()
        sheetOpen = true
        lateinit var sheet: Dialog
        val current = vm.state.value.range
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            addView(ctx.text(getString(R.string.sum_period), 16, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            ProductStatsFragment.LIST_RANGES.forEach { r ->
                val on = r == current
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    padDp(16, 14)
                    background = selectable(ctx)
                    addView(ctx.text(getString(r.label()), 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 20), lp(ctx.dp(20), ctx.dp(20)))
                    onClick { vm.setRange(r); sheet.dismiss() }
                })
            }
        }
        sheet = track(ctx.bottomSheet(content) { sheetOpen = false })
    }

    companion object {
        const val ARG_ID = "id"
        const val ARG_RANGE = "range"
        private const val KEY_SHEET = "phis_sheet"
    }
}

@HiltViewModel
class ProductHistoryViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    stats: StatsRepository,
) : ViewModel() {
    private val repo = stats.session()
    /** Offline strip / failure box for the figures this page shows. */
    val sync = repo.status

    /** Fetches this page's figures again (Retry). */
    fun retry() = repo.refresh()

    data class State(val range: SummaryRange, val showVisitors: Boolean, val showSales: Boolean, val points: List<ProductHistoryPoint>)

    private val id: Long = saved[ProductHistoryFragment.ARG_ID] ?: 0L
    val listing: Listing? get() = repo.listing(id)

    private val _state = MutableStateFlow(load(
        (saved.get<String>(KEY_RANGE) ?: saved.get<String>(ProductHistoryFragment.ARG_RANGE))
            ?.let { runCatching { SummaryRange.valueOf(it) }.getOrNull() } ?: SummaryRange.LAST_30_DAYS,
        saved[KEY_VISITORS] ?: true, saved[KEY_SALES] ?: true,
    ))
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        // Figures arrive (or are fetched again): show them.
        viewModelScope.launch { repo.changes.drop(1).collect { _state.value = _state.value.let { it.copy(points = repo.productHistory(id, it.range)) } } }
    }

    private fun load(r: SummaryRange, v: Boolean, s: Boolean) = State(r, v, s, repo.productHistory(id, r))

    private fun update(s: State) {
        saved[KEY_RANGE] = s.range.name
        saved[KEY_VISITORS] = s.showVisitors
        saved[KEY_SALES] = s.showSales
        _state.value = s
    }

    fun setRange(r: SummaryRange) = _state.value.let { if (it.range != r) update(load(r, it.showVisitors, it.showSales)) }
    /** At least one line stays shown. */
    fun toggleVisitors() = _state.value.let { if (it.showSales || !it.showVisitors) update(it.copy(showVisitors = !it.showVisitors)) }
    fun toggleSales() = _state.value.let { if (it.showVisitors || !it.showSales) update(it.copy(showSales = !it.showSales)) }

    private companion object {
        const val KEY_RANGE = "h_range"
        const val KEY_VISITORS = "h_visitors"
        const val KEY_SALES = "h_sales"
    }
}
