package com.healthplus.app.ui.faq

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.healthplus.app.R
import com.healthplus.app.domain.FaqType
import com.healthplus.app.ui.main.AdMenuItem
import com.healthplus.app.ui.main.DeliveryMenuItem
import com.healthplus.app.ui.main.FinanceMenuItem
import com.healthplus.app.ui.main.MainTab
import com.healthplus.app.ui.navigation.Routes

@StringRes
internal fun FaqType.label(): Int = when (this) {
    FaqType.ORDERS -> R.string.faq_type_orders
    FaqType.DELIVERY -> R.string.faq_type_delivery
    FaqType.PRODUCTS -> R.string.faq_type_products
    FaqType.STORAGE -> R.string.faq_type_storage
    FaqType.PAYMENTS -> R.string.faq_type_payments
    FaqType.ADVERTISING -> R.string.faq_type_advertising
    FaqType.EMPLOYEES -> R.string.faq_type_employees
    FaqType.SUGGESTIONS -> R.string.faq_type_suggestions
    FaqType.ACCOUNT -> R.string.faq_type_account
}

@DrawableRes
internal fun FaqType.icon(): Int = when (this) {
    FaqType.ORDERS -> R.drawable.ic_tb_receipt
    FaqType.DELIVERY -> R.drawable.ic_tb_truck_delivery
    FaqType.PRODUCTS -> R.drawable.ic_tb_package
    FaqType.STORAGE -> R.drawable.ic_tb_box_multiple
    FaqType.PAYMENTS -> R.drawable.ic_tb_wallet
    FaqType.ADVERTISING -> R.drawable.ic_tb_ad
    FaqType.EMPLOYEES -> R.drawable.ic_tb_id_badge
    FaqType.SUGGESTIONS -> R.drawable.ic_tb_mailbox
    FaqType.ACCOUNT -> R.drawable.ic_tb_shield_check
}

/** Name of the page a question links to (the button says "Go to <name>"). */
@StringRes
internal fun com.healthplus.app.domain.FaqLink.page(): Int = when (this) {
    com.healthplus.app.domain.FaqLink.ORDERS -> R.string.tab_orders
    com.healthplus.app.domain.FaqLink.NEW_PRODUCT -> R.string.draft_create
    com.healthplus.app.domain.FaqLink.PRODUCTS -> R.string.tab_products
    com.healthplus.app.domain.FaqLink.UNDER_REVIEW -> R.string.products_under_review
    com.healthplus.app.domain.FaqLink.LOWEST_PRICE -> R.string.products_lowest_price
    com.healthplus.app.domain.FaqLink.TRASH -> R.string.trash_management
    com.healthplus.app.domain.FaqLink.DELIVERY_METHOD -> R.string.faq_page_delivery_method
    com.healthplus.app.domain.FaqLink.DELIVERY_REGION -> R.string.faq_page_delivery_region
    com.healthplus.app.domain.FaqLink.WALLET -> R.string.fin_wallet
    com.healthplus.app.domain.FaqLink.BILLS -> R.string.fin_bills
    com.healthplus.app.domain.FaqLink.AD_CLASSIFICATION -> R.string.ad_classification
    com.healthplus.app.domain.FaqLink.EMPLOYEES -> R.string.menu_employees
    com.healthplus.app.domain.FaqLink.SUGGESTIONS -> R.string.tab_suggestions
    com.healthplus.app.domain.FaqLink.MANAGEMENT_INFO -> R.string.menu_management_info
    com.healthplus.app.domain.FaqLink.SETTINGS -> R.string.menu_settings
}

/** Opens the page a question links to, on top of the FAQ page so Back returns to the question. */
internal fun com.healthplus.app.ui.navigation.AppNav.open(link: com.healthplus.app.domain.FaqLink) {
    openOnTop(link.route())
}

private fun com.healthplus.app.domain.FaqLink.route(): String = when (this) {
    com.healthplus.app.domain.FaqLink.ORDERS -> Routes.tab(MainTab.ORDERS)
    com.healthplus.app.domain.FaqLink.NEW_PRODUCT -> Routes.draft(null)
    com.healthplus.app.domain.FaqLink.PRODUCTS -> Routes.tab(MainTab.PRODUCTS)
    com.healthplus.app.domain.FaqLink.UNDER_REVIEW -> Routes.UNDER_REVIEW
    com.healthplus.app.domain.FaqLink.LOWEST_PRICE -> Routes.LOWEST_PRICE
    com.healthplus.app.domain.FaqLink.TRASH -> Routes.TRASH
    com.healthplus.app.domain.FaqLink.DELIVERY_METHOD -> Routes.delivery(DeliveryMenuItem.METHOD)
    com.healthplus.app.domain.FaqLink.DELIVERY_REGION -> Routes.delivery(DeliveryMenuItem.REGION)
    com.healthplus.app.domain.FaqLink.WALLET -> Routes.finance(FinanceMenuItem.WALLET)
    com.healthplus.app.domain.FaqLink.BILLS -> Routes.finance(FinanceMenuItem.BILLS)
    com.healthplus.app.domain.FaqLink.AD_CLASSIFICATION -> Routes.ad(AdMenuItem.CLASSIFICATION)
    com.healthplus.app.domain.FaqLink.EMPLOYEES -> Routes.EMPLOYEES
    com.healthplus.app.domain.FaqLink.SUGGESTIONS -> Routes.tab(MainTab.SUGGESTIONS)
    com.healthplus.app.domain.FaqLink.MANAGEMENT_INFO -> Routes.MANAGEMENT_INFO
    com.healthplus.app.domain.FaqLink.SETTINGS -> Routes.SETTINGS
}
