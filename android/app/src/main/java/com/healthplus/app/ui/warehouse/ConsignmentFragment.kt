package com.healthplus.app.ui.warehouse

import com.healthplus.app.ui.kit.mobileInput
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.annotation.StringRes
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.LoadStatus
import com.healthplus.app.data.remote.SyncStatus
import com.healthplus.app.data.remote.shop.ConsignEntryDto
import com.healthplus.app.data.remote.shop.ConsignFinanceDto
import com.healthplus.app.data.remote.shop.ConsignProductDto
import com.healthplus.app.data.remote.shop.ConsignRequestDto
import com.healthplus.app.data.remote.shop.ConsignSummaryDto
import com.healthplus.app.data.remote.shop.ConsignorBody
import com.healthplus.app.data.remote.shop.ConsignorDto
import com.healthplus.app.data.store.RoleAccess
import com.healthplus.app.data.warehouse.ConsignKind
import com.healthplus.app.data.warehouse.WarehouseRepository
import com.healthplus.app.domain.Validation
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.ShimmerKind
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.shimmerRows
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.softButton
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.PageFrame
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject

/** Consignment tabs, each shown only to roles that may use it (RoleAccess). */
enum class ConsignTab(@StringRes val label: Int) {
    CONSIGNORS(R.string.cs_tab_consignors),
    PRODUCTS(R.string.cs_tab_products),
    REQUESTS(R.string.cs_tab_requests),
    FINANCE(R.string.cs_tab_finance),
    REFUNDS(R.string.cs_tab_refunds),
}

/**
 * Sidebar → Consignment: goods consignors (app accounts, by Net ID) have the shop sell for a commission.
 * - **Consignors**: name, Net ID, commission %, products and what they are owed; add, edit, pause / resume.
 * - **Products**: which listings are a consignor's; tap one to change it.
 * - **Requests**: Inventory / Price / Payment requests from consignors; Approve applies it (payment from the shop
 *   wallet), Reject needs a reason.
 * - **Finance**: per consignor in a date range: sales, commission, refunds, paid out and owed.
 * - **Refunds**: canceled orders of consigned goods.
 */
@AndroidEntryPoint
class ConsignmentFragment : OpsPageFragment() {
    private val vm: ConsignmentViewModel by viewModels()
    override val selectedItem get() = DrawerItem.CONSIGNMENT
    private lateinit var topBar: LinearLayout
    private lateinit var lazy: LazyList
    private var lastKey: Any? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        lastKey = null
        frame.setHeader(whiteHeader(getString(R.string.menu_consignment)).view)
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

