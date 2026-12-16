package com.healthplus.app.ui.finance

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.annotation.StringRes
import androidx.fragment.app.viewModels
import androidx.lifecycle.ViewModel
import com.healthplus.app.R
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.data.finance.FinanceRepository
import com.healthplus.app.domain.DepositStatus
import com.healthplus.app.domain.SaleCurrency
import com.healthplus.app.domain.WalletDeposit
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.PageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteHeader
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import com.healthplus.app.ui.kit.tone

/**
 * Shop wallet → History: every deposit request, newest first. Back button in the header, no sidebar and no bottom
 * navigation.
 */
@AndroidEntryPoint
class DepositHistoryFragment : PageFragment() {
    override val withDrawer get() = false
    override val showBottomArea get() = false
    private val vm: DepositHistoryViewModel by viewModels()

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(ctx.whiteHeader(getString(R.string.dh_title), onMenu = {}, onBack = { nav.back() }).view)
        val lazy = LazyList(ctx, dividers = false)
        lazy.view.setBackgroundColor(UiColors.PageGrey)
        lazy.view.clipToPadding = false
        lazy.view.setPadding(ctx.dp(12), ctx.dp(4), ctx.dp(12), ctx.dp(24))
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(syncStatusView(vm.sync) { vm.retry() })
            addView(lazy.view, lp(MATCH, 0, 1f))
        })
        collect(vm.deposits) { list -> render(lazy, list) }
    }

    private fun render(lazy: LazyList, list: List<WalletDeposit>) {
        val ctx = requireContext()
        val head = listOf<() -> View>({
            ctx.text(resources.getQuantityString(R.plurals.dh_count, list.size, list.size), 13, UiColors.Grey) { padDp(4, 10, 4, 0) }
        })
        val tail = if (list.isEmpty()) listOf<() -> View>({
            ctx.text(getString(R.string.dh_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) }
        }) else emptyList()
        lazy.submit(head, list.map { d -> { row(d) } }, tail, false)
    }

    /** Amount and status badge, then deposit No., method, time, and the collateral tag when set. */
    private fun row(d: WalletDeposit): View {
        val ctx = requireContext()
        fun line(@StringRes label: Int, value: String) = ctx.horizontal {
            padDp(0, 3)
            addView(ctx.text(getString(label), 13, UiColors.Grey), lp(0, WRAP, 1f))
            addView(ctx.text(value, 13, UiColors.Title, maxLines = 1))
        }
        val (fg, bg) = when (d.status) {
            DepositStatus.PENDING -> UiColors.Amber to tone(0xFFFFF4E0.toInt())
            DepositStatus.COMPLETED -> tone(0xFF1E8E3E.toInt()) to tone(0xFFE6F4EA.toInt())
            DepositStatus.FAILED -> UiColors.Price to tone(0xFFFDECEC.toInt())
        }
        return ctx.frame { padDp(0, 10, 0, 0) }.apply {
            addView(ctx.vertical {
                background = ctx.roundedDp(UiColors.White, 14)
                padDp(14, 12)
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    val symbol = if (d.currency == SaleCurrency.USD) "$" else "¥"
                    addView(ctx.text(symbol + "%,.2f".format(Locale.US, d.amount), 18, UiColors.Title, bold = true, maxLines = 1))
                    addView(ctx.text(if (d.currency == SaleCurrency.USD) "USD" else "RMB", 11, UiColors.Blue, bold = true) {
                        background = ctx.roundedDp(UiColors.SoftBlue, 4)
                        padDp(6, 1)
                    }, lp(WRAP, WRAP).apply { leftMargin = ctx.dp(6) })
                    addView(View(ctx), lp(0, 1, 1f))
                    addView(ctx.text(getString(d.status.label()), 12, fg, bold = true, maxLines = 1) {
                        background = ctx.roundedDp(bg, 4)
                        padDp(8, 3)
                    })
                })
                addView(ctx.divider(verticalMarginDp = 8))
                addView(line(R.string.dh_number, d.number))
                addView(line(R.string.dep_method, getString(d.method.label())))
                addView(line(R.string.dh_time, d.requestedAt))
                if (d.collateral) addView(ctx.text(getString(R.string.dh_collateral), 12, tone(0xFF9A6100.toInt())) {
                    background = ctx.roundedDp(tone(0xFFFFF7E6.toInt()), 4)
                    padDp(8, 3)
                }, lp(WRAP, WRAP).apply { topMargin = ctx.dp(6) })
            }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun DepositStatus.label(): Int = when (this) {
        DepositStatus.PENDING -> R.string.dh_pending
        DepositStatus.COMPLETED -> R.string.dh_completed
        DepositStatus.FAILED -> R.string.dh_failed
    }
}

@HiltViewModel
class DepositHistoryViewModel @Inject constructor(private val repo: FinanceRepository) : ViewModel() {
    val deposits = repo.depositSync.value
    val sync = repo.depositSync.status

    init { repo.depositSync.ensure() }

    fun retry() { repo.depositSync.refresh() }
}
