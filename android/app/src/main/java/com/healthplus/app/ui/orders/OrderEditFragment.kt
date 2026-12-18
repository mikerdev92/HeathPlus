package com.healthplus.app.ui.orders

import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.fragment.app.viewModels
import com.healthplus.app.R
import com.healthplus.app.domain.DeliveryMethod
import com.healthplus.app.domain.Order
import com.healthplus.app.domain.deliveryFee
import com.healthplus.app.domain.OrderItem
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.common.confirmPopup
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.toastResult
import com.healthplus.app.ui.kit.isPendingChange
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.hideKeyboard
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onBack
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.setError
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.PageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteHeader
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.ui.products.LowestPriceViewModel
import com.healthplus.app.ui.products.productImage
import androidx.lifecycle.lifecycleScope
import com.healthplus.app.ui.messageRes
import kotlinx.coroutines.launch
import dagger.hilt.android.AndroidEntryPoint
import com.healthplus.app.ui.kit.tone

/**
 * Edit Order Product (from Order edit): back button, no bottom navigation bar. From the top: "Set to an exception
 * state", the price change status (current total, new total, difference), each ordered product (image; name,
 * product number, inventory ID, price input, amount with − / +), the delivery method and fee (each picked from a list) and the
 * change reason (required). Cancel / Save at the bottom; leaving with changes asks first.
 */
@AndroidEntryPoint
class OrderEditFragment : PageFragment() {
    private val vm: OrderEditViewModel by viewModels()
    /** Set when the page is closing on purpose (saved or discarded): Back then skips the discard question. */
    private var leaving = false

    private fun exit() {
        leaving = true
        nav.back()
    }
    override val withDrawer get() = false
    override val showBottomArea get() = false

