package com.healthplus.app.ui.main

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.healthplus.app.R

/** Bottom navigation menus. */
enum class MainTab(@StringRes val label: Int, @DrawableRes val icon: Int) {
    HOME(R.string.tab_home, R.drawable.ic_tb_home),
    ORDERS(R.string.tab_orders, R.drawable.ic_tb_receipt),
    SUGGESTIONS(R.string.tab_suggestions, R.drawable.ic_tb_bulb),
    PRODUCTS(R.string.tab_products, R.drawable.ic_tb_package),
    FEEDBACK(R.string.tab_feedback, R.drawable.ic_tb_message_dots),
}

/** Bottom sheet from the sidebar's Delivery item. */
enum class DeliveryMenuItem(@StringRes val label: Int, @DrawableRes val icon: Int) {
    ORDERS(R.string.delivery_orders, R.drawable.ic_tb_list_details),
    METHOD(R.string.delivery_method, R.drawable.ic_tb_truck),
    REGION(R.string.delivery_region, R.drawable.ic_tb_map_pin),
    ORDER_SERVICE(R.string.delivery_order_service, R.drawable.ic_tb_package),
    COSTS(R.string.delivery_costs, R.drawable.ic_tb_receipt),
}

/** Bottom sheet from the sidebar's Reduce service item. */
enum class ReduceMenuItem(@StringRes val label: Int, @DrawableRes val icon: Int) {
    NORMAL(R.string.reduce_normal, R.drawable.ic_tb_tag),
    POINTS(R.string.reduce_points, R.drawable.ic_tb_coin),
    BUNDLE(R.string.reduce_bundle, R.drawable.ic_tb_box_multiple),
    LOWEST(R.string.reduce_lowest, R.drawable.ic_tb_discount_2),
}

/** Bottom sheet from the sidebar's Ad manage item. */
enum class AdMenuItem(@StringRes val label: Int, @DrawableRes val icon: Int) {
    RECOMMEND(R.string.ad_recommend, R.drawable.ic_tb_thumb_up),
    NOTICE_NEWS(R.string.ad_notice_news, R.drawable.ic_tb_news),
    IMAGE(R.string.ad_image, R.drawable.ic_tb_photo),
    CLASSIFICATION(R.string.ad_classification, R.drawable.ic_tb_category),
    SALE_HELP(R.string.ad_sale_help, R.drawable.ic_tb_bulb),
}

/** Bottom sheet from the sidebar's Publication censorship item. */
enum class CensorMenuItem(@StringRes val label: Int, @DrawableRes val icon: Int) {
    NOTICE_NEWS(R.string.censor_news, R.drawable.ic_tb_news),
    IMAGE(R.string.censor_image, R.drawable.ic_tb_photo),
}

/** Bottom sheet from the sidebar's Analytical statistics item. */
enum class StatsMenuItem(@StringRes val label: Int, @DrawableRes val icon: Int) {
    SUMMARY(R.string.stats_summary, R.drawable.ic_tb_report_analytics),
    PRODUCTS(R.string.stats_products, R.drawable.ic_tb_package),
    EARNING(R.string.stats_earning, R.drawable.ic_tb_report_money),
    ORDERS(R.string.stats_orders, R.drawable.ic_tb_receipt),
    SEARCH_COUNT(R.string.stats_search, R.drawable.ic_tb_search),
    PRODUCT_TYPES(R.string.stats_types, R.drawable.ic_tb_category),
    CLIENTS(R.string.stats_clients, R.drawable.ic_tb_users),
    VISITORS(R.string.stats_visitors, R.drawable.ic_tb_eye),
    DELIVERERS(R.string.stats_deliverers, R.drawable.ic_tb_truck_delivery),
    DELIVERY_REGIONS(R.string.stats_regions, R.drawable.ic_tb_map_pin),
    EMPLOYEES(R.string.stats_employees, R.drawable.ic_tb_id_badge),
    MONTHLY(R.string.stats_monthly, R.drawable.ic_tb_calendar),
    INVENTORY(R.string.stats_inventory, R.drawable.ic_tb_box_multiple),
    PRICE_COMPARE(R.string.stats_price_compare, R.drawable.ic_tb_tag),
    DOWNLOAD(R.string.stats_download, R.drawable.ic_tb_download),
}

