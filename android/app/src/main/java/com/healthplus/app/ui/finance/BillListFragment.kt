package com.healthplus.app.ui.finance

import android.app.Dialog
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.annotation.StringRes
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.healthplus.app.R
import com.healthplus.app.data.finance.FinanceRepository
import com.healthplus.app.domain.Bill
import com.healthplus.app.domain.BillKind
import com.healthplus.app.domain.BillPayMethod
import com.healthplus.app.domain.BillStatus
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.outlineButton
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.FinanceMenuItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import androidx.lifecycle.viewModelScope
import com.healthplus.app.core.ApiResult
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.ui.kit.toastResult
import java.util.Locale
import javax.inject.Inject
import com.healthplus.app.ui.kit.tone

/** Financial → Bill list. Tabs: Waiting payment, Waiting confirm, Completed; one card per bill. */
@AndroidEntryPoint
class BillListFragment : MainPageFragment() {
    private val vm: BillListViewModel by viewModels()
    override val selectedItem get() = DrawerItem.FINANCE
    private lateinit var tabsBox: LinearLayout
    private lateinit var lazy: LazyList
    private var lastKey: Any? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        lastKey = null
        frame.setHeader(whiteHeader(getString(FinanceMenuItem.BILLS.label)).view)
        tabsBox = ctx.horizontal { setBackgroundColor(UiColors.White) }
        lazy = LazyList(ctx, dividers = false)
        lazy.view.clipToPadding = false
        lazy.view.setPadding(ctx.dp(12), 0, ctx.dp(12), ctx.dp(24))
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(syncStatusView(vm.sync) { vm.retry() })
            addView(tabsBox)
            addView(ctx.divider())
            addView(lazy.view, lp(MATCH, 0, 1f))
        })
        frame.hideNavWhileScrolling(lazy.view)
        collect(vm.state) { render(it) }
        vm.payNumber?.let { openPayment(it) }
    }

    /**
     * Payment modal: title, Bill No., bill content, send date and time, bill price, payment method. An unpaid bill
     * picks the method (bottom sheet) and has Cancel / Pay; a paid one shows its method and Close.
     */
    private fun openPayment(number: String) {
        val ctx = requireContext()
        val b = vm.bill(number) ?: return
        vm.payNumber = number
        val unpaid = b.status == BillStatus.WAITING_PAYMENT
        fun row(@StringRes label: Int, value: View) = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(0, 10)
            addView(ctx.text(getString(label), 14, UiColors.Grey), lp(ctx.dp(110), WRAP))
            addView(value, lp(0, WRAP, 1f))
        }
        fun value(v: String, color: Int = UiColors.Title, bold: Boolean = false, size: Int = 14) =
            ctx.text(v, size, color, bold = bold, maxLines = 2) { gravity = Gravity.END }
        val method = ctx.text("", 14, UiColors.Title, maxLines = 1)
        val error = ctx.text("", 13, UiColors.Price) { visibility = View.GONE; padDp(0, 8, 0, 0) }
        fun refresh() {
            val m = vm.payMethod
            method.text = m?.let { getString(it.label()) } ?: getString(R.string.pay_method_hint)
            method.setTextColor(if (m == null) UiColors.Placeholder else UiColors.Title)
        }
        refresh()
        val footer = if (unpaid) ctx.footerButtons(getString(R.string.cancel), getString(R.string.pay_pay), onCancel = { closeModals() }) {
            val m = vm.payMethod
            if (m == null) {
                error.text = getString(R.string.pay_err_method)
                error.visibility = View.VISIBLE
                return@footerButtons
            }
            vm.pay(number, m) { r -> context?.toastResult(r, R.string.pay_sent) }
            closeModals()
        }.first else ctx.horizontal {
            padDp(12, 8)
            addView(ctx.outlineButton(getString(R.string.close), onClick = { closeModals() }), lp(0, ctx.dp(40), 1f))
        }
        val content = ctx.vScroll(ctx.vertical {
            padDp(16, 18, 16, 8)
            addView(ctx.text(getString(R.string.pay_title), 18, UiColors.Title, bold = true) { gravity = Gravity.CENTER })
            addView(row(R.string.bill_number, value(b.number, bold = true)), lp().apply { topMargin = ctx.dp(8) })
            addView(ctx.divider())
            addView(row(R.string.bill_content, value(getString(b.kind.label()))))
            addView(ctx.divider())
            addView(row(R.string.pay_sent_at, value(b.issuedAt + " " + b.sentTime)))
            addView(ctx.divider())
            addView(row(R.string.pay_price, value(yuan(b.amount), UiColors.Price, bold = true, size = 17)))
            addView(ctx.divider())
            if (unpaid) {
                addView(ctx.text(getString(R.string.pay_method), 14, UiColors.Grey) { padDp(0, 10, 0, 6) })
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = ctx.dp(44)
                    padDp(10, 0)
                    background = ctx.roundedDp(UiColors.White, 12, UiColors.Border)
                    onClick {
                        val list = BillPayMethod.entries
                        methodSheet(list.indexOf(vm.payMethod)) { vm.payMethod = list[it]; refresh(); error.visibility = View.GONE }
                    }
                    addView(method, lp(0, WRAP, 1f))
                    addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 18), lp(ctx.dp(18), ctx.dp(18)))
                })
                addView(error)
            } else {
                addView(row(R.string.pay_method, value(b.payMethod?.let { getString(it.label()) } ?: "-")))
            }
            addView(footer, lp().apply { topMargin = ctx.dp(12); leftMargin = -ctx.dp(12); rightMargin = -ctx.dp(12) })
        })
        showModal(content, dismissOnBackdrop = !unpaid) { vm.closePayment() }
    }

    private fun methodSheet(selected: Int, onPick: (Int) -> Unit) {
        val ctx = requireContext()
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            addView(ctx.text(getString(R.string.pay_method), 17, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            BillPayMethod.entries.forEachIndexed { i, m ->
                addView(ctx.divider())
                val on = i == selected
                addView(ctx.horizontal {
                    padDp(16, 14)
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectable(ctx)
                    onClick { onPick(i); sheet.dismiss() }
                    addView(ctx.text(getString(m.label()), 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                })
            }
        }
        sheet = track(ctx.bottomSheet(content))
    }

    private fun BillPayMethod.label(): Int = when (this) {
        BillPayMethod.SHOP_WALLET -> R.string.pay_wallet
        BillPayMethod.ALIPAY -> R.string.dep_alipay
        BillPayMethod.WECHAT_PAY -> R.string.dep_wechat
        BillPayMethod.BANK_TRANSFER -> R.string.dep_bank
    }

    private fun render(s: BillListViewModel.State) {
        val ctx = requireContext()
        tabsBox.removeAllViews()
        BillStatus.entries.forEach { st ->
            val on = st == s.tab
            tabsBox.addView(ctx.vertical {
                background = selectable(ctx)
                onClick { vm.setTab(st) }
                addView(ctx.text(getString(st.label()) + " (${s.counts[st] ?: 0})", 13, if (on) UiColors.Blue else UiColors.Title,
                    bold = on, maxLines = 2) {
                    gravity = Gravity.CENTER
                    padDp(4, 12)
                }, lp(MATCH, WRAP))
                addView(View(ctx).apply { setBackgroundColor(if (on) UiColors.Blue else 0) }, lp(MATCH, ctx.dp(2)))
            }, lp(0, WRAP, 1f))
        }
        // Same tab and same bills (e.g. after paying one the list changes): keep the scroll position only when unchanged.
        val key = s.tab to s.bills
        val same = key == lastKey
        lastKey = key
        val head = listOf<() -> View>({
            ctx.text(getString(R.string.bill_total, yuan(s.bills.sumOf { it.amount })), 13, UiColors.Grey) { padDp(4, 10, 4, 0) }
        })
        val tail = if (s.bills.isEmpty()) listOf<() -> View>({
            ctx.text(getString(R.string.bill_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) }
        }) else emptyList()
        lazy.submit(head, s.bills.map { b -> { billRow(b) } }, tail, same)
    }

    /** Bill No., content, amount, send date, payment date, confirm date; the status badge at the top right. */
    private fun billRow(b: Bill): View {
        val ctx = requireContext()
        fun line(@StringRes label: Int, value: String, color: Int = UiColors.Title, bold: Boolean = false) = ctx.horizontal {
            padDp(0, 3)
            addView(ctx.text(getString(label), 13, UiColors.Grey), lp(0, WRAP, 1f))
            addView(ctx.text(value, 14, color, bold = bold, maxLines = 1))
        }
        val (fg, bg) = when (b.status) {
            BillStatus.WAITING_PAYMENT -> UiColors.Price to tone(0xFFFDECEC.toInt())
            BillStatus.WAITING_CONFIRM -> UiColors.Amber to tone(0xFFFFF4E0.toInt())
            BillStatus.COMPLETED -> tone(0xFF1E8E3E.toInt()) to tone(0xFFE6F4EA.toInt())
        }
        return ctx.frame { padDp(0, 10, 0, 0) }.apply {
            addView(ctx.vertical {
                background = ctx.pressable(UiColors.White, 14)
                padDp(14, 12)
                onClick { openPayment(b.number) }
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ctx.vertical {
                        addView(ctx.text(getString(R.string.bill_number), 12, UiColors.Grey, maxLines = 1))
                        addView(ctx.text(b.number, 15, UiColors.Title, bold = true, maxLines = 1))
                    }, lp(0, WRAP, 1f))
                    addView(ctx.text(getString(b.status.label()), 12, fg, bold = true, maxLines = 1) {
                        background = ctx.roundedDp(bg, 4)
                        padDp(8, 3)
                    })
                })
                addView(ctx.divider(verticalMarginDp = 8))
                addView(line(R.string.bill_content, getString(b.kind.label())))
                addView(line(R.string.bill_amount, yuan(b.amount), UiColors.Price, bold = true))
                addView(line(R.string.bill_sent, b.issuedAt))
                addView(line(R.string.bill_paid, b.paidAt ?: "-", if (b.paidAt == null) UiColors.Grey else UiColors.Title))
                addView(line(R.string.bill_confirmed, b.confirmedAt ?: "-", if (b.confirmedAt == null) UiColors.Grey else UiColors.Title))
            }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun yuan(v: Double) = "¥" + "%,.2f".format(Locale.US, v)

    private fun BillStatus.label(): Int = when (this) {
        BillStatus.WAITING_PAYMENT -> R.string.bill_waiting_payment
        BillStatus.WAITING_CONFIRM -> R.string.bill_waiting_confirm
        BillStatus.COMPLETED -> R.string.bill_completed
    }

    private fun BillKind.label(): Int = when (this) {
        BillKind.NOTICE_NEWS -> R.string.bill_kind_news
        BillKind.IMAGE_AD -> R.string.bill_kind_image
        BillKind.LOWEST_SERVICE -> R.string.bill_kind_lowest
        BillKind.COMMISSION -> R.string.bill_kind_commission
        BillKind.DELIVERY -> R.string.bill_kind_delivery
    }
}

@HiltViewModel
class BillListViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: FinanceRepository,
) : ViewModel() {
    data class State(val tab: BillStatus, val bills: List<Bill>, val counts: Map<BillStatus, Int>)

    private val tab = MutableStateFlow(
        saved.get<String>(KEY_TAB)?.let { runCatching { BillStatus.valueOf(it) }.getOrNull() } ?: BillStatus.WAITING_PAYMENT)

    val state: StateFlow<State> = combine(tab, repo.billSync.value) { t, all ->
        State(t, all.filter { it.status == t }, BillStatus.entries.associateWith { st -> all.count { it.status == st } })
    }.stateIn(viewModelScope, SharingStarted.Eagerly, State(tab.value, emptyList(), emptyMap()))

    val sync = repo.billSync.status

    init { repo.billSync.ensure() }

    fun retry() { repo.billSync.refresh() }

    fun setTab(t: BillStatus) {
        saved[KEY_TAB] = t.name
        tab.value = t
    }

    fun bill(number: String): Bill? = repo.bill(number)

    // Payment modal (kept in the saved state so it survives a rotation).
    var payNumber: String?
        get() = saved[KEY_PAY]
        set(v) { saved[KEY_PAY] = v }
    var payMethod: BillPayMethod?
        get() = saved.get<String>(KEY_METHOD)?.let { runCatching { BillPayMethod.valueOf(it) }.getOrNull() }
        set(v) { saved[KEY_METHOD] = v?.name }

    fun closePayment() {
        saved.remove<String>(KEY_PAY)
        saved.remove<String>(KEY_METHOD)
    }

    /** Pays the bill on the server (the list and counts reload); [done] gets the result on the main thread. */
    fun pay(number: String, method: BillPayMethod, done: (ApiResult<*>) -> Unit) {
        viewModelScope.launch { done(repo.payBill(number, method)) }
    }

    private companion object {
        const val KEY_TAB = "tab"
        const val KEY_PAY = "pay_bill"
        const val KEY_METHOD = "pay_method"
    }
}
