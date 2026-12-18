package com.healthplus.app.ui.history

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
import com.healthplus.app.data.history.HistoryRepository
import com.healthplus.app.data.remote.SyncStatus
import com.healthplus.app.data.remote.shop.HistoryEntryDto
import com.healthplus.app.data.store.AppMode
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.ShimmerKind
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.shimmerRows
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.warehouse.OpsPageFragment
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject

/** History types, each shown only with its permission (an owner sees all). Score history has its own page. */
enum class HistoryType(val path: String, val permission: String, @StringRes val label: Int, private val keyPrefix: String = "") {
    ACCOUNT("account", "HISTORY_ACCOUNT", R.string.hs_t_account),
    COMPANY("company", "HISTORY_COMPANY", R.string.hs_t_company),
    PRODUCT("product", "HISTORY_PRODUCT", R.string.hs_t_product),
    INVENTORY("inventory", "HISTORY_INVENTORY", R.string.hs_t_inventory, "inv_"),
    ORDER_ITEM("order-item", "HISTORY_ORDER_ITEM", R.string.hs_t_order_item, "os_"),
    SHIPPING("shipping", "HISTORY_SHIPPING", R.string.hs_t_shipping),
    DELIVERER("deliverer", "HISTORY_DELIVERER", R.string.hs_t_deliverer),
    REVIEW("review", "HISTORY_REVIEW", R.string.hs_t_review, "fb_"),
    COMMENT("comment", "HISTORY_COMMENT", R.string.hs_t_comment),
    FILE("file", "HISTORY_FILE", R.string.hs_t_file),
    CONSIGNOR("consignor", "HISTORY_CONSIGNOR", R.string.hs_t_consignor),
    CLASSIFICATION("classification", "HISTORY_CLASSIFICATION", R.string.hs_t_classification),
    FINANCIAL("financial", "HISTORY_FINANCIAL", R.string.hs_t_financial),
    DISCOUNT("discount", "HISTORY_DISCOUNT", R.string.hs_t_discount),
    WASTE("waste", "HISTORY_WASTE", R.string.hs_t_waste);

    /** The string resource name for an entry's kind (see hk_* strings). */
    fun kindKey(kind: String): String = "hk_" + keyPrefix + kind.lowercase(Locale.US)

    val allowed: Boolean get() = AppMode.can(permission)
}

/**
 * Sidebar → History: what happened in the shop, newest first, one type at a time (chips), in a date range (the last
 * 30 days at first), with a search. Changes made in the app (products, staff, shop information, discounts,
 * consignors…) show who made them; the shop's records (stock changes, order items, deliveries, reviews, questions,
 * files, bills) show what they hold. Lists are saved for offline viewing.
 */
