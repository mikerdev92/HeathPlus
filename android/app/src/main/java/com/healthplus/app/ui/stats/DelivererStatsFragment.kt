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
import com.healthplus.app.domain.DelivererAffiliation
import com.healthplus.app.domain.DeliveryRecord
import com.healthplus.app.domain.RegionRecord
import com.healthplus.app.domain.DeliveryState
import com.healthplus.app.domain.StatsDeliverer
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
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.StatsMenuItem
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import javax.inject.Inject
import com.healthplus.app.ui.kit.tone

/**
 * Analytical statistics → Deliverers ("Analyze / Deliverers"). Tabs: Analyze data, Deliverer list. Both tabs share
 * the top part: the period text button (bottom sheet), the Affiliation and Status selects (bottom sheets), and the
 * search box (deliverer name or phone). Analyze data sums the matching records; Deliverer list shows one record
 * per deliverer and day.
 */
@AndroidEntryPoint
class DelivererStatsFragment : MainPageFragment() {
    private val vm: DelivererStatsViewModel by viewModels()
    /** DELIVERERS ("Analyze / Deliverers") or DELIVERY_REGIONS ("Analyze / Region"): the same page for now. */
    private val item get() = StatsMenuItem.valueOf(requireArguments().getString(ARG_ITEM) ?: StatsMenuItem.DELIVERERS.name)
    override val selectedItem get() = DrawerItem.STATS
    private lateinit var tabsBox: LinearLayout
    private lateinit var rangeButton: TextView
    private lateinit var affiliationSelect: TextView
    private lateinit var statusSelect: TextView
    private lateinit var lazy: LazyList
    private lateinit var searchBox: View
    private var lastKey: Any? = null
    private var sheetOpen = SHEET_NONE

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(R.string.pst_title,
            getString(if (item == StatsMenuItem.DELIVERY_REGIONS) R.string.rgn_title else StatsMenuItem.DELIVERERS.label))).view)
        tabsBox = ctx.horizontal { setBackgroundColor(UiColors.White) }
        // Period as a text button: "Recent 7 days ▾".
        rangeButton = ctx.text("", 15, UiColors.Title, bold = true, maxLines = 1) {
            background = selectable(ctx)
            gravity = Gravity.CENTER_VERTICAL
            padDp(4, 8, 4, 8)
            setCompoundDrawables(null, null, ctx.tinted(R.drawable.ic_tb_chevron_down, UiColors.Title, 18), null)
            compoundDrawablePadding = ctx.dp(2)
            onClick { showRangeSheet() }
        }
        affiliationSelect = select { showAffiliationSheet() }
        statusSelect = select { showStatusSheet() }
        val field = ctx.plainField(getString(if (item == StatsMenuItem.DELIVERY_REGIONS) R.string.rgn_search_hint else R.string.dlv_search_hint), 14, onChange = { vm.setQuery(it) }).apply {
            setText(vm.state.value.query)
        }
        lazy = LazyList(ctx, dividers = false).apply { view.padDp(12, 0, 12, 20) }
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(syncStatusView(vm.sync) { vm.retry() })
            addView(tabsBox)
            addView(ctx.divider())
            addView(ctx.vertical {
                padDp(12, 8, 12, 4)
                addView(rangeButton, lp(WRAP, WRAP))
                // Region has no Affiliation / Status selects, and its search box is only on the list tab (see render).
                if (item != StatsMenuItem.DELIVERY_REGIONS) addView(ctx.horizontal {
                    addView(affiliationSelect, lp(0, WRAP, 1f))
                    addView(statusSelect, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(10) })
                }, lp().apply { topMargin = ctx.dp(6) })
                searchBox = ctx.inputBox(field, 40) {
                    gravity = Gravity.CENTER_VERTICAL
                    background = ctx.roundedDp(UiColors.White, 20, UiColors.Border)
                    padDp(14, 6)
                    addView(ctx.icon(R.drawable.ic_tb_search, UiColors.Grey, 18), 0, lp(ctx.dp(18), ctx.dp(18)).apply { rightMargin = ctx.dp(8) })
                }
                addView(searchBox, lp(MATCH, WRAP).apply { topMargin = ctx.dp(10) })
            })
            addView(lazy.view, lp(MATCH, 0, 1f))
        })
        collect(vm.state) { render(it) }
        when (savedInstanceState?.getInt(KEY_SHEET)) {
            SHEET_RANGE -> showRangeSheet()
            SHEET_AFFILIATION -> showAffiliationSheet()
            SHEET_STATUS -> showStatusSheet()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_SHEET, sheetOpen)
    }

    private fun select(onTap: () -> Unit): TextView {
        val ctx = requireContext()
        return ctx.text("", 14, UiColors.Title, maxLines = 1) {
            background = ctx.roundedDp(UiColors.White, 8, UiColors.Border)
            gravity = Gravity.CENTER_VERTICAL
            minHeight = ctx.dp(42)
            padDp(12, 0, 8, 0)
            setCompoundDrawables(null, null, ctx.tinted(R.drawable.ic_tb_chevron_down, UiColors.Grey, 18), null)
            onClick { onTap() }
        }
    }

    private fun render(s: DelivererStatsViewModel.State) {
        val ctx = requireContext()
        tabsBox.removeAllViews()
        listOf(R.string.ern_tab_analyze, R.string.dlv_tab_list).forEachIndexed { i, label ->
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
        rangeButton.text = getString(s.range.label())
        affiliationSelect.text = s.affiliation?.let { getString(it.label()) } ?: getString(R.string.dlv_all_affiliations)
        statusSelect.text = s.status?.let { getString(it.label()) } ?: getString(R.string.dlv_all_status)
        val key = listOf(s.tab, s.range, s.affiliation, s.status, s.query)
        val same = key == lastKey
        lastKey = key
        if (item == StatsMenuItem.DELIVERY_REGIONS) searchBox.visibility = if (s.tab == 1) View.VISIBLE else View.GONE
        if (s.tab == 1 && item == StatsMenuItem.DELIVERY_REGIONS) {
            val q = s.query.trim()
            val regions = s.regionRecords.filter { q.isEmpty() || it.region.contains(q, ignoreCase = true) }
            val head = listOf<() -> View>({
                ctx.text(resources.getQuantityString(R.plurals.dlv_records, regions.size, regions.size), 13, UiColors.Grey) { padDp(4, 6, 4, 0) }
            })
            val tail = if (regions.isEmpty()) listOf<() -> View>({
                ctx.text(getString(R.string.dlv_empty_records), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) }
            }) else emptyList()
            lazy.submit(head, regions.map { r -> { regionRow(r) } }, tail, same)
            return
        }
        if (s.tab == 0) {
            lazy.submit(listOf { if (item == StatsMenuItem.DELIVERY_REGIONS) regionCard(s.all) else summaryCard(s.filteredRecords) },
                emptyList(), emptyList(), same)
            return
        }
        // Deliverer list: one record per deliverer and day.
        val records = s.filteredRecords
        val head = listOf<() -> View>({
            ctx.text(resources.getQuantityString(R.plurals.dlv_records, records.size, records.size), 13, UiColors.Grey) { padDp(4, 6, 4, 0) }
        })
        val tail = if (records.isEmpty()) listOf<() -> View>({
            ctx.text(getString(R.string.dlv_empty_records), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) }
        }) else emptyList()
        lazy.submit(head, records.map { r -> { recordRow(r) } }, tail, same)
    }

    /**
     * Analyze data: over the records matching the filters (the same ones the Deliverer list shows): deliverers
     * count, total delivery count (paid / free), accepted fee and spend fee.
     */
    private fun summaryCard(records: List<DeliveryRecord>): View {
        val ctx = requireContext()
        fun row(@StringRes label: Int, value: String, color: Int = UiColors.Title, sub: String? = null) = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(0, 12)
            addView(ctx.vertical {
                addView(ctx.text(getString(label), 14, UiColors.Title))
                sub?.let { addView(ctx.text(it, 11, UiColors.Grey)) }
            }, lp(0, WRAP, 1f))
            addView(ctx.text(value, 16, color, bold = true, maxLines = 1))
        }
        val paid = records.sumOf { it.paid }
        val free = records.sumOf { it.free }
        return ctx.frame { padDp(0, 8, 0, 0) }.apply {
            addView(ctx.vertical {
                background = ctx.roundedDp(UiColors.White, 16)
                padDp(16, 14, 16, 4)
                addView(ctx.text(getString(R.string.ern_data_analyze), 16, UiColors.Title, bold = true))
                addView(row(R.string.dlv_deliverers_count, records.map { it.deliverer.id }.distinct().size.toString()))
                addView(ctx.divider())
                addView(row(R.string.dlv_total_deliveries, "${paid + free} ($paid / $free)", sub = getString(R.string.dlv_total_parts)))
                addView(ctx.divider())
                addView(row(R.string.dlv_accepted_fee, yuan(records.sumOf { it.acceptedFee }), UiColors.Price))
                addView(ctx.divider())
                addView(row(R.string.dlv_spend_fee, yuan(records.sumOf { it.outputFee })))
            }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    /** Region → list: region position, delivery date, delivery count. */
    private fun regionRow(r: RegionRecord): View {
        val ctx = requireContext()
        fun line(@StringRes label: Int, value: String, bold: Boolean = false) = ctx.horizontal {
            padDp(0, 3)
            addView(ctx.text(getString(label), 13, UiColors.Grey), lp(0, WRAP, 1f))
            addView(ctx.text(value, 14, UiColors.Title, bold = bold, maxLines = 1))
        }
        return ctx.frame { padDp(0, 10, 0, 0) }.apply {
            addView(ctx.vertical {
                background = ctx.roundedDp(UiColors.White, 14)
                padDp(14, 12)
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ctx.icon(R.drawable.ic_tb_map_pin, UiColors.Blue, 18), lp(ctx.dp(18), ctx.dp(18)))
                    addView(ctx.text(r.region, 16, UiColors.Title, bold = true, maxLines = 1), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(6) })
                })
                addView(ctx.divider(verticalMarginDp = 8))
                addView(line(R.string.rgn_date, r.date))
                addView(line(R.string.rgn_count, r.count.toString(), bold = true))
            }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    /** Region → Analyze data: total delivery count, then the not completed ones (in progress or canceled). */
    private fun regionCard(all: List<StatsDeliverer>): View {
        val ctx = requireContext()
        fun row(@StringRes label: Int, value: String, color: Int = UiColors.Title, sub: String? = null) = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(0, 12)
            addView(ctx.vertical {
                addView(ctx.text(getString(label), 14, UiColors.Title))
                sub?.let { addView(ctx.text(it, 11, UiColors.Grey)) }
            }, lp(0, WRAP, 1f))
            addView(ctx.text(value, 16, color, bold = true, maxLines = 1))
        }
        return ctx.frame { padDp(0, 8, 0, 0) }.apply {
            addView(ctx.vertical {
                background = ctx.roundedDp(UiColors.White, 16)
                padDp(16, 14, 16, 4)
                addView(ctx.text(getString(R.string.ern_data_analyze), 16, UiColors.Title, bold = true))
                addView(row(R.string.dlv_total_deliveries, all.sumOf { it.total }.toString()))
                addView(ctx.divider())
                addView(row(R.string.rgn_not_completed, all.sumOf { it.inProgress + it.canceled }.toString(), UiColors.Price,
                    getString(R.string.rgn_not_completed_sub)))
            }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    /** Deliverer list: deliverer name, date, delivery (paid / free), accepted fee, output fee; status at the top right. */
    private fun recordRow(r: DeliveryRecord): View {
        val ctx = requireContext()
        fun line(@StringRes label: Int, value: String, color: Int = UiColors.Title) = ctx.horizontal {
            padDp(0, 3)
            addView(ctx.text(getString(label), 13, UiColors.Grey), lp(0, WRAP, 1f))
            addView(ctx.text(value, 14, color, bold = true, maxLines = 1))
        }
        val (fg, bg) = r.status.colors()
        return ctx.frame { padDp(0, 10, 0, 0) }.apply {
            addView(ctx.vertical {
                background = ctx.roundedDp(UiColors.White, 14)
                padDp(14, 12)
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ctx.text(r.deliverer.name, 16, UiColors.Title, bold = true, maxLines = 1), lp(0, WRAP, 1f))
                    addView(ctx.text(getString(r.status.label()), 12, fg, bold = true, maxLines = 1) {
                        background = ctx.roundedDp(bg, 4)
                        padDp(8, 3)
                    })
                })
                addView(ctx.text(r.date, 12, UiColors.Grey, maxLines = 1))
                addView(ctx.divider(verticalMarginDp = 8))
                addView(line(R.string.dlv_paid_free, "${r.paid} / ${r.free}"))
                addView(line(R.string.dlv_accepted_fee, yuan(r.acceptedFee), UiColors.Price))
                addView(line(R.string.dlv_spend_fee, yuan(r.outputFee)))
            }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun yuan(v: Double) = "¥" + "%,.2f".format(Locale.US, v)

    private fun showRangeSheet() = optionSheet(SHEET_RANGE, R.string.sum_period, SummaryRange.entries.map { getString(it.label()) },
        SummaryRange.entries.indexOf(vm.state.value.range)) { vm.setRange(SummaryRange.entries[it]) }

    private fun showAffiliationSheet() {
        val options = listOf<DelivererAffiliation?>(null) + DelivererAffiliation.entries
        optionSheet(SHEET_AFFILIATION, R.string.dlv_affiliation, options.map { it?.let { a -> getString(a.label()) } ?: getString(R.string.dlv_all_affiliations) },
            options.indexOf(vm.state.value.affiliation)) { vm.setAffiliation(options[it]) }
    }

    private fun showStatusSheet() {
        val options = listOf<DeliveryState?>(null) + DeliveryState.entries
        optionSheet(SHEET_STATUS, R.string.dlv_status, options.map { it?.let { st -> getString(st.label()) } ?: getString(R.string.dlv_all_status) },
            options.indexOf(vm.state.value.status)) { vm.setStatus(options[it]) }
    }

    private fun optionSheet(kind: Int, @StringRes title: Int, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val ctx = requireContext()
        sheetOpen = kind
        lateinit var sheet: Dialog
        val content = ctx.vScroll(ctx.vertical {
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
        })
        sheet = track(ctx.bottomSheet(content) { sheetOpen = SHEET_NONE })
    }

    companion object {
        /** Navigation argument: the [StatsMenuItem] name. */
        const val ARG_ITEM = "item"
        private const val KEY_SHEET = "dlv_sheet"
        private const val SHEET_NONE = 0
        private const val SHEET_RANGE = 1
        private const val SHEET_AFFILIATION = 2
        private const val SHEET_STATUS = 3
    }
}

@StringRes
private fun DelivererAffiliation.label(): Int = when (this) {
    DelivererAffiliation.SHOP -> R.string.dlv_aff_shop
    DelivererAffiliation.SF_EXPRESS -> R.string.dlv_aff_sf
    DelivererAffiliation.JD_LOGISTICS -> R.string.dlv_aff_jd
    DelivererAffiliation.DADA -> R.string.dlv_aff_dada
    DelivererAffiliation.MEITUAN -> R.string.dlv_aff_meituan
}

@StringRes
private fun DeliveryState.label(): Int = when (this) {
    DeliveryState.IN_PROGRESS -> R.string.ord_status_delivering
    DeliveryState.COMPLETED -> R.string.ord_status_completed
    DeliveryState.CANCELED -> R.string.ord_status_canceled
}

private fun DeliveryState.colors(): Pair<Int, Int> = when (this) {
    DeliveryState.IN_PROGRESS -> tone(0xFF0E7490.toInt()) to tone(0xFFE0F5F9.toInt())
    DeliveryState.COMPLETED -> tone(0xFF15803D.toInt()) to tone(0xFFE7F6EC.toInt())
    DeliveryState.CANCELED -> UiColors.Grey to UiColors.PageGrey
}

@HiltViewModel
class DelivererStatsViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    stats: StatsRepository,
) : ViewModel() {
    private val repo = stats.session()
    /** Offline strip / failure box for the figures this page shows. */
    val sync = repo.status

    /** Fetches this page's figures again (Retry). */
    fun retry() = repo.refresh()

    data class State(val tab: Int, val range: SummaryRange, val affiliation: DelivererAffiliation?, val status: DeliveryState?,
                     val query: String, val all: List<StatsDeliverer>, val records: List<DeliveryRecord>,
                     val regionRecords: List<RegionRecord>) {
        /** Day records matching the affiliation, status and search. */
        val filteredRecords: List<DeliveryRecord> get() {
            val q = query.trim()
            return records.filter { r ->
                (affiliation == null || r.deliverer.affiliation == affiliation) && (status == null || r.status == status) &&
                    (q.isEmpty() || r.deliverer.name.contains(q, true) || r.deliverer.phone.contains(q))
            }
        }

        /** Deliverers matching the affiliation and search, with at least one delivery of the chosen status. */
        val filtered: List<StatsDeliverer> get() {
            val q = query.trim()
            return all.filter { d ->
                (affiliation == null || d.affiliation == affiliation) && d.count(status) > 0 &&
                    (q.isEmpty() || d.name.contains(q, true) || d.phone.contains(q))
            }
        }
    }

    private val _state = MutableStateFlow(SummaryRange.entries.let {
        val range = saved.get<String>(KEY_RANGE)?.let { r -> runCatching { SummaryRange.valueOf(r) }.getOrNull() } ?: SummaryRange.LAST_7_DAYS
        State(saved[KEY_TAB] ?: 0, range,
            saved.get<String>(KEY_AFF)?.let { a -> runCatching { DelivererAffiliation.valueOf(a) }.getOrNull() },
            saved.get<String>(KEY_STATUS)?.let { a -> runCatching { DeliveryState.valueOf(a) }.getOrNull() },
            saved[KEY_QUERY] ?: "", repo.deliverers(range), repo.deliveryRecords(range), regions(range))
    })
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        // Figures arrive (or are fetched again): show them.
        viewModelScope.launch { repo.changes.drop(1).collect { _state.value = _state.value.let { it.copy(all = repo.deliverers(it.range), records = repo.deliveryRecords(it.range), regionRecords = regions(it.range)) } } }
    }

    private fun update(s: State) {
        saved[KEY_TAB] = s.tab
        saved[KEY_RANGE] = s.range.name
        saved[KEY_AFF] = s.affiliation?.name
        saved[KEY_STATUS] = s.status?.name
        saved[KEY_QUERY] = s.query
        _state.value = s
    }

    fun setTab(t: Int) = update(_state.value.copy(tab = t))
    fun setRange(r: SummaryRange) = _state.value.let { if (it.range != r) update(it.copy(range = r, all = repo.deliverers(r), records = repo.deliveryRecords(r), regionRecords = regions(r))) }

    /** Only the Region page needs the region records. */
    private fun regions(r: SummaryRange) =
        if (saved.get<String>(DelivererStatsFragment.ARG_ITEM) == StatsMenuItem.DELIVERY_REGIONS.name) repo.regionRecords(r) else emptyList()
    fun setAffiliation(a: DelivererAffiliation?) = update(_state.value.copy(affiliation = a))
    fun setStatus(st: DeliveryState?) = update(_state.value.copy(status = st))
    fun setQuery(q: String) = _state.value.let { if (it.query != q) update(it.copy(query = q)) }

    private companion object {
        const val KEY_TAB = "tab"
        const val KEY_RANGE = "range"
        const val KEY_AFF = "affiliation"
        const val KEY_STATUS = "status"
        const val KEY_QUERY = "query"
    }
}
