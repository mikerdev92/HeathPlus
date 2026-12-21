package com.healthplus.app.ui.notify

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.healthplus.app.ui.kit.ShimmerKind
import com.healthplus.app.ui.kit.shimmer
import com.healthplus.app.ui.kit.shimmerFooter
import androidx.fragment.app.viewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.data.notify.NotificationRepository
import com.healthplus.app.data.remote.SyncStatus
import com.healthplus.app.data.remote.shop.NotificationDto
import com.healthplus.app.data.store.AppMode
import com.healthplus.app.domain.ProductMenuItem
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.hScroll
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.loadFailedBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.offlineStrip
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.showOffline
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.AdMenuItem
import com.healthplus.app.ui.main.CensorMenuItem
import com.healthplus.app.ui.main.FeedbackMenuItem
import com.healthplus.app.ui.main.FinanceMenuItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.MainTab
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.ReduceMenuItem
import com.healthplus.app.ui.messageRes
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.ui.store.shortTime
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import javax.inject.Inject

/** All, My orders (as a buyer: USER) or My shop (SHOP; only for shop owners). */
enum class NotificationTab(val audience: String?, val label: Int) {
    ALL(null, R.string.notif_tab_all), ORDERS("USER", R.string.notif_tab_orders), SHOP("SHOP", R.string.notif_tab_shop)
}

data class NotificationsState(
    val tab: NotificationTab = NotificationTab.ALL,
    val items: List<NotificationDto> = emptyList(),
    val total: Long = 0,
    val page: Int = 0,
    val loading: Boolean = false,
    val status: SyncStatus = SyncStatus(),
)

@HiltViewModel
class NotificationsViewModel @Inject constructor(private val repo: NotificationRepository) : ViewModel() {
    val state = MutableStateFlow(NotificationsState())
    val unread = repo.unread
    private var job: Job? = null

    init {
        reload()
        // Something new arrived (seen by the minute poll) or everything was marked read: show it.
        viewModelScope.launch { repo.version.drop(1).collect { reload() } }
    }

    fun setTab(tab: NotificationTab) {
        state.value = NotificationsState(tab = tab)
        reload()
    }

    fun reload() {
        job?.cancel()
        state.value = NotificationsState(tab = state.value.tab)
        loadMore()
    }

    fun loadMore() {
        val s = state.value
        if (job?.isActive == true || (s.page > 0 && s.items.size >= s.total)) return
        state.value = s.copy(loading = true)
        job = viewModelScope.launch {
            val l = repo.page(s.tab.audience, s.page + 1)
            val cur = state.value
            val d = l.data
            state.value = if (d != null) cur.copy(items = cur.items + d.items, total = d.total, page = s.page + 1, loading = false,
                status = SyncStatus(savedAt = if (l.fromCache) l.savedAt else null, failure = l.failure, hasData = true))
            else cur.copy(loading = false, status = SyncStatus(failure = l.failure, hasData = cur.items.isNotEmpty()))
        }
    }

    fun open(n: NotificationDto) {
        if (n.read) return
        state.value = state.value.let { s -> s.copy(items = s.items.map { if (it.id == n.id) it.copy(read = true) else it }) }
        viewModelScope.launch { repo.markRead(n.id) }
    }

    fun readAll() {
        val newest = state.value.items.maxOfOrNull { it.id }
        state.value = state.value.let { s -> s.copy(items = s.items.map { it.copy(read = true) }) }
        viewModelScope.launch { repo.markAllRead(newest) }
    }
}

/**
 * Notifications (the bell): what happened to the user's orders and, for shop owners, to their shop. Newest first,
 * unread in bold with a dot; tapping one marks it read and opens what it is about. Works offline with the last list.
 */
