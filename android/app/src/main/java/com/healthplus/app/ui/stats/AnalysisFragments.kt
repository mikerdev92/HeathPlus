package com.healthplus.app.ui.stats

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.remote.SyncStatus
import com.healthplus.app.data.remote.shop.InventoryAnalysisDto
import com.healthplus.app.data.remote.shop.InventoryItemDto
import com.healthplus.app.data.remote.shop.MonthlyDto
import com.healthplus.app.data.remote.shop.PriceCompareDto
import com.healthplus.app.data.remote.shop.PriceCompareItemDto
import com.healthplus.app.data.stats.AnalysisRepository
import com.healthplus.app.domain.SummaryRange
import com.healthplus.app.ui.common.CsvDownload
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.hScroll
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.ShimmerKind
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.shimmerRows
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.productPhoto
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.StatsMenuItem
import com.healthplus.app.ui.warehouse.OpsPageFragment
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject

/**
 * Analyze pages with permissions of their own: Monthly total, Inventory analysis, Price comparison and File
 * download. Each loads once (saved for offline viewing) and has Reload; long lists scroll lazily.
 */
abstract class AnalysisPageFragment : OpsPageFragment() {
    override val selectedItem get() = DrawerItem.STATS
    protected lateinit var topBar: LinearLayout
    protected lateinit var lazy: LazyList
    private var lastKey: Any? = null

    protected abstract val item: StatsMenuItem?
    protected open val title: String get() = getString(item!!.label)
    protected abstract val sync: StateFlow<SyncStatus>
    protected abstract fun reload()

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        lastKey = null
        val reload = ctx.iconButton(R.drawable.ic_tb_refresh, UiColors.Title, getString(R.string.reload)) { reload() }
        frame.setHeader(whiteHeader(title, actions = listOf(reload)).view)
        topBar = ctx.vertical()
        lazy = LazyList(ctx, dividers = false)
        lazy.view.clipToPadding = false
        lazy.view.setPadding(0, 0, 0, ctx.dp(24))
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(topBar, lp(MATCH, WRAP))
            addView(syncStatusView(sync) { reload() })
            addView(lazy.view, lp(MATCH, 0, 1f))
        })
        frame.hideNavWhileScrolling(lazy.view)
        observe()
    }

    protected abstract fun observe()

    /** Shows [head] above [rows]; [key] decides whether the list is rebuilt. */
    protected fun submit(key: Any, head: List<() -> View>, rows: List<() -> View>, empty: String?) {
        val same = key == lastKey
        lastKey = key
        if (rows.isEmpty() && empty == null) {
            lazy.submit(head, requireContext().shimmerRows(ShimmerKind.LIST, 6), emptyList(), same)
            return
        }
        val tail = if (rows.isEmpty() && empty != null) listOf<() -> View>({ emptyRow(empty) }) else emptyList()
        lazy.submit(head, rows, tail, same)
    }

    protected fun count(n: Number): String = String.format(Locale.getDefault(), "%,d", n.toLong())
}

/** Loads one analysis with offline fallback; [refresh] fetches it again. */
abstract class AnalysisLoader<T>(private val fetch: suspend () -> Loaded<T>) {
    private val _data = MutableStateFlow<T?>(null)
    val data: StateFlow<T?> = _data.asStateFlow()
    private val _sync = MutableStateFlow(SyncStatus(loading = true))
    val sync: StateFlow<SyncStatus> = _sync.asStateFlow()

    fun load(scope: kotlinx.coroutines.CoroutineScope) {
        if (_sync.value.loading && _data.value != null) return
        _sync.value = _sync.value.copy(loading = true)
        scope.launch {
            val l = fetch()
            if (l.data != null) _data.value = l.data
            _sync.value = SyncStatus(false, if (l.fromCache) l.savedAt else null, l.failure, l.data != null)
        }
    }
}

// ---- Monthly total ----

