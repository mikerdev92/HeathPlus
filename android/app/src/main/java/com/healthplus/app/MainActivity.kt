package com.healthplus.app

import android.content.Context
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.healthplus.app.domain.ProductMenuItem
import com.healthplus.app.ui.home.HomeFragment

import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.login.LoginFragment
import com.healthplus.app.ui.main.DeliveryFragment
import com.healthplus.app.ui.main.DeliveryMenuItem
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainTab
import com.healthplus.app.ui.main.TabFragment
import com.healthplus.app.ui.navigation.AppNav
import com.healthplus.app.ui.navigation.HistoryKind
import com.healthplus.app.ui.products.HistoryFragment
import com.healthplus.app.ui.products.ProductEditFragment
import com.healthplus.app.ui.products.TrashManagementFragment
import com.healthplus.app.ui.navigation.SessionViewModel
import com.healthplus.app.ui.notice.NoticeDetailFragment
import com.healthplus.app.ui.notice.NoticeListFragment
import com.healthplus.app.ui.products.ApprovedProductsFragment
import com.healthplus.app.ui.products.ReviewProductsFragment
import com.healthplus.app.ui.products.DraftFragment
import com.healthplus.app.ui.products.PhotographyFragment
import com.healthplus.app.ui.products.LowestPriceFragment
import com.healthplus.app.ui.products.DuplicateProductsFragment
import com.healthplus.app.ui.register.RegisterFragment
import com.healthplus.app.ui.settings.SettingsFragment
import com.healthplus.app.ui.user.UserFragment
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * The single activity. Shows the splash, then Login or Home, and implements [AppNav] on the fragment back stack:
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

    private val fm: FragmentManager get() = supportFragmentManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_SPLASH, splashDone)
        routedFor?.let { outState.putBoolean(KEY_ROUTED, it) }
        outState.putBoolean(KEY_NOTICE_SHOWN, noticeShown)
    }

    private fun route(loggedIn: Boolean?, skipNotice: Boolean?) {
        if (!splashDone || loggedIn == null || skipNotice == null) return
        splash?.let { (it.parent as? FrameLayout)?.removeView(it) }
        splash = null
        if (routedFor == loggedIn) return
        routedFor = loggedIn
        if (!loggedIn) {
            noticeShown = false
            showRoot(LoginFragment())
            return
        }
        showRoot(HomeFragment())
        // Once per launch / sign-in: open Notice on top of Home unless "Don't show for a day" is on.
        if (!noticeShown) {
            noticeShown = true
            if (!skipNotice) openNoticeList()
        }
    }

    private val current: Fragment? get() = fm.findFragmentById(R.id.page_container)
    private val topName: String? get() = if (fm.backStackEntryCount == 0) null else fm.getBackStackEntryAt(fm.backStackEntryCount - 1).name

    private fun showRoot(fragment: Fragment) {
        fm.popBackStackImmediate(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
        fm.beginTransaction().replace(R.id.page_container, fragment).commitNow()
    }

    /**
     * Reordering is allowed so a pop followed by a push runs as one step: the page in between (e.g. Home) is not
     * shown on the way.
     */
    private fun push(fragment: Fragment, name: String) {
        fm.beginTransaction().setReorderingAllowed(true).replace(R.id.page_container, fragment).addToBackStack(name).commit()
    }

    /**
     * Opens a page directly above Home, replacing whatever tab / sidebar page was there. The pop is not run on its
     * own first, so Home does not flash up before the new page.
     */
    private fun openAboveHome(name: String, create: () -> Fragment) {
        if (topName == name) return
        fm.popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
        push(create(), name)
    }

    override fun openTab(tab: MainTab) {
        when (tab) {
            MainTab.HOME -> fm.popBackStackImmediate(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
            // The Products tab is the Approved listings page.
            MainTab.PRODUCTS -> openAboveHome(TAB_PREFIX + tab.name) { ApprovedProductsFragment() }
            // The Orders tab is also Delivery → Order list.
            MainTab.ORDERS -> openAboveHome(TAB_PREFIX + tab.name) { com.healthplus.app.ui.orders.OrdersFragment() }
            else -> openAboveHome(TAB_PREFIX + tab.name) { TabFragment.of(tab) }
        }
    }

    /** Opens a notice. From another notice (Previous/Next) it replaces it, so Back returns to the list. */
    override fun openNotice(id: Long) {
        if (topName == NOTICE_DETAIL) fm.popBackStack()
        push(NoticeDetailFragment.of(id), NOTICE_DETAIL)
    }

    override fun openNoticeList() {
        val inStack = (0 until fm.backStackEntryCount).any { fm.getBackStackEntryAt(it).name == NOTICE_LIST }
        if (inStack) fm.popBackStackImmediate(NOTICE_LIST, 0) else openAboveHome(NOTICE_LIST) { NoticeListFragment() }
    }

    override fun openDrawerItem(item: DrawerItem) {
        when (item) {
            DrawerItem.HOME -> openTab(MainTab.HOME)
            DrawerItem.PRODUCTS -> openTab(MainTab.PRODUCTS)
            // Delivery opens its bottom sheet from the sidebar; its Order list (the Orders tab) otherwise.
            DrawerItem.DELIVERY -> openTab(MainTab.ORDERS)
            DrawerItem.NOTICES -> openNoticeList()
            DrawerItem.SETTINGS -> openAboveHome("settings") { SettingsFragment() }
        }
    }

    override fun openUserPage(): Unit = openAboveHome("user") { UserFragment() }

    override fun openProductMenu(item: ProductMenuItem) {
        when (item) {
            ProductMenuItem.DUPLICATES -> openAboveHome("duplicates") { DuplicateProductsFragment() }
            ProductMenuItem.UNDER_REVIEW -> openAboveHome("under_review") { ReviewProductsFragment() }
            ProductMenuItem.PHOTOGRAPHY -> openAboveHome("photography") { PhotographyFragment() }
            ProductMenuItem.LOWEST_PRICE -> openAboveHome("lowest_price") { LowestPriceFragment() }
            // Approved listings is the Products tab.
            ProductMenuItem.APPROVED -> openTab(MainTab.PRODUCTS)
        }
    }

    override fun openDeliveryMenu(item: DeliveryMenuItem) {
        // Order list is the Orders tab of the bottom navigation.
        if (item == DeliveryMenuItem.ORDERS) return openTab(MainTab.ORDERS)
        openAboveHome("delivery_${item.name.lowercase()}") {
            when (item) {
                DeliveryMenuItem.METHOD -> com.healthplus.app.ui.delivery.DeliveryMethodFragment()
                DeliveryMenuItem.REGION -> com.healthplus.app.ui.delivery.RegionServiceFragment()
                else -> DeliveryFragment.of(item)
            }
        }
    }

    override fun openRegister() {
        if (current is RegisterFragment) return
        push(RegisterFragment(), "register")
    }

    /** Above the current page (Back returns to the listings). */
    override fun openHistory(productId: Long, kind: HistoryKind): Unit = push(HistoryFragment.of(productId, kind), "history")

    override fun openProductEdit(productId: Long): Unit = push(ProductEditFragment.of(productId), "product_edit")

    /** From another order (Previous / Next) it replaces it, so Back returns to the list. */
    override fun openOrder(id: Long, query: String) {
        if (topName == ORDER_DETAIL) fm.popBackStack()
        push(com.healthplus.app.ui.orders.OrderDetailFragment.of(id, query), ORDER_DETAIL)
    }

    override fun openOrderEdit(id: Long): Unit = push(com.healthplus.app.ui.orders.OrderEditFragment.of(id), "order_edit")

    override fun openRegionEdit(id: Long?): Unit = push(com.healthplus.app.ui.delivery.RegionEditFragment.of(id), "region_edit")

    override fun openOrderRules(): Unit = push(com.healthplus.app.ui.orders.OrderRulesFragment(), "order_rules")

    override fun openDraft(draftId: Long?): Unit = push(DraftFragment.of(draftId), "draft")

    override fun openTrashManagement(): Unit = push(TrashManagementFragment(), "trash_management")

    override fun back(): Unit = onBackPressedDispatcher.onBackPressed()

    private companion object {
        const val SPLASH_MILLIS = 1500L
        const val KEY_SPLASH = "splash_done"
        const val KEY_ROUTED = "routed_for"
        const val KEY_NOTICE_SHOWN = "notice_shown"
        const val TAB_PREFIX = "tab_"
        const val NOTICE_LIST = "notice_list"
        const val NOTICE_DETAIL = "notice_detail"
        const val ORDER_DETAIL = "order_detail"
    }
}

/** Launch screen: app icon centred on white, app name and version at the bottom. */
private fun splashView(context: Context): View = context.frame {
    setBackgroundColor(UiColors.White)
    isClickable = true
    addView(ImageView(context).apply { setImageResource(R.drawable.app_logo) }, flp(dp(160), dp(160), Gravity.CENTER))
    addView(context.vertical {
        gravity = Gravity.CENTER_HORIZONTAL
        addView(context.text(context.getString(R.string.app_name), 26, 0xFF1A3FB5.toInt(), bold = true))
        addView(context.text("v${BuildConfig.VERSION_NAME}", 12, UiColors.Grey))
    }, flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL) { bottomMargin = dp(48) })
}

