package com.healthplus.app

import android.content.Context
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavOptionsBuilder
import com.healthplus.app.domain.ProductMenuItem
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DeliveryMenuItem
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainTab
import com.healthplus.app.ui.main.AdMenuItem
import com.healthplus.app.ui.main.CensorMenuItem
import com.healthplus.app.ui.main.StatsMenuItem
import com.healthplus.app.ui.main.FinanceMenuItem
import com.healthplus.app.ui.main.FeedbackMenuItem
import com.healthplus.app.ui.main.ReduceMenuItem
import com.healthplus.app.ui.navigation.AppNav
import com.healthplus.app.ui.navigation.AppNavHostFragment
import com.healthplus.app.ui.navigation.HistoryKind
import com.healthplus.app.ui.navigation.Routes
import com.healthplus.app.ui.navigation.SessionViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import com.healthplus.app.ui.kit.tone

/**
 * The single activity. Shows the splash, then Login or Home, and implements [AppNav] with Jetpack Navigation
 * (the graph is in [com.healthplus.app.ui.navigation.buildAppGraph]):
 * Home sits at the bottom; tabs and sidebar pages sit directly above it (opening one replaces the other);
 * Notice detail sits on top of the Notice list.
 *
 * AppCompatActivity so AppCompatDelegate.setApplicationLocales recreates it on a language change.
 */
@AndroidEntryPoint
class MainActivity : AppCompatActivity(), AppNav {
    private val session: SessionViewModel by viewModels()
    private var splashDone = false
    /** The signed-in state the pages were last set up for (null = not yet). Saved, so a recreation does not re-route. */
    private var routedFor: Boolean? = null
    private var noticeShown = false
    private var splash: View? = null

    private val navController: NavController
        get() = (supportFragmentManager.findFragmentById(R.id.page_container) as AppNavHostFragment).navController

    override fun onCreate(savedInstanceState: Bundle?) {
        // Pages build their views in code from UiColors: pick the palette before anything is (re)built.
        UiColors.dark = com.healthplus.app.domain.AppTheme.isDark(this)
        super.onCreate(savedInstanceState)
        UiColors.dark = com.healthplus.app.domain.AppTheme.isDark(this)
        savedInstanceState?.let {
            splashDone = it.getBoolean(KEY_SPLASH)
            routedFor = if (it.containsKey(KEY_ROUTED)) it.getBoolean(KEY_ROUTED) else null
            noticeShown = it.getBoolean(KEY_NOTICE_SHOWN)
        }
        val root = frame {
            setBackgroundColor(UiColors.White)
            addView(FrameLayout(context).apply { id = R.id.page_container }, flp())
        }
        if (routedFor == null) {
            splash = splashView(this).also { root.addView(it, flp()) }
        }
        setContentView(root)
        // After a recreation the host (and its back stack) is restored by the fragment manager.
        if (supportFragmentManager.findFragmentById(R.id.page_container) == null) {
            val host = AppNavHostFragment()
            // Primary navigation fragment: the system Back key pops the navigation back stack.
            supportFragmentManager.beginTransaction()
                .replace(R.id.page_container, host)
                .setPrimaryNavigationFragment(host)
                .commitNow()
        }

        lifecycleScope.launch {
            if (!splashDone) {
                delay(SPLASH_MILLIS)
                splashDone = true
            }
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(session.isLoggedIn, session.skipNoticeOnLaunch) { a, b -> a to b }.collect { (loggedIn, skip) ->
                    route(loggedIn, skip)
                }
            }
        }
        // The bell: while the app is in front and signed in, ask for the unread count now and every minute (polling,
        // so it works without Google services; it stops in the background).
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                session.isLoggedIn.collectLatest { loggedIn ->
                    while (loggedIn == true) {
                        session.pollNotifications()
                        delay(NOTIFICATION_POLL_MILLIS)
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_SPLASH, splashDone)
        routedFor?.let { outState.putBoolean(KEY_ROUTED, it) }
        outState.putBoolean(KEY_NOTICE_SHOWN, noticeShown)
    }

