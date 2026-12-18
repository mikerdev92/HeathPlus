package com.healthplus.app.ui.warehouse

import android.os.Bundle
import android.text.InputType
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
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.SyncStatus
import com.healthplus.app.data.remote.shop.ReceiptBody
import com.healthplus.app.data.remote.shop.ReceiptDto
import com.healthplus.app.data.remote.shop.ReturnDto
import com.healthplus.app.data.remote.shop.StockItemDto
import com.healthplus.app.data.remote.shop.StorageSummaryDto
import com.healthplus.app.data.store.RoleAccess
import com.healthplus.app.data.warehouse.WarehouseRepository
import com.healthplus.app.ui.common.bottomSheet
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
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.softButton
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.PageFrame
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Warehouse tabs, each shown only to roles that may use it (RoleAccess). */
enum class WarehouseTab(@StringRes val label: Int) {
    STOCK(R.string.wh_tab_stock),
    RECEIPTS(R.string.wh_tab_receipts),
    RETURNS(R.string.wh_tab_returns),
}

enum class StockFilter(@StringRes val label: Int) { ALL(R.string.wh_filter_all), LOW(R.string.wh_filter_low), OUT(R.string.wh_filter_out) }

enum class DecisionFilter(@StringRes val label: Int) { PENDING(R.string.wh_filter_pending), DONE(R.string.wh_filter_done), ALL(R.string.wh_filter_all) }

/**
 * Sidebar → Warehouse.
 * - **Stock**: units, low and out-of-stock counts; every listing by stock (fewest first), filter All / Low / Out and a
 *   search; **Adjust** sets the stock with a reason (kept in the product's inventory history).
 * - **Goods received** (Product verification): goods recorded on arrival (product, quantity, batch, expiry date,
 *   supplier) count as stock only once verified; a rejection needs a reason.
 * - **Returns** (Return processing): with Manage returns on (Management Information), a canceled order's products
 *   wait here to be put back into stock or discarded.
 * Saved for offline viewing; changes need the network.
 */