@HiltViewModel
class MonthlyViewModel @Inject constructor(private val saved: SavedStateHandle, private val repo: AnalysisRepository) : ViewModel() {
    val year = MutableStateFlow(saved[KEY_YEAR] ?: Calendar.getInstance().get(Calendar.YEAR))
    private val _data = MutableStateFlow<MonthlyDto?>(null)
    val data: StateFlow<MonthlyDto?> = _data.asStateFlow()
    private val _sync = MutableStateFlow(SyncStatus(loading = true))
    val sync: StateFlow<SyncStatus> = _sync.asStateFlow()

    init { load() }

    fun load() {
        val y = year.value
        _sync.value = _sync.value.copy(loading = true)
        viewModelScope.launch {
            val l = repo.monthly(y)
            if (y != year.value) return@launch
            if (l.data != null) _data.value = l.data
            _sync.value = SyncStatus(false, if (l.fromCache) l.savedAt else null, l.failure, l.data != null)
        }
    }

    fun setYear(y: Int) {
        if (y == year.value || y > Calendar.getInstance().get(Calendar.YEAR)) return
        year.value = y
        saved[KEY_YEAR] = y
        _data.value = null
        load()
    }

    private companion object { const val KEY_YEAR = "year" }
}

/**
 * Monthly total: a year at a time (‹ year ›): the year's net sales against last year's, then each month with a bar of
 * its net sales and its orders, delivered, canceled, sales, delivery fees, refunds and average order.
 */
@AndroidEntryPoint
class MonthlyTotalFragment : AnalysisPageFragment() {
    private val vm: MonthlyViewModel by viewModels()
    override val item get() = StatsMenuItem.MONTHLY
    override val sync get() = vm.sync
    override fun reload() = vm.load()

    override fun observe() {
        collect(vm.year) { renderTop(it) }
        collect(vm.data) { render(it) }
    }

    private fun renderTop(year: Int) {
        val ctx = requireContext()
        topBar.removeAllViews()
        val thisYear = Calendar.getInstance().get(Calendar.YEAR)
        topBar.addView(ctx.horizontal {
            setBackgroundColor(UiColors.White)
            gravity = Gravity.CENTER
            padDp(8, 6)
            addView(ctx.iconButton(R.drawable.ic_tb_chevron_left, UiColors.Title, getString(R.string.an_prev_year)) { vm.setYear(year - 1) })
            addView(ctx.text(year.toString(), 17, UiColors.Title, bold = true) { gravity = Gravity.CENTER }, lp(ctx.dp(96), WRAP))
            addView(ctx.iconButton(R.drawable.ic_tb_chevron_right, if (year < thisYear) UiColors.Title else UiColors.Disabled,
                getString(R.string.an_next_year)) { vm.setYear(year + 1) }.apply { isEnabled = year < thisYear })
        })
        topBar.addView(ctx.divider())
    }

    private fun render(d: MonthlyDto?) {
        if (d == null) { submit("none", emptyList(), emptyList(), null); return }
        val max = d.months.maxOfOrNull { it.net }?.takeIf { it > 0 } ?: 1.0
        val head = listOf<() -> View>({ yearCard(d) })
        val rows = d.months.filter { it.orders > 0 || it.canceled > 0 }.reversed().map { m -> { monthCard(d.year, m, max) } }
        submit(d, head, rows, getString(R.string.an_month_empty))
    }

    private fun yearCard(d: MonthlyDto): View {
        val ctx = requireContext()
        val t = d.total
        return ctx.vertical {
            addView(figures(
                Triple(getString(R.string.an_net_sales), money(t.net), UiColors.Price),
                Triple(getString(R.string.an_orders), count(t.orders), UiColors.Title),
                Triple(getString(R.string.an_avg_order), money(t.averageOrder), UiColors.Title),
            ))
            val change = if (d.lastYearNet > 0) (t.net - d.lastYearNet) / d.lastYearNet * 100 else null
            addView(ctx.text(
                if (change == null) getString(R.string.an_last_year_none)
                else getString(R.string.an_last_year, money(d.lastYearNet), String.format(Locale.US, "%+.1f%%", change)),
                12, if (change == null || change >= 0) UiColors.Green else UiColors.Price, maxLines = 2,
            ) { padDp(16, 6, 16, 0) })
            addView(ctx.text(getString(R.string.an_monthly_note), 12, UiColors.Grey, maxLines = 4) { padDp(16, 4, 16, 0) })
        }
    }