@AndroidEntryPoint
class HistoryFragment : OpsPageFragment() {
    private val vm: HistoryViewModel by viewModels()
    override val selectedItem get() = DrawerItem.HISTORY
    private lateinit var topBar: LinearLayout
    private lateinit var count: TextView
    private lateinit var lazy: LazyList
    private lateinit var reload: TextView
    private var lastKey: Any? = null
    /** Entries whose long text is open (Read more). */
    private val open = mutableSetOf<String>()

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        lastKey = null
        frame.setHeader(whiteHeader(getString(R.string.menu_history)).view)
        topBar = ctx.vertical { setBackgroundColor(UiColors.White) }
        reload = ctx.text(getString(R.string.reload), 14, UiColors.Blue, bold = true, maxLines = 1) {
            gravity = Gravity.CENTER
            padDp(10, 0)
            background = ctx.pressable(UiColors.White, 6)
            onClick { vm.reload() }
        }
        count = ctx.text("", 13, UiColors.Grey, maxLines = 2) { padDp(16, 10, 16, 2) }
        lazy = LazyList(ctx, dividers = false)
        lazy.view.clipToPadding = false
        lazy.view.setPadding(0, 0, 0, ctx.dp(24))
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(topBar, lp(MATCH, WRAP))
            addView(ctx.divider())
            addView(syncStatusView(vm.sync) { vm.reload() })
            addView(count, lp(MATCH, WRAP))
            addView(lazy.view, lp(MATCH, 0, 1f))
        })
        frame.hideNavWhileScrolling(lazy.view)
        collect(vm.refreshing) { r ->
            reload.text = getString(if (r) R.string.sh_loading else R.string.reload)
            reload.isEnabled = !r
            reload.setTextColor(if (r) UiColors.Grey else UiColors.Blue)
        }
        collect(vm.state) { render(it) }
    }

    private fun render(s: HistoryViewModel.State) {
        val ctx = requireContext()
        val types = vm.types
        if (types.isEmpty()) return
        val topKey = listOf(s.type, s.from, s.to)
        if (topKey != topBar.tag) {
            topBar.tag = topKey
            topBar.removeAllViews()
            topBar.addView(chipRow(types.map { getString(it.label) }, types.indexOf(s.type)) { open.clear(); vm.setType(types[it]) })
            val from = ctx.text(s.from, 14, UiColors.Title, maxLines = 1)
            val to = ctx.text(s.to, 14, UiColors.Title, maxLines = 1)
            (reload.parent as? LinearLayout)?.removeView(reload)
            topBar.addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                padDp(12, 0, 8, 0)
                addView(selectBox(from) { pickDate(s.from, future = false) { vm.setFrom(it) } }, lp(0, WRAP, 1f))
                addView(ctx.text("~", 14, UiColors.Grey) { padDp(6, 0) })
                addView(selectBox(to) { pickDate(s.to, future = false) { vm.setTo(it) } }, lp(0, WRAP, 1f))
                addView(reload, lp(WRAP, ctx.dp(40)).apply { leftMargin = ctx.dp(4) })
            }, lp(MATCH, WRAP))
            topBar.addView(searchBox(getString(R.string.hs_search), vm.query.value) { vm.setQuery(it) })
        }
        count.text = when {
            s.loading && s.entries.isEmpty() -> ""
            s.capped -> getString(R.string.hs_capped, HistoryRepository.MAX)
            else -> getString(R.string.hs_count, s.entries.size)
        }
        val key = listOf(s.type, s.from, s.to, s.query, s.entries.size, s.entries.firstOrNull()?.id, open.toSet())
        val same = key == lastKey
        lastKey = key
        val rows: List<() -> View> = if (s.loading && s.entries.isEmpty()) {
            ctx.shimmerRows(ShimmerKind.LIST, 8)
        } else s.entries.map { e -> { entry(s.type, e) } }
        val tail = if (s.entries.isEmpty() && !s.loading) listOf<() -> View>({ emptyRow(getString(R.string.hs_empty)) }) else emptyList()
        lazy.submit(emptyList(), rows, tail, same)
    }

    private fun entry(type: HistoryType, e: HistoryEntryDto): View {
        val ctx = requireContext()
        val long = (e.detail?.length ?: 0) > LONG_TEXT
        return card(onTap = if (long) ({ if (!open.remove(e.id)) open += e.id; render(vm.state.value) }) else null) {
            val (badge, colors) = badge(type, e)
            addView(titleRow(label(type.kindKey(e.kind), e.kind), badge, colors.first, colors.second))
            val about = listOfNotNull(e.subject, e.ref).joinToString(" · ")
            if (about.isNotEmpty()) addView(ctx.text(about, 14, UiColors.Body, maxLines = 3) { padDp(0, 4, 0, 2) })
            e.detail?.takeIf { it.isNotBlank() }?.let { d ->
                val shown = e.id in open
                addView(ctx.text(d, 13, UiColors.Grey, maxLines = if (shown) 200 else 3) { padDp(0, 2, 0, 2) })
                if (long) addView(ctx.text(getString(if (shown) R.string.hs_less else R.string.hs_more), 13, UiColors.Blue, bold = true) { padDp(0, 2, 0, 4) })
            }
            amountLine(type, e)?.let { (l, v) -> addView(line(l, v)) }
            e.actor?.let { addView(line(getString(actorLabel(type)), if (it == PLATFORM) getString(R.string.hs_platform) else it)) }
            addView(line(getString(R.string.hs_time), time(e.at)))
        }
    }

    /** The money / rating / size / stock line, depending on the type. */
    private fun amountLine(type: HistoryType, e: HistoryEntryDto): Pair<String, String>? = when (type) {
        HistoryType.INVENTORY -> e.extra?.split('>')?.takeIf { it.size == 2 }?.let { (b, a) ->
            getString(R.string.hs_stock) to (if (b.isEmpty()) a else "$b → $a")
        }
        HistoryType.ORDER_ITEM -> {
            val (q, r) = (e.extra ?: "").split('/').map { it.toIntOrNull() ?: 0 }.let { (it.getOrElse(0) { 0 }) to (it.getOrElse(1) { 0 }) }
            getString(R.string.hs_quantity) to ("×$q" + (if (r > 0) " " + getString(R.string.hs_returned_n, r) else "") + " · " + money(e.amount))
        }
        HistoryType.REVIEW -> e.amount?.let { getString(R.string.hs_rating) to "★".repeat(it.toInt().coerceIn(0, 5)) + " ${it.toInt()}/5" }
        HistoryType.FILE -> e.amount?.let { getString(R.string.hs_size) to size(it.toLong()) + (e.extra?.let { t -> " · $t" } ?: "") }
        HistoryType.SHIPPING -> e.extra?.let { getString(R.string.op_shipment_line) to it }
        HistoryType.DELIVERER -> e.amount?.let { getString(R.string.hs_fee) to money(it) + (e.extra?.let { r -> " · $r" } ?: "") }
        HistoryType.FINANCIAL -> e.amount?.let { getString(R.string.hs_amount) to money(if (e.kind == "REFUND") -it else it) }
        else -> null
    }

    /** A status badge (reviews, questions, bills, deposits) or the time-free kind colours. */
    private fun badge(type: HistoryType, e: HistoryEntryDto): Pair<String?, Pair<Int, Int>> {
        val st = e.extra.takeIf { type in setOf(HistoryType.REVIEW, HistoryType.COMMENT, HistoryType.FINANCIAL) } ?: return null to neutralColors()
        val colors = when (st) {
            "APPROVED", "COMPLETED", "RESOLVED", "ACCEPTED" -> doneColors()
            "REJECTED", "FAILED" -> refusedColors()
            else -> pendingColors()
        }
        return label("hk_st_" + st.lowercase(Locale.US), st) to colors
    }

    @StringRes
    private fun actorLabel(type: HistoryType): Int = when (type) {
        HistoryType.REVIEW, HistoryType.COMMENT -> R.string.hs_customer
        HistoryType.ORDER_ITEM -> R.string.hs_client
        HistoryType.SHIPPING -> R.string.hs_deliverer
        else -> R.string.hs_by
    }

    /** A label by resource name, or the code made readable ("ORDER_SHIP_TOGETHER" → "Order ship together"). */
    private fun label(key: String, code: String): String {
        val id = resources.getIdentifier(key, "string", requireContext().packageName)
        if (id != 0) return getString(id)
        return code.replace('_', ' ').lowercase(Locale.US).replaceFirstChar { it.titlecase(Locale.US) }
    }

    private fun size(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
        bytes >= 1024 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    private companion object {
        const val PLATFORM = "@platform"
        const val LONG_TEXT = 140
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: HistoryRepository,
) : ViewModel() {
    data class State(
        val type: HistoryType, val from: String, val to: String, val query: String,
        val entries: List<HistoryEntryDto>, val capped: Boolean, val loading: Boolean,
    )

    val types: List<HistoryType> = HistoryType.entries.filter { it.allowed }

    private val type = MutableStateFlow(saved.get<String>(KEY_TYPE)?.let { n -> types.firstOrNull { it.name == n } } ?: types.firstOrNull() ?: HistoryType.PRODUCT)
    private val from: StateFlow<String> = saved.getStateFlow(KEY_FROM, day(-29))
    private val to: StateFlow<String> = saved.getStateFlow(KEY_TO, day(0))
    val query: StateFlow<String> = saved.getStateFlow(KEY_QUERY, "")
    private val tick = MutableStateFlow(0)
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()
    private val _sync = MutableStateFlow(SyncStatus(loading = true))
    val sync: StateFlow<SyncStatus> = _sync.asStateFlow()

    private data class Query(val type: HistoryType, val from: String, val to: String)

    private val loaded: StateFlow<Pair<Query, List<HistoryEntryDto>>?> = combine(type, from, to, tick) { t, f, e, _ -> Query(t, f, e) }
        .mapLatest { q ->
            _sync.value = _sync.value.copy(loading = true)
            val l = if (types.isEmpty()) null else repo.entries(q.type.path, q.from, q.to)
            _sync.value = SyncStatus(false, if (l?.fromCache == true) l.savedAt else null, l?.failure, l?.data != null)
            q to (l?.data ?: emptyList())
        }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val state: StateFlow<State> = combine(combine(type, from, to) { t, f, e -> Query(t, f, e) }, query, loaded, sync) { q, text, l, st ->
        val list = if (l?.first == q) l.second else emptyList()
        val s = text.trim()
        val shown = if (s.isEmpty()) list else list.filter { e ->
            listOfNotNull(e.subject, e.ref, e.detail, e.actor, e.kind).any { it.contains(s, true) }
        }
        State(q.type, q.from, q.to, text, shown, list.size >= HistoryRepository.MAX, st.loading || l?.first != q)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, State(type.value, from.value, to.value, query.value, emptyList(), false, true))

    fun setType(t: HistoryType) { type.value = t; saved[KEY_TYPE] = t.name }

    /** A start after the end moves the end too (and the other way round). */
    fun setFrom(d: String) { saved[KEY_FROM] = d; if (to.value < d) saved[KEY_TO] = d }
    fun setTo(d: String) { saved[KEY_TO] = d; if (from.value > d) saved[KEY_FROM] = d }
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
        const val KEY_TYPE = "type"
        const val KEY_FROM = "from"
        const val KEY_TO = "to"
        const val KEY_QUERY = "query"

        fun day(offset: Int): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, offset) }.time)
    }
}
