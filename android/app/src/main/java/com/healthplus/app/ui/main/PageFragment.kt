package com.healthplus.app.ui.main

import com.healthplus.app.ui.kit.roundedDp
import android.app.Dialog
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.data.remote.UserDto
import com.healthplus.app.data.repository.AuthRepository
import com.healthplus.app.data.repository.UserRepository
import com.healthplus.app.data.shop.ShopRepository
import com.healthplus.app.domain.ProductMenuItem
import com.healthplus.app.ui.common.MainAreaModal
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.common.sheetRow
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.brandGradient
import com.healthplus.app.ui.kit.iconBadge
import com.healthplus.app.ui.kit.softButton
import com.healthplus.app.ui.kit.space
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.chip
import com.healthplus.app.ui.kit.circle
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onBack
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.outlineButton
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.statusBar
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Base of every signed-in page: builds the [PageFrame] and keeps its bottom area (notice panel, strip, tabs) in step.
 * Subclasses fill the header and body in [build]. Pop-ups opened by the page are closed with its view.
 */
abstract class PageFragment : Fragment() {
    private val panelVm: NoticePanelViewModel by viewModels()
    protected val storeBadgeVm: StoreBadgeViewModel by viewModels()
    protected lateinit var frame: PageFrame
    private val openPopups = mutableListOf<Dialog>()
    private val openModals = mutableListOf<MainAreaModal>()

    protected open val selectedTab: MainTab? get() = null
    /** The highlighted bottom tab on the store side (Normal user role). */
    protected open val selectedUserTab: com.healthplus.app.ui.store.UserTab? get() = null
    protected open val withDrawer: Boolean get() = true
    /** The "Don't show for a day" strip appears only on the Notice page. */
    protected open val showStrip: Boolean get() = false
    protected open val blueStatusBar: Boolean get() = false
    /** False for pages with their own footer: no notice panel or navigation bar. */
    protected open val showBottomArea: Boolean get() = true

    abstract fun build(frame: PageFrame, savedInstanceState: Bundle?)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        frame = PageFrame(requireContext(), withDrawer)
        setUpTabs(cartCount = storeBadgeVm.me.value?.cartCount?.toInt() ?: 0)
        return frame
    }

    /** The shop's tabs, or the store's (with the cart count) when the user is on the store side. */
    private fun setUpTabs(cartCount: Int) {
        if (com.healthplus.app.data.store.AppMode.isUser) {
            val tabs = com.healthplus.app.ui.store.UserTab.entries
            frame.setTabItems(tabs.map { Triple(it.icon, it.label, it == selectedUserTab) }, mapOf(tabs.indexOf(com.healthplus.app.ui.store.UserTab.CART) to cartCount)) {
                nav.openUserTab(tabs[it])
            }
        } else {
            frame.setTabs(selectedTab) { nav.openTab(it) }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        if (com.healthplus.app.data.store.AppMode.isUser) {
            collect(storeBadgeVm.me) { me -> setUpTabs(me?.cartCount?.toInt() ?: 0) }
        }
        build(frame, savedInstanceState)
        if (!showBottomArea) {
            frame.hideBottomArea()
            return
        }
        collect(panelVm.panelNotice) { n ->
            frame.setPanel(n, onOpen = { nav.openNotice(it) }, onAll = ::onAllNotices, onDismiss = panelVm::dismissPanel)
        }
        if (showStrip) {
            collect(panelVm.stripNotice) { n -> frame.setStrip(n, onOpen = { nav.openNotice(it) }, onHideForToday = panelVm::hideStripForToday) }
        }
    }

    override fun onResume() {
        super.onResume()
        if (blueStatusBar) statusBar(UiColors.Blue, lightIcons = true) else statusBar(UiColors.White, lightIcons = false)
    }

    protected open fun onAllNotices(): Unit = nav.openNoticeList()

    /** Keeps [dialog] so it closes with the page. */
    protected fun <D : Dialog> track(dialog: D): D {
        openPopups += dialog
        return dialog
    }

    /** Opens the shared modal over the page's main area (once the area has been laid out). */
    protected fun showModal(content: View, dismissOnBackdrop: Boolean = true, onDismiss: () -> Unit) {
        frame.body.post {
            if (view == null) return@post
            lateinit var modal: MainAreaModal
            modal = MainAreaModal(requireActivity(), frame.body, content, dismissOnBackdrop) {
                openModals -= modal
                onDismiss()
            }
            openModals += modal
        }
    }

    /** Closes the page's open modals (e.g. after OK). */
    protected fun closeModals(): Unit = openModals.toList().forEach { it.dismiss() }

    override fun onDestroyView() {
        openPopups.forEach { it.setOnDismissListener(null); it.dismiss() }
        openPopups.clear()
        openModals.toList().forEach { it.detach() }
        openModals.clear()
        super.onDestroyView()
    }
}

