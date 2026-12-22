package com.healthplus.app.ui.stats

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
import com.healthplus.app.domain.CountUnit
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.ProductStat
import com.healthplus.app.domain.SalesCount
import com.healthplus.app.domain.SummaryRange
import com.healthplus.app.domain.VisitorNetwork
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
import com.healthplus.app.ui.kit.hScroll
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
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.StatsMenuItem
import com.healthplus.app.ui.products.label
import com.healthplus.app.ui.products.productImage
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import com.healthplus.app.ui.kit.tone

/**
 * Analytical statistics → Products ("Analyze / Products") and → Product types ("Analyze / Product types"), the same
 * page for now ([ARG_ITEM] says which). Tabs: Data analyze, Product list.
 * Data analyze: period select (left) and By day / By week select (right), both bottom sheets; then the Sales count
 * card: line chart, Previous round / Current round checks, and each round's start ~ end date.
 */
@AndroidEntryPoint
class ProductStatsFragment : MainPageFragment() {
    private val vm: ProductStatsViewModel by viewModels()
    override val selectedItem get() = DrawerItem.STATS
    private val item get() = StatsMenuItem.valueOf(requireArguments().getString(ARG_ITEM) ?: StatsMenuItem.PRODUCTS.name)
    private lateinit var tabsBox: LinearLayout
    private lateinit var body: FrameLayout
    private lateinit var analyzeBox: FrameLayout
    private lateinit var listBox: View
    private lateinit var kindBar: LinearLayout
    private lateinit var listRange: TextView
    private lateinit var lazy: LazyList
    private var lastListKey: Any? = null
    private var sheetOpen = SHEET_NONE

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(R.string.pst_title, getString(item.label))).view)
        tabsBox = ctx.horizontal { setBackgroundColor(UiColors.White) }
        analyzeBox = ctx.frame()
        listBox = buildListTab()
        body = ctx.frame {
            setBackgroundColor(UiColors.PageGrey)
            addView(analyzeBox, flp(MATCH, MATCH))
            addView(listBox, flp(MATCH, MATCH))
        }
        frame.setBody(ctx.vertical {
            addView(syncStatusView(vm.sync) { vm.retry() })
            // Visitors has only the Data analyze part: no tab bar.
            if (item != StatsMenuItem.VISITORS) {
                addView(tabsBox)
                addView(ctx.divider())
            }
            addView(body, lp(MATCH, 0, 1f))
        })
        collect(vm.state) { render(it) }
        collect(vm.list) { renderList(it) }
        when (savedInstanceState?.getInt(KEY_SHEET)) {
            SHEET_RANGE -> showRangeSheet()
            SHEET_UNIT -> showUnitSheet()
            SHEET_LIST_RANGE -> showListRangeSheet()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_SHEET, sheetOpen)
    }

    private fun render(s: ProductStatsViewModel.State) {
        val ctx = requireContext()
        tabsBox.removeAllViews()
        listOf(R.string.pst_tab_analyze, R.string.pst_tab_list).forEachIndexed { i, label ->
            val on = i == s.tab
            tabsBox.addView(ctx.vertical {
                background = selectable(ctx)
                onClick { vm.setTab(i) }
                addView(ctx.text(getString(label), 14, if (on) UiColors.Blue else UiColors.Title, bold = on, maxLines = 1) {
                    gravity = Gravity.CENTER
                    padDp(8, 12)
                }, lp(MATCH, WRAP))
                addView(View(ctx).apply { setBackgroundColor(if (on) UiColors.Blue else 0) }, lp(MATCH, ctx.dp(2)))
            }, lp(0, WRAP, 1f))
        }
        val tab = if (item == StatsMenuItem.VISITORS) 0 else s.tab
        listBox.visibility = if (tab == 1) View.VISIBLE else View.GONE
        analyzeBox.visibility = if (tab == 1) View.GONE else View.VISIBLE
        analyzeBox.removeAllViews()
        if (tab == 1) return
        val scroll = ctx.vScroll(ctx.vertical {
            padDp(12, 12, 12, 24)
            addView(ctx.horizontal {
                addView(select(getString(s.range.label())) { showRangeSheet() }, lp(0, WRAP, 1f))
                addView(select(getString(s.unit.label())) { showUnitSheet() }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(10) })
            })
            addView(salesCard(s), lp().apply { topMargin = ctx.dp(12) })
        })
        analyzeBox.addView(scroll, flp(MATCH, MATCH))
    }

    /** Product list tab (built once so the search field keeps focus): type tabs, period select, search, list. */
    private fun buildListTab(): View {
        val ctx = requireContext()
        kindBar = ctx.horizontal { padDp(4, 0) }
        listRange = select("") { showListRangeSheet() }
        val field = ctx.plainField(getString(if (item == StatsMenuItem.PRODUCT_TYPES) R.string.ptp_search_hint else R.string.pst_search_hint), 14, onChange = { vm.setQuery(it) }).apply {
            setText(vm.list.value.query)
        }
        lazy = LazyList(ctx, dividers = false).apply { view.padDp(12, 0, 12, 16) }
        return ctx.vertical {
            addView(ctx.hScroll(kindBar).apply { setBackgroundColor(UiColors.White) })
            addView(ctx.divider())
            addView(ctx.vertical {
                padDp(12, 10, 12, 4)
                addView(listRange, lp(MATCH, WRAP))
                addView(ctx.inputBox(field, 40) {
                    gravity = Gravity.CENTER_VERTICAL
                    background = ctx.roundedDp(UiColors.White, 20, UiColors.Border)
                    padDp(14, 6)
                    addView(ctx.icon(R.drawable.ic_tb_search, UiColors.Grey, 18), 0, lp(ctx.dp(18), ctx.dp(18)).apply { rightMargin = ctx.dp(8) })
                }, lp(MATCH, WRAP).apply { topMargin = ctx.dp(10) })
            })
            addView(lazy.view, lp(MATCH, 0, 1f))
        }
    }

    private fun renderList(s: ProductStatsViewModel.ListState) {
        val ctx = requireContext()
        kindBar.removeAllViews()
        (listOf<ProductKind?>(null) + ProductKind.entries).forEach { k ->
            val on = k == s.kind
            kindBar.addView(ctx.vertical {
                background = selectable(ctx)
                padDp(12, 0)
                onClick { vm.setKind(k) }
                addView(ctx.text(k?.let { getString(it.label()) } ?: getString(R.string.pst_all), 14,
                    if (on) UiColors.Blue else UiColors.Title, bold = on, maxLines = 1) { gravity = Gravity.CENTER; padDp(0, 12) }, lp(WRAP, WRAP))
                addView(View(ctx).apply { setBackgroundColor(if (on) UiColors.Blue else 0) }, lp(MATCH, ctx.dp(2)))
            }, lp(WRAP, WRAP))
        }
        listRange.text = getString(s.range.label())
        val key = listOf(s.kind, s.range, s.query)
        val same = key == lastListKey
        lastListKey = key
        if (item == StatsMenuItem.PRODUCT_TYPES) {
            renderTypes(s, same)
            return
        }
        val head = mutableListOf<() -> View>({
            ctx.text(resources.getQuantityString(R.plurals.products_found, s.items.size, s.items.size), 13, UiColors.Grey) { padDp(4, 8, 4, 0) }
        })
        if (s.items.isEmpty()) head += {
            ctx.text(getString(R.string.ra_no_products), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) }
        }
        lazy.submit(head, s.items.map { p -> { productRow(p, p.listing.product.id in s.expanded) } }, emptyList(), same)
    }

    /**
     * Product types page: one card per product type (only the chosen one on a type tab; the search matches type
     * names), most sold first: product type, sale amount (pieces sold), sale price (¥), product count.
     */
    private fun renderTypes(s: ProductStatsViewModel.ListState, same: Boolean) {
        val ctx = requireContext()
        val q = s.query.trim()
        val groups = s.items.groupBy { it.listing.product.kind }
            .filterKeys { q.isEmpty() || getString(it.label()).contains(q, ignoreCase = true) }
            .entries.sortedByDescending { e -> e.value.sumOf { it.salesCount } }
        val head = mutableListOf<() -> View>({
            ctx.text(resources.getQuantityString(R.plurals.ptp_found, groups.size, groups.size), 13, UiColors.Grey) { padDp(4, 8, 4, 0) }
        })
        if (groups.isEmpty()) head += {
            ctx.text(getString(R.string.ptp_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) }
        }
        lazy.submit(head, groups.map { (kind, list) -> { typeRow(kind, list) } }, emptyList(), same)
    }

    private fun typeRow(kind: ProductKind, list: List<ProductStat>): View {
        val ctx = requireContext()
        fun line(@StringRes label: Int, value: String, color: Int = UiColors.Title) = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(0, 4)
            addView(ctx.text(getString(label), 14, UiColors.Grey), lp(0, WRAP, 1f))
            addView(ctx.text(value, 15, color, bold = true, maxLines = 1))
        }
        return ctx.frame { padDp(0, 10, 0, 0) }.apply { addView(ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 14)
            padDp(14, 12)
            addView(ctx.text(getString(R.string.pst_type), 12, UiColors.Grey))
            addView(ctx.text(getString(kind.label()), 16, UiColors.Title, bold = true, maxLines = 1))
            addView(ctx.divider(verticalMarginDp = 8))
            addView(line(R.string.ptp_sale_amount, list.sumOf { it.salesCount }.toString()))
            addView(line(R.string.pst_sale_price, "¥" + "%,.2f".format(java.util.Locale.US, list.sumOf { it.salesAmount }), UiColors.Price))
            addView(line(R.string.ptp_product_count, list.size.toString()))
        }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT)) }
    }

    /**
     * Product number, name, visitors, sale price, product type, inventory, and "More" at the bottom right, which
     * shows the period's sales count, sales amount, orders and conversion rate.
     */
    private fun productRow(p: ProductStat, open: Boolean): View {
        val ctx = requireContext()
        val l = p.listing
        fun line(@StringRes label: Int, value: String, color: Int = UiColors.Title) = ctx.horizontal {
            padDp(0, 2)
            addView(ctx.text(getString(label), 13, UiColors.Grey), lp(ctx.dp(96), WRAP))
            addView(ctx.text(value, 13, color, maxLines = 1), lp(0, WRAP, 1f))
        }
        return ctx.frame { padDp(0, 10, 0, 0) }.apply { addView(ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 14)
            padDp(14, 12, 14, 8)
            // Tapping the card opens the product's history ("More" keeps its own tap).
            onClick { nav.openProductHistory(l.product.id, vm.list.value.range) }
            addView(ctx.horizontal {
                addView(ctx.productImage(l.product, 64), lp(ctx.dp(64), ctx.dp(64)))
                addView(ctx.vertical {
                    addView(ctx.text(l.product.number, 12, UiColors.Grey, maxLines = 1))
                    addView(ctx.text(l.product.name, 15, UiColors.Title, bold = true, maxLines = 2) { padDp(0, 2, 0, 4) })
                    addView(line(R.string.pst_visitors, p.visitors.toString()))
                    addView(line(R.string.pst_sale_price, l.price ?: "-", UiColors.Price))
                    addView(line(R.string.pst_type, getString(l.product.kind.label())))
                    addView(line(R.string.pst_inventory, l.stock?.toString() ?: "-"))
                }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(12) })
            })
            if (open) {
                addView(ctx.vertical {
                    background = ctx.roundedDp(UiColors.PageGrey, 8)
                    padDp(12, 8)
                    addView(line(R.string.pst_sales_count, p.salesCount.toString()))
                    addView(line(R.string.pst_sales_amount, "¥" + "%,.2f".format(java.util.Locale.US, p.salesAmount)))
                    addView(line(R.string.orders_count, p.orders.toString()))
                    val rate = if (p.visitors == 0) 0.0 else p.orders * 100.0 / p.visitors
                    addView(line(R.string.pst_conversion, "%.1f%%".format(java.util.Locale.US, rate)))
                }, lp().apply { topMargin = ctx.dp(8) })
            }
            addView(ctx.horizontal {
                gravity = Gravity.END
                addView(ctx.text(getString(if (open) R.string.pst_less else R.string.pst_more), 13, UiColors.Blue) {
                    background = selectable(ctx)
                    padDp(8, 6)
                    onClick { vm.toggleExpanded(l.product.id) }
                })
            })
        }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT)) }
    }

    private fun showListRangeSheet() = optionSheet(SHEET_LIST_RANGE, R.string.sum_period, LIST_RANGES.map { getString(it.label()) },
        LIST_RANGES.indexOf(vm.list.value.range)) { vm.setListRange(LIST_RANGES[it]) }

    private fun select(label: String, onTap: () -> Unit): TextView {
        val ctx = requireContext()
        return ctx.text(label, 14, UiColors.Title, maxLines = 1) {
            background = ctx.roundedDp(UiColors.White, 8, UiColors.Border)
            gravity = Gravity.CENTER_VERTICAL
            minHeight = ctx.dp(42)
            padDp(12, 0, 8, 0)
            setCompoundDrawables(null, null, ctx.tinted(R.drawable.ic_tb_chevron_down, UiColors.Grey, 18), null)
            onClick { onTap() }
        }
    }

    private fun salesCard(s: ProductStatsViewModel.State): View {
        val ctx = requireContext()
        val c: SalesCount = s.count
        return ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 16)
            padDp(16)
            if (item == StatsMenuItem.VISITORS) {
                // Fixed network / Mobile network: the chart draws the selected one.
                addView(ctx.horizontal {
                    VisitorNetwork.entries.forEachIndexed { i, n ->
                        val on = n == s.network
                        val label = getString(if (n == VisitorNetwork.FIXED) R.string.vis_fixed else R.string.vis_mobile)
                        addView(ctx.text(label, 13, if (on) UiColors.OnColor else UiColors.Title, bold = on, maxLines = 1) {
                            gravity = Gravity.CENTER
                            background = ctx.roundedDp(if (on) UiColors.Blue else UiColors.White, 16, if (on) UiColors.Blue else UiColors.Border)
                            padDp(12, 6)
                            contentDescription = label
                            onClick { vm.setNetwork(n) }
                        }, lp(WRAP, WRAP).apply { if (i > 0) leftMargin = ctx.dp(8) })
                    }
                })
            } else {
                addView(ctx.text(getString(R.string.pst_sales_count), 16, UiColors.Title, bold = true))
            }
            val lines = buildList {
                if (s.showPrevious) add(ChartLine(PREVIOUS_COLOR, c.previous.values))
                if (s.showCurrent) add(ChartLine(UiColors.Blue, c.current.values))
            }
            addView(LineChartView(ctx).apply {
                set(c.labels, lines, "Sales count: current ${c.current.values.sum().toLong()}, previous ${c.previous.values.sum().toLong()}")
            }, lp(MATCH, ctx.dp(190)).apply { topMargin = ctx.dp(12) })
            addView(ctx.horizontal {
                addView(check(R.string.pst_previous, PREVIOUS_COLOR, s.showPrevious) { vm.togglePrevious() })
                addView(check(R.string.pst_current, UiColors.Blue, s.showCurrent) { vm.toggleCurrent() },
                    lp(WRAP, WRAP).apply { leftMargin = ctx.dp(20) })
            }, lp().apply { topMargin = ctx.dp(4) })
            addView(ctx.divider(verticalMarginDp = 6))
            addView(roundRow(R.string.pst_current_date, UiColors.Blue, c.current.start, c.current.end, c.current.values.sum()))
            addView(roundRow(R.string.pst_previous_date, PREVIOUS_COLOR, c.previous.start, c.previous.end, c.previous.values.sum()))
        }
    }

    /** Square check in the line's colour, then its label. */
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

    /** "Current round  2026-12-08 ~ 2026-12-14", the round's total count under the dates. */
    private fun roundRow(@StringRes label: Int, color: Int, start: String, end: String, total: Double): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(0, 6)
            addView(View(ctx).apply { background = ctx.roundedDp(color, 4) }, lp(ctx.dp(8), ctx.dp(8)))
            addView(ctx.text(getString(label), 14, UiColors.Title, bold = true), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(8) })
            addView(ctx.vertical {
                gravity = Gravity.END
                addView(ctx.text(if (start == end) start else "$start ~ $end", 13, UiColors.Title, maxLines = 1))
                addView(ctx.text(getString(R.string.pst_total, total.toLong()), 12, UiColors.Grey, maxLines = 1))
            })
        }
    }

    private fun showRangeSheet() = optionSheet(SHEET_RANGE, R.string.sum_period, SummaryRange.entries.map { getString(it.label()) },
        SummaryRange.entries.indexOf(vm.state.value.range)) { vm.setRange(SummaryRange.entries[it]) }

    private fun showUnitSheet() = optionSheet(SHEET_UNIT, R.string.pst_unit, CountUnit.entries.map { getString(it.label()) },
        CountUnit.entries.indexOf(vm.state.value.unit)) { vm.setUnit(CountUnit.entries[it]) }

    private fun optionSheet(kind: Int, @StringRes title: Int, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val ctx = requireContext()
        sheetOpen = kind
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            addView(ctx.text(getString(title), 16, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            options.forEachIndexed { i, label ->
                val on = i == selected
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    padDp(16, 14)
                    background = selectable(ctx)
                    addView(ctx.text(label, 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 20), lp(ctx.dp(20), ctx.dp(20)))
                    onClick { onPick(i); sheet.dismiss() }
                })
            }
        }
        sheet = track(ctx.bottomSheet(content) { sheetOpen = SHEET_NONE })
    }

    companion object {
        /** Navigation argument: the [StatsMenuItem] name (PRODUCTS, PRODUCT_TYPES or VISITORS). */
        const val ARG_ITEM = "item"
        private const val KEY_SHEET = "pst_sheet"
        private const val SHEET_NONE = 0
        private const val SHEET_RANGE = 1
        private const val SHEET_UNIT = 2
        private const val SHEET_LIST_RANGE = 3
        /** Product list periods, in the order asked for (Recent 30 days first). */
        val LIST_RANGES = listOf(SummaryRange.LAST_30_DAYS, SummaryRange.TODAY, SummaryRange.YESTERDAY, SummaryRange.THIS_WEEK,
            SummaryRange.THIS_MONTH, SummaryRange.LAST_7_DAYS)
        private val PREVIOUS_COLOR get() = tone(0xFFA0A7B1.toInt())
    }
}