    private fun render(s: ConsignmentViewModel.State) {
        val ctx = requireContext()
        val tabs = vm.tabs
        if (tabs.isEmpty()) return
        val topKey = listOf(s.tab, s.kind, s.decision, s.summary, s.from, s.to, s.consignorFilter, s.consignors.map { it.id to it.name })
        if (topKey != topBar.tag) {
            topBar.tag = topKey
            topBar.removeAllViews()
            topBar.addView(tabsBar(tabs.map { t ->
                val n = if (t == ConsignTab.REQUESTS) s.summary.pendingInventory + s.summary.pendingPrice + s.summary.pendingPayment else 0
                getString(t.label) + if (n > 0) " ($n)" else ""
            }, tabs.indexOf(s.tab)) { vm.setTab(tabs[it]) })
            topBar.addView(ctx.divider())
            when (s.tab) {
                ConsignTab.CONSIGNORS -> {
                    topBar.addView(figures(
                        Triple(getString(R.string.cs_consignors), s.summary.consignors.toString(), UiColors.Title),
                        Triple(getString(R.string.cs_products), s.summary.products.toString(), UiColors.Title),
                        Triple(getString(R.string.cs_owed), money(s.summary.owed), UiColors.Price),
                    ))
                    topBar.addView(ctx.softButton(getString(R.string.cs_add), heightDp = 40, sizeSp = 14) { openConsignor(null) },
                        lp(MATCH, ctx.dp(40)).apply { leftMargin = ctx.dp(12); rightMargin = ctx.dp(12); topMargin = ctx.dp(8) })
                }
                ConsignTab.PRODUCTS -> {
                    val options = listOf(getString(R.string.wh_filter_all), getString(R.string.cs_own)) + s.consignors.map { it.name }
                    val ids = listOf<Long?>(null, 0L) + s.consignors.map { it.id }
                    topBar.addView(chipRow(options, ids.indexOf(s.consignorFilter).coerceAtLeast(0)) { vm.setConsignorFilter(ids[it]) })
                }
                ConsignTab.REQUESTS -> {
                    val kinds = vm.kinds
                    topBar.addView(chipRow(kinds.map { k ->
                        val n = when (k) { ConsignKind.INVENTORY -> s.summary.pendingInventory; ConsignKind.PRICE -> s.summary.pendingPrice; ConsignKind.PAYMENT -> s.summary.pendingPayment }
                        getString(kindLabel(k)) + if (n > 0) " ($n)" else ""
                    }, kinds.indexOf(s.kind)) { vm.setKind(kinds[it]) })
                    topBar.addView(chipRow(DecisionFilter.entries.map { getString(it.label) }, s.decision.ordinal) { vm.setDecision(DecisionFilter.entries[it]) })
                }
                ConsignTab.FINANCE -> topBar.addView(rangeBar(s.from, s.to))
                ConsignTab.REFUNDS -> Unit
            }
            if (s.tab != ConsignTab.FINANCE) topBar.addView(searchBox(getString(R.string.cs_search), vm.query.value) { vm.setQuery(it) })
        }
        val rows: List<() -> View> = when (s.tab) {
            ConsignTab.CONSIGNORS -> s.consignorsShown.map { c -> { consignorRow(c) } }
            ConsignTab.PRODUCTS -> s.products.map { p -> { productRow(p) } }
            ConsignTab.REQUESTS -> s.requests.map { r -> { requestRow(r) } }
            ConsignTab.FINANCE -> financeRows(s.finance)
            ConsignTab.REFUNDS -> s.refunds.map { e -> { refundRow(e) } }
        }
        val key = listOf(s.tab, s.kind, s.decision, s.query, s.consignorFilter, s.from, s.to)
        val same = key == lastKey
        lastKey = key
        val shown = if (s.loading && rows.isEmpty()) ctx.shimmerRows(ShimmerKind.LIST, 8) else rows
        val tail = if (rows.isEmpty() && !s.loading) listOf<() -> View>({ emptyRow(getString(R.string.wh_empty)) }) else emptyList()
        lazy.submit(emptyList(), shown, tail, same)
    }

    // ---- Consignors ----

    private fun consignorRow(c: ConsignorDto): View {
        val active = c.status == "ACTIVE"
        val (fg, bg) = if (active) doneColors() else neutralColors()
        return card(onTap = { openConsignor(c) }) {
            addView(titleRow(c.name, getString(if (active) R.string.cs_active else R.string.cs_paused), fg, bg))
            addView(line(getString(R.string.cs_net_id), c.username))
            c.phone?.let { addView(line(getString(R.string.cs_phone), it)) }
            addView(line(getString(R.string.cs_commission), "%.2f%%".format(Locale.US, c.commissionRate)))
            addView(line(getString(R.string.cs_products), c.products.toString()))
            addView(line(getString(R.string.cs_owed), money(c.balance), if (c.balance > 0) UiColors.Price else UiColors.Title, bold = true))
        }
    }

