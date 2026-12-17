package com.healthplus.app.ui.store

import android.app.Dialog
import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.healthplus.app.R
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.shop.BuyerOrderDto
import com.healthplus.app.data.remote.shop.ReviewDto
import com.healthplus.app.data.store.StoreRepository
import com.healthplus.app.ui.common.confirmPopup
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Status line of an order for the buyer. */
internal fun BuyerOrderDto.tabLabel(): Int = when (tab) {
    "TO_PAY" -> R.string.bo_status_to_pay
    "TO_SHIP" -> if (acceptedAt != null) R.string.bo_status_accepted else R.string.bo_status_to_ship
    "TO_RECEIVE" -> R.string.bo_status_to_receive
    "TO_REVIEW" -> R.string.bo_status_to_review
    "COMPLETED" -> R.string.bo_status_completed
    "CANCELED" -> R.string.bo_status_canceled
    else -> R.string.bo_all
}

internal fun BuyerOrderDto.tabColor(): Int = when (tab) {
    "TO_PAY" -> UiColors.Price
    "TO_SHIP", "TO_RECEIVE" -> UiColors.Blue
    "TO_REVIEW" -> UiColors.Amber
    else -> UiColors.Grey
}

internal fun paymentLabel(name: String): Int = runCatching { PaymentChoice.valueOf(name).label }.getOrDefault(R.string.co_payment)
internal fun deliveryLabel(name: String): Int = runCatching { DeliveryChoice.valueOf(name).label }.getOrDefault(R.string.co_delivery)

/**
 * The buyer's actions on an order (Pay, Cancel, Confirm receipt, Review): each asks first, calls the store and
 * reports through [done] (the page then reloads).
 */
