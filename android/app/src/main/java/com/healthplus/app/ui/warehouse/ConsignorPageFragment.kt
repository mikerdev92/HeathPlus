package com.healthplus.app.ui.warehouse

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
import com.healthplus.app.data.remote.shop.ConsignProductDto
import com.healthplus.app.data.remote.shop.ConsignRequestBody
import com.healthplus.app.data.remote.shop.ConsignRequestDto
import com.healthplus.app.data.remote.shop.ConsignorMembershipDto
import com.healthplus.app.data.warehouse.WarehouseRepository
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.brandGradient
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
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.PageFrame
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

enum class ConsignorTab(@StringRes val label: Int) { PRODUCTS(R.string.cp_tab_products), REQUESTS(R.string.cp_tab_requests), ACCOUNT(R.string.cp_tab_account) }

/**
 * Store sidebar → To my consignor page: a consignor's view of the shop they consign goods to (a shop switcher when
 * there are several). The blue card shows the commission and what the shop owes them, with **Request payment**.
 * - **My goods**: their listings with price, stock and units sold; **Stock** asks to add or withdraw units, **Price**
 *   asks for a new price.
 * - **Requests**: what they asked and the shop's decision (a pending one can be canceled).
 * - **Account**: sales (after commission), payouts and refunds.
 * Saved for offline viewing; requests need the network. A paused consignor can look but not ask.
 */
