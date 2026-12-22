package com.healthplus.app.ui.stats

import android.app.Dialog
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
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
import com.healthplus.app.domain.CreditInfo
import com.healthplus.app.domain.SaleCurrency
import com.healthplus.app.domain.SaleOrderKind
import com.healthplus.app.domain.SaleStatus
import com.healthplus.app.domain.SummaryRange
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.home.ChartLine
import com.healthplus.app.ui.home.LineChartView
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
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.spring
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
import java.text.NumberFormat
import java.util.Locale
import javax.inject.Inject
import com.healthplus.app.ui.kit.tone

/**
 * Analytical statistics → Analyze summary.
 * Sale status card: title with a period select at the right (bottom sheet), USD / RMB checks, the line chart, then
 * Submitted / Completed / Rejected orders, each with its total price and "Orders N  Products N" under it.
 * Credit score card: current credit info, creditworthiness (out of 4) and the score.
 */
@AndroidEntryPoint
class AnalyzeSummaryFragment : MainPageFragment() {
    private val vm: AnalyzeSummaryViewModel by viewModels()
    override val selectedItem get() = DrawerItem.STATS
    private lateinit var saleBox: LinearLayout
    private lateinit var creditBox: LinearLayout
    private var shownCredit: CreditInfo? = null
    private var rangeOpen = false

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(StatsMenuItem.SUMMARY.label)).view)
        saleBox = ctx.vertical()
        creditBox = ctx.vertical()
        shownCredit = null
        val scroll = ctx.vScroll(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            padDp(12, 12, 12, 24)
            addView(saleBox)
            addView(creditBox, lp().apply { topMargin = ctx.dp(12) })
        }).apply { setBackgroundColor(UiColors.PageGrey) }
        frame.setBody(ctx.vertical {
            addView(syncStatusView(vm.sync) { vm.retry() })
            addView(scroll, lp(MATCH, 0, 1f))
        })
        // The credit card shows once the figures have loaded.
        collect(vm.state) {
            val c = vm.credit
            if (c != null && c != shownCredit) {
                shownCredit = c
                creditBox.removeAllViews()
                creditBox.addView(creditCard(c))
            }
        }
        frame.hideNavWhileScrolling(scroll)
        collect(vm.state) { renderSale(it) }
        if (savedInstanceState?.getBoolean(KEY_RANGE_SHEET) == true) showRangeSheet()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_RANGE_SHEET, rangeOpen)
    }

    /** White rounded card with [title] and an optional control at the right. */
    private fun card(@StringRes title: Int, trailing: View?, block: LinearLayout.() -> Unit): View {
        val ctx = requireContext()
        return ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 16)
            padDp(16)
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                addView(ctx.text(getString(title), 16, UiColors.Title, bold = true), lp(0, WRAP, 1f))
                trailing?.let { addView(it) }
            })
            block()
        }
    }

    private fun renderSale(s: AnalyzeSummaryViewModel.State) {
        val ctx = requireContext()
        val status = s.status
        saleBox.removeAllViews()
        val select = ctx.text(getString(s.range.label()), 13, UiColors.Title, maxLines = 1) {
            background = ctx.roundedDp(UiColors.White, 6, tone(0xFFD5D9E0.toInt()))
            padDp(10, 5, 4, 5)
            gravity = Gravity.CENTER_VERTICAL
            setCompoundDrawables(null, null, ctx.tinted(R.drawable.ic_tb_chevron_down, UiColors.Grey, 18), null)
            compoundDrawablePadding = ctx.dp(2)
            onClick { showRangeSheet() }
        }
        saleBox.addView(card(R.string.sum_sale_status, select) {
            // USD / RMB checks, in their line colours.
            addView(ctx.horizontal {
                SaleCurrency.entries.forEach { c ->
                    addView(ctx.horizontal {
                        gravity = Gravity.CENTER_VERTICAL
                        padDp(0, 8, 20, 8)
                        val on = c in s.currencies
                        addView(ctx.frame {
                            background = ctx.roundedDp(if (on) c.color() else UiColors.White, 4, c.color(), 1.5f)
                            if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.OnColor, 14), flp(ctx.dp(14), ctx.dp(14), Gravity.CENTER))
                        }, lp(ctx.dp(18), ctx.dp(18)))
                        addView(ctx.text(c.name, 14, UiColors.Title), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(6) })
                        contentDescription = c.name
                        onClick { vm.toggle(c) }
                    })
                }
            }, lp().apply { topMargin = ctx.dp(6) })
            val shown = SaleCurrency.entries.filter { it in s.currencies }
            addView(LineChartView(ctx).apply {
                set(status.labels, shown.map { c -> ChartLine(c.color(), status.amounts[c] ?: List(status.labels.size) { 0.0 }) },
                    shown.joinToString(prefix = "Sale chart: ") { c -> money(c, status.amounts[c].orEmpty().sum()) }) { v ->
                    if (v >= 1000) {
                        val k = v / 1000
                        (if (k % 1.0 == 0.0) k.toLong().toString() else "%.1f".format(Locale.US, k)) + "k"
                    } else v.toLong().toString()
                }
            }, lp(MATCH, ctx.dp(190)).apply { topMargin = ctx.dp(4) })
            SaleOrderKind.entries.forEach { k ->
                addView(ctx.divider(verticalMarginDp = 6))
                addView(orderRows(k, status, shown))
            }
        })
    }

    /** "Submitted order ......... $1,234.56" (one total per checked currency), then "Orders N  Products N" at the right. */
    private fun orderRows(k: SaleOrderKind, status: SaleStatus, shown: List<SaleCurrency>): View {
        val ctx = requireContext()
        val totals = status.totals[k].orEmpty()
        val orders = shown.sumOf { (totals[it]?.orders ?: 0) }
        val products = shown.sumOf { (totals[it]?.products ?: 0) }
        return ctx.vertical {
            addView(ctx.horizontal {
                addView(ctx.text(getString(k.label()), 14, k.color(), bold = true), lp(0, WRAP, 1f))
                addView(ctx.vertical {
                    gravity = Gravity.END
                    if (shown.isEmpty()) addView(ctx.text("-", 16, UiColors.Title, bold = true))
                    shown.forEach { c ->
                        addView(ctx.text(money(c, totals[c]?.amount ?: 0.0), 16, UiColors.Title, bold = true, maxLines = 1))
                    }
                })
            })
            addView(ctx.horizontal {
                gravity = Gravity.END
                padDp(0, 4, 0, 0)
                addView(figure(R.string.orders_count, orders))
                addView(figure(R.string.products_count, products), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(16) })
            })
        }
    }

    private fun figure(@StringRes label: Int, value: Int): View {
        val ctx = requireContext()
        return ctx.horizontal {
            addView(ctx.text(getString(label) + ":", 12, UiColors.Grey))
            addView(ctx.text(value.toString(), 13, UiColors.Title, bold = true), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(4) })
        }
    }

    private fun creditCard(c: CreditInfo): View {
        val ctx = requireContext()
        return card(R.string.sum_credit, null) {
            addView(ctx.text(getString(R.string.sum_credit_info, c.updatedAt), 12, UiColors.Grey), lp().apply { topMargin = ctx.dp(2) })
            addView(ctx.divider(verticalMarginDp = 10))
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                addView(ctx.text(getString(R.string.sum_creditworthiness), 14, UiColors.Title), lp(0, WRAP, 1f))
                (1..CreditInfo.MAX_LEVEL).forEach { i ->
                    val on = i <= c.level
                    addView(ctx.icon(if (on) R.drawable.ic_tb_star_filled else R.drawable.ic_tb_star,
                        if (on) UiColors.Amber else UiColors.Disabled, 20), lp(ctx.dp(20), ctx.dp(20)).apply { leftMargin = ctx.dp(4) })
                }
                addView(ctx.text("${c.level}/${CreditInfo.MAX_LEVEL}", 14, UiColors.Title, bold = true),
                    lp(WRAP, WRAP).apply { leftMargin = ctx.dp(8) })
                contentDescription = getString(R.string.sum_creditworthiness) + " ${c.level}/${CreditInfo.MAX_LEVEL}"
            })
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                padDp(0, 12, 0, 0)
                addView(ctx.text(getString(R.string.sum_score), 14, UiColors.Title), lp(0, WRAP, 1f))
                addView(ctx.text(c.score.toString(), 24, UiColors.Blue, bold = true))
                addView(ctx.text(" / 100", 13, UiColors.Grey))
            })
        }
    }

    private fun showRangeSheet() {
        val ctx = requireContext()
        rangeOpen = true
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            addView(ctx.text(getString(R.string.sum_period), 16, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            SummaryRange.entries.forEach { r ->
                val on = r == vm.state.value.range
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
        sheet = track(ctx.bottomSheet(content) { rangeOpen = false })
    }

    private fun money(c: SaleCurrency, v: Double) =
        c.symbol + NumberFormat.getNumberInstance(Locale.US).apply { minimumFractionDigits = 2; maximumFractionDigits = 2 }.format(v)

    private companion object {
        const val KEY_RANGE_SHEET = "range_sheet"
    }
}

@StringRes
internal fun SummaryRange.label(): Int = when (this) {
    SummaryRange.TODAY -> R.string.sum_today
    SummaryRange.YESTERDAY -> R.string.sum_yesterday
    SummaryRange.THIS_WEEK -> R.string.sum_this_week
    SummaryRange.THIS_MONTH -> R.string.sum_this_month
    SummaryRange.LAST_7_DAYS -> R.string.sum_last_7
    SummaryRange.LAST_30_DAYS -> R.string.sum_last_30
}

@StringRes
private fun SaleOrderKind.label(): Int = when (this) {
    SaleOrderKind.SUBMITTED -> R.string.sum_submitted
    SaleOrderKind.COMPLETED -> R.string.sum_completed
    SaleOrderKind.REJECTED -> R.string.sum_rejected
}

private fun SaleOrderKind.color(): Int = when (this) {
    SaleOrderKind.SUBMITTED -> UiColors.Blue
    SaleOrderKind.COMPLETED -> tone(0xFF15803D.toInt())
    SaleOrderKind.REJECTED -> UiColors.Price
}

private fun SaleCurrency.color(): Int = when (this) {
    SaleCurrency.USD -> UiColors.Blue
    SaleCurrency.RMB -> UiColors.Amber
}

@HiltViewModel
class AnalyzeSummaryViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    stats: StatsRepository,
) : ViewModel() {
    private val repo = stats.session()
    /** Offline strip / failure box for the figures this page shows. */
    val sync = repo.status

    /** Fetches this page's figures again (Retry). */
    fun retry() = repo.refresh()

    data class State(val range: SummaryRange, val currencies: Set<SaleCurrency>, val status: SaleStatus)

    val credit: CreditInfo? get() = repo.credit()
    private val _state = MutableStateFlow(load(
        saved.get<String>(KEY_RANGE)?.let { runCatching { SummaryRange.valueOf(it) }.getOrNull() } ?: SummaryRange.TODAY,
        saved.get<ArrayList<String>>(KEY_CURRENCIES)?.mapNotNull { runCatching { SaleCurrency.valueOf(it) }.getOrNull() }?.toSet()
            ?: SaleCurrency.entries.toSet(),
    ))
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        // Figures arrive (or are fetched again): show them.
        viewModelScope.launch { repo.changes.drop(1).collect { _state.value.let { _state.value = load(it.range, it.currencies) } } }
    }

    private fun load(range: SummaryRange, currencies: Set<SaleCurrency>) = State(range, currencies, repo.saleStatus(range))

    fun setRange(r: SummaryRange) {
        saved[KEY_RANGE] = r.name
        _state.value = load(r, _state.value.currencies)
    }

    /** Turns a currency on or off; at least one stays on. */
    fun toggle(c: SaleCurrency) {
        val now = _state.value.currencies
        val next = if (c in now) now - c else now + c
        if (next.isEmpty()) return
        saved[KEY_CURRENCIES] = ArrayList(next.map { it.name })
        _state.value = _state.value.copy(currencies = next)
    }

    private companion object {
        const val KEY_RANGE = "range"
        const val KEY_CURRENCIES = "currencies"
    }
}