internal class BuyerOrderActions(
    private val context: Context,
    private val store: StoreRepository,
    private val scope: CoroutineScope,
    private val track: (Dialog) -> Unit,
    private val done: (BuyerOrderDto?) -> Unit,
) {
    /** The buttons for [o]'s state, right-aligned; empty when there is nothing to do. */
    fun buttons(o: BuyerOrderDto, withDetails: (() -> Unit)? = null): LinearLayout = context.horizontal {
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        fun add(label: Int, primary: Boolean, action: () -> Unit) =
            addView(button(label, primary, action), lp(WRAP, context.dp(34)).apply { leftMargin = context.dp(8) })
        withDetails?.let { add(R.string.bo_details, false, it) }
        if (o.canCancel) add(R.string.bo_cancel, false) { cancel(o) }
        if (o.canPay) add(R.string.co_pay, true) { pay(o) }
        if (o.canConfirm) add(R.string.bo_confirm, true) { confirm(o) }
        if (o.returnRequest?.status == "PENDING") add(R.string.rr_withdraw, false) { withdrawReturn(o) }
        if (o.canRequestReturn) add(R.string.rr_request, false) { requestReturn(o) }
        if (o.canReview) add(R.string.bo_review, true) { review(o) }
    }

    /** How many of each product to send back (at most what is left) and why; the shop approves or rejects. */
    fun requestReturn(o: BuyerOrderDto) {
        val counts = mutableMapOf<Long, Int>()
        var reason = ""
        val error = context.text("", 12, UiColors.Price).apply { visibility = View.GONE }
        val total = context.text("", 13, UiColors.Title, bold = true)
        fun update() {
            total.text = context.getString(R.string.rr_worth, money(o.items.sumOf { i -> (counts[i.itemId] ?: 0) * i.unitPrice }))
        }
        val form = context.vertical {
            addView(context.text(context.getString(R.string.rr_policy), 12, UiColors.Grey, maxLines = 4))
            o.items.forEach { i ->
                val id = i.itemId ?: return@forEach
                val left = i.quantity - i.returnedQuantity
                if (left <= 0) return@forEach
                addView(context.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(context.vertical {
                        addView(context.text(i.name, 13, UiColors.Title, bold = true, maxLines = 2))
                        addView(context.text(context.getString(R.string.rr_left, left, money(i.unitPrice)), 12, UiColors.Grey, maxLines = 1))
                    }, lp(0, WRAP, 1f))
                    // The stepper shows the count it is built with: build it again on every change.
                    val holder = context.horizontal()
                    fun paint(n: Int) {
                        holder.removeAllViews()
                        holder.addView(context.stepper(n, 0, left) { v -> counts[id] = v; paint(v); update() })
                    }
                    paint(0)
                    addView(holder)
                }, lp().apply { topMargin = context.dp(10) })
            }
            addView(total, lp().apply { topMargin = context.dp(10) })
            val field = context.plainField(context.getString(R.string.rr_reason_hint), inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, singleLine = false) {
                reason = it
            }.apply { filters = arrayOf(android.text.InputFilter.LengthFilter(500)); minLines = 3 }
            addView(context.inputBox(field, 88), lp().apply { topMargin = context.dp(10) })
            addView(error, lp().apply { topMargin = context.dp(4) })
            update()
        }
        track(context.formDialog(context.getString(R.string.rr_request), form, context.getString(R.string.rr_send)) { dialog ->
            val lines = counts.filterValues { it > 0 }.map { (id, q) -> com.healthplus.app.data.remote.shop.ReturnLineBody(id, q) }
            val problem = when {
                lines.isEmpty() -> R.string.rr_pick
                reason.isBlank() -> R.string.rr_reason_required
                else -> null
            }
            if (problem != null) {
                error.text = context.getString(problem)
                error.visibility = View.VISIBLE
                return@formDialog
            }
            dialog.dismiss()
            run { store.requestReturn(o.id, com.healthplus.app.data.remote.shop.BuyerReturnDto(lines, reason.trim())) }
        })
    }

    fun withdrawReturn(o: BuyerOrderDto) = track(context.confirmPopup(
        R.drawable.ic_tb_arrow_back_up, context.getString(R.string.rr_withdraw_q), context.getString(R.string.rr_withdraw), context.getString(R.string.bo_keep),
        onConfirm = { run { store.withdrawReturn(o.id) } },
    ))

    private fun button(label: Int, primary: Boolean, action: () -> Unit): TextView = context.text(context.getString(label), 13,
        if (primary) UiColors.OnColor else UiColors.Title, bold = primary, maxLines = 1) {
        gravity = Gravity.CENTER
        padDp(14, 0)
        background = if (primary) context.pressable(UiColors.Blue, 17) else context.pressable(UiColors.White, 17, UiColors.Border)
        onClick(action)
    }

    fun pay(o: BuyerOrderDto) = track(context.confirmPopup(
        R.drawable.ic_tb_wallet, context.getString(R.string.co_pay_now, money(o.total)), context.getString(R.string.co_pay), context.getString(R.string.cancel),
        onConfirm = { run { store.pay(o.id, null) } }, detail = context.getString(paymentLabel(o.paymentMethod)), accent = UiColors.Blue,
    ))

    fun cancel(o: BuyerOrderDto) = track(context.confirmPopup(
        R.drawable.ic_tb_x, context.getString(R.string.bo_cancel_q), context.getString(R.string.bo_cancel), context.getString(R.string.bo_keep),
        onConfirm = { run { store.cancel(o.id, null) } },
        detail = context.getString(if (o.paid) R.string.bo_cancel_refund else R.string.bo_cancel_detail),
    ))

    fun confirm(o: BuyerOrderDto) = track(context.confirmPopup(
        R.drawable.ic_tb_circle_check, context.getString(R.string.bo_confirm_q), context.getString(R.string.bo_confirm_short), context.getString(R.string.cancel),
        onConfirm = { run { store.confirmReceipt(o.id) } }, detail = context.getString(R.string.bo_confirm_detail), accent = UiColors.Blue,
    ))

    /** Overall, description, price and delivery stars (5 each by default) and the text. */
    fun review(o: BuyerOrderDto) {
        val scores = intArrayOf(5, 5, 5, 5)
        var content = ""
        val labels = listOf(R.string.rv_overall, R.string.rv_explain, R.string.rv_price, R.string.rv_delivery)
        val error = context.text("", 12, UiColors.Price).apply { visibility = View.GONE }
        val form = context.vertical {
            addView(context.text(o.items.joinToString(", ") { it.name }, 12, UiColors.Grey, maxLines = 2))
            labels.forEachIndexed { i, label ->
                val stars = context.horizontal()
                fun paint() {
                    stars.removeAllViews()
                    (1..5).forEach { n ->
                        stars.addView(context.text(if (n <= scores[i]) "★" else "☆", 24, if (n <= scores[i]) UiColors.Amber else UiColors.Disabled) {
                            padDp(2, 0)
                            onClick { scores[i] = n; paint() }
                        })
                    }
                }
                paint()
                addView(context.horizontal {
                    addView(context.text(context.getString(label), 13, UiColors.Title, maxLines = 1), lp(0, WRAP, 1f))
                    addView(stars)
                }, lp().apply { topMargin = context.dp(8) })
            }
            val field = context.plainField(context.getString(R.string.rv_hint), inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, singleLine = false) {
                content = it
            }.apply { filters = arrayOf(android.text.InputFilter.LengthFilter(2000)); minLines = 3 }
            addView(context.inputBox(field, 88), lp().apply { topMargin = context.dp(12) })
            addView(error, lp().apply { topMargin = context.dp(4) })
        }
        track(context.formDialog(context.getString(R.string.bo_review), form, context.getString(R.string.rv_submit)) { dialog ->
            if (content.isBlank()) {
                error.text = context.getString(R.string.rv_required)
                error.visibility = View.VISIBLE
                return@formDialog
            }
            dialog.dismiss()
            run { store.review(o.id, ReviewDto(scores[0], scores[1], scores[2], scores[3], content.trim())) }
        })
    }

    private fun run(call: suspend () -> ApiResult<BuyerOrderDto>) {
        scope.launch {
            val r = call()
            if (r is ApiResult.Success) context.toast(R.string.bo_done) else context.toastFailure(r)
            done((r as? ApiResult.Success)?.data)
        }
    }
}
