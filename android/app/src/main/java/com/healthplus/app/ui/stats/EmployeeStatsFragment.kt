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
import com.healthplus.app.domain.CheckingStat
import com.healthplus.app.domain.InspectionStat
import com.healthplus.app.domain.LookingStat
import com.healthplus.app.domain.SummaryRange
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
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
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.NumberFormat
import java.util.Locale
import javax.inject.Inject

/**
 * Analytical statistics → Employees ("Analyze / Employee"). Tabs: Warehouse inspection, Product looking, Product
 * checking. Each tab: the period text button (bottom sheet), the search box (employee name), a summary card and a
 * table of the employees found.
 */
@AndroidEntryPoint
class EmployeeStatsFragment : MainPageFragment() {
    private val vm: EmployeeStatsViewModel by viewModels()
    override val selectedItem get() = DrawerItem.STATS
    private lateinit var tabsBox: LinearLayout
    private lateinit var rangeButton: TextView
    private lateinit var content: LinearLayout
    private var sheetOpen = false

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(R.string.pst_title, getString(R.string.emp_title))).view)
        tabsBox = ctx.horizontal { setBackgroundColor(UiColors.White) }
        rangeButton = ctx.text("", 15, UiColors.Title, bold = true, maxLines = 1) {
            background = selectable(ctx)
            gravity = Gravity.CENTER_VERTICAL
            padDp(4, 8, 4, 8)
            setCompoundDrawables(null, null, ctx.tinted(R.drawable.ic_tb_chevron_down, UiColors.Title, 18), null)
            compoundDrawablePadding = ctx.dp(2)
            onClick { showRangeSheet() }
        }
        val field = ctx.plainField(getString(R.string.emp_search_hint), 14, onChange = { vm.setQuery(it) }).apply {
            setText(vm.state.value.query)
        }
        content = ctx.vertical { padDp(12, 4, 12, 24) }
        val scroll = ctx.vScroll(content)
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(syncStatusView(vm.sync) { vm.retry() })
            addView(tabsBox)
            addView(ctx.divider())
            addView(ctx.vertical {
                padDp(12, 8, 12, 4)
                addView(rangeButton, lp(WRAP, WRAP))
                addView(ctx.inputBox(field, 40) {
                    gravity = Gravity.CENTER_VERTICAL
                    background = ctx.roundedDp(UiColors.White, 20, UiColors.Border)
                    padDp(14, 6)
                    addView(ctx.icon(R.drawable.ic_tb_search, UiColors.Grey, 18), 0, lp(ctx.dp(18), ctx.dp(18)).apply { rightMargin = ctx.dp(8) })
                }, lp(MATCH, WRAP).apply { topMargin = ctx.dp(6) })
            })
            addView(scroll, lp(MATCH, 0, 1f))
        })
        collect(vm.state) { render(it) }
        if (savedInstanceState?.getBoolean(KEY_SHEET) == true) showRangeSheet()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_SHEET, sheetOpen)
    }

    private fun render(s: EmployeeStatsViewModel.State) {
        val ctx = requireContext()
        tabsBox.removeAllViews()
        listOf(R.string.emp_tab_inspection, R.string.emp_tab_looking, R.string.emp_tab_checking).forEachIndexed { i, label ->
            val on = i == s.tab
            tabsBox.addView(ctx.vertical {
                background = selectable(ctx)
                onClick { vm.setTab(i) }
                addView(ctx.text(getString(label), 13, if (on) UiColors.Blue else UiColors.Title, bold = on, maxLines = 2) {
                    gravity = Gravity.CENTER
                    padDp(4, 12)
                }, lp(MATCH, WRAP))
                addView(View(ctx).apply { setBackgroundColor(if (on) UiColors.Blue else 0) }, lp(MATCH, ctx.dp(2)))
            }, lp(0, WRAP, 1f))
        }
        rangeButton.text = getString(s.range.label())
        content.removeAllViews()
        val q = s.query.trim()
        fun match(name: String) = q.isEmpty() || name.contains(q, ignoreCase = true)
        when (s.tab) {
            0 -> inspection(s.inspections.filter { match(it.name) })
            1 -> looking(s.lookings.filter { match(it.name) })
            else -> checking(s.checkings.filter { match(it.name) })
        }
    }

    /** Warehouse inspection: search result, product type count, checking count, product count; table of reviewers. */
    private fun inspection(list: List<InspectionStat>) {
        content.addView(summary(
            R.string.emp_result to num(list.size),
            R.string.emp_kind_count to num(list.flatMap { it.kinds }.toSet().size),
            R.string.emp_checking_count to num(list.sumOf { it.reviews }),
            R.string.emp_product_count to num(list.sumOf { it.products }),
        ))
        content.addView(table(listOf(R.string.emp_reviewer to 1.4f, R.string.emp_review_count to 1f, R.string.emp_inventory to 1f),
            list.map { listOf(it.name, num(it.reviews), num(it.inventory)) }))
    }

    /** Product looking: search result, success / fail, average failed %, average used time; table of workers. */
    private fun looking(list: List<LookingStat>) {
        val success = list.sumOf { it.success }
        val fail = list.sumOf { it.fail }
        val total = success + fail
        content.addView(summary(
            R.string.emp_result to num(list.size),
            R.string.emp_success_fail to "${num(success)} / ${num(fail)}",
            R.string.emp_avg_failed to percent(if (total == 0) 0.0 else fail * 100.0 / total),
            R.string.emp_avg_time to duration(if (total == 0) 0 else list.sumOf { it.usedSeconds } / total),
        ))
        content.addView(table(listOf(R.string.emp_worker to 1.3f, R.string.emp_success_fail to 1.1f, R.string.emp_work_time to 1.1f,
            R.string.emp_refunds to 0.9f, R.string.emp_failed to 0.9f),
            list.map { listOf(it.name, "${it.success} / ${it.fail}", hours(it.workMinutes), num(it.refunds), percent(it.failedRate)) }))
    }

    /** Product checking: search result, success / failed, average failed %; table of reviewers. */
    private fun checking(list: List<CheckingStat>) {
        val success = list.sumOf { it.success }
        val fail = list.sumOf { it.fail }
        val total = success + fail
        content.addView(summary(
            R.string.emp_result to num(list.size),
            R.string.emp_success_failed to "${num(success)} / ${num(fail)}",
            R.string.emp_avg_failed to percent(if (total == 0) 0.0 else fail * 100.0 / total),
        ))
        content.addView(table(listOf(R.string.emp_reviewer to 1.3f, R.string.emp_packages to 1f, R.string.emp_success_failed to 1.1f,
            R.string.emp_failed to 0.9f),
            list.map { listOf(it.name, num(it.packages), "${it.success} / ${it.fail}", percent(it.failedRate)) }))
    }

    private fun summary(vararg rows: Pair<Int, String>): View {
        val ctx = requireContext()
        return ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 16)
            padDp(16, 6, 16, 6)
            rows.forEachIndexed { i, (label, value) ->
                if (i > 0) addView(ctx.divider())
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    padDp(0, 10)
                    addView(ctx.text(getString(label), 14, UiColors.Title), lp(0, WRAP, 1f))
                    addView(ctx.text(value, 16, UiColors.Title, bold = true, maxLines = 1))
                })
            }
        }.also { it.layoutParams = lp().apply { topMargin = ctx.dp(8) } }
    }

    /** Table card: a grey header row, then one row per employee; the first column is the name. */
    private fun table(columns: List<Pair<Int, Float>>, rows: List<List<String>>): View {
        val ctx = requireContext()
        fun row(cells: List<String>, header: Boolean) = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(12, if (header) 10 else 11)
            if (header) background = ctx.roundedDp(UiColors.PageGrey, 6)
            cells.forEachIndexed { i, c ->
                addView(ctx.text(c, if (header) 11 else 13, if (header) UiColors.Grey else UiColors.Title,
                    bold = header || i == 0, maxLines = 2) {
                    gravity = if (i == 0) Gravity.START or Gravity.CENTER_VERTICAL else Gravity.END or Gravity.CENTER_VERTICAL
                }, lp(0, WRAP, columns[i].second).apply { if (i > 0) leftMargin = ctx.dp(4) })
            }
        }
        return ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 16)
            padDp(4, 4, 4, 4)
            addView(row(columns.map { getString(it.first) }, header = true))
            if (rows.isEmpty()) {
                addView(ctx.text(getString(R.string.emp_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 28) })
            }
            rows.forEachIndexed { i, cells ->
                if (i > 0) addView(ctx.divider())
                addView(row(cells, header = false))
            }
        }.also { it.layoutParams = lp().apply { topMargin = ctx.dp(12) } }
    }

    private fun num(v: Int) = NumberFormat.getIntegerInstance(Locale.US).format(v)
    private fun percent(v: Double) = "%.1f%%".format(Locale.US, v)
    private fun hours(minutes: Int) = getString(R.string.emp_hours_minutes, minutes / 60, minutes % 60)
    private fun duration(seconds: Int) = getString(R.string.emp_min_sec, seconds / 60, seconds % 60)

    private fun showRangeSheet() {
        val ctx = requireContext()
        sheetOpen = true
        lateinit var sheet: Dialog
        val current = vm.state.value.range
        val sheetContent = ctx.vertical {
            padDp(0, 8, 0, 16)
            addView(ctx.text(getString(R.string.sum_period), 16, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            SummaryRange.entries.forEach { r ->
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
        sheet = track(ctx.bottomSheet(sheetContent) { sheetOpen = false })
    }

    private companion object {
        const val KEY_SHEET = "emp_sheet"
    }
}

@HiltViewModel
class EmployeeStatsViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    stats: StatsRepository,
) : ViewModel() {
    private val repo = stats.session()
    /** Offline strip / failure box for the figures this page shows. */
    val sync = repo.status

    /** Fetches this page's figures again (Retry). */
    fun retry() = repo.refresh()

    data class State(val tab: Int, val range: SummaryRange, val query: String, val inspections: List<InspectionStat>,
                     val lookings: List<LookingStat>, val checkings: List<CheckingStat>)

    private val _state = MutableStateFlow(load(saved[KEY_TAB] ?: 0,
        saved.get<String>(KEY_RANGE)?.let { runCatching { SummaryRange.valueOf(it) }.getOrNull() } ?: SummaryRange.TODAY,
        saved[KEY_QUERY] ?: ""))
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        // Figures arrive (or are fetched again): show them.
        viewModelScope.launch { repo.changes.drop(1).collect { _state.value.let { _state.value = load(it.tab, it.range, it.query) } } }
    }

    private fun load(tab: Int, range: SummaryRange, query: String): State {
        saved[KEY_TAB] = tab
        saved[KEY_RANGE] = range.name
        saved[KEY_QUERY] = query
        return State(tab, range, query, repo.inspections(range), repo.lookings(range), repo.checkings(range))
    }

    fun setTab(t: Int) = _state.value.let { if (it.tab != t) { saved[KEY_TAB] = t; _state.value = it.copy(tab = t) } }
    fun setRange(r: SummaryRange) = _state.value.let { if (it.range != r) _state.value = load(it.tab, r, it.query) }
    fun setQuery(q: String) = _state.value.let { if (it.query != q) { saved[KEY_QUERY] = q; _state.value = it.copy(query = q) } }

    private companion object {
        const val KEY_TAB = "tab"
        const val KEY_RANGE = "range"
        const val KEY_QUERY = "query"
    }
}
