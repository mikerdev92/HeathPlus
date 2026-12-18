package com.healthplus.app.ui.finance

import android.app.Dialog
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.TextView
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.healthplus.app.R
import com.healthplus.app.core.ApiResult
import kotlinx.coroutines.launch
import androidx.lifecycle.viewModelScope
import android.widget.LinearLayout
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.toastResult
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.data.finance.FinanceRepository
import com.healthplus.app.domain.DepositMethod
import com.healthplus.app.domain.SaleCurrency
import com.healthplus.app.domain.ShopWallet
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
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
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import com.healthplus.app.ui.kit.tone

/**
 * Financial â†’ Shop wallet. Two coloured balance cards (Foreign currency, RMB currency), then the Deposit and
 * History buttons. Deposit opens the Wallet deposit modal.
 */
@AndroidEntryPoint
class ShopWalletFragment : MainPageFragment() {
    private val vm: ShopWalletViewModel by viewModels()
    override val selectedItem get() = DrawerItem.FINANCE

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(FinanceMenuItem.WALLET.label)).view)
        val cards = ctx.vertical()
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(syncStatusView(vm.sync) { vm.retry() })
            addView(ctx.vScroll(cards), lp(MATCH, 0, 1f))
        })
        collect(vm.wallet) { w -> renderCards(cards, w) }
        if (vm.depositOpen) openDeposit()
    }

    private fun renderCards(cards: LinearLayout, w: ShopWallet) {
        val ctx = requireContext()
        cards.removeAllViews()
        cards.addView(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            padDp(16, 16, 16, 24)
            addView(balanceCard(R.string.fin_foreign, "USD", "$", w.foreign, tone(0xFF2563EB.toInt()), tone(0xFF1E3A8A.toInt())))
            addView(balanceCard(R.string.fin_rmb, "CNY", "Â¥", w.rmb, tone(0xFFF97316.toInt()), tone(0xFFDC2626.toInt())),
                lp().apply { topMargin = ctx.dp(12) })
            addView(ctx.horizontal {
                addView(actionButton(R.string.fin_deposit, R.drawable.ic_tb_plus, filled = true) { openDeposit() }, lp(0, WRAP, 1f))
                addView(actionButton(R.string.fin_history, R.drawable.ic_tb_history, filled = false) { nav.openDepositHistory() },
                    lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(12) })
            }, lp().apply { topMargin = ctx.dp(20) })
        })
    }

    /**
     * Wallet deposit modal: title, a note that deposits take time, the amount with its currency type, the deposit
     * method, and "This is the collateral for the currency exchange transaction."; Cancel / OK.
     */
    private fun openDeposit() {
        val ctx = requireContext()
        vm.depositOpen = true
        val currency = ctx.text("", 15, UiColors.Title, bold = true, maxLines = 1)
        val method = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val box = AppCompatCheckBox(ctx).apply { isClickable = false }
        val error = ctx.text("", 13, UiColors.Price) { visibility = View.GONE; padDp(0, 10, 0, 0) }
        fun refresh() {
            currency.text = vm.dCurrency.code()
            val m = vm.dMethod
            method.text = m?.let { getString(it.label()) } ?: getString(R.string.dep_method_hint)
            method.setTextColor(if (m == null) UiColors.Placeholder else UiColors.Title)
            box.isChecked = vm.dCollateral
        }
        val amount = ctx.plainField("0.00", 15, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
            onChange = { vm.dAmount = it; error.visibility = View.GONE }).apply {
            filters = arrayOf(InputFilter.LengthFilter(12))
            setText(vm.dAmount)
        }
        refresh()
        val (buttons, _) = ctx.footerButtons(getString(R.string.cancel), getString(R.string.ok), onCancel = { closeModals() }) {
            val problem = vm.depositProblem()
            if (problem != null) {
                error.text = getString(problem)
                error.visibility = View.VISIBLE
                return@footerButtons
            }
            vm.submitDeposit { r -> context?.toastResult(r, R.string.dep_sent) }
            closeModals()
        }
        val content = ctx.vScroll(ctx.vertical {
            padDp(16, 18, 16, 8)
            addView(ctx.text(getString(R.string.dep_title), 18, UiColors.Title, bold = true) { gravity = Gravity.CENTER })
            addView(ctx.text(getString(R.string.dep_note), 13, tone(0xFF9A6100.toInt())) {
                background = ctx.roundedDp(tone(0xFFFFF7E6.toInt()), 8, tone(0xFFF5C26B.toInt()))
                padDp(12, 10)
                setLineSpacing(0f, 1.2f)
            }, lp().apply { topMargin = ctx.dp(14) })
            // Deposit amount, then its currency type on the right.
            addView(fieldLabel(R.string.dep_amount))
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                addView(ctx.inputBox(amount, 44) { gravity = Gravity.CENTER_VERTICAL }, lp(0, WRAP, 1f))
                addView(selectBox(currency) {
                    val list = CURRENCIES
                    choiceSheet(getString(R.string.dep_currency), list.map { it.code() }, list.indexOf(vm.dCurrency)) {
                        vm.setDepositCurrency(list[it]); refresh()
                    }
                }, lp(ctx.dp(104), WRAP).apply { leftMargin = ctx.dp(8) })
            })
            addView(fieldLabel(R.string.dep_method))
            addView(selectBox(method) {
                val list = DepositMethod.of(vm.dCurrency)
                choiceSheet(getString(R.string.dep_method), list.map { getString(it.label()) }, list.indexOf(vm.dMethod)) {
                    vm.dMethod = list[it]; refresh(); error.visibility = View.GONE
                }
            })
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                background = selectable(ctx)
                padDp(0, 4)
                onClick { vm.dCollateral = !vm.dCollateral; refresh() }
                addView(box)
                addView(ctx.text(getString(R.string.dep_collateral), 14, UiColors.Title), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(2) })
            }, lp().apply { topMargin = ctx.dp(10) })
            addView(error)
            addView(buttons, lp().apply { topMargin = ctx.dp(12); leftMargin = -ctx.dp(12); rightMargin = -ctx.dp(12) })
        })
        showModal(content, dismissOnBackdrop = false) { vm.closeDeposit() }
    }

    private fun fieldLabel(@StringRes res: Int): View = requireContext().text(getString(res), 13, UiColors.Grey) { padDp(0, 14, 0, 6) }

    /** Bordered box showing [value] and a chevron; tapping it opens a choice. */
    private fun selectBox(value: TextView, onClick: () -> Unit): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ctx.dp(44)
            padDp(10, 0)
            background = ctx.roundedDp(UiColors.White, 12, UiColors.Border)
            onClick(onClick)
            addView(value, lp(0, WRAP, 1f))
            addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 18), lp(ctx.dp(18), ctx.dp(18)).apply { leftMargin = ctx.dp(4) })
        }
    }

    private fun choiceSheet(title: String, labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val ctx = requireContext()
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            addView(ctx.text(title, 17, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            labels.forEachIndexed { i, label ->
                addView(ctx.divider())
                val on = i == selected
                addView(ctx.horizontal {
                    padDp(16, 14)
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectable(ctx)
                    onClick { onPick(i); sheet.dismiss() }
                    addView(ctx.text(label, 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                })
            }
        }
        sheet = track(ctx.bottomSheet(content))
    }

    private fun SaleCurrency.code(): String = if (this == SaleCurrency.USD) "USD" else "RMB"

    private companion object {
        /** RMB first: most deposits are in RMB. */
        val CURRENCIES = listOf(SaleCurrency.RMB, SaleCurrency.USD)
    }

    /** One balance on a gradient background: currency name and code, then the amount. */
    private fun balanceCard(@StringRes name: Int, code: String, symbol: String, amount: Double, from: Int, to: Int): View {
        val ctx = requireContext()
        return ctx.vertical {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(from, to)).apply {
                cornerRadius = ctx.dp(16).toFloat()
            }
            padDp(20, 18, 20, 22)
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                addView(ctx.icon(R.drawable.ic_tb_wallet, UiColors.OnColor, 20), lp(ctx.dp(20), ctx.dp(20)))
                addView(ctx.text(getString(name), 15, UiColors.OnColor, bold = true, maxLines = 1),
                    lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(8) })
                addView(ctx.text(code, 12, UiColors.OnColor, bold = true) {
                    background = ctx.roundedDp(0x33FFFFFF, 10)
                    padDp(8, 2)
                })
            })
            addView(ctx.text(getString(R.string.fin_balance), 12, 0xCCFFFFFF.toInt()), lp().apply { topMargin = ctx.dp(18) })
            addView(ctx.text(symbol + "%,.2f".format(Locale.US, amount), 28, UiColors.OnColor, bold = true, maxLines = 1))
        }
    }

    private fun actionButton(@StringRes label: Int, @DrawableRes icon: Int, filled: Boolean, onTap: () -> Unit): View {
        val ctx = requireContext()
        val fg = if (filled) UiColors.OnColor else UiColors.Blue
        return ctx.horizontal {
            gravity = Gravity.CENTER
            background = if (filled) ctx.pressable(UiColors.Blue, 10) else ctx.pressable(UiColors.White, 10, UiColors.Blue)
            padDp(12, 13)
            addView(ctx.icon(icon, fg, 18), lp(ctx.dp(18), ctx.dp(18)))
            addView(ctx.text(getString(label), 15, fg, bold = true, maxLines = 1), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(6) })
            onClick(onTap)
        }
    }
}

