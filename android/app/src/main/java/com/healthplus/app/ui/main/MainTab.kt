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
}

/** Sidebar list, top to bottom. */
enum class DrawerItem(@StringRes val label: Int, @DrawableRes val icon: Int) {
    HOME(R.string.menu_home, R.drawable.ic_tb_home),
    PRODUCTS(R.string.menu_products, R.drawable.ic_tb_package),
    DELIVERY(R.string.menu_delivery, R.drawable.ic_tb_truck_delivery),
    NOTICES(R.string.menu_notices, R.drawable.ic_tb_bell),
    SETTINGS(R.string.menu_settings, R.drawable.ic_tb_settings),
}