    private fun openConsignor(c: ConsignorDto?) {
        val netId = input(getString(R.string.cs_net_id_hint), c?.username.orEmpty(), maxLength = 32)
        val name = input(getString(R.string.cs_name_hint), c?.name.orEmpty(), maxLength = 100)
        val phone = input(getString(R.string.mg_emp_phone_hint), c?.phone.orEmpty(), InputType.TYPE_CLASS_PHONE, 11).mobileInput()
        val rate = input("0–100", c?.commissionRate?.let { "%.2f".format(Locale.US, it).trimEnd('0').trimEnd('.') }.orEmpty(),
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL, 6)
        val remark = input(getString(R.string.wh_note_hint), c?.note.orEmpty(), maxLength = 500, singleLine = false)
        formModal(getString(if (c == null) R.string.cs_add else R.string.cs_edit), c?.let { "${it.name} · ${it.username}" }, getString(R.string.save), fields = {
            if (c == null) addView(field(R.string.cs_net_id, box(netId)))
            addView(field(R.string.cs_name, box(name)))
            addView(field(R.string.cs_phone, box(phone)))
            addView(field(R.string.cs_commission, box(rate)))
            addView(field(R.string.wh_note, box(remark)))
            if (c != null) {
                val active = c.status == "ACTIVE"
                addView(requireContext().text(getString(if (active) R.string.cs_pause else R.string.cs_resume), 14,
                    if (active) UiColors.Price else UiColors.Blue, bold = true) {
                    gravity = Gravity.CENTER
                    padDp(0, 12)
                    background = selectable(requireContext())
                    onClick { vm.setStatus(c.id, !active) { done(it, null, if (active) R.string.cs_paused_done else R.string.cs_resumed_done) } }
                }, lp(MATCH, WRAP))
            }
        }) { showError ->
            val id = netId.text.toString().trim()
            val digits = phone.text.toString().filter { it.isDigit() }
            val r = rate.text.toString().toDoubleOrNull()
            when {
                c == null && !Validation.NET_ID.matches(id) -> showError(getString(R.string.mg_emp_user_id_format))
                digits.isNotEmpty() && !Validation.MOBILE.matches(digits) -> showError(getString(R.string.mg_emp_phone_format))
                r == null || r < 0 || r > 100 -> showError(getString(R.string.cs_commission_invalid))
                else -> vm.saveConsignor(c?.id, ConsignorBody(c?.username ?: id, name.text.toString().trim().ifEmpty { null }, digits.ifEmpty { null }, r,
                    remark.text.toString().trim().ifEmpty { null })) { result ->
                    if (result is ApiResult.Failure && result.code == "CONSIGNOR_EXISTS") showError(getString(R.string.cs_exists))
                    else done(result, showError, R.string.cs_saved)
                }
            }
        }
    }

    // ---- Products ----

    private fun productRow(p: ConsignProductDto): View = card(onTap = { assignSheet(p) }) {
        addView(titleRow(p.name, p.consignorName ?: getString(R.string.cs_own), if (p.consignorId != null) UiColors.Blue else UiColors.Grey,
            if (p.consignorId != null) UiColors.SoftBlue else UiColors.PageGrey))
        addView(line(getString(R.string.wh_product_no), p.productNo))
        addView(line(getString(R.string.wh_price), money(p.price)))
        addView(line(getString(R.string.wh_stock), "%,d".format(p.stock)))
        addView(line(getString(R.string.cs_sold), "%,d".format(p.sales)))
    }

    private fun assignSheet(p: ConsignProductDto) {
        val ctx = requireContext()
        lateinit var sheet: android.app.Dialog
        val choices = listOf<Pair<Long?, String>>(null to getString(R.string.cs_own)) +
            vm.state.value.consignors.filter { it.status == "ACTIVE" || it.id == p.consignorId }.map { it.id to "${it.name} · ${"%.2f".format(Locale.US, it.commissionRate)}%" }
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            addView(ctx.text(getString(R.string.cs_assign_title), 17, UiColors.Title, bold = true) { padDp(16, 8, 16, 2) })
            addView(ctx.text(p.name, 13, UiColors.Grey, maxLines = 2) { padDp(16, 0, 16, 8) })
            choices.forEach { (id, label) ->
                addView(ctx.divider())
                val on = id == p.consignorId
                addView(ctx.horizontal {
                    padDp(16, 14)
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectable(ctx)
                    onClick {
                        sheet.dismiss()
                        if (!on) vm.assign(p.id, id) { done(it, null, R.string.cs_assigned) }
                    }
                    addView(ctx.text(label, 15, if (on) UiColors.Blue else UiColors.Title, bold = on, maxLines = 1), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                })
            }
            if (choices.size == 1) addView(ctx.text(getString(R.string.cs_no_consignors), 13, UiColors.Grey) { padDp(16, 10) })
        }
        sheet = track(ctx.bottomSheet(content))
    }

