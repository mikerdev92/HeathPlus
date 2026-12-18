package com.healthplus.app.ui.faq

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import kotlinx.coroutines.flow.combine
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.data.faq.FaqRepository
import com.healthplus.app.domain.FaqItem
import com.healthplus.app.domain.FaqType
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.circle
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
import com.healthplus.app.ui.kit.ShimmerKind
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.shimmer
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.PageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.blueHeader
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Sidebar → FAQ: the FAQ types as cards (like the Role set list): icon, name, number of questions and the first two
 * questions. Tapping one opens its FAQ page. Blue header with Back; no sidebar, no bottom navigation bar.
 */
@AndroidEntryPoint
class FaqTypesFragment : PageFragment() {
    private val vm: FaqTypesViewModel by viewModels()
    override val withDrawer get() = false
    override val showBottomArea get() = false
    private lateinit var box: LinearLayout

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(ctx.blueHeader(getString(R.string.menu_faq), onBack = { nav.back() }).view)
        box = ctx.vertical { padDp(12, 12, 12, 16) }
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(syncStatusView(vm.sync) { vm.retry() })
            addView(ctx.vScroll(box), lp(MATCH, 0, 1f))
        })
        collect(vm.state) { s ->
            if (s != null) render(s)
            else {
                box.removeAllViews()
                box.addView(requireContext().shimmer(ShimmerKind.LIST, 6))
            }
        }
    }

    private fun render(s: FaqTypesViewModel.State) {
        val ctx = requireContext()
        box.removeAllViews()
        box.addView(ctx.text(getString(R.string.faq_intro), 13, UiColors.Grey) { padDp(4, 0, 4, 10) })
        FaqType.entries.forEach { t ->
            val n = s.counts[t] ?: 0
            box.addView(ctx.horizontal {
                background = ctx.pressable(UiColors.White, 14)
                padDp(14, 12, 10, 12)
                onClick { nav.openFaq(t) }
                addView(ctx.frame {
                    background = circle(UiColors.SoftBlue)
                    addView(ctx.icon(t.icon(), UiColors.Blue, 20), flp(ctx.dp(20), ctx.dp(20), Gravity.CENTER))
                }, lp(ctx.dp(40), ctx.dp(40)))
                addView(ctx.vertical {
                    addView(ctx.horizontal {
                        gravity = Gravity.CENTER_VERTICAL
                        addView(ctx.text(getString(t.label()), 15, UiColors.Title, bold = true, maxLines = 1), lp(0, WRAP, 1f))
                        addView(ctx.text(resources.getQuantityString(R.plurals.faq_questions, n, n), 12, UiColors.Blue, bold = true, maxLines = 1),
                            lp(WRAP, WRAP).apply { leftMargin = ctx.dp(6) })
                    })
                    s.previews[t].orEmpty().forEach { q ->
                        addView(ctx.text("• $q", 13, UiColors.Grey, maxLines = 1), lp().apply { topMargin = ctx.dp(3) })
                    }
                }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(12) })
                addView(ctx.icon(R.drawable.ic_tb_chevron_right, UiColors.Grey, 18), lp(ctx.dp(18), ctx.dp(18)).apply {
                    leftMargin = ctx.dp(4); gravity = Gravity.CENTER_VERTICAL
                })
            }, lp().apply { bottomMargin = ctx.dp(10) })
        }
    }
}

@HiltViewModel
class FaqTypesViewModel @Inject constructor(private val repo: FaqRepository) : ViewModel() {
    class State(val counts: Map<FaqType, Int>, val previews: Map<FaqType, List<String>>)

