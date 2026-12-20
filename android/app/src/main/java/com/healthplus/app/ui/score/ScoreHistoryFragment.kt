package com.healthplus.app.ui.score

import android.app.DatePickerDialog
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import kotlinx.coroutines.flow.first
import com.healthplus.app.data.remote.SyncStatus
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.data.score.ScoreRepository
import com.healthplus.app.domain.ScoreEntry
import com.healthplus.app.domain.ScoreQuery
import com.healthplus.app.domain.ScoreReason
import com.healthplus.app.ui.kit.LazyList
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
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import com.healthplus.app.ui.kit.tone

/**
 * Sidebar → Score history: every change of the shop's score.
 * - Top: start and end date at the left, **Reload** text button at the right (Loading… while it runs); below, the
 *   search box (product or order number).
 * - One row per change, newest first: the reason (kind · product · order number) and at the right the order price;
 *   below, the date and time and at the right the change (+/−) and the cumulative score after it.
 * From shops-service (saved for offline viewing); the list builds more rows as it scrolls.
 */
@AndroidEntryPoint
class ScoreHistoryFragment : MainPageFragment() {
    private val vm: ScoreHistoryViewModel by viewModels()
    override val selectedItem get() = DrawerItem.SCORE_HISTORY
    private lateinit var fromValue: TextView
    private lateinit var toValue: TextView
    private lateinit var reload: TextView
    private lateinit var count: TextView
    private lateinit var lazy: LazyList
    private var lastKey: Any? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(R.string.menu_score_history)).view)
        fromValue = ctx.text("", 14, UiColors.Title, maxLines = 1)
        toValue = ctx.text("", 14, UiColors.Title, maxLines = 1)
        reload = ctx.text(getString(R.string.reload), 14, UiColors.Blue, bold = true, maxLines = 1) {
            gravity = Gravity.CENTER
            padDp(10, 0)
            background = ctx.pressable(UiColors.White, 6)
            onClick { vm.reload() }
        }
        val search = ctx.plainField(getString(R.string.sh_search_hint), 15, onChange = vm::setQuery).apply { setText(vm.query.value) }
        count = ctx.text("", 13, UiColors.Grey, maxLines = 1) { padDp(16, 10, 16, 6) }
        lazy = LazyList(ctx, dividers = false)
        lazy.view.setPadding(0, 0, 0, ctx.dp(16))
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(ctx.vertical {
                setBackgroundColor(UiColors.White)
                padDp(16, 10, 12, 12)
                // Start ~ End at the left, Reload at the right.
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(dateBox(fromValue) { pickDate(vm.from.value) { vm.setFrom(it) } }, lp(0, WRAP, 1f))
                    addView(ctx.text("~", 14, UiColors.Grey) { padDp(6, 0) })
                    addView(dateBox(toValue) { pickDate(vm.to.value) { vm.setTo(it) } }, lp(0, WRAP, 1f))
                    addView(reload, lp(WRAP, ctx.dp(40)).apply { leftMargin = ctx.dp(4) })
                }, lp(MATCH, WRAP))
                addView(ctx.inputBox(search, 42) {
                    gravity = Gravity.CENTER_VERTICAL
                    padDp(12, 0)
                    addView(ctx.icon(R.drawable.ic_tb_search, UiColors.Grey, 18), lp(ctx.dp(18), ctx.dp(18)).apply { rightMargin = ctx.dp(8) })
                }, lp(MATCH, WRAP).apply { topMargin = ctx.dp(10); rightMargin = ctx.dp(4) })
            }, lp(MATCH, WRAP))
            addView(ctx.divider())
            addView(syncStatusView(vm.sync) { vm.reload() })
            addView(count, lp(MATCH, WRAP))
            addView(lazy.view, lp(MATCH, 0, 1f))
        })
        frame.hideNavWhileScrolling(lazy.view)
        collect(combine(vm.from, vm.to) { f, t -> f to t }) { (f, t) -> fromValue.text = f; toValue.text = t }
        collect(vm.refreshing) { r ->
            reload.text = getString(if (r) R.string.sh_loading else R.string.reload)
            reload.isEnabled = !r
            reload.setTextColor(if (r) UiColors.Grey else UiColors.Blue)
        }
        collect(vm.state) { s -> if (s != null) render(s) }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        lastKey = null
    }

    private fun dateBox(value: TextView, onTap: () -> Unit): View {
        val ctx = requireContext()
        (value.parent as? LinearLayout)?.removeView(value)
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ctx.dp(40)
            padDp(10, 0)
            background = ctx.pressable(UiColors.White, 12, UiColors.Border)
            onClick(onTap)
            addView(ctx.icon(R.drawable.ic_tb_calendar, UiColors.Grey, 16), lp(ctx.dp(16), ctx.dp(16)).apply { rightMargin = ctx.dp(6) })
            addView(value, lp(0, WRAP, 1f))
        }
    }

    private fun render(items: List<ScoreEntry>) {
        val ctx = requireContext()
        count.text = resources.getQuantityString(R.plurals.sh_count, items.size, items.size)
        val key = listOf(vm.from.value, vm.to.value, vm.query.value)
        val same = key == lastKey
        lastKey = key
        val tail = if (items.isEmpty()) listOf<() -> View>({
            ctx.text(getString(R.string.sh_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) }
        }) else emptyList()
        lazy.submit(emptyList(), items.map { e -> { row(e) } }, tail, same)
    }

    /** Reason and price; below, date and time, the change and the cumulative score. */
    private fun row(e: ScoreEntry): View {
        val ctx = requireContext()
        val up = e.change >= 0
        return ctx.vertical {
            setBackgroundColor(UiColors.White)
            padDp(16, 12)
            addView(ctx.horizontal {
                addView(ctx.text("${getString(e.reason.label())} · ${e.product} · ${getString(R.string.sh_order_no, e.orderNo)}",
                    14, UiColors.Title, maxLines = 2), lp(0, WRAP, 1f))
                addView(ctx.text(money(e.amount), 15, if (e.amount < 0) UiColors.Price else UiColors.Title, bold = true, maxLines = 1),
                    lp(WRAP, WRAP).apply { leftMargin = ctx.dp(12) })
            })
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                addView(ctx.text(e.at, 12, UiColors.Grey, maxLines = 1), lp(0, WRAP, 1f))
                addView(ctx.text(if (up) "+${e.change}" else "−${-e.change}", 13, if (up) GREEN else UiColors.Price, bold = true, maxLines = 1))
                addView(ctx.text(getString(R.string.sh_cumulative, e.total), 13, UiColors.Grey, maxLines = 1),
                    lp(WRAP, WRAP).apply { leftMargin = ctx.dp(8) })
            }, lp().apply { topMargin = ctx.dp(6) })
        }.let { row ->
            ctx.vertical {
                addView(row, lp(MATCH, WRAP))
                addView(View(ctx).apply { setBackgroundColor(UiColors.Border) }, lp(MATCH, 1).apply { leftMargin = ctx.dp(16) })
            }
        }
    }

    private fun pickDate(current: String, onPick: (String) -> Unit) {
        val c = Calendar.getInstance()
        current.split("-").mapNotNull { it.toIntOrNull() }.takeIf { it.size == 3 }?.let { (y, m, d) -> c.set(y, m - 1, d) }
        track(DatePickerDialog(requireContext(), { _, y, m, d -> onPick(String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d)) },
            c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).apply {
            datePicker.maxDate = System.currentTimeMillis()
            show()
        })
    }

    @StringRes
    private fun ScoreReason.label(): Int = when (this) {
        ScoreReason.ORDER -> R.string.sh_reason_order
        ScoreReason.REVIEW -> R.string.sh_reason_review
        ScoreReason.RETURN -> R.string.sh_reason_return
        ScoreReason.CANCEL -> R.string.sh_reason_cancel
    }

    private fun money(v: Double): String = (if (v < 0) "−¥" else "¥") + String.format(Locale.US, "%,.2f", kotlin.math.abs(v))

    private companion object {
        val GREEN get() = tone(0xFF1E8E3E.toInt())
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ScoreHistoryViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: ScoreRepository,
) : ViewModel() {
    /** Date range ("yyyy-MM-dd"): the last 30 days at first. */
    val from: StateFlow<String> = saved.getStateFlow(KEY_FROM, day(-30))
    val to: StateFlow<String> = saved.getStateFlow(KEY_TO, day(0))
    val query: StateFlow<String> = saved.getStateFlow(KEY_QUERY, "")
    private val tick = MutableStateFlow(0)
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _sync = MutableStateFlow(SyncStatus(loading = true))
    val sync: StateFlow<SyncStatus> = _sync.asStateFlow()

    /** The range's changes from the server (or the saved copy offline); the search filters them here. */
    private val loaded: StateFlow<List<ScoreEntry>?> = combine(from, to, tick) { f, t, _ -> ScoreQuery(f, t, "") }
        .mapLatest { q ->
            _sync.value = _sync.value.copy(loading = true)
            val l = repo.history(q)
            _sync.value = SyncStatus(false, if (l.fromCache) l.savedAt else null, l.failure, l.data != null)
            l.data ?: emptyList()
        }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The changes shown; null until the first load ends. */
    val state: StateFlow<List<ScoreEntry>?> = combine(loaded, query) { list, q ->
        val s = q.trim()
        list?.filter { s.isEmpty() || it.product.contains(s, true) || it.orderNo.contains(s, true) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** A start after the end moves the end too (and the other way round). */
    fun setFrom(d: String) {
        saved[KEY_FROM] = d
        if (to.value < d) saved[KEY_TO] = d
    }

    fun setTo(d: String) {
        saved[KEY_TO] = d
        if (from.value > d) saved[KEY_FROM] = d
    }

    fun setQuery(q: String) { saved[KEY_QUERY] = q }

    fun reload() {
        if (_refreshing.value) return
        viewModelScope.launch {
            _refreshing.value = true
            tick.value++
            delay(300)
            sync.first { !it.loading }
            _refreshing.value = false
        }
    }

    private companion object {
        const val KEY_FROM = "from"
        const val KEY_TO = "to"
        const val KEY_QUERY = "query"

        fun day(offset: Int): String = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            .format(Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, offset) }.time as Date)
    }
}