    private suspend fun route(loggedIn: Boolean?, skipNotice: Boolean?) {
        if (!splashDone || loggedIn == null || skipNotice == null) return
        if (routedFor == loggedIn) {
            removeSplash()
            return
        }
        // Signed in: learn the role (owns a shop or only a Normal user) under the splash, then open that side.
        if (loggedIn) session.resolveRole()
        removeSplash()
        if (routedFor == loggedIn) return
        routedFor = loggedIn
        if (!loggedIn) {
            noticeShown = false
            showRoot(Routes.LOGIN)
            return
        }
        showRoot(homeRoute)
        // Once per launch / sign-in: open Notice on top of Home unless "Don't show for a day" is on.
        if (!noticeShown) {
            noticeShown = true
            if (!skipNotice) openNoticeList()
        }
    }

    private fun removeSplash() {
        splash?.let { (it.parent as? FrameLayout)?.removeView(it) }
        splash = null
    }

    /** The bottom of the back stack: shop Home, or the store's Home on the store side (Normal user role). */
    private val homeRoute: String get() = if (com.healthplus.app.data.store.AppMode.isUser) Routes.STORE_HOME else Routes.HOME

    /** Route pattern of the page on top (e.g. [Routes.NOTICE_DETAIL]). */
    private val topRoute: String? get() = navController.currentDestination?.route

    /** Clears the whole back stack and shows [route] alone. */
    private fun showRoot(route: String) {
        navController.navigate(route) {
            popUpTo(Routes.ROOT) { inclusive = true }
            launchSingleTop = true
        }
    }

    private fun push(route: String, options: NavOptionsBuilder.() -> Unit = {}) {
        navController.navigate(route, options)
    }

    /**
     * Opens a page directly above Home, replacing whatever tab / sidebar page was there. The pop and the push are one
     * navigation, so Home does not flash up before the new page.
     */
    private fun openAboveHome(route: String) {
        if (topRoute == route) return
        push(route) { popUpTo(homeRoute) }
    }

    override fun openTab(tab: MainTab) {
        when (tab) {
            MainTab.HOME -> navController.popBackStack(Routes.HOME, inclusive = false)
            else -> openAboveHome(Routes.tab(tab))
        }
    }

    /** Opens a notice. From another notice (Previous/Next) it replaces it, so Back returns to the list. */
    override fun openNotice(id: Long) {
        val replace = topRoute == Routes.NOTICE_DETAIL
        push(Routes.noticeDetail(id)) { if (replace) popUpTo(Routes.NOTICE_DETAIL) { inclusive = true } }
    }

    /** Back to the Notice list when it is already in the back stack; otherwise it opens above Home. */
    override fun openNoticeList() {
        if (!navController.popBackStack(Routes.NOTICE_LIST, inclusive = false)) openAboveHome(Routes.NOTICE_LIST)
    }

    override fun openDrawerItem(item: DrawerItem) {
        when (item) {
            DrawerItem.HOME -> openTab(MainTab.HOME)
            DrawerItem.PRODUCTS -> openTab(MainTab.PRODUCTS)
            DrawerItem.ORDER_PROCESSING -> openAboveHome(Routes.ORDER_PROCESSING)
            DrawerItem.WAREHOUSE -> openAboveHome(Routes.WAREHOUSE)
            DrawerItem.CONSIGNMENT -> openAboveHome(Routes.CONSIGNMENT)
            // Delivery opens its bottom sheet from the sidebar; its Order list (the Orders tab) otherwise.
            DrawerItem.DELIVERY -> openTab(MainTab.ORDERS)
            // Reduce service opens its bottom sheet from the sidebar; Normal reduce service otherwise.
            DrawerItem.REDUCE -> openReduceMenu(ReduceMenuItem.NORMAL)
            // Ad manage opens its bottom sheet from the sidebar; Recommend products otherwise.
            DrawerItem.AD -> openAdMenu(AdMenuItem.RECOMMEND)
            // Publication censorship opens its bottom sheet from the sidebar; Notice news otherwise.
            DrawerItem.CENSOR -> openCensorMenu(CensorMenuItem.NOTICE_NEWS)
            // Analytical statistics opens its bottom sheet from the sidebar; Analyze summary otherwise.
            DrawerItem.STATS -> openStatsMenu(StatsMenuItem.SUMMARY)
            // Financial opens its bottom sheet from the sidebar; Shop wallet otherwise.
            DrawerItem.FINANCE -> openFinanceMenu(FinanceMenuItem.WALLET)
            // Feedback opens its bottom sheet from the sidebar; Product feedback otherwise.
            DrawerItem.FEEDBACK -> openFeedbackMenu(FeedbackMenuItem.PRODUCT)
            DrawerItem.EMPLOYEES -> openAboveHome(Routes.EMPLOYEES)
            DrawerItem.SUGGESTION_BOX -> openSuggestionBox(com.healthplus.app.ui.main.SuggestionBoxItem.USERS_COMPANY)
            DrawerItem.MANAGEMENT_INFO -> openAboveHome(Routes.MANAGEMENT_INFO)
            DrawerItem.HISTORY -> openAboveHome(Routes.SHOP_HISTORY)
            DrawerItem.FILES -> openAboveHome(Routes.FILES)
            DrawerItem.SCORE_HISTORY -> openAboveHome(Routes.SCORE_HISTORY)
            DrawerItem.FAQ -> openAboveHome(Routes.FAQ)
            DrawerItem.NOTICES -> openNoticeList()
            DrawerItem.SETTINGS -> openAboveHome(Routes.SETTINGS)
        }
    }