/** The bell's unread count. */
@HiltViewModel
class NotificationBellViewModel @Inject constructor(repo: com.healthplus.app.data.notify.NotificationRepository) : ViewModel() {
    val unread: StateFlow<Long> = repo.unread
}

/** The store's counts (cart badge on the store side's tabs). */
@HiltViewModel
class StoreBadgeViewModel @Inject constructor(private val store: com.healthplus.app.data.store.StoreRepository) : ViewModel() {
    val me: StateFlow<com.healthplus.app.data.remote.shop.StoreMeDto?> = store.me

    init {
        if (com.healthplus.app.data.store.AppMode.isUser && store.me.value == null) viewModelScope.launch { store.refreshMe() }
    }
}

@HiltViewModel
class DrawerViewModel @Inject constructor(
    private val users: UserRepository,
    private val auth: AuthRepository,
    private val shop: ShopRepository,
) : ViewModel() {
    val profile: StateFlow<UserDto?> = users.profile

    /** Counts for the Products bottom sheet, from the server once loaded (0 until then / offline with none saved). */
    var productMenu: List<Pair<ProductMenuItem, Int>> = ProductMenuItem.entries.map { it to 0 }
        private set

    init {
        // Always refresh: the cached profile shows meanwhile (and stays when offline).
        viewModelScope.launch { users.refresh() }
        // Shop side only: the store side must never call the shop API (it would create a shop for the user).
        if (!com.healthplus.app.data.store.AppMode.isUser) viewModelScope.launch { shop.productMenuCounts()?.let { productMenu = it } }
    }

    fun logout() {
        viewModelScope.launch { auth.logout() }
    }
}

/**
 * Page with the white header (sidebar button, page name, actions) and the left sidebar: Home and the other
 * non-Notice pages.
 */
abstract class MainPageFragment : PageFragment() {
    private val drawerVm: DrawerViewModel by viewModels()
    protected open val selectedItem: DrawerItem? get() = null
    /** The highlighted sidebar row on the store side. */
    protected open val selectedUserItem: com.healthplus.app.ui.store.UserDrawerItem? get() = null
    private var productsOpen = false
    private var deliveryOpen = false
    private var reduceOpen = false
    private var adOpen = false
    private var censorOpen = false
    private var statsOpen = false
    private var financeOpen = false
    private var feedbackOpen = false
    private var suggestionOpen = false

    private val bellVm: NotificationBellViewModel by viewModels()

    /** The page's normal white header; top-level pages (no back arrow) also get the notification bell. */
    protected fun whiteHeader(title: String, actions: List<View> = emptyList(), onBack: (() -> Unit)? = null): Header =
        requireContext().whiteHeader(title, onMenu = { frame.openDrawer() }, actions = if (onBack == null) actions + bell() else actions, onBack = onBack)