    private fun monthCard(year: Int, m: com.healthplus.app.data.remote.shop.MonthTotalDto, max: Double): View = card {
        val ctx = requireContext()
        addView(titleRow(String.format(Locale.US, "%d-%02d", year, m.month), money(m.net), UiColors.Price, UiColors.SoftRed))
        // Net sales as a bar against the year's best month.
        addView(ctx.frame {
            background = ctx.roundedDp(UiColors.PageGrey, 4)
            addView(View(ctx).apply { background = ctx.roundedDp(UiColors.Blue, 4) },
                android.widget.FrameLayout.LayoutParams(((m.net.coerceAtLeast(0.0) / max) * (resources.displayMetrics.widthPixels - ctx.dp(64))).toInt(), MATCH))
        }, lp(MATCH, ctx.dp(8)).apply { topMargin = ctx.dp(6); bottomMargin = ctx.dp(4) })
        addView(line(getString(R.string.an_orders), getString(R.string.an_orders_line, m.orders, m.delivered, m.canceled)))
        addView(line(getString(R.string.an_sales), money(m.sales)))
        addView(line(getString(R.string.an_fees), money(m.deliveryFees)))
        if (m.refunds > 0) addView(line(getString(R.string.an_refunds), money(-m.refunds), UiColors.Price))
        addView(line(getString(R.string.an_avg_order), money(m.averageOrder)))
    }
}

// ---- Inventory analysis ----

@HiltViewModel
class InventoryAnalysisViewModel @Inject constructor(private val saved: SavedStateHandle, repo: AnalysisRepository) : ViewModel() {
    private val loader = object : AnalysisLoader<InventoryAnalysisDto>({ repo.inventory(LOW_AT) }) {}
    val data = loader.data
    val sync = loader.sync
    val level = MutableStateFlow(saved[KEY_LEVEL] ?: "")

    init { load() }

    fun load() = loader.load(viewModelScope)
    fun setLevel(l: String) { level.value = l; saved[KEY_LEVEL] = l }

    companion object {
        const val LOW_AT = 5
        private const val KEY_LEVEL = "level"
    }
}

/**
 * Inventory analysis: products, units and stock value (at price and at cost); then the products by level — Out of
 * stock, Low (at most 5 left), Slow (no sales in 30 days), Fine — with stock, last 30 days' sales and how many days
 * the stock lasts at that pace.
 */
@AndroidEntryPoint
class InventoryAnalysisFragment : AnalysisPageFragment() {
    private val vm: InventoryAnalysisViewModel by viewModels()
    override val item get() = StatsMenuItem.INVENTORY
    override val sync get() = vm.sync
    override fun reload() = vm.load()
    private val levels = listOf("", "OUT", "LOW", "SLOW", "OK")

    override fun observe() {
        collect(vm.level) { render(vm.data.value, it) }
        collect(vm.data) { render(it, vm.level.value) }
    }

    private fun render(d: InventoryAnalysisDto?, level: String) {
        topBar.removeAllViews()
        if (d == null) { submit("none", emptyList(), emptyList(), null); return }
        topBar.addView(chipRow(listOf(
            getString(R.string.an_all_n, d.products), getString(R.string.an_out_n, d.out), getString(R.string.an_low_n, d.low),
            getString(R.string.an_slow_n, d.slow), getString(R.string.an_ok),
        ), levels.indexOf(level).coerceAtLeast(0)) { vm.setLevel(levels[it]) })
        val list = if (level.isEmpty()) d.items else d.items.filter { it.level == level }
        val head = listOf<() -> View>({
            requireContext().vertical {
                addView(figures(
                    Triple(getString(R.string.an_units), count(d.units), UiColors.Title),
                    Triple(getString(R.string.an_stock_value), money(d.stockValue), UiColors.Price),
                    Triple(getString(R.string.an_stock_cost), d.stockCost?.let(::money) ?: "-", UiColors.Title),
                ))
                addView(requireContext().text(getString(R.string.an_inventory_note, d.lowAt), 12, UiColors.Grey, maxLines = 4) { padDp(16, 6, 16, 0) })
            }
        })
        submit(listOf(d, level), head, list.map { i -> { itemCard(i) } }, getString(R.string.an_inventory_empty))
    }