    override fun openUserPage(): Unit = switchToUser()

    // ---- Store side (Normal user role) ----

    override fun openUserTab(tab: com.healthplus.app.ui.store.UserTab) {
        when (tab) {
            com.healthplus.app.ui.store.UserTab.HOME -> navController.popBackStack(Routes.STORE_HOME, inclusive = false)
            com.healthplus.app.ui.store.UserTab.CATEGORIES -> openAboveHome(Routes.STORE_CATEGORIES)
            com.healthplus.app.ui.store.UserTab.CART -> openAboveHome(Routes.STORE_CART)
            com.healthplus.app.ui.store.UserTab.ORDERS -> openAboveHome(Routes.storeOrders("ALL"))
            com.healthplus.app.ui.store.UserTab.MY -> openAboveHome(Routes.MY_PAGE)
        }
    }

    override fun openUserItem(item: com.healthplus.app.ui.store.UserDrawerItem) {
        when (item) {
            com.healthplus.app.ui.store.UserDrawerItem.HOME -> openUserTab(com.healthplus.app.ui.store.UserTab.HOME)
            com.healthplus.app.ui.store.UserDrawerItem.CATEGORIES -> openUserTab(com.healthplus.app.ui.store.UserTab.CATEGORIES)
            com.healthplus.app.ui.store.UserDrawerItem.CART -> openUserTab(com.healthplus.app.ui.store.UserTab.CART)
            com.healthplus.app.ui.store.UserDrawerItem.ORDERS -> openUserTab(com.healthplus.app.ui.store.UserTab.ORDERS)
            com.healthplus.app.ui.store.UserDrawerItem.MY -> openUserTab(com.healthplus.app.ui.store.UserTab.MY)
            com.healthplus.app.ui.store.UserDrawerItem.FAVORITES -> openAboveHome(Routes.STORE_FAVORITES)
            com.healthplus.app.ui.store.UserDrawerItem.ADDRESSES -> openAboveHome(Routes.storeAddresses(false))
            com.healthplus.app.ui.store.UserDrawerItem.PROFILE -> openAboveHome(Routes.USER)
            com.healthplus.app.ui.store.UserDrawerItem.NOTICES -> openNoticeList()
            com.healthplus.app.ui.store.UserDrawerItem.SETTINGS -> openAboveHome(Routes.SETTINGS)
        }
    }

    override fun switchToShop() {
        if (com.healthplus.app.data.store.AppMode.hasShop != true) return
        com.healthplus.app.data.store.AppMode.mode = com.healthplus.app.data.store.AppMode.Mode.SHOP
        showRoot(Routes.HOME)
    }

    override fun openConsignorPage() = openAboveHome(Routes.CONSIGNOR_PAGE)