    // ---- Requests ----

    private fun requestRow(r: ConsignRequestDto): View {
        val (fg, bg) = when (r.status) {
            "PENDING" -> pendingColors()
            "APPROVED" -> doneColors()
            "REJECTED" -> refusedColors()
            else -> neutralColors()
        }
        val kind = ConsignKind.entries.firstOrNull { it.name == r.kind } ?: ConsignKind.INVENTORY
        return card {
            addView(titleRow(r.productName ?: getString(R.string.cs_kind_payment), getString(requestStatus(r.status)), fg, bg))
            addView(line(getString(R.string.cs_consignor), r.consignorName ?: "-", UiColors.Blue))
            when (kind) {
                ConsignKind.INVENTORY -> {
                    val q = r.quantity ?: 0
                    addView(line(getString(if (q >= 0) R.string.cs_add_units else R.string.cs_withdraw_units), "%,d".format(kotlin.math.abs(q)), bold = true))
                    r.currentStock?.let { addView(line(getString(R.string.cs_stock_now), "%,d".format(it))) }
                }
                ConsignKind.PRICE -> {
                    addView(line(getString(R.string.cs_new_price), money(r.price), bold = true))
                    addView(line(getString(R.string.cs_price_now), money(r.currentPrice)))
                }
                ConsignKind.PAYMENT -> addView(line(getString(R.string.cs_amount), money(r.amount), UiColors.Price, bold = true))
            }
            r.note?.let { addView(line(getString(R.string.wh_note), it)) }
            addView(line(getString(R.string.cs_requested_at), time(r.createdAt)))
            r.decidedAt?.let { addView(line(getString(R.string.wh_decided_at), time(it))) }
            r.rejectReason?.let { addView(line(getString(R.string.wh_reject_reason), it, UiColors.Price)) }
            if (r.status == "PENDING" && RoleAccess.allowed(kind)) {
                addView(actions(
                    getString(R.string.cs_approve) to {
                        val detail = when (kind) {
                            ConsignKind.PAYMENT -> getString(R.string.cs_approve_payment, money(r.amount), r.consignorName.orEmpty())
                            else -> getString(R.string.cs_approve_detail)
                        }
                        formModal(getString(R.string.cs_approve), detail, getString(R.string.cs_approve), fields = {}) { showError ->
                            vm.approve(kind, r.id) { done(it, showError, R.string.cs_approved) }
                        }
                    },
                    getString(R.string.wh_reject) to {
                        reasonModal(getString(R.string.cs_reject_title), r.consignorName, getString(R.string.wh_reject), true) { why, showError ->
                            vm.reject(kind, r.id, why!!) { done(it, showError, R.string.wh_rejected) }
                        }
                    },
                    danger = 1,
                ))
            }
        }
    }

    // ---- Finance ----

