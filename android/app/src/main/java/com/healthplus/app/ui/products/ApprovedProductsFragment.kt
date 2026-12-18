package com.healthplus.app.ui.products

import com.healthplus.app.ui.kit.toastResult
import android.app.Dialog
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.fragment.app.viewModels
import com.healthplus.app.R
import com.healthplus.app.domain.Listing
import com.healthplus.app.domain.ListingVariant
import com.healthplus.app.domain.ListingFilter
import com.healthplus.app.domain.ListingSort
import com.healthplus.app.domain.ListingStatus
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.common.confirmPopup
import com.healthplus.app.ui.common.sheetRow
import com.healthplus.app.ui.common.endSheet
import com.healthplus.app.ui.common.pagination
import com.healthplus.app.ui.common.showTooltip
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.circle
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.hScroll
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onBack
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.ShimmerKind
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.shimmerCompact
import com.healthplus.app.ui.kit.shimmerRows
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.setError
import com.healthplus.app.ui.kit.spring
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.MainTab
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteSearchHeader
import com.healthplus.app.ui.navigation.HistoryKind
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.ui.kit.loadFailedBox
import com.healthplus.app.ui.kit.offlineStrip
import com.healthplus.app.ui.kit.showOffline
import com.healthplus.app.ui.messageRes
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.merge
import com.healthplus.app.ui.kit.tone

/**
 * Approved listings: the Products tab (also opened from Products sheet → Approved listings).
 * Header: sidebar button, title, reload and search icons. Below: status tabs (All, Selling, Banned, Trash),
 * product type tabs, then Sort (left, opens a bottom sheet) and Filter (right, opens a right sidebar),
 * then the list with pagination.
 */
@AndroidEntryPoint
class ApprovedProductsFragment : MainPageFragment() {
    private val csv = com.healthplus.app.ui.common.CsvDownload(this)
    private val vm: ApprovedProductsViewModel by viewModels()
    override val selectedTab get() = MainTab.PRODUCTS
    override val selectedItem get() = DrawerItem.PRODUCTS

    private lateinit var topBar: LinearLayout
    private lateinit var offline: android.widget.TextView
    private lateinit var lazy: LazyList
    private var lastPageKey: Any? = null
    private var shownHeader: Pair<Boolean, Boolean>? = null
    /** Listing whose Price / Inventory modal is open (kept across rotation). */
    private var pricing: Long? = null
    private var stocking: Long? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        pricing = savedInstanceState?.getLong(KEY_PRICING, -1)?.takeIf { it >= 0 }
        stocking = savedInstanceState?.getLong(KEY_STOCKING, -1)?.takeIf { it >= 0 }
        topBar = ctx.vertical()
        lazy = LazyList(ctx).apply { view.padDp(16, 0) }
        frame.hideNavWhileScrolling(lazy.view)
        offline = ctx.offlineStrip { vm.reload() }
        frame.setBody(ctx.vertical {
            addView(topBar)
            addView(ctx.divider())
            addView(offline, lp(MATCH, WRAP))
            addView(lazy.view, lp(MATCH, 0, 1f))
        })
        onBack({ vm.headerSearch.value }) { vm.setHeaderSearch(false) }

        collect(combine(vm.headerSearch, vm.refreshing) { s, r -> s to r }) { (searching, refreshing) -> renderHeader(searching, refreshing) }
        collect(merge(vm.listings, vm.status, vm.kind, vm.sort, vm.ascending, vm.filter, vm.loading, vm.failure)) { render() }
        collect(vm.offlineSince) { at -> if (at == null) offline.visibility = View.GONE else offline.showOffline(at) }
        collect(vm.errors) { f -> Toast.makeText(requireContext(), f.messageRes(), Toast.LENGTH_LONG).show() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(KEY_PRICING, pricing ?: -1)
        outState.putLong(KEY_STOCKING, stocking ?: -1)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        shownHeader = null
        lastPageKey = null
    }

    private fun renderHeader(searching: Boolean, refreshing: Boolean) {
        // The search field is not rebuilt while open (it would lose the cursor).
        if (searching && shownHeader?.first == true) return
        shownHeader = searching to refreshing
        val ctx = requireContext()
        if (searching) {
            frame.setHeader(ctx.whiteSearchHeader(vm.query.value, vm::setQuery, { vm.setHeaderSearch(false) },
                getString(R.string.approved_search_hint)).view)
            return
        }
        val reload: View = if (refreshing) {
            ctx.shimmerCompact()
        } else {
            ctx.iconButton(R.drawable.ic_tb_refresh, UiColors.Title, getString(R.string.reload)) { vm.reload() }
        }
        val search = ctx.iconButton(R.drawable.ic_tb_search, UiColors.Title, getString(R.string.search)) { vm.setHeaderSearch(true) }
        // Download: products and/or inventory as CSV, as the role allows.
        val ra = com.healthplus.app.data.store.RoleAccess
        val download = if (ra.downloadProducts || ra.downloadInventory)
            ctx.iconButton(R.drawable.ic_tb_download, UiColors.Title, getString(R.string.listing_download)) { showDownloadSheet() } else null
        frame.setHeader(whiteHeader(getString(R.string.products_approved), actions = listOfNotNull(reload, download, search)).view)
    }

