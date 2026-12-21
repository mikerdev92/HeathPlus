package com.healthplus.app.ui.notify

import android.content.Context
import com.healthplus.app.R
import com.healthplus.app.data.remote.shop.NotificationDto
import java.util.Locale

/** A notification's title and text in the app's language, made from its type and params. */
data class NotificationText(val title: String, val text: String)

fun Context.describe(n: NotificationDto): NotificationText {
    val p = n.params
    fun s(key: String) = p[key].orEmpty()
    val money = p["amount"]?.toDoubleOrNull()?.let { "¥" + String.format(Locale.ROOT, "%,.2f", it) } ?: s("amount")
    val (title, text) = when (n.type) {
        "ORDER_ACCEPTED" -> R.string.notif_order_accepted to getString(R.string.notif_order_accepted_text, s("shop"), s("orderNo"))
        "ORDER_SHIPPED" -> R.string.notif_order_shipped to getString(R.string.notif_order_shipped_text, s("shop"), s("orderNo"))
        "ORDER_DELIVERED" -> R.string.notif_order_delivered to getString(R.string.notif_order_delivered_text, s("shop"), s("orderNo"))
        "ORDER_CANCELED" -> R.string.notif_order_canceled to getString(R.string.notif_order_canceled_text, s("shop"), s("orderNo"))
        "ORDER_NEW" -> R.string.notif_order_new to getString(R.string.notif_order_new_text, s("orderNo"), s("buyer"), money)
        "ORDER_PAID" -> R.string.notif_order_paid to getString(R.string.notif_order_paid_text, s("orderNo"))
        "ORDER_CANCELED_BY_BUYER" -> R.string.notif_order_buyer_canceled to getString(R.string.notif_order_buyer_canceled_text, s("orderNo"))
        "ORDER_RECEIVED" -> R.string.notif_order_received to getString(R.string.notif_order_received_text, s("orderNo"))
        "PRODUCT_QUESTION" -> R.string.notif_product_question to getString(R.string.notif_product_question_text, s("product"))
        "QUESTION_ANSWERED" -> R.string.notif_question_answered to getString(R.string.notif_question_answered_text, s("product"))
        "QUESTION_REJECTED" -> R.string.notif_question_rejected to getString(R.string.notif_question_rejected_text, s("product"))
        "CHANGE_REJECTED" -> R.string.notif_change_rejected to getString(R.string.notif_change_rejected_text, s("reason").ifBlank { s("summary") })
        "PRODUCT_APPROVED" -> R.string.notif_product_approved to getString(R.string.notif_product_approved_text, s("product"))
        "PRODUCT_REJECTED" -> R.string.notif_product_rejected to getString(R.string.notif_product_rejected_text, s("product"))
        "LISTING_BANNED" -> R.string.notif_listing_banned to getString(R.string.notif_listing_banned_text, s("product"))
        "LISTING_UNBANNED" -> R.string.notif_listing_unbanned to getString(R.string.notif_listing_unbanned_text, s("product"))
        "SHOP_STATUS" -> R.string.notif_shop_status to getString(R.string.notif_shop_status_text, statusLabel(s("status")))
        "SHOP_STOPPED" -> R.string.notif_shop_stopped to getString(R.string.notif_shop_stopped_text, s("orders"))
        "BILL_CONFIRMED" -> R.string.notif_bill_confirmed to getString(R.string.notif_bill_confirmed_text, s("number"))
        "DEPOSIT_COMPLETED" -> R.string.notif_deposit_completed to getString(R.string.notif_deposit_completed_text, s("amount"))
        "DEPOSIT_FAILED" -> R.string.notif_deposit_failed to getString(R.string.notif_deposit_failed_text, s("amount"))
        "AD_STATUS" -> R.string.notif_ad_status to getString(R.string.notif_ad_status_text, statusLabel(s("status")))
        "CLASSIFICATION_APPROVED" -> R.string.notif_class_approved to getString(R.string.notif_class_approved_text)
        "CLASSIFICATION_REJECTED" -> R.string.notif_class_rejected to getString(R.string.notif_class_rejected_text)
        "PREFERENTIAL_APPROVED" -> R.string.notif_pref_approved to getString(R.string.notif_pref_approved_text)
        "PREFERENTIAL_REJECTED" -> R.string.notif_pref_rejected to getString(R.string.notif_pref_rejected_text)
        "LOWEST_APPROVED" -> R.string.notif_lowest_approved to getString(R.string.notif_lowest_approved_text)
        "LOWEST_REJECTED" -> R.string.notif_lowest_rejected to getString(R.string.notif_lowest_rejected_text)
        "MIN_PRICE_APPROVED" -> R.string.notif_min_price_approved to getString(R.string.notif_min_price_approved_text)
        "MIN_PRICE_REJECTED" -> R.string.notif_min_price_rejected to getString(R.string.notif_min_price_rejected_text)
        "PHOTO_STATUS" -> R.string.notif_photo_status to getString(R.string.notif_photo_status_text, statusLabel(s("status")))
        "REVIEW_PUBLISHED" -> R.string.notif_review_published to getString(R.string.notif_review_published_text, s("rating"), s("product"))
        "SUGGESTION_REPLY" -> R.string.notif_suggestion_reply to getString(R.string.notif_suggestion_reply_text)
        "RETURN_REQUESTED" -> R.string.notif_return_requested to getString(R.string.notif_return_requested_text, s("orderNo"), s("items"), money)
        "RETURN_REJECTED" -> R.string.notif_return_rejected to getString(R.string.notif_return_rejected_text, s("shop"), s("orderNo"), s("note"))
        "ORDER_RETURNED" -> R.string.notif_order_returned to getString(R.string.notif_order_returned_text, s("shop"), s("orderNo"), s("amount"))
        "CONSIGN_REQUEST" -> R.string.notif_consign_request_title to
            getString(R.string.notif_consign_request, s("consignor"), consignKind(s("kind"))) + (p["product"]?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
        "CONSIGN_DECIDED" -> R.string.notif_consign_decided_title to getString(R.string.notif_consign_decided, s("shop"), consignKind(s("kind")),
            getString(if (s("status") == "APPROVED") R.string.notif_consign_approved else R.string.notif_consign_rejected))
        else -> R.string.notif_generic to getString(R.string.notif_generic_text)
    }
    val extra = buildList {
        p["reason"]?.takeIf { it.isNotBlank() }?.let { add(getString(R.string.notif_reason, it)) }
        if (n.type == "PHOTO_STATUS") p["date"]?.takeIf { it.isNotBlank() }?.let { add(getString(R.string.notif_shoot_date, it)) }
    }
    return NotificationText(getString(title), (listOf(text) + extra).joinToString("\n"))
}

private fun Context.consignKind(kind: String): String = getString(when (kind) {
    "PRICE" -> R.string.cs_kind_price
    "PAYMENT" -> R.string.cs_kind_payment
    else -> R.string.cs_kind_inventory
})

private fun Context.statusLabel(status: String): String {
    val res = when (status) {
        "ACTIVE" -> R.string.notif_st_active
        "SUSPENDED" -> R.string.notif_st_suspended
        "CLOSED" -> R.string.notif_st_closed
        "PAY_CONFIRM" -> R.string.notif_st_pay_confirm
        "WAITING_DISPLAY" -> R.string.notif_st_waiting_display
        "DISPLAYING" -> R.string.notif_st_displaying
        "REJECTED" -> R.string.notif_st_rejected
        "SUBMITTED" -> R.string.notif_st_submitted
        "UNDER_REVIEW" -> R.string.notif_st_under_review
        "APPROVED" -> R.string.notif_st_approved
        "ACCEPTED" -> R.string.notif_st_accepted
        "PROGRESSING" -> R.string.notif_st_progressing
        else -> return status
    }
    return getString(res)
}

/** Order notifications (as a buyer or for the shop) get the receipt icon; the rest the bell. */
fun iconOf(n: NotificationDto): Int = when {
    n.type.startsWith("ORDER_") -> R.drawable.ic_tb_receipt
    n.type.startsWith("PRODUCT_") || n.type.startsWith("LISTING_") -> R.drawable.ic_tb_package
    n.type.startsWith("DEPOSIT_") || n.type == "BILL_CONFIRMED" -> R.drawable.ic_tb_coin
    n.type == "REVIEW_PUBLISHED" -> R.drawable.ic_tb_star
    n.type == "SUGGESTION_REPLY" -> R.drawable.ic_tb_message_dots
    n.type.startsWith("SHOP_") -> R.drawable.ic_tb_building_store
    else -> R.drawable.ic_tb_bell
}