    private lateinit var status: LinearLayout
    private lateinit var feeValue: TextView
    private lateinit var methodValue: TextView
    private lateinit var saveButton: TextView
    private lateinit var error: TextView
    private val priceBoxes = mutableMapOf<String, LinearLayout>()
    private var reasonBox: LinearLayout? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(ctx.whiteHeader(getString(R.string.order_edit_products_title), onMenu = {}, onBack = { leave() }).view)
        val o = vm.order
        if (o == null) {
            frame.setBody(ctx.text(getString(R.string.order_gone), 14, UiColors.Grey) { gravity = Gravity.CENTER })
            return
        }
        onBack({ vm.changed() && !leaving }) { leave() }
        priceBoxes.clear()
        status = ctx.vertical {}
        error = ctx.text("", 13, UiColors.Price) { visibility = View.GONE; padDp(16, 0, 16, 4) }
        val (footer, ok) = ctx.footerButtons(getString(R.string.cancel), getString(R.string.save), onCancel = { leave() }, onOk = { save() })
        saveButton = ok
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(ctx.vScroll(ctx.vertical {
                padDp(16, 16, 16, 8)
                addView(card { exceptionRow() })
                addView(card(R.string.order_edit_status) { addView(status) }, gap())
                addView(card(R.string.order_products) { o.items.forEachIndexed { i, item -> productRow(item, i > 0) } }, gap())
                addView(card { methodRow(); addView(requireContext().divider(), lp(MATCH, 1).apply { topMargin = dp(8); bottomMargin = dp(8) }); feeRow() }, gap())
                addView(card(R.string.order_change_reason) { reasonField() }, gap())
            }), lp(MATCH, 0, 1f))
            addView(error)
            // Bottom buttons, with no strip behind them.
            addView(footer.apply { padDp(16, 4, 16, 12) })
        })
        refresh()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        priceBoxes.clear()
        reasonBox = null
    }

    private fun gap() = lp().apply { topMargin = requireContext().dp(12) }

    /** White card, with a bold title when given. */
    private fun card(@StringRes title: Int? = null, content: LinearLayout.() -> Unit): View {
        val ctx = requireContext()
        return ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 14)
            padDp(16, 14)
            title?.let { addView(ctx.text(getString(it), 16, UiColors.Title, bold = true), lp().apply { bottomMargin = dp(10) }) }
            content()
        }
    }

    private fun LinearLayout.exceptionRow() {
        val ctx = requireContext()
        val box = AppCompatCheckBox(ctx).apply { isChecked = vm.exception; isClickable = false }
        addView(ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            background = selectable(ctx)
            addView(box, lp(WRAP, WRAP).apply { leftMargin = -dp(6) })
            addView(ctx.vertical {
                addView(ctx.text(getString(R.string.order_exception), 15, UiColors.Title, bold = true))
                addView(ctx.text(getString(R.string.order_exception_hint), 12, UiColors.Grey))
            }, lp(0, WRAP, 1f))
            setOnClickListener {
                box.isChecked = !box.isChecked
                vm.exception = box.isChecked
                refresh()
            }
        })
    }

    /** Current total, new total and the difference (extra charge or refund). */
    private fun drawStatus() {
        val ctx = requireContext()
        val o = vm.order ?: return
        val diff = vm.newTotal() - o.price
        status.removeAllViews()
        fun row(@StringRes label: Int, value: String, color: Int = UiColors.Title, bold: Boolean = false) = ctx.horizontal {
            addView(ctx.text(getString(label), 14, UiColors.Grey), lp(0, WRAP, 1f))
            addView(ctx.text(value, 14, color, bold = bold))
            layoutParams = lp().apply { topMargin = dp(4) }
        }
        status.addView(row(R.string.order_edit_current_total, money(o.price)))
        status.addView(row(R.string.order_edit_new_total, money(vm.newTotal()), UiColors.Title, bold = true))
        status.addView(when {
            diff > 0.005 -> row(R.string.order_edit_extra, "+" + money(diff), UiColors.Price, bold = true)
            diff < -0.005 -> row(R.string.order_edit_refund, "−" + money(-diff), tone(0xFF2E9E5B.toInt()), bold = true)
            else -> row(R.string.order_edit_difference, getString(R.string.order_edit_no_change), UiColors.Grey)
        })
        if (vm.exception) status.addView(ctx.text(getString(R.string.order_exception_on), 12, UiColors.Price) { padDp(0, 6, 0, 0) })
    }

    /** Image on the left; name, product number, inventory ID, price input and amount (− n +) on the right. */
    private fun LinearLayout.productRow(item: OrderItem, divided: Boolean) {
        val ctx = requireContext()
        val id = item.inventoryId
        if (divided) addView(ctx.divider(), lp(MATCH, 1).apply { topMargin = dp(12); bottomMargin = dp(12) })
        val price: EditText = ctx.plainField("0.00", 14, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL).apply {
            filters = arrayOf(InputFilter.LengthFilter(9))
            setText(vm.price(id))
            addTextChangedListener(watcher { vm.setPrice(id, it); priceBoxes[id]?.setError(vm.invalidPrice(id)); refresh() })
        }
        val priceBox = ctx.inputBox(price, 36) {
            gravity = Gravity.CENTER_VERTICAL
            addView(ctx.text("¥", 14, UiColors.Grey), 0, lp(WRAP, WRAP).apply { rightMargin = dp(4) })
        }
        priceBoxes[id] = priceBox
        val amount = ctx.text(vm.amount(id).toString(), 15, UiColors.Title, bold = true) { gravity = Gravity.CENTER }
        lateinit var minus: TextView
        lateinit var plus: TextView
        fun setAmount(n: Int) {
            vm.setAmount(id, n)
            amount.text = vm.amount(id).toString()
            minus.isEnabled = vm.amount(id) > OrderEditViewModel.AMOUNT_MIN
            plus.isEnabled = vm.amount(id) < OrderEditViewModel.AMOUNT_MAX
            minus.alpha = if (minus.isEnabled) 1f else 0.3f
            plus.alpha = if (plus.isEnabled) 1f else 0.3f
            refresh()
        }
        fun stepButton(label: String, step: Int) = ctx.text(label, 18, UiColors.Title, bold = true) {
            gravity = Gravity.CENTER
            background = ctx.pressable(UiColors.White, 12, UiColors.Border)
            contentDescription = getString(if (step < 0) R.string.order_amount_less else R.string.order_amount_more)
            setOnClickListener { setAmount(vm.amount(id) + step) }
        }
        minus = stepButton("−", -1)
        plus = stepButton("+", 1)
        addView(ctx.horizontal {
            gravity = Gravity.TOP
            addView(ctx.productImage(item.product, 72), lp(dp(72), dp(72)))
            addView(ctx.vertical {
                addView(ctx.text(item.name, 15, UiColors.Title, bold = true, maxLines = 2))
                addView(info(R.string.order_item_number, item.product.number))
                addView(info(R.string.order_item_inventory_id, item.inventoryId))
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ctx.text(getString(R.string.order_item_price), 13, UiColors.Grey), lp(dp(64), WRAP))
                    addView(priceBox, lp(0, WRAP, 1f))
                }, lp().apply { topMargin = dp(8) })
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ctx.text(getString(R.string.order_item_amount), 13, UiColors.Grey), lp(dp(64), WRAP))
                    addView(minus, lp(dp(36), dp(36)))
                    addView(amount, lp(dp(48), WRAP))
                    addView(plus, lp(dp(36), dp(36)))
                }, lp().apply { topMargin = dp(8) })
            }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
        })
        setAmount(vm.amount(id))
        priceBox.setError(vm.invalidPrice(id))
    }

    private fun info(@StringRes label: Int, value: String): View {
        val ctx = requireContext()
        return ctx.horizontal {
            addView(ctx.text(getString(label), 13, UiColors.Grey), lp(dp(84), WRAP))
            addView(ctx.text(value, 13, UiColors.Title, maxLines = 1), lp(0, WRAP, 1f))
            layoutParams = lp().apply { topMargin = dp(2) }
        }
    }

    /**
     * Delivery method: the current choice on the right; tapping opens the list. A new method sets the fee to that
     * method's usual fee (express free from ¥99, same-day ¥15, pickup free); the fee can still be changed below.
     */
    private fun LinearLayout.methodRow() {
        val ctx = requireContext()
        methodValue = ctx.text(getString(vm.method.label()), 15, UiColors.Title, bold = true)
        addView(selectRow(R.string.order_delivery_method, methodValue) { showMethodSheet() }, lp(MATCH, dp(36)))
    }

    private fun showMethodSheet() {
        optionSheet(R.string.order_delivery_method, DeliveryMethod.entries.map { getString(it.label()) },
            DeliveryMethod.entries.indexOf(vm.method)) { i ->
            val m = DeliveryMethod.entries[i]
            if (m != vm.method) {
                vm.method = m
                vm.deliveryFee = deliveryFee(m, vm.newSalesPrice())
                methodValue.text = getString(m.label())
                feeValue.text = feeLabel(vm.deliveryFee)
                refresh()
            }
        }
    }

    /** Label on the left, the current value and ▾ on the right. */
    private fun selectRow(@StringRes label: Int, value: TextView, onClick: () -> Unit): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            background = selectable(ctx)
            addView(ctx.text(getString(label), 15, UiColors.Title, bold = true), lp(0, WRAP, 1f))
            addView(value)
            addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 18), lp(dp(18), dp(18)).apply { leftMargin = dp(4) })
            setOnClickListener { onClick() }
        }
    }

    /** Bottom sheet: a title and the options, the current one blue with a ✓. */
    private fun optionSheet(@StringRes title: Int, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val ctx = requireContext()
        lateinit var sheet: android.app.Dialog
        val content = ctx.vertical {
            padDp(0, 12, 0, 16)
            addView(ctx.text(getString(title), 17, UiColors.Title, bold = true) { gravity = Gravity.CENTER; padDp(0, 0, 0, 8) })
            options.forEachIndexed { i, label ->
                if (i > 0) addView(ctx.divider())
                val on = i == selected
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    padDp(20, 0)
                    background = selectable(ctx)
                    addView(ctx.text(label, 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 20), lp(dp(20), dp(20)))
                    setOnClickListener { sheet.dismiss(); onPick(i) }
                }, lp(MATCH, dp(48)))
            }
        }
        sheet = track(ctx.bottomSheet(content))
    }

    /** Delivery fee: the current choice on the right; tapping opens the list. */
    private fun LinearLayout.feeRow() {
        val ctx = requireContext()
        feeValue = ctx.text(feeLabel(vm.deliveryFee), 15, UiColors.Title, bold = true)
        addView(selectRow(R.string.order_delivery_fee, feeValue) { showFeeSheet() }, lp(MATCH, dp(36)))
    }

    private fun showFeeSheet() {
        val options = (FEES + vm.order!!.deliveryFee + vm.deliveryFee).map { Math.round(it * 100) / 100.0 }.distinct().sorted()
        optionSheet(R.string.order_delivery_fee, options.map(::feeLabel), options.indexOfFirst { kotlin.math.abs(it - vm.deliveryFee) < 0.005 }) { i ->
            vm.deliveryFee = options[i]
            feeValue.text = feeLabel(vm.deliveryFee)
            refresh()
        }
    }

    private fun feeLabel(fee: Double) = if (fee < 0.005) getString(R.string.order_fee_free) else money(fee)

    /** Why the order changed: required to save. */
    private fun LinearLayout.reasonField() {
        val ctx = requireContext()
        val field = ctx.plainField(getString(R.string.order_change_reason_hint), 15,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE, singleLine = false).apply {
            filters = arrayOf(InputFilter.LengthFilter(REASON_MAX))
            minLines = 3
            setText(vm.reason)
        }
        val counter = ctx.text("", 12, UiColors.Grey) { gravity = Gravity.END }
        fun count() { counter.text = "${vm.reason.length}/$REASON_MAX" }
        field.addTextChangedListener(watcher {
            vm.reason = it
            if (it.isNotBlank()) reasonBox?.setError(false)
            count()
            refresh()
        })
        count()
        reasonBox = ctx.inputBox(field, 24 + 3 * 20) { padDp(10, 10) }
        addView(reasonBox)
        addView(counter, lp().apply { topMargin = dp(4) })
    }

    /** Status, Save (on once something changed) and the error line follow every change. */
    private fun refresh() {
        if (!::status.isInitialized) return
        drawStatus()
        saveButton.isEnabled = vm.changed()
        if (error.visibility == View.VISIBLE && !vm.hasInvalid() && vm.reason.isNotBlank()) error.visibility = View.GONE
    }

    private fun save() {
        val msg = when {
            vm.hasInvalid() -> R.string.order_edit_price_invalid
            vm.reason.isBlank() -> R.string.order_change_reason_required
            else -> null
        }
        reasonBox?.setError(vm.reason.isBlank())
        if (msg != null) {
            error.setText(msg)
            error.visibility = View.VISIBLE
            return
        }
        view?.hideKeyboard()
        viewLifecycleOwner.lifecycleScope.launch {
            when (val r = vm.save()) {
                is com.healthplus.app.core.ApiResult.Success -> {
                    context?.toastResult(r, R.string.order_saved)
                    if (view != null && !r.data.isPendingChange()) exit()
                }
                is com.healthplus.app.core.ApiResult.Failure -> {
                    error.setText(r.messageRes())
                    error.visibility = View.VISIBLE
                }
            }
        }
    }

    /** Back / Cancel: with changes, ask before throwing them away. */
    private fun leave() {
        view?.hideKeyboard()
        if (!vm.changed() && vm.reason.isBlank()) { exit(); return }
        track(requireContext().confirmPopup(
            icon = R.drawable.ic_tb_alert_circle,
            message = getString(R.string.order_edit_discard),
            confirmLabel = getString(R.string.order_edit_discard_ok),
            cancelLabel = getString(R.string.order_edit_keep),
            onConfirm = { exit() },
        ))
    }

    private fun watcher(onText: (String) -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) = onText(s?.toString().orEmpty())
    }

    companion object {
        const val ARG_ID = "id"
        private const val REASON_MAX = 200
        /** Delivery fees to choose from (the order's own fee is added when it is not one of them). */
        private val FEES = listOf(0.0, 5.0, 8.0, 10.0, 15.0, 20.0)
    }
}

private fun money(v: Double) = "¥" + LowestPriceViewModel.format(v)