    private fun rangeBar(from: String, to: String): View {
        val ctx = requireContext()
        fun dateBox(value: String, onTap: () -> Unit) = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ctx.dp(40)
            padDp(10, 0)
            background = ctx.pressable(UiColors.White, 12, UiColors.Border)
            onClick(onTap)
            addView(ctx.icon(R.drawable.ic_tb_calendar, UiColors.Grey, 16), lp(ctx.dp(16), ctx.dp(16)).apply { rightMargin = ctx.dp(6) })
            addView(ctx.text(value, 14, UiColors.Title, maxLines = 1), lp(0, WRAP, 1f))
        }
        return ctx.horizontal {
            setBackgroundColor(UiColors.White)
            gravity = Gravity.CENTER_VERTICAL
            padDp(12, 10)
            addView(dateBox(from) { pickDate(from, future = false) { vm.setRange(it, null) } }, lp(0, WRAP, 1f))
            addView(ctx.text("~", 14, UiColors.Grey) { padDp(6, 0) })
            addView(dateBox(to) { pickDate(to, future = false) { vm.setRange(null, it) } }, lp(0, WRAP, 1f))
        }
    }

    private fun financeRows(f: ConsignFinanceDto?): List<() -> View> {
        if (f == null) return emptyList()
        val head: () -> View = {
            figures(
                Triple(getString(R.string.cs_sales), money(f.salesAmount), UiColors.Title),
                Triple(getString(R.string.cs_commission_earned), money(f.commission), UiColors.Green),
                Triple(getString(R.string.cs_owed), money(f.owed), UiColors.Price),
            )
        }
        return listOf(head) + f.rows.map { r ->
            {
                card {
                    addView(titleRow(r.name, "%.2f%%".format(Locale.US, r.commissionRate), UiColors.Blue, UiColors.SoftBlue))
                    addView(line(getString(R.string.cs_sales_count, r.sales), money(r.salesAmount)))
                    addView(line(getString(R.string.cs_commission_earned), money(r.commission), UiColors.Green))
                    addView(line(getString(R.string.cs_refund_count, r.refunds), money(r.refundAmount)))
                    addView(line(getString(R.string.cs_paid_out), money(r.paidOut)))
                    addView(line(getString(R.string.cs_owed_now), money(r.balance), if (r.balance > 0) UiColors.Price else UiColors.Title, bold = true))
                }
            }
        }
    }

    // ---- Refunds ----

    private fun refundRow(e: ConsignEntryDto): View = card {
        addView(titleRow(e.productName ?: "-", money(e.amount), UiColors.Price, UiColors.SoftRed))
        addView(line(getString(R.string.cs_consignor), e.consignorName ?: "-", UiColors.Blue))
        addView(line(getString(R.string.wh_order_no), e.orderNo ?: "-"))
        e.quantity?.let { addView(line(getString(R.string.wh_quantity), "%,d".format(it))) }
        addView(line(getString(R.string.wh_canceled_at), time(e.createdAt)))
    }

    @StringRes
    private fun kindLabel(k: ConsignKind) = when (k) {
        ConsignKind.INVENTORY -> R.string.cs_kind_inventory
        ConsignKind.PRICE -> R.string.cs_kind_price
        ConsignKind.PAYMENT -> R.string.cs_kind_payment
    }

    @StringRes
    private fun requestStatus(s: String) = when (s) {
        "PENDING" -> R.string.wh_status_pending
        "APPROVED" -> R.string.cs_status_approved
        "REJECTED" -> R.string.wh_status_rejected
        else -> R.string.cs_status_canceled
    }
}