    override fun switchToRole() {
        val role = com.healthplus.app.data.store.AppMode.role ?: return
        com.healthplus.app.data.store.AppMode.mode = com.healthplus.app.data.store.AppMode.Mode.ROLE
        session.joinRole(role.shopId)
        showRoot(Routes.HOME)
    }

    override fun switchToUser() {
        com.healthplus.app.data.store.AppMode.mode = com.healthplus.app.data.store.AppMode.Mode.USER
        showRoot(Routes.STORE_HOME)
        push(Routes.MY_PAGE)
    }

    override fun openNotifications(): Unit = openOnTop(Routes.NOTIFICATIONS)

    override fun openStoreProduct(id: Long): Unit = push(Routes.storeProduct(id))
    override fun openProductPreview(id: Long): Unit = push(Routes.storeProduct(id, preview = true))
    override fun openSitePages(tab: Int): Unit = push("site_pages?tab=$tab")

    override fun openStoreProducts(kind: String?): Unit = push(Routes.storeProducts(kind))

    override fun openCheckout(line: com.healthplus.app.data.remote.shop.LineDto?): Unit =
        push(if (line == null) Routes.STORE_CHECKOUT_CART else Routes.storeCheckout(line.productId, line.variantId, line.quantity))

    override fun openBuyerOrder(id: Long): Unit = push(Routes.storeOrder(id))

    override fun openBuyerOrders(tab: com.healthplus.app.ui.store.BuyerTab) {
        push(Routes.storeOrders(tab.name)) { popUpTo(Routes.STORE_HOME) }
    }

    override fun openAddresses(pick: Boolean): Unit = push(Routes.storeAddresses(pick))

    override fun openProductMenu(item: ProductMenuItem) {
        // A notification may point at a page this role cannot open: stay put rather than hit a refusal.
        if (!com.healthplus.app.data.store.RoleAccess.allowed(item)) return
        when (item) {
            ProductMenuItem.DUPLICATES -> openAboveHome(Routes.DUPLICATES)
            ProductMenuItem.UNDER_REVIEW -> openAboveHome(Routes.UNDER_REVIEW)
            ProductMenuItem.PHOTOGRAPHY -> openAboveHome(Routes.PHOTOGRAPHY)
            ProductMenuItem.LOWEST_PRICE -> openAboveHome(Routes.LOWEST_PRICE)
            // Approved listings is the Products tab.
            ProductMenuItem.APPROVED -> openTab(MainTab.PRODUCTS)
        }
    }

    override fun openDeliveryMenu(item: DeliveryMenuItem) {
        // Order list is the Orders tab of the bottom navigation.
        if (item == DeliveryMenuItem.ORDERS) return openTab(MainTab.ORDERS)
        openAboveHome(Routes.delivery(item))
    }

    override fun openReduceMenu(item: ReduceMenuItem): Unit = openAboveHome(Routes.reduce(item))

    override fun openAdMenu(item: AdMenuItem): Unit = openAboveHome(Routes.ad(item))

    override fun openCensorMenu(item: CensorMenuItem): Unit = openAboveHome(Routes.censor(item))

    override fun openStatsMenu(item: StatsMenuItem): Unit = openAboveHome(Routes.stats(item))

    override fun openFinanceMenu(item: FinanceMenuItem): Unit = openAboveHome(Routes.finance(item))

    /** Users ↔ Company is the Suggestions tab; the other boxes open the same page with their own content. */
    override fun openSuggestionBox(item: com.healthplus.app.ui.main.SuggestionBoxItem) {
        if (item == com.healthplus.app.ui.main.SuggestionBoxItem.USERS_COMPANY) openTab(MainTab.SUGGESTIONS)
        else openAboveHome(Routes.suggestion(item))
    }

    /** Product feedback is the Feedback tab; Company feedback its own page. */
    override fun openFeedbackMenu(item: FeedbackMenuItem) {
        if (item == FeedbackMenuItem.PRODUCT) openTab(MainTab.FEEDBACK) else openAboveHome(Routes.feedback(item))
    }

    override fun openDepositHistory(): Unit = push(Routes.DEPOSIT_HISTORY)