@AndroidEntryPoint
class NotificationsFragment : MainPageFragment() {
    private val vm: NotificationsViewModel by viewModels()
    private lateinit var tabs: LinearLayout

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        val readAll = ctx.text(getString(R.string.notif_mark_all), 14, UiColors.Blue, bold = true, maxLines = 1) {
            gravity = Gravity.CENTER
            padDp(10, 0)
            background = ctx.pressable(UiColors.White, 8)
            onClick { vm.readAll() }
        }
        frame.setHeader(whiteHeader(getString(R.string.notif_title), actions = listOf(readAll), onBack = { nav.back() }).view)
        tabs = ctx.horizontal { padDp(4, 0) }
        val list = ctx.vertical { padDp(12) }
        val footer = ctx.vertical { gravity = Gravity.CENTER_HORIZONTAL; padDp(0, 12) }
        val offline = ctx.offlineStrip(vm::reload)
        val scroll = ctx.vScroll(ctx.vertical {
            addView(offline, lp())
            addView(list, lp())
            addView(footer, lp())
        }).apply { setBackgroundColor(UiColors.PageGrey) }
        scroll.viewTreeObserver.addOnScrollChangedListener { if (view != null && !scroll.canScrollVertically(1)) vm.loadMore() }
        frame.hideNavWhileScrolling(scroll)
        frame.setBody(ctx.vertical {
            // Only shop owners have a shop inbox; everyone else needs no tabs.
            if (AppMode.hasShop == true) addView(ctx.hScroll(tabs).also { it.setBackgroundColor(UiColors.White) }, lp(MATCH, ctx.dp(44)))
            addView(scroll, lp(MATCH, 0, 1f))
        })
        collect(vm.unread) { n -> readAll.alpha = if (n > 0) 1f else 0.4f; readAll.isEnabled = n > 0 }
        collect(vm.state) { s ->
            renderTabs(s.tab)
            offline.showOffline(s.status.savedAt)
            list.removeAllViews()
            if (s.loading && s.items.isEmpty()) list.addView(ctx.shimmer(ShimmerKind.LIST, 6))
            else s.items.forEachIndexed { i, n -> list.addView(row(n), lp().apply { if (i > 0) topMargin = ctx.dp(8) }) }
            footer.removeAllViews()
            val f = s.status.failure
            when {
                s.loading && s.items.isNotEmpty() -> footer.addView(ctx.shimmerFooter(), lp(MATCH, WRAP))
                s.loading -> {}
                f != null && s.items.isEmpty() -> footer.addView(ctx.loadFailedBox(getString(f.messageRes()), vm::reload), lp(MATCH, WRAP))
                s.page > 0 && s.items.isEmpty() -> footer.addView(ctx.vertical {
                    gravity = Gravity.CENTER_HORIZONTAL
                    padDp(0, 50)
                    addView(ctx.icon(R.drawable.ic_tb_bell, UiColors.Disabled, 48))
                    addView(ctx.text(getString(R.string.notif_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER }, lp(WRAP, WRAP).apply { topMargin = ctx.dp(10) })
                })
            }
        }
    }

    private fun renderTabs(selectedTab: NotificationTab) {
        val ctx = requireContext()
        tabs.removeAllViews()
        NotificationTab.entries.forEach { t ->
            val selected = t == selectedTab
            tabs.addView(ctx.vertical {
                gravity = Gravity.CENTER
                padDp(12, 0)
                onClick { if (!selected) vm.setTab(t) }
                addView(ctx.text(getString(t.label), 14, if (selected) UiColors.Blue else UiColors.Title, bold = selected, maxLines = 1) { gravity = Gravity.CENTER }, lp(WRAP, 0, 1f))
                addView(View(ctx).apply { setBackgroundColor(if (selected) UiColors.Blue else 0) }, lp(ctx.dp(24), ctx.dp(3)))
            }, lp(WRAP, ctx.dp(44)))
        }
    }

