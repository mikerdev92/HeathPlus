package com.healthplus.app.data.store

import android.content.Context
import android.content.SharedPreferences

/**
 * Which side of the app the signed-in user is on. Every app user has the **Normal user** role (the store: browse,
 * cart, order, pay, review). A user who also owns a shop ([hasShop]) can switch to the shop's pages and back; one
 * who works for a shop ([role]: employee or deliverer) can switch to that shop's pages, limited to what the role
 * permits ([can]), and back.
 *
 * Read synchronously by every page (its sidebar and bottom bar), so it lives in SharedPreferences and is set before
 * the pages open. Until the role is known the app stays on the store side, which never creates a shop.
 */
object AppMode {
    enum class Mode { SHOP, USER, ROLE }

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

    /** The shop the user works for, with their role and its permissions; null when none (or not known yet). */
    var role: com.healthplus.app.data.remote.shop.MembershipDto?
        get() = prefs.getString(KEY_ROLE, null)?.let {
            runCatching { json.decodeFromString(com.healthplus.app.data.remote.shop.MembershipDto.serializer(), it) }.getOrNull()
        }
        set(value) {
            prefs.edit().apply {
                if (value == null) remove(KEY_ROLE)
                else putString(KEY_ROLE, json.encodeToString(com.healthplus.app.data.remote.shop.MembershipDto.serializer(), value))
            }.apply()
        }

    /** The side the user last chose; it falls back to the store side when that side's role is gone. */
    var mode: Mode
        get() = when (prefs.getString(KEY_MODE, Mode.SHOP.name)) {
            Mode.SHOP.name -> if (hasShop == true) Mode.SHOP else Mode.USER
            Mode.ROLE.name -> if (role != null) Mode.ROLE else Mode.USER
            else -> Mode.USER
        }
        set(value) { prefs.edit().putString(KEY_MODE, value.name).apply() }

    val isUser: Boolean get() = mode == Mode.USER

    /** On the pages of the shop the user works for (not their own). */
    val isRole: Boolean get() = mode == Mode.ROLE

    /** The shop whose pages a staff member is on: sent as X-Shop-Id with the shop's requests. */
    val actingShopId: Long? get() = if (isRole) role?.shopId else null

    /** Whether the current side allows any of [permissions]: always for an owner, by role for staff. */
    fun can(vararg permissions: String): Boolean {
        testPermissions?.let { granted -> return permissions.isEmpty() || permissions.any { it in granted } }
        if (!isRole) return true
        val granted = role?.permissions ?: return false
        return permissions.isEmpty() || permissions.any { it in granted }
    }

    fun canGroup(prefix: String): Boolean =
        testPermissions?.let { granted -> granted.any { it.startsWith(prefix) } } ?: (!isRole || role?.permissions.orEmpty().any { it.startsWith(prefix) })

    /** Unit tests only: a staff member holding exactly these permissions (null = the real state). */
    @androidx.annotation.VisibleForTesting
    var testPermissions: Set<String>? = null

    /** Sign-out: the next user starts from scratch. */
    fun clear() {
        prefs.edit().clear().apply()
    }

    private const val KEY_HAS_SHOP = "has_shop"
    private const val KEY_MODE = "mode"
    private const val KEY_ROLE = "role"
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
}