    private fun render() {
        val ctx = requireContext()
        val result = vm.listings.value
        val status = vm.status.value
        val sort = ListingSort.valueOf(vm.sort.value)
        val filter = vm.filter.value.toFilter()

        topBar.removeAllViews()
        topBar.addView(statusTabs(status, result.counts.mapKeys { it.key?.name ?: "" }))
        topBar.addView(kindTabs(vm.kind.value))
        topBar.addView(sortFilterBar(sort, vm.ascending.value, filter.active, inTrash = status == ListingStatus.TRASH.name))

        // A new page, tab or order starts at the top of the list.
        val key = listOf(result.page.page, status, vm.kind.value, sort, vm.ascending.value, filter, vm.query.value)
        // Only the rows on screen are built; more load as the list scrolls (see LazyList).
        val same = key == lastPageKey
        lastPageKey = key
        val failure = vm.failure.value
        if (failure != null) {
            lazy.submit(listOf { ctx.loadFailedBox(getString(failure.messageRes())) { vm.reload() } }, emptyList(), emptyList(), same)
        } else if (vm.loading.value) {
            lazy.submit(emptyList(), ctx.shimmerRows(ShimmerKind.PRODUCT, 8), emptyList(), same)
        } else if (result.page.items.isEmpty()) {
            lazy.submit(listOf { ctx.text(getString(R.string.approved_empty), 14, UiColors.Grey) { padDp(0, 24) } }, emptyList(), emptyList(), same)
        } else {
            val total = result.page.total
            val head = listOf<() -> View>({
                ctx.text(resources.getQuantityString(R.plurals.products_found, total, total), 12, UiColors.Grey) { padDp(0, 10, 0, 4) }
            })
            val items: List<() -> View> = result.page.items.map { x -> { listingRow(x) } }
            val tail = mutableListOf<() -> View>()
            tail += { ctx.divider() }
            if (result.page.totalPages > 1) tail += { ctx.pagination(result.page.page, result.page.totalPages, vm::setPage)!! }
            lazy.submit(head, items, tail, same)
        }
        // Reopen a modal after rotation.
        pricing?.let { id -> result.page.items.firstOrNull { it.product.id == id }?.let { if (!modalOpen) openPrice(it) } }
        stocking?.let { id -> result.page.items.firstOrNull { it.product.id == id }?.let { if (!modalOpen) openInventory(it) } }
    }

    /** All / Selling / Banned / Trash, with counts; the selected tab is underlined in blue. */
    private fun statusTabs(selected: String, counts: Map<String, Int>): View {
        val ctx = requireContext()
        val tabs = listOf(null to R.string.status_all, ListingStatus.SELLING to R.string.status_selling,
            ListingStatus.BANNED to R.string.status_banned, ListingStatus.TRASH to R.string.status_trash)
        return ctx.vertical {
            addView(ctx.horizontal {
                setBackgroundColor(UiColors.White)
                tabs.forEach { (st, label) ->
                    val key = st?.name ?: ""
                    val on = key == selected
                    addView(ctx.vertical {
                        gravity = Gravity.CENTER_HORIZONTAL
                        background = selectable(ctx)
                        onClick { vm.setStatus(st) }
                        addView(ctx.text(getString(label) + (counts[key]?.let { " $it" } ?: ""), 13,
                            if (on) UiColors.Blue else UiColors.Title, bold = on, maxLines = 1) { padDp(0, 12) }, lp(WRAP, WRAP))
                        // Underline: the middle 60% of the tab.
                        addView(ctx.horizontal {
                            addView(View(ctx), lp(0, dp(2), 0.2f))
                            addView(View(ctx).apply { setBackgroundColor(if (on) UiColors.Blue else 0) }, lp(0, dp(2), 0.6f))
                            addView(View(ctx), lp(0, dp(2), 0.2f))
                        }, lp(MATCH, dp(2)))
                    }, lp(0, WRAP, 1f))
                }
            })
            addView(ctx.divider())
        }
    }

    /** Product types, scrolling sideways: All, Vitamins, Devices, Masks, Personal care, Medicine. */
    private fun kindTabs(selected: String): View {
        val ctx = requireContext()
        val kinds: List<ProductKind?> = listOf(null) + ProductKind.entries
        return ctx.hScroll(ctx.horizontal {
            padDp(12, 8)
            kinds.forEachIndexed { i, k ->
                val on = (k?.name ?: "") == selected
                addView(ctx.text(getString(k?.label() ?: R.string.kind_all), 13, if (on) UiColors.Blue else UiColors.Title, bold = on) {
                    background = ctx.pressable(if (on) UiColors.SoftBlue else UiColors.PageGrey, 14)
                    padDp(12, 6)
                    onClick { vm.setKind(k) }
                }, lp(WRAP, WRAP).apply { if (i > 0) leftMargin = dp(6) })
            }
        })
    }