    /** Bell with the unread count (polled every minute while the app is open); opens the inbox. */
    private fun bell(): View {
        val ctx = requireContext()
        val badge = ctx.text("", 9, UiColors.OnColor, bold = true, maxLines = 1) {
            gravity = Gravity.CENTER
            minWidth = ctx.dp(17)
            setPadding(ctx.dp(4), 0, ctx.dp(4), 0)
            background = ctx.roundedDp(UiColors.Price, 9, UiColors.White, 1.5f)
            visibility = View.GONE
        }
        val view = ctx.frame {
            addView(ctx.iconButton(R.drawable.ic_tb_bell, UiColors.Title, getString(R.string.notif_title)) { nav.openNotifications() },
                android.widget.FrameLayout.LayoutParams(ctx.dp(48), ctx.dp(48)))
            addView(badge, android.widget.FrameLayout.LayoutParams(WRAP, ctx.dp(17), Gravity.TOP or Gravity.END).apply { topMargin = ctx.dp(5); rightMargin = ctx.dp(2) })
        }
        collect(bellVm.unread) { n ->
            badge.visibility = if (n > 0) View.VISIBLE else View.GONE
            badge.text = if (n > 99) "99+" else n.toString()
            view.contentDescription = if (n > 0) getString(R.string.notif_unread_count, n) else getString(R.string.notif_title)
        }
        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        onBack({ frame.isDrawerOpen() }) { frame.closeDrawer() }
        if (com.healthplus.app.data.store.AppMode.isUser) {
            collect(kotlinx.coroutines.flow.combine(drawerVm.profile, storeBadgeVm.me) { p, m -> p to m }) { (p, m) -> buildUserDrawer(p, m) }
        } else {
            collect(drawerVm.profile) { buildDrawer(it) }
        }
        if (savedInstanceState?.getBoolean(KEY_PRODUCTS) == true) showProductsSheet()
        if (savedInstanceState?.getBoolean(KEY_DELIVERY) == true) showDeliverySheet()
        if (savedInstanceState?.getBoolean(KEY_REDUCE) == true) showReduceSheet()
        if (savedInstanceState?.getBoolean(KEY_AD) == true) showAdSheet()
        if (savedInstanceState?.getBoolean(KEY_CENSOR) == true) showCensorSheet()
        if (savedInstanceState?.getBoolean(KEY_STATS) == true) showStatsSheet()
        if (savedInstanceState?.getBoolean(KEY_FINANCE) == true) showFinanceSheet()
        if (savedInstanceState?.getBoolean(KEY_FEEDBACK) == true) showFeedbackSheet()
        if (savedInstanceState?.getBoolean(KEY_SUGGESTION) == true) showSuggestionSheet()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_PRODUCTS, productsOpen)
        outState.putBoolean(KEY_DELIVERY, deliveryOpen)
        outState.putBoolean(KEY_REDUCE, reduceOpen)
        outState.putBoolean(KEY_AD, adOpen)
        outState.putBoolean(KEY_CENSOR, censorOpen)
        outState.putBoolean(KEY_STATS, statsOpen)
        outState.putBoolean(KEY_FINANCE, financeOpen)
        outState.putBoolean(KEY_FEEDBACK, feedbackOpen)
        outState.putBoolean(KEY_SUGGESTION, suggestionOpen)
    }

    private fun buildDrawer(profile: UserDto?) {
        val ctx = requireContext()
        frame.drawer.removeAllViews()
        frame.drawer.addView(drawerUserHeader(profile))
        frame.drawer.addView(ctx.space(heightDp = 8))
        val items = DrawerItem.entries.filter(com.healthplus.app.data.store.RoleAccess::allowed)
        val main = items.filter { !it.footer }
        val footer = items.filter { it.footer }
        main.forEach { item -> frame.drawer.addView(drawerRow(item, selected = item == selectedItem) { onDrawerItem(item) }) }
        if (main.isNotEmpty() && footer.isNotEmpty()) {
            frame.drawer.addView(ctx.divider(UiColors.Border, verticalMarginDp = 8).apply {
                layoutParams = (layoutParams as android.widget.LinearLayout.LayoutParams).apply {
                    leftMargin = ctx.dp(16); rightMargin = ctx.dp(16)
                }
            })
        }
        footer.forEach { item -> frame.drawer.addView(drawerRow(item, selected = item == selectedItem) { onDrawerItem(item) }) }
    }

    /** Products, Delivery, Reduce service and Ad manage: the sidebar stays open; their sheet shows above it. */
    private fun onDrawerItem(item: DrawerItem) {
        when (item) {
            DrawerItem.PRODUCTS -> showProductsSheet()
            DrawerItem.DELIVERY -> showDeliverySheet()
            DrawerItem.REDUCE -> showReduceSheet()
            DrawerItem.AD -> showAdSheet()
            DrawerItem.CENSOR -> showCensorSheet()
            DrawerItem.STATS -> showStatsSheet()
            DrawerItem.FINANCE -> showFinanceSheet()
            DrawerItem.FEEDBACK -> showFeedbackSheet()
            DrawerItem.SUGGESTION_BOX -> showSuggestionSheet()
            else -> {
                frame.closeDrawer(animate = false)
                nav.openDrawerItem(item)
            }
        }
    }

    /** Top of the sidebar: avatar, name, CID / Net ID, the logout icon and the User page button. */
    private fun drawerUserHeader(profile: UserDto?): View {
        val ctx = requireContext()
        val name = profile?.displayName?.takeIf { it.isNotBlank() } ?: profile?.netId
        return ctx.vertical {
            background = ctx.brandGradient()
            padDp(16, 28, 12, 16)
            addView(ctx.horizontal {
                addView(ctx.text((name?.firstOrNull() ?: '?').uppercase(), 21, UiColors.Blue, bold = true) {
                    gravity = Gravity.CENTER
                    background = circle(UiColors.White, 0x66FFFFFF, dp(3))
                }, lp(dp(52), dp(52)))
                addView(ctx.vertical {
                    addView(ctx.text(name ?: getString(R.string.profile_unavailable), 16, UiColors.OnColor, bold = true, maxLines = 1))
                    if (profile != null) {
                        addView(ctx.text(listOfNotNull(profile.cid, profile.netId).joinToString(" · "), 12, 0xCCFFFFFF.toInt(), maxLines = 1))
                    }
                    // On a role page: which role, at which shop.
                    val role = com.healthplus.app.data.store.AppMode.role
                    if (com.healthplus.app.data.store.AppMode.isRole && role != null) {
                        addView(ctx.chip("${ctx.roleLabel(role)} · ${role.shopName}", UiColors.OnColor, 0x33FFFFFF, sizeSp = 11, radiusDp = 10).apply {
                            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                        }, lp(WRAP, WRAP).apply { topMargin = dp(4) })
                    }
                }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
                addView(ctx.iconButton(R.drawable.ic_tb_logout, UiColors.OnColor, getString(R.string.logout)) { confirmLogout() })
            })
            addView(ctx.softButton(getString(R.string.user_page), UiColors.Blue, UiColors.White, heightDp = 40, sizeSp = 14) {
                frame.closeDrawer(animate = false)
                nav.switchToUser()
            }, lp(MATCH, dp(40)).apply { topMargin = dp(14) })
        }
    }

    /**
     * Store side (Normal user role): the user's header with the role, "To my Shop" when they also own a shop, "To my
     * role page" when they work for one, then the
     * store's rows (cart and My orders counts on the right).
     */
    private fun buildUserDrawer(profile: UserDto?, me: com.healthplus.app.data.remote.shop.StoreMeDto?) {
        val ctx = requireContext()
        frame.drawer.removeAllViews()
        val name = profile?.displayName?.takeIf { it.isNotBlank() } ?: profile?.netId
        frame.drawer.addView(ctx.vertical {
            background = ctx.brandGradient()
            padDp(16, 28, 12, 16)
            addView(ctx.horizontal {
                addView(ctx.text((name?.firstOrNull() ?: '?').uppercase(), 21, UiColors.Blue, bold = true) {
                    gravity = Gravity.CENTER
                    background = circle(UiColors.White, 0x66FFFFFF, dp(3))
                }, lp(dp(52), dp(52)))
                addView(ctx.vertical {
                    addView(ctx.text(name ?: getString(R.string.profile_unavailable), 16, UiColors.OnColor, bold = true, maxLines = 1))
                    if (profile != null) {
                        addView(ctx.text(listOfNotNull(profile.cid, profile.netId).joinToString(" · "), 12, 0xCCFFFFFF.toInt(), maxLines = 1))
                    }
                    addView(ctx.chip(getString(R.string.mp_role_normal), UiColors.OnColor, 0x33FFFFFF, sizeSp = 11, radiusDp = 10),
                        lp(WRAP, WRAP).apply { topMargin = dp(4) })
                }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
                addView(ctx.iconButton(R.drawable.ic_tb_logout, UiColors.OnColor, getString(R.string.logout)) { confirmLogout() })
            })
            // Only for a user who has another role (owns a shop): back to the shop's pages.
            if (com.healthplus.app.data.store.AppMode.hasShop == true) {
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER
                    background = ctx.pressable(UiColors.White, 12)
                    onClick {
                        frame.closeDrawer(animate = false)
                        nav.switchToShop()
                    }
                    addView(ctx.icon(R.drawable.ic_tb_building_store, UiColors.Blue, 18))
                    addView(ctx.text(getString(R.string.to_my_shop), 14, UiColors.Blue, bold = true, maxLines = 1),
                        lp(WRAP, WRAP).apply { leftMargin = dp(8) })
                }, lp(MATCH, dp(40)).apply { topMargin = dp(14) })
            }
            // A shop employee or deliverer: to the pages of the shop they work for.
            com.healthplus.app.data.store.AppMode.role?.let { role ->
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    padDp(12, 0)
                    background = ctx.pressable(UiColors.White, 12)
                    onClick {
                        frame.closeDrawer(animate = false)
                        nav.switchToRole()
                    }
                    addView(ctx.icon(R.drawable.ic_tb_id_badge, UiColors.Blue, 18))
                    addView(ctx.vertical {
                        addView(ctx.text(getString(R.string.to_my_role_page), 14, UiColors.Blue, bold = true, maxLines = 1))
                        addView(ctx.text("${ctx.roleLabel(role)} · ${role.shopName}", 11, UiColors.Grey, maxLines = 1) {
                            ellipsize = android.text.TextUtils.TruncateAt.END
                        })
                    }, lp(0, WRAP, 1f).apply { leftMargin = dp(8) })
                    addView(ctx.icon(R.drawable.ic_tb_chevron_right, UiColors.Blue, 16))
                }, lp(MATCH, dp(48)).apply { topMargin = dp(10) })
            }
            // A consignor (a shop sells their goods): to their consignor page.
            me?.consignments?.takeIf { it.isNotEmpty() }?.let { list ->
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    padDp(12, 0)
                    background = ctx.pressable(UiColors.White, 12)
                    onClick {
                        frame.closeDrawer(animate = false)
                        nav.openConsignorPage()
                    }
                    addView(ctx.icon(R.drawable.ic_tb_arrows_exchange, UiColors.Blue, 18))
                    addView(ctx.vertical {
                        addView(ctx.text(getString(R.string.to_my_consignor_page), 14, UiColors.Blue, bold = true, maxLines = 1))
                        addView(ctx.text(list.joinToString(" · ") { it.shopName }, 11, UiColors.Grey, maxLines = 1) {
                            ellipsize = android.text.TextUtils.TruncateAt.END
                        })
                    }, lp(0, WRAP, 1f).apply { leftMargin = dp(8) })
                    addView(ctx.icon(R.drawable.ic_tb_chevron_right, UiColors.Blue, 16))
                }, lp(MATCH, dp(48)).apply { topMargin = dp(10) })
            }
        })
        frame.drawer.addView(ctx.space(heightDp = 8))
        val counts = me?.orderCounts.orEmpty()
        com.healthplus.app.ui.store.UserDrawerItem.entries.forEach { item ->
            val trailing = when (item) {
                com.healthplus.app.ui.store.UserDrawerItem.CART -> me?.cartCount
                com.healthplus.app.ui.store.UserDrawerItem.ORDERS -> listOf("TO_PAY", "TO_SHIP", "TO_RECEIVE", "TO_REVIEW").sumOf { counts[it] ?: 0L }
                com.healthplus.app.ui.store.UserDrawerItem.FAVORITES -> me?.favoriteCount
                else -> null
            }?.takeIf { it > 0 }
            frame.drawer.addView(drawerRow(item.icon, item.label, item == selectedUserItem, trailing?.toString()) {
                frame.closeDrawer(animate = false)
                nav.openUserItem(item)
            })
        }
    }

    /** Compact full-width sidebar row: icon, label and ">", highlighted when selected. */
    private fun drawerRow(item: DrawerItem, selected: Boolean, onClick: () -> Unit): View = drawerRow(item.icon, item.label, selected, null, onClick)

    private fun drawerRow(@DrawableRes icon: Int, @StringRes label: Int, selected: Boolean, trailing: String?, onClick: () -> Unit): View {
        val ctx = requireContext()
        val color = if (selected) UiColors.Blue else UiColors.Body
        return ctx.horizontal {
            padDp(12, 0)
            background = if (selected) ctx.roundedDp(UiColors.SoftBlue, 12) else ctx.pressable(0, 12)
            onClick(onClick)
            addView(ctx.iconBadge(icon, color, if (selected) UiColors.White else UiColors.PageGrey, 32, 18, radiusDp = 10))
            addView(ctx.text(getString(label), 14, if (selected) UiColors.Blue else UiColors.Title, bold = selected, maxLines = 1), lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
            if (trailing != null) addView(ctx.text(trailing, 11, UiColors.OnColor, bold = true, maxLines = 1) {
                gravity = Gravity.CENTER; minWidth = dp(20); padDp(6, 0)
                background = ctx.roundedDp(UiColors.Price, 10)
            }, lp(WRAP, dp(20)).apply { rightMargin = dp(6) })
            addView(ctx.icon(R.drawable.ic_tb_chevron_right, UiColors.Placeholder, 16))
            layoutParams = lp(MATCH, dp(46)).apply { leftMargin = dp(8); rightMargin = dp(8); topMargin = dp(2) }
        }
    }

    /** Bottom sheet from the sidebar's Products item: duplicates, approved, under review, photography, lowest price. */
    private fun showProductsSheet() {
        val ctx = requireContext()
        productsOpen = true
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            drawerVm.productMenu.filter { com.healthplus.app.data.store.RoleAccess.allowed(it.first) }.forEachIndexed { i, (item, count) ->
                if (i > 0) addView(ctx.divider())
                addView(ctx.sheetRow(item.icon(), getString(item.label()), count.toString()) {
                    sheet.dismiss()
                    frame.closeDrawer(animate = false)
                    nav.openProductMenu(item)
                })
            }
        }
        sheet = track(ctx.bottomSheet(content) { productsOpen = false })
    }

    /** Bottom sheet from the sidebar's Delivery item: order list, method, service of region, service of an order. */
    private fun showDeliverySheet() {
        val ctx = requireContext()
        deliveryOpen = true
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            DeliveryMenuItem.entries.filter(com.healthplus.app.data.store.RoleAccess::allowed).forEachIndexed { i, item ->
                if (i > 0) addView(ctx.divider())
                addView(ctx.sheetRow(item.icon, getString(item.label)) {
                    sheet.dismiss()
                    frame.closeDrawer(animate = false)
                    nav.openDeliveryMenu(item)
                })
            }
        }
        sheet = track(ctx.bottomSheet(content) { deliveryOpen = false })
    }

    /** Bottom sheet from the sidebar's Reduce service item: normal, by preferential points, bundle, lowest. */
    private fun showReduceSheet() {
        val ctx = requireContext()
        reduceOpen = true
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            ReduceMenuItem.entries.filter(com.healthplus.app.data.store.RoleAccess::allowed).forEachIndexed { i, item ->
                if (i > 0) addView(ctx.divider())
                addView(ctx.sheetRow(item.icon, getString(item.label)) {
                    sheet.dismiss()
                    frame.closeDrawer(animate = false)
                    nav.openReduceMenu(item)
                })
            }
        }
        sheet = track(ctx.bottomSheet(content) { reduceOpen = false })
    }

    private fun showAdSheet() {
        val ctx = requireContext()
        adOpen = true
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            AdMenuItem.entries.filter(com.healthplus.app.data.store.RoleAccess::allowed).forEachIndexed { i, item ->
                if (i > 0) addView(ctx.divider())
                addView(ctx.sheetRow(item.icon, getString(item.label)) {
                    sheet.dismiss()
                    frame.closeDrawer(animate = false)
                    nav.openAdMenu(item)
                })
            }
        }
        sheet = track(ctx.bottomSheet(content) { adOpen = false })
    }

    private fun showCensorSheet() {
        val ctx = requireContext()
        censorOpen = true
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            CensorMenuItem.entries.filter(com.healthplus.app.data.store.RoleAccess::allowed).forEachIndexed { i, item ->
                if (i > 0) addView(ctx.divider())
                addView(ctx.sheetRow(item.icon, getString(item.label)) {
                    sheet.dismiss()
                    frame.closeDrawer(animate = false)
                    nav.openCensorMenu(item)
                })
            }
        }
        sheet = track(ctx.bottomSheet(content) { censorOpen = false })
    }

    /** Analytical statistics: 11 entries, so the sheet scrolls on short screens. */
    private fun showStatsSheet() {
        val ctx = requireContext()
        statsOpen = true
        lateinit var sheet: Dialog
        val content = ctx.vScroll(ctx.vertical {
            padDp(0, 8, 0, 16)
            StatsMenuItem.entries.filter(com.healthplus.app.data.store.RoleAccess::allowed).forEachIndexed { i, item ->
                if (i > 0) addView(ctx.divider())
                addView(ctx.sheetRow(item.icon, getString(item.label)) {
                    sheet.dismiss()
                    frame.closeDrawer(animate = false)
                    nav.openStatsMenu(item)
                })
            }
        })
        sheet = track(ctx.bottomSheet(content) { statsOpen = false })
    }

    /** Financial: Shop wallet, Sales report, Bill list. */
    private fun showFinanceSheet() {
        val ctx = requireContext()
        financeOpen = true
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            FinanceMenuItem.entries.filter(com.healthplus.app.data.store.RoleAccess::allowed).forEachIndexed { i, item ->
                if (i > 0) addView(ctx.divider())
                addView(ctx.sheetRow(item.icon, getString(item.label)) {
                    sheet.dismiss()
                    frame.closeDrawer(animate = false)
                    nav.openFinanceMenu(item)
                })
            }
        }
        sheet = track(ctx.bottomSheet(content) { financeOpen = false })
    }

    /** Feedback: Product feedback, Company feedback. */
    private fun showFeedbackSheet() {
        val ctx = requireContext()
        feedbackOpen = true
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            FeedbackMenuItem.entries.filter(com.healthplus.app.data.store.RoleAccess::allowed).forEachIndexed { i, item ->
                if (i > 0) addView(ctx.divider())
                addView(ctx.sheetRow(item.icon, getString(item.label)) {
                    sheet.dismiss()
                    frame.closeDrawer(animate = false)
                    nav.openFeedbackMenu(item)
                })
            }
        }
        sheet = track(ctx.bottomSheet(content) { feedbackOpen = false })
    }

    /** Suggestion Box: Users ↔ Company, Company ↔ Administration Department, Petition / Proposal / Special Opinion Box (one row). */
    private fun showSuggestionSheet() {
        val ctx = requireContext()
        suggestionOpen = true
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            SuggestionBoxItem.entries.filter(com.healthplus.app.data.store.RoleAccess::allowed).forEachIndexed { i, item ->
                if (i > 0) addView(ctx.divider())
                addView(ctx.sheetRow(item.icon, getString(item.label)) {
                    sheet.dismiss()
                    frame.closeDrawer(animate = false)
                    nav.openSuggestionBox(item)
                })
            }
        }
        sheet = track(ctx.bottomSheet(content) { suggestionOpen = false })
    }

    private fun confirmLogout() {
        track(
            AlertDialog.Builder(requireContext())
                .setMessage(R.string.logout_confirm)
                .setPositiveButton(R.string.logout) { _, _ -> drawerVm.logout() }
                .setNegativeButton(R.string.cancel, null)
                .show(),
        )
    }

    private companion object {
        const val KEY_PRODUCTS = "products_sheet"
        const val KEY_DELIVERY = "delivery_sheet"
        const val KEY_REDUCE = "reduce_sheet"
        const val KEY_AD = "ad_sheet"
        const val KEY_CENSOR = "censor_sheet"
        const val KEY_STATS = "stats_sheet"
        const val KEY_FINANCE = "finance_sheet"
        const val KEY_FEEDBACK = "feedback_sheet"
        const val KEY_SUGGESTION = "suggestion_sheet"
    }
}