    private fun row(n: NotificationDto): View {
        val ctx = requireContext()
        val d = ctx.describe(n)
        return ctx.horizontal {
            background = ctx.pressable(UiColors.White, 14)
            padDp(12)
            onClick {
                vm.open(n)
                go(n)
            }
            addView(ctx.frame {
                background = ctx.roundedDp(if (n.read) UiColors.PageGrey else UiColors.SoftBlue, 20)
                addView(ctx.icon(iconOf(n), if (n.read) UiColors.Grey else UiColors.Blue, 20), android.widget.FrameLayout.LayoutParams(ctx.dp(20), ctx.dp(20), Gravity.CENTER))
            }, lp(ctx.dp(40), ctx.dp(40)))
            addView(ctx.vertical {
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ctx.text(d.title, 15, if (n.read) UiColors.Grey else UiColors.Title, bold = !n.read, maxLines = 1), lp(0, WRAP, 1f))
                    if (!n.read) addView(View(ctx).apply { background = ctx.roundedDp(UiColors.Price, 4) }, lp(ctx.dp(8), ctx.dp(8)).apply { leftMargin = ctx.dp(6) })
                })
                addView(ctx.text(d.text, 13, UiColors.Grey, maxLines = 4), lp().apply { topMargin = ctx.dp(2) })
                addView(ctx.text(shortTime(n.createdAt), 12, UiColors.Disabled, maxLines = 1), lp().apply { topMargin = ctx.dp(4) })
            }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(12) })
        }
    }

    /** Opens what the notification is about; a shop one switches to the shop side first (and the reverse). */
    private fun go(n: NotificationDto) {
        val id = n.linkId?.toLongOrNull()
        if (n.audience == "USER") {
            if (id == null) return
            if (!AppMode.isUser) nav.switchToUser()
            // The link is the product for an answered question, the order otherwise.
            if (n.type == "QUESTION_ANSWERED" || n.type == "QUESTION_REJECTED") nav.openStoreProduct(id) else nav.openBuyerOrder(id)
            return
        }
        if (AppMode.hasShop != true) return
        if (AppMode.isUser) nav.switchToShop()
        when (n.type) {
            "ORDER_NEW", "ORDER_PAID", "ORDER_CANCELED_BY_BUYER", "ORDER_RECEIVED" -> id?.let { nav.openOrder(it, "") }
            "PRODUCT_APPROVED", "LISTING_BANNED", "LISTING_UNBANNED" -> nav.openProductMenu(ProductMenuItem.APPROVED)
            "PRODUCT_REJECTED" -> nav.openProductMenu(ProductMenuItem.UNDER_REVIEW)
            "MIN_PRICE_APPROVED", "MIN_PRICE_REJECTED" -> nav.openProductMenu(ProductMenuItem.LOWEST_PRICE)
            "PHOTO_STATUS" -> nav.openProductMenu(ProductMenuItem.PHOTOGRAPHY)
            "BILL_CONFIRMED" -> nav.openFinanceMenu(FinanceMenuItem.BILLS)
            "DEPOSIT_COMPLETED", "DEPOSIT_FAILED" -> nav.openDepositHistory()
            "AD_STATUS" -> if (n.params["status"] in setOf("SUBMITTED", "UNDER_REVIEW", "APPROVED")) nav.openCensorMenu(CensorMenuItem.NOTICE_NEWS)
                else nav.openAdMenu(AdMenuItem.NOTICE_NEWS)
            "CLASSIFICATION_APPROVED", "CLASSIFICATION_REJECTED" -> nav.openAdMenu(AdMenuItem.CLASSIFICATION)
            "PREFERENTIAL_APPROVED", "PREFERENTIAL_REJECTED" -> nav.openReduceMenu(ReduceMenuItem.NORMAL)
            "LOWEST_APPROVED", "LOWEST_REJECTED" -> nav.openReduceMenu(ReduceMenuItem.LOWEST)
            "REVIEW_PUBLISHED" -> nav.openFeedbackMenu(FeedbackMenuItem.PRODUCT)
            "SUGGESTION_REPLY" -> id?.let { nav.openThreadChat(it) }
            "RETURN_REQUESTED" -> nav.openReturnRequests()
            else -> nav.openTab(MainTab.HOME)
        }
    }
}
