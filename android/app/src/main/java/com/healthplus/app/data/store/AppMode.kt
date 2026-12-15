package com.healthplus.app.data.store

import android.content.Context
import android.content.SharedPreferences

/**
 * Which side of the app the signed-in user is on. Every app user has the **Normal user** role (the store: browse,
 * cart, order, pay, review). A user who also owns a shop ([hasShop]) can switch to the shop's pages and back.
 *
 * Read synchronously by every page (its sidebar and bottom bar), so it lives in SharedPreferences and is set before
 * the pages open. Until the role is known the app stays on the store side, which never creates a shop.
 */
object AppMode {
    enum class Mode { SHOP, USER }

    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences("app_mode", Context.MODE_PRIVATE)
    }

    /** Whether the user owns a shop; null until the store told us (after sign-in). */
    var hasShop: Boolean?
        get() = if (prefs.contains(KEY_HAS_SHOP)) prefs.getBoolean(KEY_HAS_SHOP, false) else null
        set(value) {
            prefs.edit().apply { if (value == null) remove(KEY_HAS_SHOP) else putBoolean(KEY_HAS_SHOP, value) }.apply()
        }

    /** The side the user last chose; a user without a shop is always on the store side. */
    var mode: Mode
        get() = if (hasShop == true && prefs.getString(KEY_MODE, Mode.SHOP.name) == Mode.SHOP.name) Mode.SHOP else Mode.USER
        set(value) { prefs.edit().putString(KEY_MODE, value.name).apply() }

    val isUser: Boolean get() = mode == Mode.USER

    /** Sign-out: the next user starts from scratch. */
    fun clear() {
        prefs.edit().clear().apply()
    }

    private const val KEY_HAS_SHOP = "has_shop"
    private const val KEY_MODE = "mode"
}