/** Sidebar list, top to bottom. */
enum class DrawerItem(@StringRes val label: Int, @DrawableRes val icon: Int) {
    HOME(R.string.menu_home, R.drawable.ic_tb_home),
    PRODUCTS(R.string.menu_products, R.drawable.ic_tb_package),
    ORDER_PROCESSING(R.string.menu_order_processing, R.drawable.ic_tb_printer),
    WAREHOUSE(R.string.menu_warehouse, R.drawable.ic_tb_building_warehouse),
    CONSIGNMENT(R.string.menu_consignment, R.drawable.ic_tb_arrows_exchange),
    DELIVERY(R.string.menu_delivery, R.drawable.ic_tb_truck_delivery),
    REDUCE(R.string.menu_reduce, R.drawable.ic_tb_trending_down),
    AD(R.string.menu_ad, R.drawable.ic_tb_ad),
    CENSOR(R.string.menu_censor, R.drawable.ic_tb_shield_check),
    STATS(R.string.menu_stats, R.drawable.ic_tb_chart_bar),
    FINANCE(R.string.menu_finance, R.drawable.ic_tb_coin),
    FEEDBACK(R.string.menu_feedback, R.drawable.ic_tb_message_dots),
    EMPLOYEES(R.string.menu_employees, R.drawable.ic_tb_id_badge),
    SUGGESTION_BOX(R.string.menu_suggestion_box, R.drawable.ic_tb_mailbox),
    HISTORY(R.string.menu_history, R.drawable.ic_tb_clock),
    FILES(R.string.menu_files, R.drawable.ic_tb_file_text),
    NOTICES(R.string.menu_notices, R.drawable.ic_tb_bell),
    MANAGEMENT_INFO(R.string.menu_management_info, R.drawable.ic_tb_adjustments),
    SCORE_HISTORY(R.string.menu_score_history, R.drawable.ic_tb_history),
    FAQ(R.string.menu_faq, R.drawable.ic_tb_help_circle),
    SETTINGS(R.string.menu_settings, R.drawable.ic_tb_settings),
    ;

    /** Utility items shown below a divider, separate from the shop-operation rows. */
    val footer: Boolean get() = this in FOOTER

    companion object {
        val FOOTER = setOf(MANAGEMENT_INFO, SCORE_HISTORY, FAQ, SETTINGS)
    }
}

/** Financial (sidebar bottom sheet). */
enum class FinanceMenuItem(@StringRes val label: Int, @DrawableRes val icon: Int) {
    WALLET(R.string.fin_wallet, R.drawable.ic_tb_wallet),
    SALES_REPORT(R.string.fin_sales_report, R.drawable.ic_tb_report_money),
    BILLS(R.string.fin_bills, R.drawable.ic_tb_file_invoice),
}

/** Feedback (sidebar bottom sheet). */
/** Sidebar → Suggestion Box sheet rows. */
enum class SuggestionBoxItem(@StringRes val label: Int, @DrawableRes val icon: Int) {
    USERS_COMPANY(R.string.sb_users_company, R.drawable.ic_tb_users),
    COMPANY_ADMIN(R.string.sb_company_admin, R.drawable.ic_tb_building),
    /** Petition / Proposal and the Special Opinion Box: one page, so one row. */
    PETITION(R.string.sb_petition, R.drawable.ic_tb_file_text),
}

enum class FeedbackMenuItem(@StringRes val label: Int, @DrawableRes val icon: Int) {
    PRODUCT(R.string.fb_product, R.drawable.ic_tb_package),
    COMPANY(R.string.fb_company, R.drawable.ic_tb_building),
}
