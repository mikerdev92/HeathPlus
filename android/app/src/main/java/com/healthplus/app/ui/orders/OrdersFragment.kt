package com.healthplus.app.ui.orders

import android.os.Bundle
import android.text.InputFilter
import android.view.inputmethod.EditorInfo
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.core.widget.doAfterTextChanged
import android.view.Gravity
import android.view.View
import android.widget.TextView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.fragment.app.viewModels
import com.healthplus.app.R
import com.healthplus.app.domain.Order
import com.healthplus.app.domain.OrderBadge
import com.healthplus.app.domain.OrderFilter
import com.healthplus.app.domain.OrderPeriod
import com.healthplus.app.domain.OrderSort
import com.healthplus.app.domain.OrderStatus
import com.healthplus.app.domain.ShopOperation
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.common.endSheet
import com.healthplus.app.ui.common.pagination
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.chip
import com.healthplus.app.ui.kit.circle
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.hideKeyboard
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.hScroll
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.outlineButton
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onBack
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.ShimmerKind
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.shimmerCompact
import com.healthplus.app.ui.kit.shimmerRows
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.MainTab
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteSearchHeader
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.ui.kit.loadFailedBox
import com.healthplus.app.ui.kit.offlineStrip
import com.healthplus.app.ui.kit.showOffline
import com.healthplus.app.ui.kit.toastResult
import com.healthplus.app.ui.messageRes
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.combine
import com.healthplus.app.ui.kit.tone

/**
 * Orders (bottom navigation) = Delivery → Order list: header with the sidebar button, page name, reload and
 * search; below it the status tabs Not processed / Paid order / Progressing / Request (with counts). The list
 * starts with the warning card; 50 orders a page, page numbers after the last one.
 */
@AndroidEntryPoint
class OrdersFragment : MainPageFragment() {
    private val vm: OrdersViewModel by viewModels()
    override val selectedTab get() = MainTab.ORDERS
    override val selectedItem get() = DrawerItem.DELIVERY