    private fun itemCard(i: InventoryItemDto): View = card {
        val ctx = requireContext()
        val (label, colors) = when (i.level) {
            "OUT" -> getString(R.string.an_level_out) to refusedColors()
            "LOW" -> getString(R.string.an_level_low) to pendingColors()
            "SLOW" -> getString(R.string.an_level_slow) to neutralColors()
            else -> getString(R.string.an_level_ok) to doneColors()
        }
        addView(ctx.horizontal {
            gravity = Gravity.TOP
            addView(ctx.productPhoto(i.imageUrl, 10, 4), lp(ctx.dp(52), ctx.dp(52)).apply { rightMargin = ctx.dp(10) })
            addView(ctx.vertical {
                addView(titleRow(i.name, label, colors.first, colors.second))
                addView(ctx.text(i.number, 12, UiColors.Grey, maxLines = 1))
            }, lp(0, WRAP, 1f))
        })
        addView(line(getString(R.string.an_stock), count(i.stock), if (i.stock <= 0) UiColors.Price else UiColors.Title, bold = true))
        addView(line(getString(R.string.an_sold30), count(i.sold30)))
        addView(line(getString(R.string.an_cover), i.daysOfCover?.let { resources.getQuantityString(R.plurals.an_days, it, it) } ?: "-"))
        addView(line(getString(R.string.an_stock_value), money(i.stockValue)))
    }
}

// ---- Price comparison ----

@HiltViewModel
class PriceCompareViewModel @Inject constructor(private val saved: SavedStateHandle, repo: AnalysisRepository) : ViewModel() {
    private val loader = object : AnalysisLoader<PriceCompareDto>({ repo.priceCompare() }) {}
    val data = loader.data
    val sync = loader.sync
    val query = MutableStateFlow(saved[KEY_QUERY] ?: "")
    val position = MutableStateFlow(saved[KEY_POSITION] ?: "")

    init { load() }

    fun load() = loader.load(viewModelScope)
    fun setQuery(q: String) { query.value = q; saved[KEY_QUERY] = q }
    fun setPosition(p: String) { position.value = p; saved[KEY_POSITION] = p }

    private companion object {
        const val KEY_QUERY = "query"
        const val KEY_POSITION = "position"
    }
}

/**
 * Price comparison: each selling product next to the same product (same name) selling in other shops — lowest,
 * average and highest price there and where this shop's price stands. Chips: All, Cheapest, Above average, Only here.
 */
@AndroidEntryPoint
class PriceCompareFragment : AnalysisPageFragment() {
    private val vm: PriceCompareViewModel by viewModels()
    override val item get() = StatsMenuItem.PRICE_COMPARE
    override val sync get() = vm.sync
    override fun reload() = vm.load()
    private val filters = listOf("", "CHEAPEST", "ABOVE", "ONLY")
    private var searchAdded = false

    override fun observe() {
        searchAdded = false
        collect(vm.position) { render() }
        collect(vm.query) { render() }
        collect(vm.data) { render() }
    }