internal fun DepositMethod.label(): Int = when (this) {
    DepositMethod.BANK_TRANSFER -> R.string.dep_bank
    DepositMethod.ALIPAY -> R.string.dep_alipay
    DepositMethod.WECHAT_PAY -> R.string.dep_wechat
    DepositMethod.PAYPAL -> R.string.dep_paypal
}

@HiltViewModel
class ShopWalletViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: FinanceRepository,
) : ViewModel() {
    val wallet = repo.walletSync.value
    val sync = repo.walletSync.status

    init { repo.walletSync.ensure() }

    fun retry() { repo.walletSync.refresh() }

    // Wallet deposit modal (kept in the saved state so it survives a rotation).
    var depositOpen: Boolean
        get() = saved[KEY_OPEN] ?: false
        set(v) { saved[KEY_OPEN] = v }
    var dAmount: String
        get() = saved[KEY_AMOUNT] ?: ""
        set(v) { saved[KEY_AMOUNT] = v }
    val dCurrency: SaleCurrency
        get() = saved.get<String>(KEY_CURRENCY)?.let { runCatching { SaleCurrency.valueOf(it) }.getOrNull() } ?: SaleCurrency.RMB
    var dMethod: DepositMethod?
        get() = saved.get<String>(KEY_METHOD)?.let { runCatching { DepositMethod.valueOf(it) }.getOrNull() }
        set(v) { saved[KEY_METHOD] = v?.name }
    var dCollateral: Boolean
        get() = saved[KEY_COLLATERAL] ?: false
        set(v) { saved[KEY_COLLATERAL] = v }

    /** A method the new currency does not offer is cleared. */
    fun setDepositCurrency(c: SaleCurrency) {
        saved[KEY_CURRENCY] = c.name
        if (dMethod?.let { c !in it.currencies } == true) dMethod = null
    }

    private fun amountValue(): Double? = dAmount.trim().toDoubleOrNull()

    /** Why OK can't send yet, or null. */
    fun depositProblem(): Int? {
        val a = amountValue()
        return when {
            dAmount.isBlank() -> R.string.dep_err_amount
            a == null || a <= 0.0 -> R.string.dep_err_amount
            dAmount.substringAfter('.', "").length > 2 -> R.string.dep_err_decimals
            a > MAX_AMOUNT -> R.string.dep_err_max
            dMethod == null -> R.string.dep_err_method
            else -> null
        }
    }

    /** Sends the request ([done] gets the result on the main thread) and clears the modal. */
    fun submitDeposit(done: (ApiResult<*>) -> Unit) {
        val amount = amountValue() ?: return
        val method = dMethod ?: return
        val currency = dCurrency
        val collateral = dCollateral
        closeDeposit()
        viewModelScope.launch { done(repo.requestDeposit(amount, currency, method, collateral)) }
    }

    /** Closing the modal clears it for next time. */
    fun closeDeposit() {
        listOf(KEY_OPEN, KEY_AMOUNT, KEY_CURRENCY, KEY_METHOD, KEY_COLLATERAL).forEach { saved.remove<Any>(it) }
    }

    private companion object {
        const val KEY_OPEN = "dep_open"
        const val KEY_AMOUNT = "dep_amount"
        const val KEY_CURRENCY = "dep_currency"
        const val KEY_METHOD = "dep_method"
        const val KEY_COLLATERAL = "dep_collateral"
        const val MAX_AMOUNT = 1_000_000.0
    }
}