@HiltViewModel
class ConsignmentViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: WarehouseRepository,
) : ViewModel() {
    data class State(
        val tab: ConsignTab,
        val kind: ConsignKind,
        val decision: DecisionFilter,
        val query: String,
        val consignorFilter: Long?,
        val from: String,
        val to: String,
        val summary: ConsignSummaryDto,
        val consignors: List<ConsignorDto>,
        val consignorsShown: List<ConsignorDto>,
        val products: List<ConsignProductDto>,
        val requests: List<ConsignRequestDto>,
        val finance: ConsignFinanceDto?,
        val refunds: List<ConsignEntryDto>,
        val loading: Boolean,
    )

    val tabs: List<ConsignTab> = ConsignTab.entries.filter(RoleAccess::allowed)
    val kinds: List<ConsignKind> = ConsignKind.entries.filter(RoleAccess::allowed)

    private val tab = saved.getStateFlow(KEY_TAB, tabs.firstOrNull()?.name ?: ConsignTab.CONSIGNORS.name)
        .map { runCatching { ConsignTab.valueOf(it) }.getOrDefault(ConsignTab.CONSIGNORS) }
    private val kind = saved.getStateFlow(KEY_KIND, kinds.firstOrNull()?.name ?: ConsignKind.INVENTORY.name)
        .map { runCatching { ConsignKind.valueOf(it) }.getOrDefault(ConsignKind.INVENTORY) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, kinds.firstOrNull() ?: ConsignKind.INVENTORY)
    private val decision = saved.getStateFlow(KEY_DECISION, DecisionFilter.PENDING.name).map { DecisionFilter.valueOf(it) }
    val query: StateFlow<String> = saved.getStateFlow(KEY_QUERY, "")
    private val consignorFilter = saved.getStateFlow(KEY_CONSIGNOR, -1L).map { it.takeIf { v -> v >= 0 } }
    private val from = saved.getStateFlow(KEY_FROM, monthStart())
    private val to = saved.getStateFlow(KEY_TO, today())

    private val financeStatus = LoadStatus()
    private val _finance = MutableStateFlow<ConsignFinanceDto?>(null)
    private val financeTick = MutableStateFlow(0)

    private val currentTab = tab.stateIn(viewModelScope, SharingStarted.Eagerly, tabs.firstOrNull() ?: ConsignTab.CONSIGNORS)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val requestList = kind.flatMapLatest { repo.requests.getValue(it).value }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val sync: StateFlow<SyncStatus> = combine(currentTab, kind) { t, k -> t to k }.flatMapLatest { (t, k) ->
        when (t) {
            ConsignTab.CONSIGNORS -> repo.consignors.status
            ConsignTab.PRODUCTS -> repo.consignProducts.status
            ConsignTab.REQUESTS -> repo.requests.getValue(k).status
            ConsignTab.FINANCE -> financeStatus.status
            ConsignTab.REFUNDS -> repo.refunds.status
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SyncStatus(loading = true))

    private data class Filters(val tab: ConsignTab, val kind: ConsignKind, val decision: DecisionFilter, val query: String, val consignor: Long?, val from: String, val to: String)

    private val filters = combine(
        combine(currentTab, kind, decision) { a, b, c -> Triple(a, b, c) },
        combine(query, consignorFilter) { a, b -> a to b },
        combine(from, to) { a, b -> a to b },
    ) { (t, k, d), (q, c), (f, e) -> Filters(t, k, d, q, c, f, e) }

    private val data = combine(
        combine(repo.consignSummary.value, repo.consignors.value) { a, b -> a to b },
        combine(repo.consignProducts.value, requestList) { a, b -> a to b },
        combine(_finance, repo.refunds.value) { a, b -> a to b },
    ) { a, b, c -> Triple(a, b, c) }

    val state: StateFlow<State> = combine(filters, data, sync) { f, (sc, pr, fr), st ->
        val (summary, consignors) = sc
        val (products, requests) = pr
        val (finance, refunds) = fr
        val s = f.query.trim()
        State(
            f.tab, f.kind, f.decision, f.query, f.consignor, f.from, f.to, summary, consignors,
            consignors.filter { s.isEmpty() || it.name.contains(s, true) || it.username.contains(s, true) || it.phone.orEmpty().contains(s) },
            products.filter {
                (f.consignor == null || (f.consignor == 0L && it.consignorId == null) || it.consignorId == f.consignor) &&
                    (s.isEmpty() || it.name.contains(s, true) || it.productNo.contains(s, true))
            },
            requests.filter {
                when (f.decision) { DecisionFilter.PENDING -> it.status == "PENDING"; DecisionFilter.DONE -> it.status != "PENDING"; DecisionFilter.ALL -> true } &&
                    (s.isEmpty() || it.productName.orEmpty().contains(s, true) || it.consignorName.orEmpty().contains(s, true))
            },
            finance,
            refunds.filter { s.isEmpty() || it.productName.orEmpty().contains(s, true) || it.orderNo.orEmpty().contains(s, true) || it.consignorName.orEmpty().contains(s, true) },
            st.loading,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, State(
        ConsignTab.CONSIGNORS, ConsignKind.INVENTORY, DecisionFilter.PENDING, "", null, monthStart(), today(), ConsignSummaryDto(),
        emptyList(), emptyList(), emptyList(), emptyList(), null, emptyList(), true,
    ))

    init {
        repo.consignSummary.ensure()
        repo.consignors.ensure()
        if (ConsignTab.PRODUCTS in tabs) repo.consignProducts.ensure()
        kinds.forEach { repo.requests.getValue(it).ensure() }
        if (ConsignTab.REFUNDS in tabs) repo.refunds.ensure()
        if (ConsignTab.FINANCE in tabs) viewModelScope.launch {
            combine(from, to, financeTick) { a, b, _ -> a to b }.collect { (a, b) ->
                financeStatus.loading()
                _finance.value = financeStatus.track(repo.finance(a, b)) ?: _finance.value
            }
        }
    }

    fun retry() {
        repo.consignSummary.refresh()
        when (currentTab.value) {
            ConsignTab.CONSIGNORS -> repo.consignors.refresh()
            ConsignTab.PRODUCTS -> repo.consignProducts.refresh()
            ConsignTab.REQUESTS -> repo.requests.getValue(kind.value).refresh()
            ConsignTab.FINANCE -> financeTick.value++
            ConsignTab.REFUNDS -> repo.refunds.refresh()
        }
    }

    fun setTab(t: ConsignTab) { saved[KEY_TAB] = t.name; saved[KEY_QUERY] = "" }
    fun setKind(k: ConsignKind) { saved[KEY_KIND] = k.name }
    fun setDecision(d: DecisionFilter) { saved[KEY_DECISION] = d.name }
    fun setQuery(q: String) { saved[KEY_QUERY] = q }
    fun setConsignorFilter(id: Long?) { saved[KEY_CONSIGNOR] = id ?: -1L }

    /** A start after the end moves the end too (and the other way round). */
    fun setRange(f: String?, t: String?) {
        f?.let { saved[KEY_FROM] = it; if ((saved.get<String>(KEY_TO) ?: today()) < it) saved[KEY_TO] = it }
        t?.let { saved[KEY_TO] = it; if ((saved.get<String>(KEY_FROM) ?: monthStart()) > it) saved[KEY_FROM] = it }
    }

    private fun run(call: suspend () -> ApiResult<*>, done: (ApiResult<*>) -> Unit) {
        viewModelScope.launch {
            val r = call()
            if (r is ApiResult.Success<*>) financeTick.value++
            done(r)
        }
    }

    fun saveConsignor(id: Long?, body: ConsignorBody, done: (ApiResult<*>) -> Unit) = run({ repo.saveConsignor(id, body) }, done)
    fun setStatus(id: Long, active: Boolean, done: (ApiResult<*>) -> Unit) = run({ repo.setConsignorStatus(id, active) }, done)
    fun assign(productId: Long, consignorId: Long?, done: (ApiResult<*>) -> Unit) = run({ repo.assign(productId, consignorId) }, done)
    fun approve(kind: ConsignKind, id: Long, done: (ApiResult<*>) -> Unit) = run({ repo.approve(kind, id) }, done)
    fun reject(kind: ConsignKind, id: Long, reason: String, done: (ApiResult<*>) -> Unit) = run({ repo.reject(kind, id, reason) }, done)

    private companion object {
        const val KEY_TAB = "tab"
        const val KEY_KIND = "kind"
        const val KEY_DECISION = "decision"
        const val KEY_QUERY = "query"
        const val KEY_CONSIGNOR = "consignor"
        const val KEY_FROM = "from"
        const val KEY_TO = "to"

        fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)
        fun monthStart(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1) }.time)
    }
}