@AndroidEntryPoint
class WarehouseFragment : OpsPageFragment() {
    private val vm: WarehouseViewModel by viewModels()
    override val selectedItem get() = DrawerItem.WAREHOUSE
    private lateinit var topBar: LinearLayout
    private lateinit var lazy: LazyList
    private var lastKey: Any? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        lastKey = null
        frame.setHeader(whiteHeader(getString(R.string.menu_warehouse)).view)
        topBar = ctx.vertical()
        lazy = LazyList(ctx, dividers = false)
        lazy.view.clipToPadding = false
        lazy.view.setPadding(0, 0, 0, ctx.dp(24))
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(syncStatusView(vm.sync) { vm.retry() })
            addView(topBar, lp(MATCH, WRAP))
            addView(lazy.view, lp(MATCH, 0, 1f))
        })
        frame.hideNavWhileScrolling(lazy.view)
        collect(vm.state) { render(it) }
    }

    private fun render(s: WarehouseViewModel.State) {
        val ctx = requireContext()
        val tabs = vm.tabs
        if (tabs.isEmpty()) return
        // The top (tabs, filters, search) is rebuilt only when the tab or a filter changes, so typing keeps focus.
        val topKey = listOf(s.tab, s.stockFilter, s.decision, s.summary)
        if (topKey != topBar.tag) {
            topBar.tag = topKey
            topBar.removeAllViews()
            topBar.addView(tabsBar(tabs.map { t ->
                val n = when (t) {
                    WarehouseTab.RECEIPTS -> s.summary.pendingReceipts
                    WarehouseTab.RETURNS -> s.summary.pendingReturns
                    else -> 0
                }
                getString(t.label) + if (n > 0) " ($n)" else ""
            }, tabs.indexOf(s.tab)) { vm.setTab(tabs[it]) })
            topBar.addView(ctx.divider())
            when (s.tab) {
                WarehouseTab.STOCK -> {
                    topBar.addView(figures(
                        Triple(getString(R.string.wh_units), "%,d".format(s.summary.totalUnits), UiColors.Title),
                        Triple(getString(R.string.wh_low, s.summary.lowThreshold), s.summary.lowStock.toString(), UiColors.Amber),
                        Triple(getString(R.string.wh_out), s.summary.outOfStock.toString(), UiColors.Price),
                    ))
                    topBar.addView(chipRow(StockFilter.entries.map { getString(it.label) }, s.stockFilter.ordinal) { vm.setStockFilter(StockFilter.entries[it]) })
                }
                else -> {
                    topBar.addView(chipRow(DecisionFilter.entries.map { getString(it.label) }, s.decision.ordinal) { vm.setDecision(DecisionFilter.entries[it]) })
                    if (s.tab == WarehouseTab.RECEIPTS && RoleAccess.receiveGoods) {
                        topBar.addView(ctx.softButton(getString(R.string.wh_receive), heightDp = 40, sizeSp = 14) { openReceive() },
                            lp(MATCH, ctx.dp(40)).apply { leftMargin = ctx.dp(12); rightMargin = ctx.dp(12); bottomMargin = ctx.dp(4) })
                    }
                    if (s.tab == WarehouseTab.RETURNS && !s.summary.returnsManaged) topBar.addView(note(getString(R.string.wh_returns_off)))
                }
            }
            topBar.addView(searchBox(getString(if (s.tab == WarehouseTab.RETURNS) R.string.wh_search_returns else R.string.wh_search), vm.query.value) { vm.setQuery(it) })
        }
        val rows: List<() -> View> = when (s.tab) {
            WarehouseTab.STOCK -> s.stock.map { i -> { stockRow(i, s.summary.lowThreshold) } }
            WarehouseTab.RECEIPTS -> s.receipts.map { r -> { receiptRow(r) } }
            WarehouseTab.RETURNS -> s.returns.map { r -> { returnRow(r) } }
        }
        val key = listOf(s.tab, s.stockFilter, s.decision, s.query)
        val same = key == lastKey
        lastKey = key
        val shown = if (s.loading && rows.isEmpty()) ctx.shimmerRows(ShimmerKind.LIST, 8) else rows
        val tail = if (rows.isEmpty() && !s.loading) listOf<() -> View>({ emptyRow(getString(R.string.wh_empty)) }) else emptyList()
        lazy.submit(emptyList(), shown, tail, same)
    }

    // ---- Stock ----

    private fun stockRow(i: StockItemDto, low: Int): View {
        val (fg, bg) = when {
            i.stock <= 0 -> refusedColors()
            i.stock <= low -> pendingColors()
            else -> doneColors()
        }
        val badge = when {
            i.stock <= 0 -> getString(R.string.wh_out)
            i.stock <= low -> getString(R.string.wh_low_badge)
            else -> null
        }
        return card(onTap = if (RoleAccess.adjustStock) ({ openAdjust(i) }) else null) {
            addView(titleRow(i.name, badge, fg, bg))
            addView(line(getString(R.string.wh_product_no), i.productNo))
            addView(line(getString(R.string.wh_stock), "%,d".format(i.stock), fg, bold = true))
            addView(line(getString(R.string.wh_price), money(i.price)))
            i.consignorName?.let { addView(line(getString(R.string.cs_consignor), it, UiColors.Blue)) }
            if (RoleAccess.adjustStock) addView(actions(getString(R.string.wh_adjust) to { openAdjust(i) }))
        }
    }

    private fun openAdjust(i: StockItemDto) {
        val amount = input(getString(R.string.wh_new_stock_hint), i.stock.toString(), InputType.TYPE_CLASS_NUMBER, 7)
        val reason = input(getString(R.string.wh_reason_hint), maxLength = 200)
        formModal(getString(R.string.wh_adjust_title), getString(R.string.wh_adjust_subtitle, i.name, i.stock), getString(R.string.save), fields = {
            addView(field(R.string.wh_new_stock, box(amount)))
            addView(field(R.string.wh_reason, box(reason)))
        }) { showError ->
            val n = amount.text.toString().toIntOrNull()
            val why = reason.text.toString().trim()
            when {
                n == null || n < 0 -> showError(getString(R.string.wh_stock_invalid))
                n == i.stock -> showError(getString(R.string.wh_stock_same))
                why.isEmpty() -> showError(getString(R.string.wh_reason_empty))
                else -> vm.setStock(i.id, n, why) { done(it, showError, R.string.wh_stock_saved) }
            }
        }
    }

    // ---- Goods received ----

    private fun receiptRow(r: ReceiptDto): View {
        val (fg, bg) = when (r.status) {
            "PENDING" -> pendingColors()
            "VERIFIED" -> doneColors()
            else -> refusedColors()
        }
        return card {
            addView(titleRow(r.productName, getString(receiptStatus(r.status)), fg, bg))
            addView(line(getString(R.string.wh_quantity), "%,d".format(r.quantity), bold = true))
            r.batchNo?.let { addView(line(getString(R.string.wh_batch), it)) }
            r.expiryDate?.let { addView(line(getString(R.string.wh_expiry), it)) }
            r.supplier?.let { addView(line(getString(R.string.wh_supplier), it)) }
            r.note?.let { addView(line(getString(R.string.wh_note), it)) }
            addView(line(getString(R.string.wh_received_at), time(r.createdAt)))
            r.decidedAt?.let { addView(line(getString(R.string.wh_decided_at), time(it))) }
            r.rejectReason?.let { addView(line(getString(R.string.wh_reject_reason), it, UiColors.Price)) }
            if (r.status == "PENDING" && RoleAccess.verifyGoods) {
                addView(actions(
                    getString(R.string.wh_verify) to { confirmVerify(r) },
                    getString(R.string.wh_reject) to {
                        reasonModal(getString(R.string.wh_reject_title), "${r.productName} ×${r.quantity}", getString(R.string.wh_reject), true) { why, showError ->
                            vm.rejectReceipt(r.id, why!!) { done(it, showError, R.string.wh_rejected) }
                        }
                    },
                    danger = 1,
                ))
            }
        }
    }

    private fun confirmVerify(r: ReceiptDto) {
        formModal(getString(R.string.wh_verify_title), getString(R.string.wh_verify_detail, r.productName, r.quantity), getString(R.string.wh_verify), fields = {}) { showError ->
            vm.verify(r.id) { done(it, showError, R.string.wh_verified) }
        }
    }

    /** Receive goods: product (picked from the stock list), quantity, batch number, expiry date, supplier, note. */
    private fun openReceive() {
        val ctx = requireContext()
        var product: StockItemDto? = null
        var expiry: String? = null
        val productValue = ctx.text(getString(R.string.wh_pick_product), 15, UiColors.Grey, maxLines = 2)
        val expiryValue = ctx.text(getString(R.string.wh_pick_expiry), 15, UiColors.Grey, maxLines = 1)
        val qty = input(getString(R.string.wh_quantity_hint), type = InputType.TYPE_CLASS_NUMBER, maxLength = 7)
        val batch = input(getString(R.string.wh_batch_hint), maxLength = 40)
        val supplier = input(getString(R.string.wh_supplier_hint), maxLength = 100)
        val remark = input(getString(R.string.wh_note_hint), maxLength = 500, singleLine = false)
        formModal(getString(R.string.wh_receive), null, getString(R.string.wh_receive_ok), fields = {
            addView(field(R.string.wh_product, selectBox(productValue) {
                productSheet(vm.allStock()) { p -> product = p; productValue.text = p.name; productValue.setTextColor(UiColors.Title) }
            }))
            addView(field(R.string.wh_quantity, box(qty)))
            addView(field(R.string.wh_batch, box(batch)))
            addView(field(R.string.wh_expiry, selectBox(expiryValue) {
                pickDate(expiry, future = true) { expiry = it; expiryValue.text = it; expiryValue.setTextColor(UiColors.Title) }
            }))
            addView(field(R.string.wh_supplier, box(supplier)))
            addView(field(R.string.wh_note, box(remark)))
        }) { showError ->
            val p = product
            val n = qty.text.toString().toIntOrNull()
            when {
                p == null -> showError(getString(R.string.wh_pick_product_err))
                n == null || n <= 0 -> showError(getString(R.string.wh_quantity_invalid))
                else -> vm.receive(ReceiptBody(p.id, n, batch.text.toString().trim().ifEmpty { null }, expiry,
                    supplier.text.toString().trim().ifEmpty { null }, remark.text.toString().trim().ifEmpty { null })) { done(it, showError, R.string.wh_received) }
            }
        }
    }

    /** Bottom sheet listing the products with a search box. */
    private fun productSheet(items: List<StockItemDto>, onPick: (StockItemDto) -> Unit) {
        val ctx = requireContext()
        lateinit var sheet: android.app.Dialog
        val list = ctx.vertical()
        fun fill(q: String) {
            list.removeAllViews()
            val shown = items.filter { q.isBlank() || it.name.contains(q.trim(), true) || it.productNo.contains(q.trim(), true) }.take(100)
            if (shown.isEmpty()) list.addView(emptyRow(getString(R.string.wh_empty)))
            shown.forEach { p ->
                list.addView(ctx.horizontal {
                    padDp(16, 12)
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectable(ctx)
                    onClick { onPick(p); sheet.dismiss() }
                    addView(ctx.vertical {
                        addView(ctx.text(p.name, 15, UiColors.Title, maxLines = 2))
                        addView(ctx.text("${p.productNo} · ${getString(R.string.wh_stock)} ${p.stock}", 12, UiColors.Grey, maxLines = 1))
                    }, lp(0, WRAP, 1f))
                })
                list.addView(ctx.divider())
            }
        }
        fill("")
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            addView(ctx.text(getString(R.string.wh_product), 17, UiColors.Title, bold = true) { padDp(16, 8, 16, 4) })
            addView(searchBox(getString(R.string.wh_search), "") { fill(it) })
            addView(list)
        }
        sheet = track(ctx.bottomSheet(content))
    }

    // ---- Returns ----

    private fun returnRow(r: ReturnDto): View {
        val (fg, bg) = when (r.status) {
            "PENDING" -> pendingColors()
            "RESTOCKED" -> doneColors()
            else -> neutralColors()
        }
        return card {
            addView(titleRow(r.productName, getString(returnStatus(r.status)), fg, bg))
            addView(line(getString(R.string.wh_order_no), r.orderNo))
            addView(line(getString(R.string.wh_quantity), "%,d".format(r.quantity), bold = true))
            r.reason?.let { addView(line(getString(R.string.wh_cancel_reason), it)) }
            addView(line(getString(R.string.wh_canceled_at), time(r.createdAt)))
            r.decidedAt?.let { addView(line(getString(R.string.wh_decided_at), time(it))) }
            r.note?.let { addView(line(getString(R.string.wh_note), it)) }
            if (r.status == "PENDING" && RoleAccess.processReturns) {
                addView(actions(
                    getString(R.string.wh_restock) to {
                        reasonModal(getString(R.string.wh_restock_title), "${r.productName} ×${r.quantity}", getString(R.string.wh_restock), false) { why, showError ->
                            vm.restock(r.id, why) { done(it, showError, R.string.wh_restocked) }
                        }
                    },
                    getString(R.string.wh_discard) to {
                        reasonModal(getString(R.string.wh_discard_title), "${r.productName} ×${r.quantity}", getString(R.string.wh_discard), false) { why, showError ->
                            vm.discard(r.id, why) { done(it, showError, R.string.wh_discarded) }
                        }
                    },
                    danger = 1,
                ))
            }
        }
    }

    @StringRes
    private fun receiptStatus(s: String) = when (s) {
        "PENDING" -> R.string.wh_status_pending
        "VERIFIED" -> R.string.wh_status_verified
        else -> R.string.wh_status_rejected
    }

    @StringRes
    private fun returnStatus(s: String) = when (s) {
        "PENDING" -> R.string.wh_status_pending
        "RESTOCKED" -> R.string.wh_status_restocked
        else -> R.string.wh_status_discarded
    }
}