    private lateinit var tabBar: LinearLayout
    /** Warning card, then the orders: only the rows on screen are built (see LazyList). */
    private lateinit var lazy: LazyList
    private var lastKey: Any? = null
    private var shownHeader: Pair<Boolean, Boolean>? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        tabBar = ctx.vertical { setBackgroundColor(UiColors.White) }
        lazy = LazyList(ctx).apply { view.padDp(16, 0, 16, 16) }
        frame.hideNavWhileScrolling(lazy.view)
        frame.setBody(ctx.vertical {
            addView(tabBar)
            addView(lazy.view, lp(MATCH, 0, 1f))
        })
        onBack({ vm.headerSearch.value }) { vm.setHeaderSearch(false) }
        collect(combine(vm.headerSearch, vm.refreshing) { s, r -> s to r }) { (s, r) -> renderHeader(s, r) }
        collect(combine(vm.orders, vm.loading, vm.failure, vm.offlineSince) { _, _, _, _ -> }) { render() }
        collect(combine(vm.operation, vm.resuming) { _, _ -> }) { render() }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        shownHeader = null
        lastKey = null
    }

    private fun renderHeader(searching: Boolean, refreshing: Boolean) {
        // The search field is not rebuilt while open (it would lose the cursor).
        if (searching && shownHeader?.first == true) return
        shownHeader = searching to refreshing
        val ctx = requireContext()
        if (searching) {
            frame.setHeader(ctx.whiteSearchHeader(vm.query.value, vm::setQuery, { vm.setHeaderSearch(false) },
                getString(R.string.orders_search_hint)).view)
            return
        }
        val reload: View = if (refreshing) {
            ctx.shimmerCompact()
        } else {
            ctx.iconButton(R.drawable.ic_tb_refresh, UiColors.Title, getString(R.string.reload)) { vm.reload() }
        }
        val search = ctx.iconButton(R.drawable.ic_tb_search, UiColors.Title, getString(R.string.search)) { vm.setHeaderSearch(true) }
        frame.setHeader(whiteHeader(getString(R.string.tab_orders), actions = listOf(reload, search)).view)
    }

    private fun render() {
        val ctx = requireContext()
        val result = vm.orders.value
        val selected = OrderStatus.valueOf(vm.tab.value)
        // Tabs scroll sideways: the four labels and their counts do not fit side by side.
        tabBar.removeAllViews()
        tabBar.addView(ctx.hScroll(ctx.horizontal {
            padDp(4, 0)
            OrderStatus.entries.forEach { t ->
                val on = t == selected
                addView(ctx.vertical {
                    gravity = Gravity.CENTER_HORIZONTAL
                    background = selectable(ctx)
                    padDp(12, 0)
                    onClick { vm.setTab(t) }
                    addView(ctx.text(getString(t.label()) + " " + (result.counts[t] ?: 0), 14,
                        if (on) UiColors.Blue else UiColors.Title, bold = on, maxLines = 1) { padDp(0, 12) }, lp(WRAP, WRAP))
                    addView(View(ctx).apply { setBackgroundColor(if (on) UiColors.Blue else 0) }, lp(MATCH, dp(2)))
                }, lp(WRAP, WRAP))
            }
        }))
        tabBar.addView(ctx.divider())
        // Every tab but Not processed: Sort on the left, Filter on the right.
        if (selected != OrderStatus.NOT_PROCESSED) {
            tabBar.addView(sortFilterBar())
            tabBar.addView(ctx.divider())
        }

        val page = result.page
        val key = listOf(selected, vm.query.value, page.page, vm.sort.value, vm.ascending.value, vm.filter)
        val same = key == lastKey
        lastKey = key
        val head = mutableListOf<() -> View>()
        vm.offlineSince.value?.let { saved -> head += { ctx.offlineStrip(vm::reload).apply { showOffline(saved) } } }
        val failure = vm.failure.value
        if (failure != null && page.items.isEmpty()) {
            lazy.submit(head + listOf({ ctx.loadFailedBox(getString(failure.messageRes())) { vm.reload() } }), emptyList(), emptyList(), false)
            return
        }
        if (vm.loading.value && page.items.isEmpty()) {
            lazy.submit(head, ctx.shimmerRows(ShimmerKind.ORDER, 6), emptyList(), false)
            return
        }
        // The notice: on every tab while the shop is stopped or suspended; on Not processed while orders wait there.
        val op = vm.operation.value
        val showNotice = op?.running == false || op?.suspended == true ||
            (selected == OrderStatus.NOT_PROCESSED && (result.notProcessed > 0 || (op?.overdueOrders ?: 0) > 0))
        if (showNotice) head += {
            ctx.frame { padDp(0, 16, 0, 0); addView(notice(op), flp(MATCH, WRAP)) }
        }
        head += listOf(
            { ctx.text(resources.getQuantityString(R.plurals.orders_found, page.total, page.total), 13, UiColors.Grey) { padDp(0, 14, 0, 4) } },
        )
        if (page.items.isEmpty()) head += {
            ctx.text(getString(R.string.orders_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) }
        }
        val items: List<() -> View> = page.items.map { o -> { orderRow(o) } }
        val tail = mutableListOf<() -> View>()
        if (page.items.isNotEmpty()) tail += { ctx.divider() }
        if (page.totalPages > 1) tail += { ctx.pagination(page.page, page.totalPages, vm::setPage)!! }
        lazy.submit(head, items, tail, same)
    }

    /**
     * One order: number with the status and other badges at the top right; below it the creation time, accept
     * time, order price, requested delivery time and reason.
     */
    private fun orderRow(o: Order): View {
        val ctx = requireContext()
        return ctx.vertical {
            padDp(0, 12)
            // Details only for roles that may open them (the list is open to every order permission).
            if (com.healthplus.app.data.store.RoleAccess.orderDetails) {
                background = selectable(ctx)
                onClick { nav.openOrder(o.id, vm.query.value) }
            }
            addView(ctx.horizontal {
                gravity = Gravity.TOP
                addView(ctx.text(getString(R.string.order_number, o.number), 15, UiColors.Title, bold = true, maxLines = 1),
                    lp(0, WRAP, 1f).apply { rightMargin = dp(8) })
                // Badges wrap onto more lines at the right when there are several.
                addView(ctx.vertical {
                    gravity = Gravity.END
                    val chips = listOf(statusChip(o.status)) +
                        (if (o.pending) listOf(requireContext().text(getString(R.string.change_pending), 11, UiColors.Amber, bold = true, maxLines = 1) {
                            background = requireContext().roundedDp(tone(0xFFFFF4E5.toInt()), 4)
                            padDp(6, 2)
                        }) else emptyList()) +
                        o.badges.map { badgeChip(it) }
                    chips.chunked(2).forEachIndexed { i, row ->
                        addView(ctx.horizontal {
                            row.forEachIndexed { j, c -> addView(c, lp(WRAP, WRAP).apply { if (j > 0) leftMargin = dp(4) }) }
                        }, lp(WRAP, WRAP).apply { if (i > 0) topMargin = dp(4) })
                    }
                }, lp(WRAP, WRAP))
            })
            addView(line(R.string.order_created, o.createdAt), lp().apply { topMargin = dp(6) })
            addView(line(R.string.order_accepted, o.acceptedAt ?: getString(R.string.order_not_accepted),
                if (o.acceptedAt == null) UiColors.Amber else UiColors.Title))
            addView(line(R.string.order_price, "¥%.2f".format(o.price), UiColors.Price, bold = true))
            addView(line(R.string.order_delivery_request, o.deliveryRequestAt))
            addView(line(R.string.order_reason, o.reason ?: "—", maxLines = 2))
        }
    }

    private fun line(@StringRes label: Int, value: String, color: Int = UiColors.Title, bold: Boolean = false, maxLines: Int = 1): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.TOP
            addView(ctx.text(getString(label), 13, UiColors.Grey), lp(dp(112), WRAP))
            addView(ctx.text(value, 13, color, bold = bold, maxLines = maxLines), lp(0, WRAP, 1f))
            layoutParams = lp().apply { topMargin = dp(3) }
        }
    }

    /** Sort (current order and direction) on the left; Filter on the right, blue with a red dot while on. */
    private fun sortFilterBar(): View {
        val ctx = requireContext()
        val sort = OrderSort.valueOf(vm.sort.value)
        val filterOn = vm.filterOn
        return ctx.horizontal {
            setBackgroundColor(UiColors.White)
            padDp(4, 0)
            addView(ctx.horizontal {
                padDp(10, 8)
                gravity = Gravity.CENTER_VERTICAL
                background = selectable(ctx)
                onClick { showSortSheet() }
                addView(ctx.icon(R.drawable.ic_tb_arrows_sort, UiColors.Title, 18))
                addView(ctx.text(getString(sort.label()), 14) { padDp(6, 0, 0, 0) })
                addView(ctx.text(getString(directionLabel(vm.ascending.value)), 12, UiColors.Grey) { padDp(4, 0, 0, 0) })
                addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 16), lp(dp(16), dp(16)).apply { leftMargin = dp(2) })
            })
            addView(View(ctx), lp(0, 1, 1f))
            val color = if (filterOn) UiColors.Blue else UiColors.Title
            addView(ctx.horizontal {
                padDp(10, 8)
                gravity = Gravity.CENTER_VERTICAL
                background = selectable(ctx)
                onClick { showFilterSidebar() }
                addView(ctx.text(getString(R.string.filter), 14, color, bold = filterOn))
                addView(ctx.frame {
                    addView(ctx.icon(R.drawable.ic_tb_filter, color, 18), flp(dp(18), dp(18)))
                    if (filterOn) addView(View(ctx).apply { background = circle(UiColors.Price) }, flp(dp(6), dp(6), Gravity.TOP or Gravity.END))
                }, lp(dp(18), dp(18)).apply { leftMargin = dp(6) })
            })
        }
    }

    private fun directionLabel(ascending: Boolean): Int = if (ascending) R.string.sort_oldest_first else R.string.sort_newest_first

    /** Sort choices; the current one shows its direction and a ✓. Picking it again flips the direction. */
    private fun showSortSheet() {
        val current = OrderSort.valueOf(vm.sort.value)
        optionSheet(getString(R.string.order_sort_title), OrderSort.entries.map { s ->
            getString(s.label()) + if (s == current) "  " + getString(directionLabel(vm.ascending.value)) else ""
        }, OrderSort.entries.indexOf(current)) { vm.setSort(OrderSort.entries[it]) }
    }

    /**
     * Right sidebar, from the top: Creation time (a bottom sheet of periods), Product search (a search box and a
     * line on what it matches), then "Only preferential product orders" and "For bundled product orders only".
     * Reset and Filter at the bottom; nothing applies until Filter.
     */
    private fun showFilterSidebar() {
        val ctx = requireContext()
        var period = OrderPeriod.valueOf(vm.period.value)
        lateinit var dialog: android.app.Dialog
        val periodValue = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val search = ctx.plainField(getString(R.string.order_filter_product_hint), 15).apply {
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            filters = arrayOf(InputFilter.LengthFilter(PRODUCT_MAX))
            setText(vm.product.value)
        }
        val clear = ctx.icon(R.drawable.ic_tb_x, UiColors.Grey, 18).apply {
            contentDescription = getString(R.string.order_filter_clear)
            visibility = if (search.text.isEmpty()) View.GONE else View.VISIBLE
            onClick { search.setText("") }
        }
        search.doAfterTextChanged { clear.visibility = if (it.isNullOrEmpty()) View.GONE else View.VISIBLE }
        val preferential = AppCompatCheckBox(ctx).apply { isChecked = vm.preferentialOnly.value; isClickable = false }
        val bundled = AppCompatCheckBox(ctx).apply { isChecked = vm.bundledOnly.value; isClickable = false }
        fun refresh() { periodValue.text = getString(period.label()) }
        fun title(@StringRes res: Int) = ctx.text(getString(res), 13, UiColors.Grey)
        fun checkRow(box: AppCompatCheckBox, @StringRes label: Int): View = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44)
            padDp(10, 0, 16, 0)
            background = selectable(ctx)
            onClick { box.isChecked = !box.isChecked }
            addView(box)
            addView(ctx.text(getString(label), 15, UiColors.Title), lp(0, WRAP, 1f).apply { leftMargin = dp(2) })
        }
        val (footer, _) = ctx.footerButtons(getString(R.string.reset), getString(R.string.filter),
            onCancel = {
                period = OrderPeriod.ALL
                search.setText("")
                preferential.isChecked = false
                bundled.isChecked = false
                refresh()
            },
            onOk = {
                search.hideKeyboard()
                vm.applyFilter(OrderFilter(period, search.text.toString(), preferential.isChecked, bundled.isChecked))
                dialog.dismiss()
            })
        search.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) { search.hideKeyboard(); true } else false
        }
        val content = ctx.vertical {
            addView(ctx.text(getString(R.string.filter), 18, UiColors.Title, bold = true) { padDp(16) })
            addView(ctx.divider())
            addView(ctx.vScroll(ctx.vertical {
                padDp(0, 6)
                // Creation time
                addView(ctx.vertical {
                    padDp(16, 10)
                    addView(title(R.string.order_filter_created))
                    addView(ctx.horizontal {
                        gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = dp(44)
                        padDp(12, 0)
                        background = ctx.pressable(UiColors.White, 12, UiColors.Border)
                        onClick {
                            optionSheet(getString(R.string.order_filter_created), OrderPeriod.entries.map { getString(it.label()) },
                                OrderPeriod.entries.indexOf(period)) { period = OrderPeriod.entries[it]; refresh() }
                        }
                        addView(periodValue, lp(0, WRAP, 1f))
                        addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 18))
                    }, lp().apply { topMargin = dp(6) })
                })
                // Product search
                addView(ctx.vertical {
                    padDp(16, 10)
                    addView(title(R.string.order_filter_product))
                    addView(ctx.inputBox(search, 44) {
                        gravity = Gravity.CENTER_VERTICAL
                        addView(ctx.icon(R.drawable.ic_tb_search, UiColors.Grey, 18), 0, lp(dp(18), dp(18)).apply { rightMargin = dp(6) })
                        (search.layoutParams as? LinearLayout.LayoutParams)?.let { search.layoutParams = lp(0, WRAP, 1f) }
                        addView(clear, lp(dp(18), dp(18)).apply { leftMargin = dp(6) })
                    }, lp().apply { topMargin = dp(6) })
                    addView(ctx.text(getString(R.string.order_filter_product_desc), 12, UiColors.Grey) { padDp(0, 6, 0, 0) })
                })
                addView(checkRow(preferential, R.string.order_filter_preferential), lp().apply { topMargin = dp(4) })
                addView(checkRow(bundled, R.string.order_filter_bundled))
            }), lp(MATCH, 0, 1f))
            addView(ctx.divider())
            addView(footer)
        }
        refresh()
        dialog = track(ctx.endSheet(content))
    }

    /** Bottom sheet with a title and one choice per row; the current one is blue with a ✓. */
    private fun optionSheet(title: String, labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val ctx = requireContext()
        lateinit var sheet: android.app.Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            addView(ctx.text(title, 17, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            labels.forEachIndexed { i, label ->
                addView(ctx.divider())
                val on = i == selected
                addView(ctx.horizontal {
                    padDp(16, 14)
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectable(ctx)
                    onClick { onPick(i); sheet.dismiss() }
                    addView(ctx.text(label, 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                })
            }
        }
        sheet = track(ctx.bottomSheet(content))
    }

    private fun statusChip(s: OrderStatus): View = requireContext().statusChip(s)

    private fun badgeChip(b: OrderBadge): View = requireContext().badgeChip(b)

    /**
     * The shop's operation notice, from the server:
     * - stopped: red card with when and why, and Return to Operations (refused while overdue orders are left);
     * - suspended by the platform: grey card, nothing to do here;
     * - running: the warning, with the processing hours and the orders that are overdue or soon will be.
     * Before the first answer (or with nothing saved offline) the general warning shows.
     */
    private fun notice(op: ShopOperation?): View {
        val ctx = requireContext()
        val stopped = op != null && !op.running && !op.suspended
        val (bg, border, iconColor) = when {
            op?.suspended == true -> Triple(UiColors.PageGrey, UiColors.Border, UiColors.Grey)
            stopped -> Triple(tone(0xFFFDECEC.toInt()), tone(0xFFF3B9B7.toInt()), UiColors.Price)
            else -> Triple(tone(0xFFFFF6E5.toInt()), tone(0xFFF6D9A8.toInt()), UiColors.Amber)
        }
        val lines = mutableListOf<CharSequence>()
        val title: String
        when {
            op == null -> { title = getString(R.string.orders_notice) }
            op.suspended -> { title = getString(R.string.orders_shop_suspended) }
            stopped -> {
                title = getString(R.string.orders_shop_stopped)
                lines += if (op.stoppedAt != null) {
                    resources.getQuantityString(R.plurals.orders_stopped_detail, op.stoppedWithOrders, op.stoppedAt, op.stoppedWithOrders, op.processHours)
                } else getString(R.string.orders_notice)
                lines += if (op.overdueOrders > 0) {
                    resources.getQuantityString(R.plurals.orders_overdue_first, op.overdueOrders, op.overdueOrders)
                } else getString(R.string.orders_ready_to_return)
            }
            else -> {
                title = getString(R.string.orders_notice)
                lines += resources.getQuantityString(R.plurals.orders_process_within, op.processHours, op.processHours)
                if (op.overdueOrders > 0) lines += resources.getQuantityString(R.plurals.orders_overdue_now, op.overdueOrders, op.overdueOrders)
                if (op.dueSoon > 0) lines += resources.getQuantityString(R.plurals.orders_due_soon, op.dueSoon, op.dueSoon)
            }
        }
        return ctx.vertical {
            background = ctx.roundedDp(bg, 8, border)
            padDp(14, 12)
            addView(ctx.horizontal {
                gravity = Gravity.TOP
                addView(ctx.icon(R.drawable.ic_tb_alert_circle, iconColor, 20), lp(dp(20), dp(20)).apply { rightMargin = dp(8) })
                addView(ctx.vertical {
                    addView(ctx.text(title, 14, UiColors.Title, bold = stopped || op?.suspended == true) { setLineSpacing(0f, 1.2f) })
                    lines.forEach { line ->
                        addView(ctx.text(line, 13, UiColors.Title) { setLineSpacing(0f, 1.2f) }, lp().apply { topMargin = dp(4) })
                    }
                }, lp(0, WRAP, 1f))
            })
            addView(ctx.horizontal {
                if (op?.suspended != true && com.healthplus.app.data.store.RoleAccess.resumeOperations) {
                    val busy = vm.resuming.value
                    val label = getString(if (busy) R.string.orders_returning else R.string.orders_return_operations)
                    addView(ctx.outlineButton(label, if (busy) UiColors.Grey else UiColors.Blue, heightDp = 34, sizeSp = 13) {
                        if (busy) return@outlineButton
                        when {
                            // Running: nothing to resume (the server says so too); no request needed.
                            op?.running == true -> Toast.makeText(ctx, R.string.orders_shop_running, Toast.LENGTH_SHORT).show()
                            else -> vm.resume { r -> if (isAdded) requireContext().toastResult(r, R.string.orders_returned) }
                        }
                    }.wrapping(), lp(0, MATCH, 1f).apply { rightMargin = dp(8) })
                }
                addView(ctx.outlineButton(getString(R.string.orders_see_details), heightDp = 34, sizeSp = 13) { nav.openOrderRules() }.wrapping(),
                    lp(0, MATCH, 1f)) // both as tall as the taller one
            }, lp().apply { topMargin = dp(12) })
        }
    }
}

/** A long label (e.g. "Return to Operations" on a narrow phone or at a large font size) wraps instead of being cut. */
private fun TextView.wrapping(): TextView = apply {
    setSingleLine(false) // outlineButton makes it single-line, which ignores maxLines
    maxLines = 2
    ellipsize = android.text.TextUtils.TruncateAt.END
    minHeight = dp(34)
    padDp(8, 6)
}

fun android.content.Context.statusChip(s: OrderStatus): View {
    val (fg, bg) = when (s) {
        OrderStatus.NOT_PROCESSED -> UiColors.Amber to tone(0xFFFFF3E0.toInt())
        OrderStatus.PAID -> UiColors.Blue to UiColors.SoftBlue
        OrderStatus.ACCEPTED -> tone(0xFF0E8C8C.toInt()) to tone(0xFFE0F4F4.toInt())
        OrderStatus.PROGRESSING -> tone(0xFF2E9E5B.toInt()) to tone(0xFFE6F6EC.toInt())
        OrderStatus.REQUEST -> tone(0xFF7A4CD9.toInt()) to tone(0xFFF0EAFC.toInt())
    }
    return chip(getString(s.label()), fg, bg)
}

fun android.content.Context.badgeChip(b: OrderBadge): View {
    val (fg, bg) = when (b) {
        OrderBadge.EXCEPTION, OrderBadge.URGENT, OrderBadge.OVERDUE -> tone(0xFFD9433F.toInt()) to tone(0xFFFDECEC.toInt())
        OrderBadge.CANCEL_REQUEST, OrderBadge.RETURN_REQUEST -> tone(0xFF7A4CD9.toInt()) to tone(0xFFF0EAFC.toInt())
        OrderBadge.CASH_ON_DELIVERY, OrderBadge.FIRST_ORDER -> UiColors.Grey to UiColors.PageGrey
    }
    return chip(getString(b.label()), fg, bg)
}

@StringRes
fun OrderPeriod.label(): Int = when (this) {
    OrderPeriod.ALL -> R.string.order_period_all
    OrderPeriod.TODAY -> R.string.order_period_today
    OrderPeriod.DAYS_3 -> R.string.order_period_3
    OrderPeriod.DAYS_7 -> R.string.order_period_7
    OrderPeriod.DAYS_30 -> R.string.order_period_30
}

private const val PRODUCT_MAX = 40

@StringRes
fun OrderSort.label(): Int = when (this) {
    OrderSort.CREATED -> R.string.order_sort_created
    OrderSort.UPDATED -> R.string.order_sort_updated
    OrderSort.ARRIVAL -> R.string.order_sort_arrival
}

@StringRes
fun OrderStatus.label(): Int = when (this) {
    OrderStatus.NOT_PROCESSED -> R.string.orders_tab_not_processed
    OrderStatus.PAID -> R.string.orders_tab_paid
    OrderStatus.ACCEPTED -> R.string.orders_tab_accepted
    OrderStatus.PROGRESSING -> R.string.orders_tab_progressing
    OrderStatus.REQUEST -> R.string.orders_tab_request
}

@StringRes
fun OrderBadge.label(): Int = when (this) {
    OrderBadge.EXCEPTION -> R.string.order_badge_exception
    OrderBadge.URGENT -> R.string.order_badge_urgent
    OrderBadge.OVERDUE -> R.string.order_badge_overdue
    OrderBadge.CASH_ON_DELIVERY -> R.string.order_badge_cod
    OrderBadge.FIRST_ORDER -> R.string.order_badge_first
    OrderBadge.CANCEL_REQUEST -> R.string.order_badge_cancel
    OrderBadge.RETURN_REQUEST -> R.string.order_badge_return
}