    private fun render() {
        val d = vm.data.value
        if (!searchAdded) {
            topBar.removeAllViews()
            topBar.addView(requireContext().vertical { tag = "chips" })
            topBar.addView(searchBox(getString(R.string.an_price_search), vm.query.value) { vm.setQuery(it) })
            searchAdded = true
        }
        val chips = topBar.findViewWithTag<LinearLayout>("chips")
        chips.removeAllViews()
        if (d == null) { submit("none", emptyList(), emptyList(), null); return }
        val pos = vm.position.value
        chips.addView(chipRow(listOf(
            getString(R.string.an_all_n, d.items.size), getString(R.string.an_cheapest_n, d.cheapest),
            getString(R.string.an_above_n, d.aboveAverage), getString(R.string.an_only_n, d.only),
        ), filters.indexOf(pos).coerceAtLeast(0)) { vm.setPosition(filters[it]) })
        val q = vm.query.value.trim()
        val list = d.items.filter { i ->
            (q.isEmpty() || i.name.contains(q, true) || i.number.contains(q, true)) && when (pos) {
                "CHEAPEST" -> i.position == "CHEAPEST"
                "ABOVE" -> i.position == "ABOVE_AVERAGE" || i.position == "HIGHEST"
                "ONLY" -> i.position == "ONLY"
                else -> true
            }
        }
        val head = listOf<() -> View>({ requireContext().text(getString(R.string.an_price_note, d.compared), 12, UiColors.Grey, maxLines = 4) { padDp(16, 8, 16, 0) } })
        submit(listOf(d, pos, q), head, list.map { i -> { itemCard(i) } }, getString(R.string.an_price_empty))
    }

    private fun itemCard(i: PriceCompareItemDto): View = card {
        val ctx = requireContext()
        val (label, colors) = when (i.position) {
            "CHEAPEST" -> getString(R.string.an_pos_cheapest) to doneColors()
            "BELOW_AVERAGE" -> getString(R.string.an_pos_below) to doneColors()
            "ABOVE_AVERAGE" -> getString(R.string.an_pos_above) to pendingColors()
            "HIGHEST" -> getString(R.string.an_pos_highest) to refusedColors()
            else -> getString(R.string.an_pos_only) to neutralColors()
        }
        addView(ctx.horizontal {
            gravity = Gravity.TOP
            addView(ctx.productPhoto(i.imageUrl, 10, 4), lp(ctx.dp(52), ctx.dp(52)).apply { rightMargin = ctx.dp(10) })
            addView(ctx.vertical {
                addView(titleRow(i.name, label, colors.first, colors.second))
                addView(ctx.text(i.number, 12, UiColors.Grey, maxLines = 1))
            }, lp(0, WRAP, 1f))
        })
        addView(line(getString(R.string.an_my_price), money(i.price), UiColors.Price, bold = true))
        if (i.shops > 0) {
            addView(line(getString(R.string.an_other_shops), count(i.shops)))
            addView(line(getString(R.string.an_price_range), "${money(i.lowest)} ~ ${money(i.highest)}"))
            addView(line(getString(R.string.an_price_avg), money(i.average)))
        } else addView(line(getString(R.string.an_other_shops), getString(R.string.an_no_other_shops), UiColors.Grey))
    }
}

// ---- File download ----

@HiltViewModel
class AnalysisDownloadViewModel @Inject constructor(private val repo: AnalysisRepository) : ViewModel() {
    suspend fun export(file: String, year: Int?, range: String?) = repo.export(file, year, range)
}

/**
 * File download: each analysis as a CSV file (save or share) — Monthly total (a year), Inventory analysis, Price
 * comparison, Product figures (a period).
 */