@StringRes
internal fun CountUnit.label(): Int = when (this) {
    CountUnit.BY_DAY -> R.string.pst_by_day
    CountUnit.BY_WEEK -> R.string.pst_by_week
}

@HiltViewModel
class ProductStatsViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    stats: StatsRepository,
) : ViewModel() {
    private val repo = stats.session()
    /** Offline strip / failure box for the figures this page shows. */
    val sync = repo.status

    /** Fetches this page's figures again (Retry). */
    fun retry() = repo.refresh()

    /** On Product types the search matches type names (in the page), not products. */
    private val isTypes = saved.get<String>(ProductStatsFragment.ARG_ITEM) == StatsMenuItem.PRODUCT_TYPES.name
    private val isVisitors = saved.get<String>(ProductStatsFragment.ARG_ITEM) == StatsMenuItem.VISITORS.name

    data class State(val tab: Int, val range: SummaryRange, val unit: CountUnit, val showPrevious: Boolean,
                     val showCurrent: Boolean, val count: SalesCount, val network: VisitorNetwork)

    data class ListState(val kind: ProductKind?, val range: SummaryRange, val query: String, val expanded: Set<Long>,
                         val items: List<ProductStat>)

    private val _list = MutableStateFlow(loadList(
        saved.get<String>(KEY_L_KIND)?.let { runCatching { ProductKind.valueOf(it) }.getOrNull() },
        saved.get<String>(KEY_L_RANGE)?.let { runCatching { SummaryRange.valueOf(it) }.getOrNull() } ?: SummaryRange.LAST_30_DAYS,
        saved[KEY_L_QUERY] ?: "", saved.get<LongArray>(KEY_L_OPEN)?.toSet() ?: emptySet(),
    ))
    val list: StateFlow<ListState> = _list.asStateFlow()

    private fun loadList(kind: ProductKind?, range: SummaryRange, query: String, expanded: Set<Long>) =
        ListState(kind, range, query, expanded, repo.productStats(range, kind, if (isTypes) "" else query))

    private fun updateList(s: ListState) {
        saved[KEY_L_KIND] = s.kind?.name
        saved[KEY_L_RANGE] = s.range.name
        saved[KEY_L_QUERY] = s.query
        saved[KEY_L_OPEN] = s.expanded.toLongArray()
        _list.value = s
    }

    fun setKind(k: ProductKind?) = _list.value.let { if (it.kind != k) updateList(loadList(k, it.range, it.query, it.expanded)) }
    fun setListRange(r: SummaryRange) = _list.value.let { if (it.range != r) updateList(loadList(it.kind, r, it.query, it.expanded)) }
    fun setQuery(q: String) = _list.value.let { if (it.query != q) updateList(loadList(it.kind, it.range, q, it.expanded)) }
    fun toggleExpanded(id: Long) = _list.value.let {
        updateList(it.copy(expanded = if (id in it.expanded) it.expanded - id else it.expanded + id))
    }

    private val _state = MutableStateFlow(load(
        saved[KEY_TAB] ?: 0,
        saved.get<String>(KEY_RANGE)?.let { runCatching { SummaryRange.valueOf(it) }.getOrNull() } ?: SummaryRange.LAST_7_DAYS,
        saved.get<String>(KEY_UNIT)?.let { runCatching { CountUnit.valueOf(it) }.getOrNull() } ?: CountUnit.BY_DAY,
        saved[KEY_PREV] ?: true, saved[KEY_CUR] ?: true,
    ))
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        // Figures arrive (or are fetched again): show them.
        viewModelScope.launch { repo.changes.drop(1).collect { _list.value.let { _list.value = loadList(it.kind, it.range, it.query, it.expanded) }; _state.value.let { _state.value = load(it.tab, it.range, it.unit, it.showPrevious, it.showCurrent) } } }
    }

    private fun load(tab: Int, range: SummaryRange, unit: CountUnit, prev: Boolean, cur: Boolean) =
        network().let { n -> State(tab, range, unit, prev, cur, repo.salesCount(range, unit, if (isVisitors) n else null), n) }

    private fun network() = saved.get<String>(KEY_NETWORK)?.let { runCatching { VisitorNetwork.valueOf(it) }.getOrNull() } ?: VisitorNetwork.FIXED

    fun setNetwork(n: VisitorNetwork) {
        saved[KEY_NETWORK] = n.name
        _state.value.let { update(load(it.tab, it.range, it.unit, it.showPrevious, it.showCurrent)) }
    }

    private fun update(s: State) {
        saved[KEY_TAB] = s.tab
        saved[KEY_RANGE] = s.range.name
        saved[KEY_UNIT] = s.unit.name
        saved[KEY_PREV] = s.showPrevious
        saved[KEY_CUR] = s.showCurrent
        _state.value = s
    }

    fun setTab(t: Int) = update(_state.value.copy(tab = t))
    fun setRange(r: SummaryRange) = _state.value.let { update(load(it.tab, r, it.unit, it.showPrevious, it.showCurrent)) }
    fun setUnit(u: CountUnit) = _state.value.let { update(load(it.tab, it.range, u, it.showPrevious, it.showCurrent)) }

    /** At least one round stays shown. */
    fun togglePrevious() = _state.value.let { if (it.showCurrent || !it.showPrevious) update(it.copy(showPrevious = !it.showPrevious)) }
    fun toggleCurrent() = _state.value.let { if (it.showPrevious || !it.showCurrent) update(it.copy(showCurrent = !it.showCurrent)) }

    private companion object {
        const val KEY_TAB = "tab"
        const val KEY_RANGE = "range"
        const val KEY_UNIT = "unit"
        const val KEY_PREV = "show_prev"
        const val KEY_CUR = "show_cur"
        const val KEY_NETWORK = "network"
        const val KEY_L_KIND = "l_kind"
        const val KEY_L_RANGE = "l_range"
        const val KEY_L_QUERY = "l_query"
        const val KEY_L_OPEN = "l_open"
    }
}