    /** Counts and previews of the loaded questions; null until the first load ends. */
    val state: StateFlow<State?> = combine(repo.sync.value, repo.sync.status) { items, st ->
        if (!st.hasData && st.loading) null else State(repo.counts(items), repo.previews(2, items))
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val sync = repo.sync.status

    init { repo.sync.ensure() }

    fun retry() { repo.sync.refresh() }
}

/**
 * FAQ → one type: blue header with Back and the type's name (no bottom navigation bar); a search box (question or
 * answer); then the questions, each opening to show its answer (tap again to close) and a "Go to <page>" button
 * that opens the page the question is about.
 */
@AndroidEntryPoint
class FaqFragment : PageFragment() {
    private val vm: FaqViewModel by viewModels()
    override val withDrawer get() = false
    override val showBottomArea get() = false
    private lateinit var box: LinearLayout

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(ctx.blueHeader(getString(vm.type.label()), onBack = { nav.back() }).view)
        val search = ctx.plainField(getString(R.string.faq_search_hint), 15, onChange = vm::setQuery).apply { setText(vm.query.value) }
        box = ctx.vertical { padDp(12, 12, 12, 16) }
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(ctx.vertical {
                setBackgroundColor(UiColors.White)
                padDp(16, 10)
                addView(ctx.inputBox(search, 42) {
                    gravity = Gravity.CENTER_VERTICAL
                    padDp(12, 0)
                    addView(ctx.icon(R.drawable.ic_tb_search, UiColors.Grey, 18), lp(ctx.dp(18), ctx.dp(18)).apply { rightMargin = ctx.dp(8) })
                }, lp(MATCH, WRAP))
            }, lp(MATCH, WRAP))
            addView(ctx.divider())
            addView(syncStatusView(vm.sync) { vm.retry() })
            addView(ctx.vScroll(box), lp(MATCH, 0, 1f))
        })
        collect(vm.items) { items ->
            if (items != null) render(items)
            else {
                box.removeAllViews()
                box.addView(requireContext().shimmer(ShimmerKind.LIST, 6))
            }
        }
    }

    private fun render(items: List<FaqItem>) {
        val ctx = requireContext()
        box.removeAllViews()
        if (items.isEmpty()) {
            box.addView(ctx.text(getString(R.string.faq_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) }, lp(MATCH, WRAP))
            return
        }
        items.forEach { item -> box.addView(card(item), lp().apply { bottomMargin = ctx.dp(10) }) }
    }

    /** Question (Q) with a chevron; open: the answer (A) below. */
    private fun card(item: FaqItem): View {
        val ctx = requireContext()
        // Answer, then a button to the page the question is about.
        val answer = ctx.vertical {
            padDp(14, 0, 14, 14)
            addView(ctx.horizontal {
                addView(ctx.text("A", 14, UiColors.Price, bold = true), lp(ctx.dp(20), WRAP))
                addView(ctx.text(item.answer, 14, UiColors.Title), lp(0, WRAP, 1f))
            })
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = ctx.dp(36)
                padDp(12, 0, 8, 0)
                background = ctx.pressable(UiColors.SoftBlue, 18, UiColors.Blue)
                contentDescription = getString(R.string.faq_go, getString(item.link.page()))
                onClick { nav.open(item.link) }
                addView(ctx.text(getString(R.string.faq_go, getString(item.link.page())), 13, UiColors.Blue, bold = true, maxLines = 1))
                addView(ctx.icon(R.drawable.ic_tb_chevron_right, UiColors.Blue, 16), lp(ctx.dp(16), ctx.dp(16)).apply { leftMargin = ctx.dp(2) })
            }, lp(WRAP, WRAP).apply { topMargin = ctx.dp(10); leftMargin = ctx.dp(20) })
        }
        val chevron = ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 18)
        fun sync() {
            val open = vm.isOpen(item.id)
            answer.visibility = if (open) View.VISIBLE else View.GONE
            chevron.setImageResource(if (open) R.drawable.ic_tb_chevron_up else R.drawable.ic_tb_chevron_down)
        }
        val card = ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 14)
            addView(ctx.horizontal {
                background = ctx.pressable(UiColors.White, 14)
                padDp(14, 12)
                onClick { vm.toggle(item.id); sync() }
                addView(ctx.text("Q", 14, UiColors.Blue, bold = true), lp(ctx.dp(20), WRAP))
                addView(ctx.text(item.question, 15, UiColors.Title, bold = true), lp(0, WRAP, 1f))
                addView(chevron, lp(ctx.dp(18), ctx.dp(18)).apply { leftMargin = ctx.dp(8) })
            })
            addView(answer, lp(MATCH, WRAP))
        }
        sync()
        return card
    }

    companion object {
        /** Navigation argument: the [FaqType] name. */
        const val ARG_TYPE = "type"
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class FaqViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: FaqRepository,
) : ViewModel() {
    val type: FaqType = runCatching { FaqType.valueOf(saved.get<String>(FaqFragment.ARG_TYPE)!!) }.getOrDefault(FaqType.ORDERS)
    val query: StateFlow<String> = saved.getStateFlow(KEY_QUERY, "")

    /** Questions of the type matching the search, loaded on a worker thread; null until loaded. */
    val items: StateFlow<List<FaqItem>?> = combine(query, repo.sync.value) { q, all -> repo.items(type, q, all) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val sync = repo.sync.status

    init { repo.sync.ensure() }

    fun retry() { repo.sync.refresh() }

    fun setQuery(q: String) { saved[KEY_QUERY] = q }

    /** Open questions (kept across rotation). */
    private var open: Set<Long>
        get() = saved.get<LongArray>(KEY_OPEN)?.toSet() ?: emptySet()
        set(v) { saved[KEY_OPEN] = v.toLongArray() }

    fun isOpen(id: Long) = id in open

    fun toggle(id: Long) { open = if (id in open) open - id else open + id }

    private companion object {
        const val KEY_QUERY = "query"
        const val KEY_OPEN = "open"
    }
}