@AndroidEntryPoint
class AnalysisDownloadFragment : OpsPageFragment() {
    private val vm: AnalysisDownloadViewModel by viewModels()
    private val csv = CsvDownload(this)
    override val selectedItem get() = DrawerItem.STATS
    private var year = Calendar.getInstance().get(Calendar.YEAR)
    private var range = SummaryRange.LAST_30_DAYS

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        savedInstanceState?.let { s ->
            year = s.getInt(KEY_YEAR, year)
            range = s.getString(KEY_RANGE)?.let { runCatching { SummaryRange.valueOf(it) }.getOrNull() } ?: range
        }
        frame.setHeader(whiteHeader(getString(StatsMenuItem.DOWNLOAD.label)).view)
        val list = ctx.vertical { padDp(0, 0, 0, 24) }
        frame.setBody(ctx.vScroll(list).apply { setBackgroundColor(UiColors.PageGrey) })
        render(list)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_YEAR, year)
        outState.putString(KEY_RANGE, range.name)
    }

    override fun onDestroyView() {
        csv.dismiss()
        super.onDestroyView()
    }

    private fun render(list: LinearLayout) {
        val ctx = requireContext()
        list.removeAllViews()
        list.addView(ctx.text(getString(R.string.an_dl_hint), 13, UiColors.Grey, maxLines = 4) { padDp(16, 12, 16, 0) })
        val thisYear = Calendar.getInstance().get(Calendar.YEAR)
        list.addView(fileCard(R.drawable.ic_tb_calendar, R.string.stats_monthly, getString(R.string.an_dl_year, year),
            option = listOf(year - 1, year, year + 1).filter { it <= thisYear }.map { it.toString() to { year = it; render(list) } }) {
            csv.offer("monthly-$year.csv", getString(R.string.stats_monthly)) { vm.export("MONTHLY", year, null) }
        })
        list.addView(fileCard(R.drawable.ic_tb_box_multiple, R.string.stats_inventory, null, emptyList()) {
            csv.offer("inventory-analysis.csv", getString(R.string.stats_inventory)) { vm.export("INVENTORY", null, null) }
        })
        list.addView(fileCard(R.drawable.ic_tb_tag, R.string.stats_price_compare, null, emptyList()) {
            csv.offer("price-comparison.csv", getString(R.string.stats_price_compare)) { vm.export("PRICE_COMPARE", null, null) }
        })
        list.addView(fileCard(R.drawable.ic_tb_package, R.string.an_dl_products, getString(range.label()),
            option = SummaryRange.entries.map { getString(it.label()) to { range = it; render(list) } }) {
            csv.offer("products-${range.name.lowercase(Locale.US)}.csv", getString(R.string.an_dl_products)) { vm.export("PRODUCTS", null, range.name) }
        })
    }

    /** One file: icon, name, its option (year / period, tap to change) and Download. */
    private fun fileCard(icon: Int, title: Int, value: String?, option: List<Pair<String, () -> Unit>>, onDownload: () -> Unit): View {
        val ctx = requireContext()
        return ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 14)
            padDp(14, 12)
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                addView(ctx.icon(icon, UiColors.Blue, 22), lp(ctx.dp(22), ctx.dp(22)).apply { rightMargin = ctx.dp(10) })
                addView(ctx.text(getString(title), 15, UiColors.Title, bold = true, maxLines = 2), lp(0, WRAP, 1f))
                addView(ctx.text(getString(R.string.listing_download), 14, UiColors.Blue, bold = true, maxLines = 1) {
                    padDp(12, 6)
                    background = ctx.pressable(UiColors.White, 8, UiColors.Blue)
                    onClick(onDownload)
                })
            })
            if (value != null && option.isNotEmpty()) addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                padDp(32, 8, 0, 0)
                option.forEach { (label, pick) ->
                    val on = label == value || value.endsWith(label)
                    addView(ctx.text(label, 12, if (on) UiColors.OnColor else UiColors.Body, bold = on, maxLines = 1) {
                        padDp(10, 4)
                        background = if (on) ctx.roundedDp(UiColors.Blue, 12) else ctx.pressable(UiColors.White, 12, UiColors.Border)
                        onClick(pick)
                    }, lp(WRAP, WRAP).apply { rightMargin = ctx.dp(6) })
                }
            }.let { row -> ctx.hScroll(row) })
            layoutParams = lp().apply { topMargin = ctx.dp(10); leftMargin = ctx.dp(12); rightMargin = ctx.dp(12) }
        }
    }

    private companion object {
        const val KEY_YEAR = "year"
        const val KEY_RANGE = "range"
    }
}
