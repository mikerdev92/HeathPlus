package com.healthplus.app.ui.store

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.healthplus.app.R

/** Bottom tabs on the store side (Normal user role). */
enum class UserTab(@StringRes val label: Int, @DrawableRes val icon: Int) {
    HOME(R.string.ut_home, R.drawable.ic_tb_home),
    CATEGORIES(R.string.ut_categories, R.drawable.ic_tb_category),
    CART(R.string.ut_cart, R.drawable.ic_tb_shopping_cart),
    ORDERS(R.string.ut_orders, R.drawable.ic_tb_receipt),
    MY(R.string.ut_my, R.drawable.ic_tb_user),
}

/** Sidebar rows on the store side. */
enum class UserDrawerItem(@StringRes val label: Int, @DrawableRes val icon: Int) {
    HOME(R.string.ut_home, R.drawable.ic_tb_home),
    CATEGORIES(R.string.ut_categories, R.drawable.ic_tb_category),
    CART(R.string.mp_cart, R.drawable.ic_tb_shopping_cart),
    ORDERS(R.string.mp_my_orders, R.drawable.ic_tb_receipt),
    FAVORITES(R.string.mp_favorites, R.drawable.ic_tb_heart),
    ADDRESSES(R.string.mp_addresses, R.drawable.ic_tb_map_pin),
    MY(R.string.user_page, R.drawable.ic_tb_user),
    PROFILE(R.string.mp_profile, R.drawable.ic_tb_id_badge),
    NOTICES(R.string.menu_notices_user, R.drawable.ic_tb_bell),
    SETTINGS(R.string.settings_title, R.drawable.ic_tb_settings),
}

/** My orders tabs (backend BuyerTab). */
enum class BuyerTab(@StringRes val label: Int) {
    ALL(R.string.bo_all),
    TO_PAY(R.string.mp_to_pay),
    TO_SHIP(R.string.mp_to_ship),
    TO_RECEIVE(R.string.mp_to_receive),
    TO_REVIEW(R.string.mp_to_review),
    COMPLETED(R.string.bo_completed),
    CANCELED(R.string.bo_canceled),
}