@AndroidEntryPoint
class ConsignorPageFragment : OpsPageFragment() {
    private val vm: ConsignorPageViewModel by viewModels()
    private lateinit var topBar: LinearLayout
    private lateinit var lazy: LazyList
    private var lastKey: Any? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        lastKey = null
        frame.setHeader(whiteHeader(getString(R.string.cp_title)).view)
        topBar = ctx.vertical()
        lazy = LazyList(ctx, dividers = false)
        lazy.view.clipToPadding = false
        lazy.view.setPadding(0, 0, 0, ctx.dp(24))
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(syncStatusView(vm.sync) { vm.reload() })
            addView(topBar, lp(MATCH, WRAP))
            addView(lazy.view, lp(MATCH, 0, 1f))
        })
        frame.hideNavWhileScrolling(lazy.view)
        collect(vm.state) { render(it) }
    }

    override fun onResume() {
        super.onResume()
        vm.reload()
    }

    private fun render(s: ConsignorPageViewModel.State) {
        val ctx = requireContext()
        val m = s.current
        val topKey = listOf(s.tab, m, s.shops.size)
        if (topKey != topBar.tag) {
            topBar.tag = topKey
            topBar.removeAllViews()
            if (m != null) {
                topBar.addView(accountCard(m, s.shops.size > 1))
                if (m.status != "ACTIVE") topBar.addView(note(getString(R.string.cp_paused)))
                topBar.addView(ctx.vertical { addView(View(ctx), lp(MATCH, ctx.dp(10))) })
                topBar.addView(tabsBar(ConsignorTab.entries.map { getString(it.label) }, s.tab.ordinal) { vm.setTab(ConsignorTab.entries[it]) })
                topBar.addView(ctx.divider())
            }
        }
        val rows: List<() -> View> = when {
            m == null -> emptyList()
            s.tab == ConsignorTab.PRODUCTS -> s.products.map { p -> { productRow(m, p) } }
            s.tab == ConsignorTab.REQUESTS -> s.requests.map { r -> { requestRow(m, r) } }
            else -> s.entries.map { e -> { entryRow(e) } }
        }
        val key = listOf(s.tab, m?.consignorId)
        val same = key == lastKey
        lastKey = key
        val shown = if (s.loading && rows.isEmpty()) requireContext().shimmerRows(ShimmerKind.LIST, 6) else rows
        val tail = when {
            s.loading -> emptyList()
            m == null -> listOf<() -> View>({ emptyRow(getString(R.string.cp_none)) })
            rows.isEmpty() -> listOf<() -> View>({ emptyRow(getString(if (s.tab == ConsignorTab.PRODUCTS) R.string.cp_no_goods else R.string.wh_empty)) })
            else -> emptyList()
        }
        lazy.submit(emptyList(), shown, tail, same)
    }

    /** Shop name (switcher), commission, owed balance and Request payment. */
    private fun accountCard(m: ConsignorMembershipDto, many: Boolean): View {
        val ctx = requireContext()
        return ctx.vertical {
            padDp(12, 12, 12, 0)
            addView(ctx.vertical {
                background = ctx.brandGradient()
                padDp(16, 14)
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    if (many) { background = ctx.pressable(0, 8); onClick { shopSheet() } }
                    addView(ctx.icon(R.drawable.ic_tb_building_store, UiColors.OnColor, 18))
                    addView(ctx.text(m.shopName, 16, UiColors.OnColor, bold = true, maxLines = 1), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(8) })
                    if (many) addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.OnColor, 18))
                })
                addView(ctx.text(getString(R.string.cp_commission, "%.2f".format(Locale.US, m.commissionRate)), 12, 0xCCFFFFFF.toInt()) { padDp(0, 4, 0, 0) })
                addView(ctx.horizontal {
                    gravity = Gravity.BOTTOM
                    padDp(0, 10, 0, 0)
                    addView(ctx.vertical {
                        addView(ctx.text(getString(R.string.cp_owed), 12, 0xCCFFFFFF.toInt()))
                        addView(ctx.text(money(m.balance), 24, UiColors.OnColor, bold = true, maxLines = 1))
                    }, lp(0, WRAP, 1f))
                    if (m.status == "ACTIVE") addView(ctx.text(getString(R.string.cp_request_payment), 13, UiColors.Blue, bold = true, maxLines = 1) {
                        gravity = Gravity.CENTER
                        padDp(14, 0)
                        background = ctx.pressable(UiColors.White, 18)
                        onClick { openPayment(m) }
                    }, lp(WRAP, ctx.dp(36)))
                })
            })
        }
    }

    private fun shopSheet() {
        val ctx = requireContext()
        lateinit var sheet: android.app.Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            vm.state.value.shops.forEach { m ->
                val on = m.consignorId == vm.state.value.current?.consignorId
                addView(ctx.horizontal {
                    padDp(16, 14)
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectable(ctx)
                    onClick { sheet.dismiss(); vm.select(m.consignorId) }
                    addView(ctx.text(m.shopName, 15, if (on) UiColors.Blue else UiColors.Title, bold = on, maxLines = 1), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                })
                addView(ctx.divider())
            }
        }
        sheet = track(ctx.bottomSheet(content))
    }

    private fun productRow(m: ConsignorMembershipDto, p: ConsignProductDto): View = card {
        addView(titleRow(p.name, null, 0, 0))
        addView(line(getString(R.string.wh_product_no), p.productNo))
        addView(line(getString(R.string.wh_price), money(p.price), bold = true))
        addView(line(getString(R.string.wh_stock), "%,d".format(p.stock)))
        addView(line(getString(R.string.cs_sold), "%,d".format(p.sales)))
        if (m.status == "ACTIVE") addView(actions(getString(R.string.cp_ask_stock) to { openStock(m, p) }, getString(R.string.cp_ask_price) to { openPrice(m, p) }))
    }

    private fun openStock(m: ConsignorMembershipDto, p: ConsignProductDto) {
        val ctx = requireContext()
        var withdraw = false
        val modeRow = ctx.horizontal()
        val qty = input(getString(R.string.wh_quantity_hint), type = InputType.TYPE_CLASS_NUMBER, maxLength = 7)
        val remark = input(getString(R.string.wh_note_hint), maxLength = 500, singleLine = false)
        fun refresh() {
            modeRow.removeAllViews()
            listOf(false to R.string.cp_add_units, true to R.string.cp_withdraw_units).forEach { (w, label) ->
                val on = w == withdraw
                modeRow.addView(ctx.text(getString(label), 14, if (on) UiColors.OnColor else UiColors.Body, bold = on, maxLines = 1) {
                    gravity = Gravity.CENTER
                    background = if (on) ctx.roundedDp(UiColors.Blue, 10) else ctx.pressable(UiColors.White, 10, UiColors.Border)
                    onClick { withdraw = w; refresh() }
                }, lp(0, ctx.dp(40), 1f).apply { if (!w) rightMargin = ctx.dp(8) })
            }
        }
        refresh()
        formModal(getString(R.string.cp_ask_stock), getString(R.string.cp_stock_now, p.name, p.stock), getString(R.string.cp_send), fields = {
            addView(modeRow, lp(MATCH, WRAP).apply { bottomMargin = ctx.dp(6) })
            addView(field(R.string.wh_quantity, box(qty)))
            addView(field(R.string.wh_note, box(remark)))
        }) { showError ->
            val n = qty.text.toString().toIntOrNull()
            when {
                n == null || n <= 0 -> showError(getString(R.string.wh_quantity_invalid))
                withdraw && n > p.stock -> showError(getString(R.string.cp_withdraw_too_many, p.stock))
                else -> vm.send(m.consignorId, ConsignRequestBody("INVENTORY", p.id, quantity = if (withdraw) -n else n,
                    note = remark.text.toString().trim().ifEmpty { null })) { done(it, showError, R.string.cp_sent) }
            }
        }
    }

    private fun openPrice(m: ConsignorMembershipDto, p: ConsignProductDto) {
        val price = input(getString(R.string.cp_price_hint), type = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL, maxLength = 12)
        val remark = input(getString(R.string.wh_note_hint), maxLength = 500, singleLine = false)
        formModal(getString(R.string.cp_ask_price), getString(R.string.cp_price_now, p.name, money(p.price)), getString(R.string.cp_send), fields = {
            addView(field(R.string.cs_new_price, box(price)))
            addView(field(R.string.wh_note, box(remark)))
        }) { showError ->
            val v = price.text.toString().toDoubleOrNull()
            when {
                v == null || v <= 0 -> showError(getString(R.string.cp_price_invalid))
                p.price != null && kotlin.math.abs(v - p.price) < 0.005 -> showError(getString(R.string.cp_price_same))
                else -> vm.send(m.consignorId, ConsignRequestBody("PRICE", p.id, price = v, note = remark.text.toString().trim().ifEmpty { null })) {
                    done(it, showError, R.string.cp_sent)
                }
            }
        }
    }

    private fun openPayment(m: ConsignorMembershipDto) {
        val amount = input(getString(R.string.cp_amount_hint), type = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL, maxLength = 14)
        val remark = input(getString(R.string.wh_note_hint), maxLength = 500, singleLine = false)
        formModal(getString(R.string.cp_request_payment), getString(R.string.cp_payment_detail, money(m.balance)), getString(R.string.cp_send), fields = {
            addView(field(R.string.cs_amount, box(amount)))
            addView(field(R.string.wh_note, box(remark)))
        }) { showError ->
            val v = amount.text.toString().toDoubleOrNull()
            when {
                v == null || v <= 0 -> showError(getString(R.string.cp_amount_invalid))
                v > m.balance + 0.0001 -> showError(getString(R.string.cp_amount_too_much, money(m.balance)))
                else -> vm.send(m.consignorId, ConsignRequestBody("PAYMENT", amount = v, note = remark.text.toString().trim().ifEmpty { null })) {
                    if (it is ApiResult.Failure && it.code == "PAYMENT_PENDING") showError(getString(R.string.cp_payment_pending))
                    else done(it, showError, R.string.cp_sent)
                }
            }
        }
    }

    private fun requestRow(m: ConsignorMembershipDto, r: ConsignRequestDto): View {
        val (fg, bg) = when (r.status) {
            "PENDING" -> pendingColors()
            "APPROVED" -> doneColors()
            "REJECTED" -> refusedColors()
            else -> neutralColors()
        }
        val status = getString(when (r.status) {
            "PENDING" -> R.string.wh_status_pending
            "APPROVED" -> R.string.cs_status_approved
            "REJECTED" -> R.string.wh_status_rejected
            else -> R.string.cs_status_canceled
        })
        return card {
            val what = when (r.kind) {
                "INVENTORY" -> getString(if ((r.quantity ?: 0) >= 0) R.string.cp_req_add else R.string.cp_req_withdraw, kotlin.math.abs(r.quantity ?: 0))
                "PRICE" -> getString(R.string.cp_req_price, money(r.price))
                else -> getString(R.string.cp_req_payment, money(r.amount))
            }
            addView(titleRow(r.productName ?: getString(R.string.cs_kind_payment), status, fg, bg))
            addView(line(getString(R.string.cp_request), what, bold = true))
            r.note?.let { addView(line(getString(R.string.wh_note), it)) }
            addView(line(getString(R.string.cs_requested_at), time(r.createdAt)))
            r.decidedAt?.let { addView(line(getString(R.string.wh_decided_at), time(it))) }
            r.rejectReason?.let { addView(line(getString(R.string.wh_reject_reason), it, UiColors.Price)) }
            if (r.status == "PENDING") addView(actions(getString(R.string.cp_cancel_request) to {
                formModal(getString(R.string.cp_cancel_request), what, getString(R.string.cp_cancel_request), fields = {}) { showError ->
                    vm.cancel(m.consignorId, r.id) { done(it, showError, R.string.cp_canceled) }
                }
            }, danger = 0))
        }
    }

    private fun entryRow(e: ConsignEntryDto): View {
        val (label, color) = when (e.kind) {
            "SALE" -> getString(R.string.cp_entry_sale) to UiColors.Green
            "PAYOUT" -> getString(R.string.cp_entry_payout) to UiColors.Blue
            else -> getString(R.string.cp_entry_refund) to UiColors.Grey
        }
        return card {
            addView(titleRow(e.productName ?: label, label, color, UiColors.PageGrey))
            e.orderNo?.let { addView(line(getString(R.string.wh_order_no), it)) }
            e.quantity?.let { addView(line(getString(R.string.wh_quantity), "%,d".format(it))) }
            if (e.kind == "SALE") {
                addView(line(getString(R.string.cs_sales), money(e.amount)))
                addView(line(getString(R.string.cp_commission_taken), money(-e.commission)))
            } else if (e.kind == "REFUND") addView(line(getString(R.string.cp_refunded), money(e.amount)))
            addView(line(getString(R.string.cp_to_you), money(e.payable), if (e.payable < 0) UiColors.Price else UiColors.Green, bold = true))
            addView(line(getString(R.string.cp_at), time(e.createdAt)))
        }
    }
}

