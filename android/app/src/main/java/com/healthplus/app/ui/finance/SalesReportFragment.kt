package com.healthplus.app.ui.finance

import android.app.Dialog
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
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
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.ProductStat
import com.healthplus.app.domain.SummaryRange
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.common.endSheet
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.FinanceMenuItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteSearchHeader
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.ui.products.label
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
 * Financial → Sales report. Header: title and a search icon (product name or number). Body: the total sale price
 * with the sale count and, on the right, the Filter button; then one card per product sold. Filter opens the right
 * side panel with the Product type and Date selects, each choosing in a bottom sheet.
 */
@AndroidEntryPoint
class SalesReportFragment : MainPageFragment() {
    private val csv = com.healthplus.app.ui.common.CsvDownload(this)
    private val vm: SalesReportViewModel by viewModels()
    override val selectedItem get() = DrawerItem.FINANCE
    private lateinit var lazy: LazyList
    private var searchShown: Boolean? = null
    private var lastKey: Any? = null
    private var panelOpen = false

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        // A new view (e.g. back from a details page) needs its header set again.
        searchShown = null
        lastKey = null
        val ctx = requireContext()
        lazy = LazyList(ctx, dividers = false)
        lazy.view.setBackgroundColor(UiColors.PageGrey)
        lazy.view.clipToPadding = false
        lazy.view.setPadding(ctx.dp(12), ctx.dp(4), ctx.dp(12), ctx.dp(24))
        frame.setBody(ctx.vertical {
            addView(syncStatusView(vm.sync) { vm.retry() })
            addView(lazy.view, lp(MATCH, 0, 1f))
        })
        frame.hideNavWhileScrolling(lazy.view)
        collect(vm.state) { s ->
            renderHeader(s.searching)
            render(s)
        }
        if (savedInstanceState?.getBoolean(KEY_PANEL) == true) showFilterPanel()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_PANEL, panelOpen)
    }

    private fun renderHeader(searching: Boolean) {
        if (searching == searchShown) return
        searchShown = searching
        val ctx = requireContext()
        if (searching) {
            frame.setHeader(ctx.whiteSearchHeader(vm.state.value.query, vm::setQuery, { vm.setSearching(false) },
                getString(R.string.sr_search_hint)).view)
            return
        }
        val search = ctx.iconButton(R.drawable.ic_tb_search, UiColors.Title, getString(R.string.search)) { vm.setSearching(true) }
        // Download: the products sold in the chosen period and type, as CSV (its own permission).
        val download = if (com.healthplus.app.data.store.RoleAccess.downloadSales) ctx.iconButton(R.drawable.ic_tb_download, UiColors.Title,
            getString(R.string.listing_download)) {
            val st = vm.state.value
            csv.offer("sales-${st.range.name.lowercase(java.util.Locale.US)}.csv", getString(R.string.sr_download)) { vm.export() }
        } else null
        frame.setHeader(whiteHeader(getString(FinanceMenuItem.SALES_REPORT.label), actions = listOfNotNull(download, search)).view)
    }

    private fun render(s: SalesReportViewModel.State) {
        val ctx = requireContext()
        val key = listOf(s.range, s.kind, s.query)
        val same = key == lastKey
        lastKey = key
        val head = listOf<() -> View>({ totalRow(s) }, {
            // The filters in use, under the total.
            ctx.text(getString(s.range.label()) + " · " + (s.kind?.let { getString(it.label()) } ?: getString(R.string.sr_all_types)),
                13, UiColors.Grey, maxLines = 1) { padDp(4, 10, 4, 0) }
        })
        val tail = if (s.items.isEmpty()) listOf<() -> View>({
            ctx.text(getString(R.string.sr_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) }
        }) else emptyList()
        lazy.submit(head, s.items.map { p -> { productRow(p) } }, tail, same)
    }

    /** Total sale price (sale count) on the left, the Filter button on the right. */
    private fun totalRow(s: SalesReportViewModel.State): View {
        val ctx = requireContext()
        val filtered = s.kind != null || s.range != SalesReportViewModel.DEFAULT_RANGE
        return ctx.frame { padDp(0, 10, 0, 0) }.apply {
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                background = ctx.roundedDp(UiColors.White, 16)
                padDp(16, 14, 12, 14)
                addView(ctx.vertical {
                    addView(ctx.text(getString(R.string.sr_total), 13, UiColors.Grey, maxLines = 1))
                    addView(ctx.horizontal {
                        gravity = Gravity.BOTTOM
                        addView(ctx.text(yuan(s.items.sumOf { it.salesAmount }), 22, UiColors.Price, bold = true, maxLines = 1))
                        addView(ctx.text("(" + "%,d".format(Locale.US, s.items.sumOf { it.salesCount }) + ")", 15, UiColors.Title,
                            bold = true, maxLines = 1), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(6); bottomMargin = ctx.dp(2) })
                    })
                }, lp(0, WRAP, 1f))
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    val fg = if (filtered) UiColors.Blue else UiColors.Title
                    background = ctx.pressable(if (filtered) UiColors.SoftBlue else UiColors.White, 8, if (filtered) UiColors.Blue else UiColors.Border)
                    padDp(12, 8)
                    onClick { showFilterPanel() }
                    addView(ctx.icon(R.drawable.ic_tb_filter, fg, 18), lp(ctx.dp(18), ctx.dp(18)))
                    addView(ctx.text(getString(R.string.filter), 14, fg, bold = true), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(4) })
                })
            }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    /** One product sold in the period: image on the left; name, then "Price: ¥… (Sales count: n)" on the right. */
    private fun productRow(p: ProductStat): View {
        val ctx = requireContext()
        val product = p.listing.product
        val price = SpannableStringBuilder(getString(R.string.sr_price_label) + " ").apply {
            val start = length
            append(yuan(p.salesAmount))
            setSpan(ForegroundColorSpan(UiColors.Price), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(com.healthplus.app.ui.kit.BoldSpan(requireContext()), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append(" (" + getString(R.string.sr_count_label, "%,d".format(Locale.US, p.salesCount)) + ")")
        }
        return ctx.frame { padDp(0, 10, 0, 0) }.apply {
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                background = ctx.pressable(UiColors.White, 14)
                padDp(12, 12)
                onClick { nav.openSalesProduct(product.id, vm.state.value.range) }
                addView(ctx.productImage(product, 64), lp(ctx.dp(64), ctx.dp(64)))
                addView(ctx.vertical {
                    addView(ctx.text(product.name, 15, UiColors.Title, bold = true, maxLines = 2))
                    addView(ctx.text(price, 13, UiColors.Grey, maxLines = 2), lp().apply { topMargin = ctx.dp(6) })
                }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(12) })
            }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun yuan(v: Double) = "¥" + "%,.2f".format(Locale.US, v)

    /** Right side panel: Product type and Date selects; Reset / Filter apply them. */
    private fun showFilterPanel() {
        val ctx = requireContext()
        panelOpen = true
        var kind = vm.state.value.kind
        var range = vm.state.value.range
        val kindValue = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val rangeValue = ctx.text("", 15, UiColors.Title, maxLines = 1)
        fun refresh() {
            kindValue.text = kind?.let { getString(it.label()) } ?: getString(R.string.sr_all_types)
            rangeValue.text = getString(range.label())
        }
        fun select(@StringRes title: Int, value: TextView, onTap: () -> Unit) = ctx.vertical {
            padDp(16, 10)
            addView(ctx.text(getString(title), 14, UiColors.Title, bold = true))
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = ctx.dp(44)
                padDp(12, 0)
                background = ctx.pressable(UiColors.White, 12, UiColors.Border)
                onClick(onTap)
                addView(value, lp(0, WRAP, 1f))
                addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 18))
            }, lp().apply { topMargin = ctx.dp(6) })
        }
        lateinit var dialog: Dialog
        val (footer, _) = ctx.footerButtons(getString(R.string.reset), getString(R.string.filter),
            onCancel = { kind = null; range = SalesReportViewModel.DEFAULT_RANGE; refresh() },
            onOk = { vm.applyFilter(kind, range); dialog.dismiss() })
        val content = ctx.vertical {
            addView(ctx.text(getString(R.string.filter), 18, UiColors.Title, bold = true) { padDp(16) })
            addView(ctx.divider())
            addView(ctx.vScroll(ctx.vertical {
                padDp(0, 6)
                addView(select(R.string.sr_type, kindValue) {
                    val kinds = listOf<ProductKind?>(null) + ProductKind.entries
                    choiceSheet(getString(R.string.sr_type), kinds.map { it?.let { k -> getString(k.label()) } ?: getString(R.string.sr_all_types) },
                        kinds.indexOf(kind)) { kind = kinds[it]; refresh() }
                })
                addView(select(R.string.sr_date, rangeValue) {
                    choiceSheet(getString(R.string.sr_date), RANGES.map { getString(it.label()) }, RANGES.indexOf(range)) {
                        range = RANGES[it]; refresh()
                    }
                })
            }), lp(MATCH, 0, 1f))
            addView(ctx.divider())
            addView(footer)
        }
        refresh()
        dialog = track(ctx.endSheet(content) { panelOpen = false })
    }

    private fun choiceSheet(title: String, labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val ctx = requireContext()
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            addView(ctx.text(title, 17, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            labels.forEachIndexed { i, label ->
                addView(ctx.divider())
                val on = i == selected
                addView(ctx.horizontal {
                    padDp(16, 14)
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectable(ctx)
                    onClick { onPick(i); sheet.dismiss() }
                    addView(ctx.text(label, 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                })
            }
        }
        sheet = track(ctx.vScroll(content).let { ctx.bottomSheet(it) })
    }

    private companion object {
        const val KEY_PANEL = "sr_panel"
        /** Date choices in the order asked for. */
        val RANGES = listOf(SummaryRange.TODAY, SummaryRange.THIS_WEEK, SummaryRange.YESTERDAY, SummaryRange.THIS_MONTH,
            SummaryRange.LAST_7_DAYS, SummaryRange.LAST_30_DAYS)
    }
}

@HiltViewModel
class SalesReportViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    stats: StatsRepository,
    private val analysis: com.healthplus.app.data.stats.AnalysisRepository,
) : ViewModel() {
    /** Sales report download: the chosen period and type. */
    suspend fun export() = _state.value.let { analysis.salesExport(it.range.name, it.kind?.name) }

    private val repo = stats.session()
    /** Offline strip / failure box for the figures this page shows. */
    val sync = repo.status

    /** Fetches this page's figures again (Retry). */
    fun retry() = repo.refresh()

    /** [items]: products sold in [range] of [kind] (all types when null) matching [query]; most sold first. */
    data class State(val searching: Boolean, val query: String, val kind: ProductKind?, val range: SummaryRange, val items: List<ProductStat>)

    private val _state = MutableStateFlow(load(saved[KEY_SEARCHING] ?: false, saved[KEY_QUERY] ?: "",
        saved.get<String>(KEY_KIND)?.let { runCatching { ProductKind.valueOf(it) }.getOrNull() },
        saved.get<String>(KEY_RANGE)?.let { runCatching { SummaryRange.valueOf(it) }.getOrNull() } ?: DEFAULT_RANGE))
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        // Figures arrive (or are fetched again): show them.
        viewModelScope.launch { repo.changes.drop(1).collect { _state.value.let { _state.value = load(it.searching, it.query, it.kind, it.range) } } }
    }

    private fun load(searching: Boolean, query: String, kind: ProductKind?, range: SummaryRange): State {
        saved[KEY_SEARCHING] = searching
        saved[KEY_QUERY] = query
        saved[KEY_KIND] = kind?.name
        saved[KEY_RANGE] = range.name
        val items = repo.productStats(range, kind, if (searching) query else "")
            .filter { it.salesCount > 0 }.sortedByDescending { it.salesAmount }
        return State(searching, query, kind, range, items)
    }

    fun setSearching(on: Boolean) = _state.value.let { if (it.searching != on) _state.value = load(on, if (on) it.query else "", it.kind, it.range) }
    fun setQuery(q: String) = _state.value.let { if (it.query != q) _state.value = load(it.searching, q, it.kind, it.range) }
    fun applyFilter(kind: ProductKind?, range: SummaryRange) = _state.value.let { _state.value = load(it.searching, it.query, kind, range) }

    companion object {
        val DEFAULT_RANGE = SummaryRange.TODAY
        private const val KEY_SEARCHING = "searching"
        private const val KEY_QUERY = "query"
        private const val KEY_KIND = "kind"
        private const val KEY_RANGE = "range"
    }
}
