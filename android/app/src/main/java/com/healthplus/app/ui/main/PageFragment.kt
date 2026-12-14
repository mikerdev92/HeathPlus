package com.healthplus.app.ui.main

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
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.circle
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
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
    protected lateinit var frame: PageFrame
    private val openPopups = mutableListOf<Dialog>()
    private val openModals = mutableListOf<MainAreaModal>()

    protected open val selectedTab: MainTab? get() = null
    protected open val withDrawer: Boolean get() = true
    /** The "Don't show for a day" strip appears only on the Notice page. */
    protected open val showStrip: Boolean get() = false
    protected open val blueStatusBar: Boolean get() = false
    /** False for pages with their own footer: no notice panel or navigation bar. */
    protected open val showBottomArea: Boolean get() = true

    abstract fun build(frame: PageFrame, savedInstanceState: Bundle?)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        frame = PageFrame(requireContext(), withDrawer)
        frame.setTabs(selectedTab) { nav.openTab(it) }
        return frame
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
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

@HiltViewModel
class DrawerViewModel @Inject constructor(
    private val users: UserRepository,
    private val auth: AuthRepository,
    shop: ShopRepository,
) : ViewModel() {
    val profile: StateFlow<UserDto?> = users.profile

    /** Counts for the Products bottom sheet (example data). */
    val productMenu: List<Pair<ProductMenuItem, Int>> = shop.productMenuCounts()

    init {
        // Always refresh: the cached profile shows meanwhile (and stays when offline).
        viewModelScope.launch { users.refresh() }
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
    private var productsOpen = false
    private var deliveryOpen = false
    private var reduceOpen = false
    private var adOpen = false
    private var censorOpen = false
    private var statsOpen = false
    private var financeOpen = false
    private var feedbackOpen = false
    private var suggestionOpen = false

    /** The page's normal white header. */
    protected fun whiteHeader(title: String, actions: List<View> = emptyList(), onBack: (() -> Unit)? = null): Header =
        requireContext().whiteHeader(title, onMenu = { frame.openDrawer() }, actions = actions, onBack = onBack)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        onBack({ frame.isDrawerOpen() }) { frame.closeDrawer() }
        collect(drawerVm.profile) { buildDrawer(it) }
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
        frame.drawer.addView(ctx.divider())
        DrawerItem.entries.forEach { item ->
            frame.drawer.addView(drawerRow(item, selected = item == selectedItem) {
                // Products, Delivery, Reduce service and Ad manage: the sidebar stays open; their sheet shows above it.
                if (item == DrawerItem.PRODUCTS) {
                    showProductsSheet()
                } else if (item == DrawerItem.DELIVERY) {
                    showDeliverySheet()
                } else if (item == DrawerItem.REDUCE) {
                    showReduceSheet()
                } else if (item == DrawerItem.AD) {
                    showAdSheet()
                } else if (item == DrawerItem.CENSOR) {
                    showCensorSheet()
                } else if (item == DrawerItem.STATS) {
                    showStatsSheet()
                } else if (item == DrawerItem.FINANCE) {
                    showFinanceSheet()
                } else if (item == DrawerItem.FEEDBACK) {
                    showFeedbackSheet()
                } else if (item == DrawerItem.SUGGESTION_BOX) {
                    showSuggestionSheet()
                } else {
                    frame.closeDrawer(animate = false)
                    nav.openDrawerItem(item)
                }
            })
        }
    }

    /** Top of the sidebar: avatar, name, CID / Net ID, the logout icon and the User page button. */
    private fun drawerUserHeader(profile: UserDto?): View {
        val ctx = requireContext()
        val name = profile?.displayName?.takeIf { it.isNotBlank() } ?: profile?.netId
        return ctx.vertical {
            setBackgroundColor(0xFFF5F7FA.toInt())
            padDp(16)
            addView(ctx.horizontal {
                addView(ctx.text((name?.firstOrNull() ?: '?').uppercase(), 20, UiColors.White, bold = true) {
                    gravity = Gravity.CENTER
                    background = circle(UiColors.Blue)
                }, lp(dp(48), dp(48)))
                addView(ctx.vertical {
                    addView(ctx.text(name ?: getString(R.string.profile_unavailable), 16, UiColors.Title, bold = true, maxLines = 1))
                    if (profile != null) {
                        addView(ctx.text(listOfNotNull(profile.cid, profile.netId).joinToString(" · "), 13, UiColors.Grey, maxLines = 1))
                    }
                }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
                addView(ctx.iconButton(R.drawable.ic_tb_logout, UiColors.Title, getString(R.string.logout)) { confirmLogout() })
            })
            addView(ctx.outlineButton(getString(R.string.user_page), UiColors.Blue) {
                frame.closeDrawer(animate = false)
                nav.openUserPage()
            }, lp(MATCH, dp(40)).apply { topMargin = dp(12) })
        }
    }

    /** Compact full-width sidebar row: icon, label and ">", highlighted when selected. */
    private fun drawerRow(item: DrawerItem, selected: Boolean, onClick: () -> Unit): View {
        val ctx = requireContext()
        val color = if (selected) UiColors.Blue else UiColors.Title
        return ctx.horizontal {
            padDp(16, 0)
            background = ctx.let { c ->
                if (selected) com.healthplus.app.ui.kit.rounded(UiColors.SoftBlue, 0f) else com.healthplus.app.ui.kit.selectable(c)
            }
            onClick(onClick)
            addView(ctx.icon(item.icon, color, 20))
            addView(ctx.text(getString(item.label), 15, color, bold = selected), lp(0, WRAP, 1f).apply { leftMargin = dp(14) })
            addView(ctx.icon(R.drawable.ic_tb_chevron_right, UiColors.Grey, 18))
            layoutParams = lp(MATCH, dp(44))
        }
    }

    /** Bottom sheet from the sidebar's Products item: duplicates, approved, under review, photography, lowest price. */
    private fun showProductsSheet() {
        val ctx = requireContext()
        productsOpen = true
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            drawerVm.productMenu.forEachIndexed { i, (item, count) ->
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
            DeliveryMenuItem.entries.forEachIndexed { i, item ->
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
            ReduceMenuItem.entries.forEachIndexed { i, item ->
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
            AdMenuItem.entries.forEachIndexed { i, item ->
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
            CensorMenuItem.entries.forEachIndexed { i, item ->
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
            StatsMenuItem.entries.forEachIndexed { i, item ->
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
            FinanceMenuItem.entries.forEachIndexed { i, item ->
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
            FeedbackMenuItem.entries.forEachIndexed { i, item ->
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
            SuggestionBoxItem.entries.forEachIndexed { i, item ->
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