    override fun openReturnRequests() {
        if (com.healthplus.app.data.store.RoleAccess.allowed(com.healthplus.app.ui.orders.processing.ProcessingTab.RETURNS)) openAboveHome(Routes.ORDER_RETURN_REQUESTS)
        else openTab(MainTab.HOME)
    }

    override fun openSalesProduct(productId: Long, range: com.healthplus.app.domain.SummaryRange): Unit =
        push(Routes.salesProduct(productId, range))

    override fun openProductHistory(productId: Long, range: com.healthplus.app.domain.SummaryRange): Unit =
        push(Routes.productHistory(productId, range))

    override fun openClassificationTheme(id: Long): Unit = push(Routes.clsTheme(id))

    override fun openClassificationProducts(id: Long): Unit = push(Routes.clsProducts(id))

    override fun openSaleHelp(topic: com.healthplus.app.ui.ad.HelpTopic): Unit = push(Routes.saleHelp(topic))

    override fun openAddReduction(): Unit = push(Routes.ADD_REDUCTION)
    override fun openApprovedNotices(selected: Long): Unit = push("approved_notices/$selected")
    override fun openApprovedImageAds(selected: Long): Unit = push("approved_image_ads/$selected")

    override fun openBundleEdit(id: Long): Unit = push(Routes.bundleEdit(id))

    override fun openBundleSelect(productIds: List<Long>): Unit = push(Routes.bundleSelect(productIds))

    override fun openRegister() {
        if (topRoute == Routes.REGISTER) return
        push(Routes.REGISTER)
    }

    /** Above the current page (Back returns to the listings). */
    override fun openHistory(productId: Long, kind: HistoryKind): Unit = push(Routes.history(productId, kind))

    override fun openProductEdit(productId: Long): Unit = push(Routes.productEdit(productId))

    /** From another order (Previous / Next) it replaces it, so Back returns to the list. */
    override fun openOrder(id: Long, query: String) {
        val replace = topRoute == Routes.ORDER_DETAIL
        push(Routes.orderDetail(id, query)) { if (replace) popUpTo(Routes.ORDER_DETAIL) { inclusive = true } }
    }

    override fun openOrderEdit(id: Long): Unit = push(Routes.orderEdit(id))

    override fun openRegionEdit(id: Long?): Unit = push(Routes.regionEdit(id))

    override fun openOrderRules(): Unit = push(Routes.ORDER_RULES)

    override fun openAddRole(): Unit = push(Routes.ADD_ROLE)

    override fun openThreadChat(id: Long): Unit = push(Routes.threadChat(id))

    override fun openFaq(type: com.healthplus.app.domain.FaqType): Unit = push(Routes.faq(type))

    override fun openOnTop(route: String) {
        if (topRoute != route) push(route)
    }

    override fun openDraft(draftId: Long?): Unit = push(Routes.draft(draftId))

    override fun openTrashManagement(): Unit = push(Routes.TRASH)

    override fun back(): Unit = onBackPressedDispatcher.onBackPressed()

    private companion object {
        const val SPLASH_MILLIS = 1500L
        const val NOTIFICATION_POLL_MILLIS = 60_000L
        const val KEY_SPLASH = "splash_done"
        const val KEY_ROUTED = "routed_for"
        const val KEY_NOTICE_SHOWN = "notice_shown"
    }
}

/** Launch screen: app icon centred on white, app name and version at the bottom. */
private fun splashView(context: Context): View = context.frame {
    setBackgroundColor(UiColors.White)
    isClickable = true
    addView(ImageView(context).apply { setImageResource(R.drawable.app_logo) }, flp(dp(160), dp(160), Gravity.CENTER))
    addView(context.vertical {
        gravity = Gravity.CENTER_HORIZONTAL
        // Each line wraps its text and is centred under the other (a full-width text would sit at the start).
        addView(context.text(context.getString(R.string.app_name), 26, tone(0xFF1A3FB5.toInt()), bold = true) { gravity = Gravity.CENTER },
            lp(WRAP, WRAP))
        addView(context.text("v${BuildConfig.VERSION_NAME}", 12, UiColors.Grey) { gravity = Gravity.CENTER },
            lp(WRAP, WRAP).apply { topMargin = dp(4) })
    }, flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL) { bottomMargin = dp(48) })
}

