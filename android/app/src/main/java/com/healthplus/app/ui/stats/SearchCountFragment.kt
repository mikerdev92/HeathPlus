package com.healthplus.app.ui.stats

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.healthplus.app.R
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.drop
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.data.stats.StatsRepository
import com.healthplus.app.domain.SearchWord
import com.healthplus.app.ui.common.pagination
import com.healthplus.app.ui.common.showTooltip
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectableBorderless
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.StatsMenuItem
import com.healthplus.app.ui.main.whiteSearchHeader
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.NumberFormat
import java.util.Locale
import javax.inject.Inject

/**
 * Analytical statistics → Search count ("Analyze / Search count", search icon at the right of the header).
 * Body: the recent 30 days' total search count, then a table (No., Search word, Search count with a "!" tooltip)
 * of every word, [PAGE_SIZE] a page, with the page bar under it. The header search filters the words.
 */
@AndroidEntryPoint
class SearchCountFragment : MainPageFragment() {
    private val vm: SearchCountViewModel by viewModels()
    override val selectedItem get() = DrawerItem.STATS
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private var searchShown: Boolean? = null
    private var lastPage = -1

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        // A new view (e.g. back from a details page) needs its header set again.
        searchShown = null
        val ctx = requireContext()
        content = ctx.vertical { padDp(12, 12, 12, 24) }
        scroll = ctx.vScroll(content).apply { setBackgroundColor(UiColors.PageGrey) }
        frame.setBody(ctx.vertical {
            addView(syncStatusView(vm.sync) { vm.retry() })
            addView(scroll, lp(MATCH, 0, 1f))
        })
        frame.hideNavWhileScrolling(scroll)
        collect(vm.state) { s ->
            renderHeader(s.searching)
            render(s)
        }
    }

    private fun renderHeader(searching: Boolean) {
        if (searching == searchShown) return
        searchShown = searching
        val ctx = requireContext()
        if (searching) {
            frame.setHeader(ctx.whiteSearchHeader(vm.state.value.query, vm::setQuery, { vm.setSearching(false) },
                getString(R.string.sc_search_hint)).view)
            return
        }
        val search = ctx.iconButton(R.drawable.ic_tb_search, UiColors.Title, getString(R.string.search)) { vm.setSearching(true) }
        frame.setHeader(whiteHeader(getString(R.string.pst_title, getString(StatsMenuItem.SEARCH_COUNT.label)), actions = listOf(search)).view)
    }

    private fun render(s: SearchCountViewModel.State) {
        val ctx = requireContext()
        content.removeAllViews()
        // Total for the recent 30 days (all words, whatever the search).
        content.addView(ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            background = ctx.roundedDp(UiColors.White, 12)
            padDp(16, 14)
            addView(ctx.text(getString(R.string.sc_total), 14, UiColors.Title), lp(0, WRAP, 1f))
            addView(ctx.text(number(s.total), 20, UiColors.Blue, bold = true, maxLines = 1))
        })
        // Table.
        content.addView(ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 12)
            padDp(0, 4, 0, 4)
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                padDp(14, 10)
                addView(ctx.text(getString(R.string.sc_no), 12, UiColors.Grey, bold = true), lp(ctx.dp(44), WRAP))
                addView(ctx.text(getString(R.string.sc_word), 12, UiColors.Grey, bold = true), lp(0, WRAP, 1f))
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ctx.text(getString(R.string.sc_count), 12, UiColors.Grey, bold = true))
                    lateinit var tip: View
                    tip = ctx.icon(R.drawable.ic_tb_alert_circle, UiColors.Grey, 16).apply {
                        background = selectableBorderless(ctx)
                        contentDescription = getString(R.string.sc_count_tip)
                        onClick { ctx.showTooltip(tip, getString(R.string.sc_count_tip)) }
                    }
                    addView(tip, lp(ctx.dp(24), ctx.dp(24)).apply { leftMargin = ctx.dp(2) })
                })
            })
            addView(ctx.divider())
            if (s.items.isEmpty()) {
                addView(ctx.text(getString(R.string.sc_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 32) })
            }
            s.items.forEachIndexed { i, w ->
                if (i > 0) addView(ctx.divider())
                addView(row(w))
            }
        }, lp().apply { topMargin = ctx.dp(12) })
        ctx.pagination(s.page, s.totalPages, vm::setPage)?.let {
            content.addView(it, lp(MATCH, WRAP).apply { topMargin = ctx.dp(12) })
        }
        if (s.page != lastPage) {
            lastPage = s.page
            scroll.post { scroll.scrollTo(0, 0) }
        }
    }

    /** No. · word · "1,234 (210)": the recent 30 days' count and, in brackets, last week's. */
    private fun row(w: SearchWord): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(14, 11)
            val top = w.rank <= 3
            addView(ctx.text(w.rank.toString(), 13, if (top) UiColors.Price else UiColors.Grey, bold = top), lp(ctx.dp(44), WRAP))
            addView(ctx.text(w.word, 14, UiColors.Title, maxLines = 2), lp(0, WRAP, 1f).apply { rightMargin = ctx.dp(8) })
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                addView(ctx.text(number(w.count), 14, UiColors.Title, bold = true))
                addView(ctx.text(" (${number(w.lastWeek)})", 12, UiColors.Grey))
            })
        }
    }

    private fun number(v: Int) = NumberFormat.getIntegerInstance(Locale.US).format(v)
}

@HiltViewModel
class SearchCountViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    stats: StatsRepository,
) : ViewModel() {
    private val repo = stats.session()
    /** Offline strip / failure box for the figures this page shows. */
    val sync = repo.status

    /** Fetches this page's figures again (Retry). */
    fun retry() = repo.refresh()

    data class State(val searching: Boolean, val query: String, val page: Int, val totalPages: Int, val total: Int,
                     val items: List<SearchWord>)

    private val _state = MutableStateFlow(load(saved[KEY_SEARCHING] ?: false, saved[KEY_QUERY] ?: "", saved[KEY_PAGE] ?: 1))
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        // Figures arrive (or are fetched again): show them.
        viewModelScope.launch { repo.changes.drop(1).collect { _state.value.let { _state.value = load(it.searching, it.query, it.page) } } }
    }

    private fun load(searching: Boolean, query: String, page: Int): State {
        val all = repo.searchWords()
        val total = all.sumOf { it.count }
        val q = query.trim()
        val found = if (q.isEmpty()) all else all.filter { it.word.contains(q, ignoreCase = true) }
        val pages = maxOf(1, (found.size + PAGE_SIZE - 1) / PAGE_SIZE)
        val p = page.coerceIn(1, pages)
        saved[KEY_SEARCHING] = searching
        saved[KEY_QUERY] = query
        saved[KEY_PAGE] = p
        return State(searching, query, p, pages, total, found.drop((p - 1) * PAGE_SIZE).take(PAGE_SIZE))
    }

    fun setPage(p: Int) = _state.value.let { _state.value = load(it.searching, it.query, p) }

    /** A new search starts again at page 1. */
    fun setQuery(q: String) = _state.value.let { if (it.query != q) _state.value = load(it.searching, q, 1) }

    /** Closing the search clears it. */
    fun setSearching(open: Boolean) = _state.value.let {
        _state.value = if (open) load(true, it.query, it.page) else load(false, "", 1)
    }

    private companion object {
        const val KEY_SEARCHING = "searching"
        const val KEY_QUERY = "query"
        const val KEY_PAGE = "page"
    }
}

/** Words per page. */
private const val PAGE_SIZE = 20