    /** Sort on the left (shows the current order), Filter on the right (blue with a dot when a filter is on). */
    private fun sortFilterBar(sort: ListingSort, ascending: Boolean, filterActive: Boolean, inTrash: Boolean): View {
        val ctx = requireContext()
        return ctx.horizontal {
            padDp(4, 0)
            addView(ctx.horizontal {
                padDp(10, 8)
                background = selectable(ctx)
                onClick { showSortSheet() }
                addView(ctx.icon(R.drawable.ic_tb_arrows_sort, UiColors.Title, 18))
                addView(ctx.text(getString(sort.label()), 14) { padDp(6, 0, 0, 0) })
                if (sort == ListingSort.PRICE || sort == ListingSort.INVENTORY) {
                    addView(ctx.text(getString(if (ascending) R.string.sort_low_high else R.string.sort_high_low), 12, UiColors.Grey) {
                        padDp(4, 0, 0, 0)
                    })
                }
                addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 16), lp(dp(16), dp(16)).apply { leftMargin = dp(2) })
            })
            addView(ctx.spring())
            // Trash tab: Trash management, left of Filter.
            if (inTrash) addView(ctx.text(getString(R.string.trash_management), 13, UiColors.Title, maxLines = 1) {
                gravity = Gravity.CENTER
                padDp(10, 0)
                background = ctx.pressable(UiColors.White, 12, UiColors.Border)
                onClick { nav.openTrashManagement() }
            }, lp(WRAP, dp(32)).apply { rightMargin = dp(4) })
            val color = if (filterActive) UiColors.Blue else UiColors.Title
            addView(ctx.horizontal {
                padDp(10, 8)
                background = selectable(ctx)
                onClick { showFilterSidebar() }
                addView(ctx.text(getString(R.string.filter), 14, color, bold = filterActive))
                addView(ctx.frame {
                    addView(ctx.icon(R.drawable.ic_tb_filter, color, 18), flp(dp(18), dp(18)))
                    if (filterActive) addView(View(ctx).apply { background = circle(PriceColor) }, flp(dp(6), dp(6), Gravity.TOP or Gravity.END))
                }, lp(dp(18), dp(18)).apply { leftMargin = dp(6) })
            })
        }
    }

    /**
     * One listing. Left: picture with its status below. Right: name and description summary, then
     * No., Inventory ID, Inventory and Price. Below: a row of equal low buttons — Price, Inventory, Trash, History.
     */
    private fun listingRow(l: Listing): View {
        val ctx = requireContext()
        return ctx.vertical {
            padDp(0, 12)
            // Tapping the listing (outside its buttons) opens Product Edit.
            if (com.healthplus.app.data.store.RoleAccess.editProducts) {
                background = selectable(ctx)
                onClick { nav.openProductEdit(l.product.id) }
            }
            addView(ctx.horizontal {
                gravity = Gravity.TOP
                addView(ctx.vertical {
                    gravity = Gravity.CENTER_HORIZONTAL
                    addView(ctx.productListImage(l.product, 76), lp(dp(76), dp(76)))
                    addView(ctx.statusChip(l.status), lp(WRAP, WRAP).apply { topMargin = dp(6) })
                    if (l.pending) addView(ctx.text(getString(R.string.change_pending), 10, UiColors.Amber, bold = true, maxLines = 1) {
                        background = ctx.roundedDp(tone(0xFFFFF4E5.toInt()), 4)
                        padDp(6, 2)
                        gravity = Gravity.CENTER
                    }, lp(WRAP, WRAP).apply { topMargin = dp(4) })
                }, lp(dp(76), WRAP))
                addView(ctx.vertical {
                    addView(ctx.horizontal {
                        gravity = Gravity.CENTER_VERTICAL
                        addView(ctx.text(l.product.name, 15, UiColors.Title, bold = true, maxLines = 1), lp(0, WRAP, 1f))
                        if (l.featured) addView(ctx.icon(R.drawable.ic_tb_star_filled, UiColors.Amber, 16), lp(dp(16), dp(16)).apply { leftMargin = dp(4) })
                    })
                    addView(ctx.text(l.product.description, 12, UiColors.Grey, maxLines = 2), lp().apply { topMargin = dp(2) })
                    addView(infoLine(R.string.listing_no, l.product.number).also { line ->
                        // Banned: a red "!" after the number; tapping it shows why.
                        if (l.status == ListingStatus.BANNED && l.banReason != null) (line as LinearLayout).addBanIcon(l.banReason)
                    })
                    addView(infoLine(R.string.listing_inventory_id, l.inventoryId))
                    addView(inventoryLine(l.stock))
                    addView(if (l.price != null) infoLine(R.string.listing_price, l.price, PriceColor, bold = true)
                    else infoLine(R.string.listing_price, getString(R.string.no_price), UiColors.Amber))
                }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
            })
            addView(ctx.horizontal {
                val inTrash = l.status == ListingStatus.TRASH
                // Only the buttons the staff member's role allows (an owner sees all); History is always there.
                val ra = com.healthplus.app.data.store.RoleAccess
                fun gap() = lp(0, dp(30), 1f).apply { if (childCount > 0) leftMargin = dp(6) }
                if (ra.setPrice) addView(lowButton(text = getString(R.string.sort_price)) { openPrice(l) }, gap())
                if (ra.adjustStock) addView(lowButton(text = getString(R.string.sort_inventory)) { openInventory(l) }, gap())
                if (inTrash) {
                    // In Trash: Trash (pick its trash classification) and Restore, both as text buttons.
                    if (ra.setTrashClass) addView(lowButton(text = getString(R.string.status_trash)) { showTrashClassSheet(l) }, gap())
                    if (ra.restoreProducts) addView(lowButton(text = getString(R.string.restore), textColor = UiColors.Blue) { confirmRestore(l) }, gap())
                } else {
                    if (l.status == ListingStatus.BANNED && ra.restoreProducts) {
                        addView(lowButton(text = getString(R.string.review_resubmit), textColor = UiColors.Blue) { confirmUnban(l) }, gap())
                    }
                    if (ra.moveToTrash) addView(lowButton(icon = R.drawable.ic_tb_trash, tint = PriceColor,
                        description = getString(R.string.listing_move_to_trash)) { confirmTrash(l) }, gap())
                }
                // History and the rarer actions (Preview, Featured, Hints, Reset, Delete) are behind More.
                addView(lowButton(icon = R.drawable.ic_tb_dots, description = getString(R.string.listing_more)) { showMoreSheet(l) }, gap())
            }, lp().apply { topMargin = dp(10) })
        }
    }

    private fun inventoryLine(stock: Int?): View = when (stock) {
        null -> infoLine(R.string.listing_inventory, getString(R.string.no_inventory), UiColors.Amber)
        0 -> infoLine(R.string.listing_inventory, getString(R.string.out_of_stock), PriceColor)
        else -> infoLine(R.string.listing_inventory, stock.toString())
    }

    private fun LinearLayout.addBanIcon(reason: String) {
        val ctx = requireContext()
        // The value takes its own width so the icon sits right after the number.
        getChildAt(1).layoutParams = lp(WRAP, WRAP)
        addView(ctx.frame {
            padDp(6, 0)
            contentDescription = getString(R.string.ban_reason)
            addView(ctx.icon(R.drawable.ic_tb_alert_circle, PriceColor, 16), flp(dp(16), dp(16), Gravity.CENTER))
            onClick { ctx.showTooltip(this@frame, getString(R.string.ban_reason) + ": " + reason) }
        }, lp(WRAP, ctx.dp(24)))
        gravity = Gravity.CENTER_VERTICAL
    }

    /** "Label  value" line in the listing details. */
    private fun infoLine(@StringRes label: Int, value: String, color: Int = UiColors.Title, bold: Boolean = false): View {
        val ctx = requireContext()
        return ctx.horizontal {
            addView(ctx.text(getString(label), 12, UiColors.Grey), lp(dp(84), WRAP))
            addView(ctx.text(value, 12, color, bold = bold, maxLines = 1), lp(0, WRAP, 1f))
            layoutParams = lp().apply { topMargin = dp(2) }
        }
    }

    /** Low (30 dp) bordered button with a label or an icon. */
    private fun lowButton(
        text: String? = null,
        @DrawableRes icon: Int = 0,
        tint: Int = UiColors.Title,
        textColor: Int = UiColors.Title,
        description: String? = null,
        enabled: Boolean = true,
        onClick: () -> Unit,
    ): View {
        val ctx = requireContext()
        return ctx.frame {
            background = ctx.pressable(UiColors.White, 12, UiColors.Border)
            contentDescription = description
            if (text != null) addView(ctx.text(text, 12, textColor, maxLines = 1), flp(WRAP, WRAP, Gravity.CENTER))
            else addView(ctx.icon(icon, tint, 16), flp(dp(16), dp(16), Gravity.CENTER))
            isEnabled = enabled
            if (enabled) onClick(onClick)
        }
    }

    private fun confirmTrash(l: Listing) {
        track(requireContext().confirmPopup(
            icon = R.drawable.ic_tb_trash,
            message = getString(R.string.listing_trash_confirm),
            detail = l.product.name,
            confirmLabel = getString(R.string.listing_move_to_trash),
            cancelLabel = getString(R.string.cancel),
            onConfirm = { vm.moveToTrash(l.product.id) },
        ))
    }

    private fun confirmRestore(l: Listing) {
        track(requireContext().confirmPopup(
            icon = R.drawable.ic_tb_refresh,
            message = getString(R.string.listing_restore_confirm),
            detail = l.product.name,
            confirmLabel = getString(R.string.restore),
            cancelLabel = getString(R.string.cancel),
            accent = UiColors.Blue,
            onConfirm = { vm.restore(l.product.id) },
        ))
    }

    private fun confirmUnban(l: Listing) {
        track(requireContext().confirmPopup(
            icon = R.drawable.ic_tb_refresh,
            message = getString(R.string.listing_unban_confirm),
            detail = l.product.name,
            confirmLabel = getString(R.string.review_resubmit),
            cancelLabel = getString(R.string.cancel),
            accent = UiColors.Blue,
            onConfirm = { vm.unban(l.product.id) },
        ))
    }

    /** Bottom sheet of every trash classification; the listing's current one is ticked. Picking one sets it. */
    private fun showTrashClassSheet(l: Listing) {
        val ctx = requireContext()
        lateinit var sheet: android.app.Dialog
        val current = vm.trashClassOf(l.product.id)
        val content = ctx.vertical {
            addView(ctx.text(getString(R.string.trash_class_title) + " · " + l.product.number, 16, UiColors.Title, bold = true) {
                padDp(16, 20, 16, 12)
            })
            addView(ctx.divider())
            vm.trashClasses().forEachIndexed { i, c ->
                if (i > 0) addView(ctx.divider())
                val on = c.id == current
                addView(ctx.horizontal {
                    padDp(16, 14)
                    background = selectable(ctx)
                    onClick {
                        sheet.dismiss()
                        vm.setTrashClass(l.product.id, c.id) { r ->
                            val cx = context ?: return@setTrashClass
                            if (r is com.healthplus.app.core.ApiResult.Success) Toast.makeText(cx, getString(R.string.trash_class_set, c.name), Toast.LENGTH_SHORT).show()
                            else cx.toastResult(r)
                        }
                    }
                    addView(ctx.text(c.name, 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    addView(ctx.text(resources.getQuantityString(R.plurals.trash_period_days, c.days, c.days), 13, UiColors.Grey) {
                        padDp(0, 0, 8, 0)
                    })
                    addView(ctx.icon(R.drawable.ic_tb_check, if (on) UiColors.Blue else 0, 18))
                })
            }
            addView(View(ctx), lp(MATCH, dp(12)))
        }
        sheet = track(ctx.bottomSheet(content))
    }

    /**
     * More: Inventory history and Price history (always), then what the role allows — Preview, Featured on/off,
     * Hints, Reset changes (when the last edit can be undone) and, in Trash, Delete for good.
     */
    private fun showMoreSheet(l: Listing) {
        val ctx = requireContext()
        val ra = com.healthplus.app.data.store.RoleAccess
        var sheet: Dialog? = null
        fun row(@DrawableRes icon: Int, label: String, trailing: String? = null, action: () -> Unit) =
            ctx.sheetRow(icon, label, trailing) { sheet?.dismiss(); action() }
        val content = ctx.vertical {
            padDp(0, 12, 0, 16)
            addView(ctx.text(l.product.name, 16, UiColors.Title, bold = true, maxLines = 2) { padDp(16, 4, 16, 2) })
            addView(ctx.text(l.product.number, 12, UiColors.Grey, maxLines = 1) { padDp(16, 0, 16, 8) })
            addView(row(R.drawable.ic_tb_package, getString(R.string.history_inventory)) { nav.openHistory(l.product.id, HistoryKind.INVENTORY) })
            addView(row(R.drawable.ic_tb_report_money, getString(R.string.history_price)) { nav.openHistory(l.product.id, HistoryKind.PRICE) })
            if (ra.previewProducts) addView(row(R.drawable.ic_tb_eye, getString(R.string.listing_preview)) { nav.openProductPreview(l.product.id) })
            if (ra.featureProducts && l.status != ListingStatus.TRASH) addView(row(if (l.featured) R.drawable.ic_tb_star_filled else R.drawable.ic_tb_star,
                getString(if (l.featured) R.string.listing_unfeature else R.string.listing_feature)) { vm.setFeatured(l.product.id, !l.featured) })
            if (ra.productHints) addView(row(R.drawable.ic_tb_bulb, getString(R.string.listing_hints),
                l.hints.size.takeIf { it > 0 }?.toString()) { openHints(l) })
            if (ra.resetProducts && l.resettableSince != null) addView(row(R.drawable.ic_tb_arrow_back_up, getString(R.string.listing_reset)) { confirmReset(l) })
            if (ra.deleteProducts && l.status == ListingStatus.TRASH) addView(row(R.drawable.ic_tb_trash, getString(R.string.listing_delete)) { confirmDelete(l) })
        }
        sheet = track(ctx.bottomSheet(content))
    }

    /** Download: the product list or the inventory (per option, with its value), each if the role allows it. */
    private fun showDownloadSheet() {
        val ctx = requireContext()
        val ra = com.healthplus.app.data.store.RoleAccess
        var sheet: Dialog? = null
        val content = ctx.vertical {
            padDp(0, 12, 0, 16)
            addView(ctx.text(getString(R.string.listing_download), 17, UiColors.Title, bold = true) { padDp(16, 4, 16, 8) })
            if (ra.downloadProducts) addView(ctx.sheetRow(R.drawable.ic_tb_list_details, getString(R.string.listing_download_products)) {
                sheet?.dismiss()
                csv.offer("products.csv", getString(R.string.listing_download_products)) { vm.exportProducts() }
            })
            if (ra.downloadInventory) addView(ctx.sheetRow(R.drawable.ic_tb_box_multiple, getString(R.string.listing_download_inventory)) {
                sheet?.dismiss()
                csv.offer("inventory.csv", getString(R.string.listing_download_inventory)) { vm.exportInventory() }
            })
        }
        sheet = track(ctx.bottomSheet(content))
    }

    private fun confirmReset(l: Listing) {
        track(requireContext().confirmPopup(
            icon = R.drawable.ic_tb_arrow_back_up,
            message = getString(R.string.listing_reset_confirm),
            detail = getString(R.string.listing_reset_detail, l.resettableSince),
            confirmLabel = getString(R.string.listing_reset),
            cancelLabel = getString(R.string.cancel),
            accent = UiColors.Blue,
            onConfirm = { vm.resetChanges(l.product.id) },
        ))
    }

    private fun confirmDelete(l: Listing) {
        track(requireContext().confirmPopup(
            icon = R.drawable.ic_tb_trash,
            message = getString(R.string.listing_delete_confirm),
            detail = l.product.name + "\n" + getString(R.string.listing_delete_detail),
            confirmLabel = getString(R.string.delete),
            cancelLabel = getString(R.string.cancel),
            onConfirm = { vm.delete(l.product.id) },
        ))
    }

    /** Hints customers see on the product: up to five lines, each at most [HINT_MAX] characters; empty lines are dropped. */
    private fun openHints(l: Listing) {
        val ctx = requireContext()
        val fields = (0 until HINTS_MAX).map { i ->
            ctx.plainField(getString(R.string.listing_hint_placeholder, i + 1), 14).apply {
                filters = arrayOf(android.text.InputFilter.LengthFilter(HINT_MAX))
                setText(l.hints.getOrNull(i).orEmpty())
            }
        }
        val body = ctx.vertical {
            addView(ctx.text(getString(R.string.listing_hints_desc), 12, UiColors.Grey, maxLines = 4), lp().apply { bottomMargin = dp(8) })
            fields.forEachIndexed { i, f ->
                addView(ctx.frame {
                    background = ctx.roundedDp(UiColors.White, 10, UiColors.Border)
                    padDp(10, 0)
                    addView(f, flp(MATCH, dp(40), Gravity.CENTER_VERTICAL))
                }, lp(MATCH, dp(42)).apply { if (i > 0) topMargin = dp(8) })
            }
        }
        lateinit var ok: TextView
        ok = openListingModal(l, body, onCancel = {}, onOk = {
            ok.isEnabled = false
            vm.setHints(l.product.id, fields.map { it.text.toString() }) { r ->
                val cx = context ?: return@setHints
                when (r) {
                    is com.healthplus.app.core.ApiResult.Success -> { closeModals(); cx.toastResult(r, R.string.listing_hints_saved) }
                    is com.healthplus.app.core.ApiResult.Failure -> { ok.isEnabled = true; Toast.makeText(cx, r.messageRes(), Toast.LENGTH_LONG).show() }
                }
            }
        })
    }

    /** Bottom sheet of sort orders: Latest, Sales, Price, Inventory. Price and Inventory flip direction when picked again. */
    private fun showSortSheet() {
        val ctx = requireContext()
        lateinit var sheet: Dialog
        val sort = ListingSort.valueOf(vm.sort.value)
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            ListingSort.entries.forEachIndexed { i, s ->
                if (i > 0) addView(ctx.divider())
                val on = s == sort
                addView(ctx.horizontal {
                    padDp(16, 14)
                    background = selectable(ctx)
                    onClick {
                        vm.setSort(s)
                        sheet.dismiss()
                    }
                    addView(ctx.text(getString(s.label()), 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on && (s == ListingSort.PRICE || s == ListingSort.INVENTORY)) {
                        addView(ctx.icon(if (vm.ascending.value) R.drawable.ic_tb_sort_ascending else R.drawable.ic_tb_sort_descending,
                            UiColors.Blue, 18), lp(dp(18), dp(18)).apply { rightMargin = dp(8) })
                    }
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                })
            }
        }
        sheet = track(ctx.bottomSheet(content))
    }

    /** Right sidebar: Only out of stock, No inventory, No price; Reset and Filter at the bottom. */
    private fun showFilterSidebar() {
        val ctx = requireContext()
        val current = vm.filter.value.toFilter()
        lateinit var dialog: Dialog
        val boxes = listOf(
            R.string.filter_out_of_stock to current.outOfStock,
            R.string.filter_no_inventory to current.noInventory,
            R.string.filter_no_price to current.noPrice,
        ).map { (label, checked) -> label to AppCompatCheckBox(ctx).apply { isChecked = checked } }
        val (footer, _) = ctx.footerButtons(getString(R.string.reset), getString(R.string.filter),
            onCancel = { boxes.forEach { it.second.isChecked = false } },
            onOk = {
                vm.applyFilter(ListingFilter(boxes[0].second.isChecked, boxes[1].second.isChecked, boxes[2].second.isChecked))
                dialog.dismiss()
            })
        val content = ctx.vertical {
            addView(ctx.text(getString(R.string.filter), 18, UiColors.Title, bold = true) { padDp(16) })
            addView(ctx.divider())
            addView(ctx.vertical {
                padDp(8, 4)
                boxes.forEach { (label, box) ->
                    addView(ctx.horizontal {
                        padDp(0, 4)
                        background = selectable(ctx)
                        onClick { box.isChecked = !box.isChecked }
                        box.isClickable = false
                        addView(box)
                        addView(ctx.text(getString(label), 15), lp(0, WRAP, 1f).apply { leftMargin = dp(4) })
                    })
                }
            }, lp(MATCH, 0, 1f))
            addView(ctx.divider())
            addView(footer)
        }
        dialog = track(ctx.endSheet(content))
    }

    private var modalOpen = false

    /**
     * Frame shared by the listing modals: product number centred at the top with the name and a short summary below,
     * then [body] (scrolls), then Cancel and OK. Returns the OK button.
     */
    private fun openListingModal(l: Listing, body: View, onCancel: () -> Unit, onOk: () -> Unit): TextView {
        val ctx = requireContext()
        modalOpen = true
        val (footer, ok) = ctx.footerButtons(getString(R.string.cancel), getString(R.string.ok), onCancel = { closeModals() }, onOk = onOk)
        val content = ctx.vertical {
            addView(ctx.vertical {
                gravity = Gravity.CENTER_HORIZONTAL
                padDp(16, 16, 16, 12)
                addView(ctx.text(getString(R.string.dup_product_number, l.product.number), 18, UiColors.Title, bold = true) { gravity = Gravity.CENTER })
                addView(ctx.text(l.product.name, 15, UiColors.Title, bold = true, maxLines = 2) { gravity = Gravity.CENTER },
                    lp(WRAP, WRAP).apply { topMargin = dp(6) })
                addView(ctx.text(l.product.description, 12, UiColors.Grey, maxLines = 2) { gravity = Gravity.CENTER },
                    lp(WRAP, WRAP).apply { topMargin = dp(2) })
            })
            addView(ctx.divider())
            addView(ctx.vScroll(ctx.vertical { padDp(16); addView(body) }), lp(MATCH, 0, 1f))
            addView(ctx.divider())
            addView(footer)
        }
        showModal(content, dismissOnBackdrop = false) {
            modalOpen = false
            onCancel()
        }
        return ok
    }

    /** Price modal: one Price input, or one per option (with its picture) when the product has several. */
    private fun openPrice(l: Listing) {
        val variants = vm.variants(l.product.id)
        if (variants.size > 1) return openVariantPrices(l, variants)
        val ctx = requireContext()
        pricing = l.product.id
        val error = ctx.text(getString(R.string.dup_price_invalid), 12, PriceColor) { visibility = View.GONE; padDp(64, 4, 0, 0) }
        lateinit var ok: TextView
        lateinit var box: LinearLayout
        val field: EditText = ctx.plainField("0.00", 16, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL) { v ->
            val value = v.trim().toDoubleOrNull()
            val valid = value != null && value > 0.0
            ok.isEnabled = valid
            error.visibility = if (v.isNotBlank() && !valid) View.VISIBLE else View.GONE
            box.setError(v.isNotBlank() && !valid)
        }
        box = ctx.inputBox(field, 48) { addView(ctx.text("¥", 16) { padDp(0, 0, 4, 0) }) }
        val (metaView, meta) = ctx.priceApprovalBlock(l.product.priceNumber, l.product.approvalNumber, l.product.priceApprovalDate)
        val body = ctx.vertical {
            addView(ctx.horizontal {
                addView(ctx.text(getString(R.string.listing_price), 15, UiColors.Title, bold = true), lp(dp(64), WRAP))
                addView(box, lp(0, WRAP, 1f))
            })
            addView(error)
            addView(metaView)
        }
        ok = openListingModal(l, body, onCancel = { pricing = null }) {
            field.text.toString().trim().toDoubleOrNull()?.let {
                vm.setPrice(l.product.id, it, meta.number.text.toString().trim(), meta.approval.text.toString().trim(), meta.date)
            }
            closeModals()
        }
        field.setText(l.price?.removePrefix("¥").orEmpty())
        field.setSelection(field.text.length)
    }

    /**
     * Inventory modal: the picture (status below it) on the left; on the right Inventory ID, Inventory (input) and
     * Reason (input). Inventory must be a whole number (0 or more) and a reason is required.
     */
    private fun openInventory(l: Listing) {
        val variants = vm.variants(l.product.id)
        if (variants.size > 1) return openVariantStocks(l, variants)
        val ctx = requireContext()
        stocking = l.product.id
        lateinit var ok: TextView
        lateinit var count: EditText
        lateinit var reason: EditText
        fun check() {
            ok.isEnabled = count.text.toString().toIntOrNull() != null && reason.text.toString().isNotBlank()
        }
        count = ctx.plainField("0", 14, InputType.TYPE_CLASS_NUMBER) { check() }
        reason = ctx.plainField(getString(R.string.inventory_reason_hint), 14, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
            singleLine = false) { check() }
        count.filters = arrayOf(android.text.InputFilter.LengthFilter(7))
        reason.filters = arrayOf(android.text.InputFilter.LengthFilter(200))
        fun labeled(@StringRes label: Int, field: View) = ctx.horizontal {
            addView(ctx.text(getString(label), 12, UiColors.Grey), lp(dp(84), WRAP))
            addView(ctx.inputBox(field, 40), lp(0, WRAP, 1f))
        }
        val body = ctx.horizontal {
            gravity = Gravity.TOP
            addView(ctx.vertical {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(ctx.productImage(l.product, 84), lp(dp(84), dp(84)))
                addView(ctx.statusChip(l.status), lp(WRAP, WRAP).apply { topMargin = dp(6) })
            })
            addView(ctx.vertical {
                addView(infoLine(R.string.listing_inventory_id, l.inventoryId))
                addView(labeled(R.string.listing_inventory, count), lp().apply { topMargin = dp(8) })
                addView(labeled(R.string.inventory_reason, reason), lp().apply { topMargin = dp(8) })
            }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
        }
        ok = openListingModal(l, body, onCancel = { stocking = null }) {
            val n = count.text.toString().toIntOrNull() ?: return@openListingModal
            vm.setStock(l.product.id, n, reason.text.toString().trim())
            closeModals()
        }
        count.setText(l.stock?.toString().orEmpty())
        check()
    }

    /** One option row: its picture with the option (colour, size…) below it, and [field] at the right. */
    private fun variantRow(l: Listing, v: ListingVariant, field: View): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(0, 10)
            addView(ctx.vertical {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(ctx.variantImage(l.product, v.variant, 60), lp(dp(60), dp(60)))
                addView(ctx.text(v.variant.spec, 11, UiColors.Title, maxLines = 2) { gravity = Gravity.CENTER },
                    lp(WRAP, WRAP).apply { topMargin = dp(4) })
            }, lp(dp(84), WRAP))
            addView(field, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
        }
    }

    /** Price modal for a product with options: a Price input per option; each must be a positive number. */
    private fun openVariantPrices(l: Listing, variants: List<ListingVariant>) {
        val ctx = requireContext()
        pricing = l.product.id
        lateinit var ok: TextView
        lateinit var meta: PriceApprovalInputs
        val fields = mutableListOf<Pair<ListingVariant, EditText>>()
        fun valid(t: String) = t.trim().toDoubleOrNull()?.let { it > 0.0 } == true
        fun check() { ok.isEnabled = fields.all { valid(it.second.text.toString()) } }
        val body = ctx.vertical {
            variants.forEachIndexed { i, v ->
                if (i > 0) addView(ctx.divider(tone(0xFFF0F1F3.toInt())))
                lateinit var box: LinearLayout
                val error = ctx.text(getString(R.string.dup_price_invalid), 11, PriceColor) { visibility = View.GONE; padDp(0, 4, 0, 0) }
                val f = ctx.plainField("0.00", 15, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL) { t ->
                    val bad = t.isNotBlank() && !valid(t)
                    box.setError(bad); box.gravity = Gravity.CENTER_VERTICAL
                    error.visibility = if (bad) View.VISIBLE else View.GONE
                    check()
                }
                f.filters = arrayOf(android.text.InputFilter.LengthFilter(9))
                box = ctx.inputBox(f, 42) { gravity = Gravity.CENTER_VERTICAL; addView(ctx.text("¥", 15) { padDp(0, 0, 4, 0) }) }
                fields += v to f
                addView(variantRow(l, v, ctx.vertical {
                    addView(ctx.text(getString(R.string.listing_price), 12, UiColors.Grey), lp().apply { bottomMargin = dp(4) })
                    addView(box)
                    addView(error)
                }))
            }
            val pair = ctx.priceApprovalBlock(l.product.priceNumber, l.product.approvalNumber, l.product.priceApprovalDate)
            meta = pair.second
            addView(pair.first)
        }
        ok = openListingModal(l, body, onCancel = { pricing = null }) {
            vm.setVariantPrices(
                l.product.id,
                fields.associate { (v, f) -> v.variant.id to f.text.toString().trim().toDouble() },
                meta.number.text.toString().trim(), meta.approval.text.toString().trim(), meta.date,
            )
            closeModals()
        }
        fields.forEach { (v, f) -> f.setText(v.price?.let { String.format(java.util.Locale.US, "%.2f", it) }.orEmpty()) }
        check()
    }

    /**
     * Inventory modal for a product with options: each option has its own Inventory ID and Inventory input
     * (whole number, 0 or more), then the total and one Reason for the change.
     */
    private fun openVariantStocks(l: Listing, variants: List<ListingVariant>) {
        val ctx = requireContext()
        stocking = l.product.id
        lateinit var ok: TextView
        lateinit var reason: EditText
        val total = ctx.text("", 15, UiColors.Title, bold = true)
        val fields = mutableListOf<Pair<ListingVariant, EditText>>()
        fun check() {
            val counts = fields.map { it.second.text.toString().toIntOrNull() }
            total.text = counts.sumOf { it ?: 0 }.toString()
            ok.isEnabled = counts.all { it != null } && reason.text.toString().isNotBlank()
        }
        reason = ctx.plainField(getString(R.string.inventory_reason_hint), 14,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, singleLine = false) { check() }
        reason.filters = arrayOf(android.text.InputFilter.LengthFilter(200))
        val body = ctx.vertical {
            variants.forEachIndexed { i, v ->
                if (i > 0) addView(ctx.divider(tone(0xFFF0F1F3.toInt())), lp().apply { topMargin = dp(8) })
                val f = ctx.plainField("0", 15, InputType.TYPE_CLASS_NUMBER) { check() }
                f.filters = arrayOf(android.text.InputFilter.LengthFilter(7))
                fields += v to f
                val invId = v.variant.inventoryId.ifBlank { l.inventoryId }
                addView(variantRow(l, v, ctx.vertical {
                    addView(infoLine(R.string.listing_inventory_id, invId), lp().apply { bottomMargin = dp(8) })
                    addView(ctx.text(getString(R.string.listing_inventory), 12, UiColors.Grey), lp().apply { bottomMargin = dp(4) })
                    addView(ctx.inputBox(f, 42) { gravity = Gravity.CENTER_VERTICAL })
                }))
            }
            addView(ctx.divider())
            addView(ctx.horizontal {
                padDp(0, 10)
                addView(ctx.text(getString(R.string.inventory_total), 14, UiColors.Grey), lp(0, WRAP, 1f))
                addView(total)
            })
            addView(ctx.text(getString(R.string.inventory_reason), 12, UiColors.Grey), lp().apply { bottomMargin = dp(4) })
            addView(ctx.inputBox(reason, 64))
        }
        ok = openListingModal(l, body, onCancel = { stocking = null }) {
            val counts = fields.associate { (v, f) -> v.variant.id to (f.text.toString().toIntOrNull() ?: return@openListingModal) }
            vm.setVariantStocks(l.product.id, counts, reason.text.toString().trim())
            closeModals()
        }
        fields.forEach { (v, f) -> f.setText(v.stock?.toString().orEmpty()) }
        check()
    }

    private companion object {
        /** Hints: at most five, each one line (the server's limits). */
        const val HINTS_MAX = 5
        const val HINT_MAX = 60
        const val KEY_PRICING = "pricing"
        const val KEY_STOCKING = "stocking"
    }
}

@StringRes
internal fun ProductKind.label(): Int = when (this) {
    ProductKind.VITAMIN -> R.string.kind_vitamin
    ProductKind.DEVICE -> R.string.kind_device
    ProductKind.MASK -> R.string.kind_mask
    ProductKind.CARE -> R.string.kind_care
    ProductKind.MEDICINE -> R.string.kind_medicine
}

@StringRes
internal fun ListingSort.label(): Int = when (this) {
    ListingSort.LATEST -> R.string.sort_latest
    ListingSort.SALES -> R.string.sort_sales
    ListingSort.PRICE -> R.string.sort_price
    ListingSort.INVENTORY -> R.string.sort_inventory
}