@HiltViewModel
class ConsignorPageViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: WarehouseRepository,
) : ViewModel() {
    data class State(
        val tab: ConsignorTab,
        val shops: List<ConsignorMembershipDto>,
        val current: ConsignorMembershipDto?,
        val products: List<ConsignProductDto>,
        val requests: List<ConsignRequestDto>,
        val entries: List<ConsignEntryDto>,
        val loading: Boolean,
    )

    private val status = LoadStatus()
    val sync: StateFlow<SyncStatus> = status.status
    private val _state = MutableStateFlow(State(ConsignorTab.PRODUCTS, emptyList(), null, emptyList(), emptyList(), emptyList(), true))
    val state: StateFlow<State> = _state.asStateFlow()
    private var loading: kotlinx.coroutines.Job? = null

    init {
        _state.value = _state.value.copy(tab = saved.get<String>(KEY_TAB)?.let { runCatching { ConsignorTab.valueOf(it) }.getOrNull() } ?: ConsignorTab.PRODUCTS)
    }

    /** Loads the shops, then the chosen one's goods, requests and account (the saved copies offline). */
    fun reload() {
        if (loading?.isActive == true) return
        loading = viewModelScope.launch {
            status.loading()
            _state.value = _state.value.copy(loading = true)
            val shops = status.track(repo.myConsignments()) ?: _state.value.shops
            val chosen = saved.get<Long>(KEY_SHOP)
            val m = shops.firstOrNull { it.consignorId == chosen } ?: shops.firstOrNull()
            if (m == null) {
                _state.value = _state.value.copy(shops = shops, current = null, loading = false)
                return@launch
            }
            val products = repo.myProducts(m.consignorId)
            val requests = repo.myRequests(m.consignorId)
            val entries = repo.myEntries(m.consignorId)
            listOf(products, requests, entries).firstOrNull { it.failure != null }?.let { status.track(it) }
            _state.value = _state.value.copy(
                shops = shops, current = m, products = products.data.orEmpty().sortedBy { it.name }, requests = requests.data.orEmpty(),
                entries = entries.data.orEmpty(), loading = false,
            )
        }
    }

    fun select(consignorId: Long) {
        saved[KEY_SHOP] = consignorId
        loading?.cancel()
        reload()
    }

    fun setTab(t: ConsignorTab) {
        saved[KEY_TAB] = t.name
        _state.value = _state.value.copy(tab = t)
    }

    fun send(consignorId: Long, body: ConsignRequestBody, done: (ApiResult<*>) -> Unit) = write({ repo.sendRequest(consignorId, body) }, done)

    fun cancel(consignorId: Long, id: Long, done: (ApiResult<*>) -> Unit) = write({ repo.cancelRequest(consignorId, id) }, done)

    private fun write(call: suspend () -> ApiResult<*>, done: (ApiResult<*>) -> Unit) {
        viewModelScope.launch {
            val r = call()
            if (r is ApiResult.Success<*>) {
                loading?.cancel()
                reload()
                if (_state.value.tab != ConsignorTab.REQUESTS) setTab(ConsignorTab.REQUESTS)
            }
            done(r)
        }
    }

    private companion object {
        const val KEY_TAB = "tab"
        const val KEY_SHOP = "shop"
    }
}