/** Placeholder text for pages not specified yet. */
fun PageFragment.comingSoon(): TextView = requireContext().text(getString(R.string.coming_soon), 14, UiColors.Grey) {
    gravity = Gravity.CENTER
}

@DrawableRes
fun ProductMenuItem.icon(): Int = when (this) {
    ProductMenuItem.DUPLICATES -> R.drawable.ic_tb_copy
    ProductMenuItem.APPROVED -> R.drawable.ic_tb_circle_check
    ProductMenuItem.UNDER_REVIEW -> R.drawable.ic_tb_clock
    ProductMenuItem.PHOTOGRAPHY -> R.drawable.ic_tb_camera
    ProductMenuItem.LOWEST_PRICE -> R.drawable.ic_tb_discount_2
}

@StringRes
fun ProductMenuItem.label(): Int = when (this) {
    ProductMenuItem.DUPLICATES -> R.string.products_duplicates
    ProductMenuItem.APPROVED -> R.string.products_approved
    ProductMenuItem.UNDER_REVIEW -> R.string.products_under_review
    ProductMenuItem.PHOTOGRAPHY -> R.string.products_photography
    ProductMenuItem.LOWEST_PRICE -> R.string.products_lowest_price
}

/** Orders / Suggestions / Feedback: placeholder pages until those features are specified. */
@dagger.hilt.android.AndroidEntryPoint
class TabFragment : MainPageFragment() {
    private val tab get() = MainTab.valueOf(requireArguments().getString(ARG_TAB)!!)
    override val selectedTab get() = tab

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        frame.setHeader(whiteHeader(getString(tab.label)).view)
        frame.setBody(comingSoon())
    }

    companion object {
        /** Navigation argument: the [MainTab] name. */
        const val ARG_TAB = "tab"
    }
}

/** A staff role's name: the built-in roles in the app's language, a shop's own roles as the shop named them. */
fun android.content.Context.roleLabel(role: com.healthplus.app.data.remote.shop.MembershipDto): String = when (role.builtIn) {
    "MANAGER" -> getString(R.string.mg_emp_role_manager)
    "PHARMACIST" -> getString(R.string.mg_emp_role_pharmacist)
    "CASHIER" -> getString(R.string.mg_emp_role_cashier)
    "WAREHOUSE" -> getString(R.string.mg_emp_role_warehouse)
    "CUSTOMER_SERVICE" -> getString(R.string.mg_emp_role_service)
    "DELIVERER" -> getString(R.string.mg_emp_role_deliverer)
    else -> role.roleName
}
