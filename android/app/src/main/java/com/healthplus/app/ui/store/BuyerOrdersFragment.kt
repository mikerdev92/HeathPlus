package com.healthplus.app.ui.store

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.healthplus.app.ui.kit.ShimmerKind
import com.healthplus.app.ui.kit.shimmer
import com.healthplus.app.ui.kit.shimmerFooter
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.data.remote.SyncStatus
import com.healthplus.app.data.remote.shop.BuyerOrderDto
import com.healthplus.app.data.store.StoreRepository
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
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
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.messageRes
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class BuyerOrdersState(
    val tab: BuyerTab,
    val items: List<BuyerOrderDto> = emptyList(),
    val counts: Map<String, Long> = emptyMap(),
    val total: Long = 0,
    val page: Int = 0,
    val loading: Boolean = false,
    val status: SyncStatus = SyncStatus(),
)

@HiltViewModel
class BuyerOrdersViewModel @Inject constructor(val store: StoreRepository, handle: SavedStateHandle) : ViewModel() {
    val state = MutableStateFlow(BuyerOrdersState(runCatching { BuyerTab.valueOf(handle.get<String>("tab") ?: "ALL") }.getOrDefault(BuyerTab.ALL)))
    private var job: Job? = null

    init { reload() }

    fun setTab(tab: BuyerTab) { state.value = state.value.copy(tab = tab); reload() }

    fun reload() {
        job?.cancel()
        state.value = state.value.copy(items = emptyList(), page = 0, total = 0)
        loadMore()
    }

    fun loadMore() {
        val s = state.value
        if (job?.isActive == true || (s.page > 0 && s.items.size >= s.total)) return
        state.value = s.copy(loading = true)
        job = viewModelScope.launch {
            val l = store.orders(s.tab.name, s.page + 1)
            val cur = state.value
            val d = l.data
            state.value = if (d != null) {
                cur.copy(items = cur.items + d.page.items, counts = d.counts, total = d.page.total, page = s.page + 1, loading = false,
                    status = SyncStatus(savedAt = if (l.fromCache) l.savedAt else null, failure = l.failure, hasData = true))
            } else cur.copy(loading = false, status = SyncStatus(failure = l.failure, hasData = cur.items.isNotEmpty()))
        }
    }
}

/** My orders (bottom tab): All / To pay / To ship / To receive / To review / Completed / Canceled, with actions on each order. */
@AndroidEntryPoint
class BuyerOrdersFragment : MainPageFragment() {
    private val vm: BuyerOrdersViewModel by viewModels()
    override val selectedUserTab get() = UserTab.ORDERS
    override val selectedUserItem get() = UserDrawerItem.ORDERS