@HiltViewModel
class WarehouseViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: WarehouseRepository,
) : ViewModel() {
    data class State(
        val tab: WarehouseTab,
        val stockFilter: StockFilter,
        val decision: DecisionFilter,
        val query: String,
        val summary: StorageSummaryDto,
        val stock: List<StockItemDto>,
        val receipts: List<ReceiptDto>,
        val returns: List<ReturnDto>,
        val loading: Boolean,
    )

    /** The tabs this user may open. */
    val tabs: List<WarehouseTab> = WarehouseTab.entries.filter(RoleAccess::allowed)

    private val tab = saved.getStateFlow(KEY_TAB, tabs.firstOrNull()?.name ?: WarehouseTab.STOCK.name)
    private val stockFilter = saved.getStateFlow(KEY_FILTER, StockFilter.ALL.name)
    private val decision = saved.getStateFlow(KEY_DECISION, DecisionFilter.PENDING.name)
    val query: StateFlow<String> = saved.getStateFlow(KEY_QUERY, "")

    private val current: StateFlow<WarehouseTab> = tab.map { runCatching { WarehouseTab.valueOf(it) }.getOrDefault(WarehouseTab.STOCK) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, WarehouseTab.STOCK)

    val sync: StateFlow<SyncStatus> = combine(current, repo.stock.status, repo.receipts.status, repo.returns.status) { t, a, b, c ->
        when (t) { WarehouseTab.STOCK -> a; WarehouseTab.RECEIPTS -> b; WarehouseTab.RETURNS -> c }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SyncStatus(loading = true))

    private val filters = combine(current, stockFilter, decision, query) { t, f, d, q ->
        Triple(t, StockFilter.valueOf(f) to DecisionFilter.valueOf(d), q)
    }

    private val lists = combine(repo.summary.value, repo.stock.value, repo.receipts.value, repo.returns.value) { a, b, c, d -> listOf(a, b, c, d) }

    @Suppress("UNCHECKED_CAST")
    val state: StateFlow<State> = combine(filters, lists, sync) { (t, fd, q), l, st ->
        val (f, d) = fd
        val summary = l[0] as StorageSummaryDto
        val s = q.trim()
        val stock = (l[1] as List<StockItemDto>).filter {
            when (f) {
                StockFilter.ALL -> true
                StockFilter.LOW -> it.stock in 1..summary.lowThreshold
                StockFilter.OUT -> it.stock <= 0
            } && (s.isEmpty() || it.name.contains(s, true) || it.productNo.contains(s, true) || it.inventoryId.contains(s, true))
        }
        fun decided(status: String) = when (d) { DecisionFilter.PENDING -> status == "PENDING"; DecisionFilter.DONE -> status != "PENDING"; DecisionFilter.ALL -> true }
        val receipts = (l[2] as List<ReceiptDto>).filter {
            decided(it.status) && (s.isEmpty() || it.productName.contains(s, true) || it.batchNo.orEmpty().contains(s, true) || it.supplier.orEmpty().contains(s, true))
        }
        val returns = (l[3] as List<ReturnDto>).filter {
            decided(it.status) && (s.isEmpty() || it.productName.contains(s, true) || it.orderNo.contains(s, true))
        }
        State(t, f, d, q, summary, stock, receipts, returns, st.loading)
    }.stateIn(viewModelScope, SharingStarted.Eagerly,
        State(WarehouseTab.STOCK, StockFilter.ALL, DecisionFilter.PENDING, "", StorageSummaryDto(), emptyList(), emptyList(), emptyList(), true))

    init {
        repo.summary.ensure()
        repo.stock.ensure()
        repo.receipts.ensure()
        repo.returns.ensure()
    }

    fun retry() {
        repo.summary.refresh()
        when (current.value) {
            WarehouseTab.STOCK -> repo.stock.refresh()
            WarehouseTab.RECEIPTS -> repo.receipts.refresh()
            WarehouseTab.RETURNS -> repo.returns.refresh()
        }
    }

    fun allStock(): List<StockItemDto> = repo.stock.current

    fun setTab(t: WarehouseTab) { saved[KEY_TAB] = t.name; saved[KEY_QUERY] = "" }
    fun setStockFilter(f: StockFilter) { saved[KEY_FILTER] = f.name }
    fun setDecision(d: DecisionFilter) { saved[KEY_DECISION] = d.name }
    fun setQuery(q: String) { saved[KEY_QUERY] = q }

    private fun run(call: suspend () -> ApiResult<*>, done: (ApiResult<*>) -> Unit) { viewModelScope.launch { done(call()) } }

    fun setStock(id: Long, stock: Int, reason: String, done: (ApiResult<*>) -> Unit) = run({ repo.setStock(id, stock, reason) }, done)
    fun receive(body: ReceiptBody, done: (ApiResult<*>) -> Unit) = run({ repo.receive(body) }, done)
    fun verify(id: Long, done: (ApiResult<*>) -> Unit) = run({ repo.verify(id) }, done)
    fun rejectReceipt(id: Long, reason: String, done: (ApiResult<*>) -> Unit) = run({ repo.rejectReceipt(id, reason) }, done)
    fun restock(id: Long, note: String?, done: (ApiResult<*>) -> Unit) = run({ repo.restock(id, note) }, done)
    fun discard(id: Long, note: String?, done: (ApiResult<*>) -> Unit) = run({ repo.discard(id, note) }, done)

    private companion object {
        const val KEY_TAB = "tab"
        const val KEY_FILTER = "stock_filter"
        const val KEY_DECISION = "decision"
        const val KEY_QUERY = "query"
    }
}