    private lateinit var tabs: LinearLayout
    private lateinit var list: LinearLayout
    private lateinit var footer: LinearLayout
    private lateinit var actions: BuyerOrderActions
    private var tabsScroll: android.widget.HorizontalScrollView? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        actions = BuyerOrderActions(ctx, vm.store, vm.viewModelScope, { track(it) }) { if (view != null) vm.reload() }
        frame.setHeader(whiteHeader(getString(R.string.mp_my_orders)).view)
        tabs = ctx.horizontal { padDp(4, 0) }
        list = ctx.vertical { padDp(12, 10, 12, 0) }
        footer = ctx.vertical { gravity = Gravity.CENTER_HORIZONTAL; padDp(0, 12) }
        val offline = ctx.offlineStrip(vm::reload)
        val scroll = ctx.vScroll(ctx.vertical {
            addView(offline, lp())
            addView(list, lp())
            addView(footer, lp())
        }).apply { setBackgroundColor(UiColors.PageGrey) }
        scroll.viewTreeObserver.addOnScrollChangedListener { if (view != null && !scroll.canScrollVertically(1)) vm.loadMore() }
        frame.hideNavWhileScrolling(scroll)
        frame.setBody(ctx.vertical {
            addView(ctx.hScroll(tabs).also { tabsScroll = it; it.setBackgroundColor(UiColors.White) }, lp(MATCH, ctx.dp(44)))
            addView(ctx.divider())
            addView(scroll, lp(MATCH, 0, 1f))
        })
        var shown: List<BuyerOrderDto>? = null
        collect(vm.state) { s ->
            renderTabs(s)
            offline.showOffline(s.status.savedAt)
            if (s.loading && s.items.isEmpty()) {
                shown = null
                list.removeAllViews()
                list.addView(ctx.shimmer(ShimmerKind.ORDER, 5))
            } else if (shown !== s.items) {
                shown = s.items
                list.removeAllViews()
                s.items.forEachIndexed { i, o -> list.addView(orderCard(o), lp().apply { if (i > 0) topMargin = ctx.dp(10) }) }
            }
            footer.removeAllViews()
            val f = s.status.failure
            when {
                s.loading && s.items.isNotEmpty() -> footer.addView(ctx.shimmerFooter(), lp(MATCH, WRAP))
                s.loading -> {}
                f != null && s.items.isEmpty() -> footer.addView(ctx.loadFailedBox(getString(f.messageRes()), vm::reload), lp(MATCH, WRAP))
                s.page > 0 && s.items.isEmpty() -> footer.addView(ctx.vertical {
                    gravity = Gravity.CENTER_HORIZONTAL
                    padDp(0, 50)
                    addView(ctx.icon(R.drawable.ic_tb_receipt, UiColors.Disabled, 48))
                    addView(ctx.text(getString(R.string.bo_empty), 14, UiColors.Grey), lp(WRAP, WRAP).apply { topMargin = ctx.dp(10) })
                    addView(ctx.text(getString(R.string.cart_go_shopping), 14, UiColors.OnColor, bold = true) {
                        gravity = Gravity.CENTER; padDp(24, 0)
                        background = ctx.pressable(UiColors.Blue, 20)
                        onClick { nav.openUserTab(UserTab.HOME) }
                    }, lp(WRAP, ctx.dp(40)).apply { topMargin = ctx.dp(14) })
                })
                s.page > 0 && s.items.size >= s.total -> footer.addView(ctx.text(getString(R.string.sp_end), 12, UiColors.Grey), lp(WRAP, WRAP))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Back from an order's page: its state may have changed.
        if (vm.state.value.page > 0) vm.reload()
    }

    private fun renderTabs(s: BuyerOrdersState) {
        val ctx = requireContext()
        tabs.removeAllViews()
        BuyerTab.entries.forEach { t ->
            val selected = t == s.tab
            val count = s.counts[t.name] ?: 0
            val label = getString(t.label) + if (count > 0 && t != BuyerTab.ALL && t != BuyerTab.COMPLETED && t != BuyerTab.CANCELED) " $count" else ""
            tabs.addView(ctx.vertical {
                gravity = Gravity.CENTER
                if (selected) post { tabsScroll?.let { s -> s.smoothScrollTo((left - (s.width - width) / 2).coerceAtLeast(0), 0) } }
                padDp(12, 0)
                onClick { if (!selected) vm.setTab(t) }
                addView(ctx.text(label, 14, if (selected) UiColors.Blue else UiColors.Title, bold = selected, maxLines = 1) { gravity = Gravity.CENTER }, lp(WRAP, 0, 1f))
                addView(android.view.View(ctx).apply { setBackgroundColor(if (selected) UiColors.Blue else 0) }, lp(ctx.dp(24), ctx.dp(3)))
            }, lp(WRAP, ctx.dp(44)))
        }
    }

    private fun orderCard(o: BuyerOrderDto): View {
        val ctx = requireContext()
        return ctx.card {
            onClick { nav.openBuyerOrder(o.id) }
            background = ctx.pressable(UiColors.White, 14)
            addView(ctx.horizontal {
                addView(ctx.icon(R.drawable.ic_tb_building_store, UiColors.Title, 16))
                addView(ctx.text(o.shopName, 14, UiColors.Title, bold = true, maxLines = 1), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(6) })
                addView(ctx.text(getString(o.tabLabel()), 13, o.tabColor(), bold = true, maxLines = 1))
            })
            o.items.take(2).forEach { item ->
                addView(ctx.horizontal {
                    addView(ctx.storeImage(item.kind, null, 20), lp(ctx.dp(48), ctx.dp(48)))
                    addView(ctx.text(item.name, 13, UiColors.Title, maxLines = 2), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(10) })
                    addView(ctx.vertical {
                        gravity = Gravity.END
                        addView(ctx.text(money(item.unitPrice), 13, UiColors.Title, maxLines = 1), lp(WRAP, WRAP))
                        addView(ctx.text("×${item.quantity}", 12, UiColors.Grey), lp(WRAP, WRAP))
                    })
                }, lp().apply { topMargin = ctx.dp(10) })
            }
            if (o.items.size > 2) addView(ctx.text(getString(R.string.bo_more_items, o.items.size - 2), 12, UiColors.Grey), lp().apply { topMargin = ctx.dp(6) })
            addView(ctx.horizontal {
                addView(ctx.text(shortTime(o.createdAt), 12, UiColors.Grey, maxLines = 1), lp(0, WRAP, 1f))
                addView(ctx.text(getString(R.string.bo_total_items, o.itemCount) + "  ", 12, UiColors.Grey, maxLines = 1))
                addView(ctx.text(money(o.total), 15, UiColors.Title, bold = true, maxLines = 1))
            }, lp().apply { topMargin = ctx.dp(10) })
            val buttons = actions.buttons(o)
            if (buttons.childCount > 0) addView(buttons, lp().apply { topMargin = ctx.dp(10) })
        }
    }
}
