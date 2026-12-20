package com.healthplus.app.ui.products

import android.app.Dialog
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.healthplus.app.ui.kit.ShimmerKind
import com.healthplus.app.ui.kit.shimmerCompact
import com.healthplus.app.ui.kit.shimmerRows
import android.widget.ScrollView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.fragment.app.viewModels
import com.healthplus.app.R
import com.healthplus.app.domain.ListingFilter
import com.healthplus.app.domain.ListingSort
import com.healthplus.app.domain.ListingVariant
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.ReviewStatus
import com.healthplus.app.domain.Submission
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.common.sheetRow
import com.healthplus.app.ui.common.confirmPopup
import com.healthplus.app.ui.common.endSheet
import com.healthplus.app.ui.common.pagination
import com.healthplus.app.ui.common.showTooltip
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.chip
import com.healthplus.app.ui.kit.circle
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.hScroll
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.setError
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onBack
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.selectable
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
import android.widget.Toast
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.merge
import com.healthplus.app.ui.kit.tone

/**
 * Under review (Products sheet → Under review), in the Approved listings style. Header: sidebar button, title,
 * reload and search. Below: status tabs (All, Draft, Updating, Reviewing, Rejected, Trash; they scroll sideways),
 * product type tabs, then Sort (bottom sheet) and Filter (right sidebar: Only out of stock, No inventory, No price,
 * Only items scheduled for shipment),
 * then the list; page numbers follow the last product.
 */
@AndroidEntryPoint
class ReviewProductsFragment : MainPageFragment() {
    private val vm: ReviewProductsViewModel by viewModels()
    override val selectedTab get() = MainTab.PRODUCTS
    override val selectedItem get() = DrawerItem.PRODUCTS

    private lateinit var topBar: LinearLayout
    private lateinit var lazy: LazyList
    private lateinit var offline: android.widget.TextView
    private var lastPageKey: Any? = null
    private var shownHeader: Pair<Boolean, Boolean>? = null
    /** Status tabs' sideways scroll, kept when the tabs are rebuilt. */
    private var tabsScrollX = 0

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        topBar = ctx.vertical()
        // Bottom room so the last product can scroll clear of the "+" button.
        lazy = LazyList(ctx).apply { view.padDp(16, 0, 16, 72) }
        frame.hideNavWhileScrolling(lazy.view)
        offline = ctx.offlineStrip { vm.reload() }
        frame.setBody(ctx.vertical {
            addView(topBar)
            addView(ctx.divider())
            addView(offline, lp(MATCH, WRAP))
            // The list, with the round "+" (Create draft) button floating at its bottom right.
            addView(ctx.frame {
                addView(lazy.view, flp())
                if (com.healthplus.app.data.store.RoleAccess.loadProducts) addView(createDraftButton(), flp(dp(52), dp(52), Gravity.BOTTOM or Gravity.END) {
                    rightMargin = dp(16); bottomMargin = dp(16)
                })
            }, lp(MATCH, 0, 1f))
        })
        onBack({ vm.headerSearch.value }) { vm.setHeaderSearch(false) }

        collect(combine(vm.headerSearch, vm.refreshing) { s, r -> s to r }) { (searching, refreshing) -> renderHeader(searching, refreshing) }
        collect(merge(vm.products, vm.status, vm.kind, vm.sort, vm.ascending, vm.filter, vm.loading, vm.failure)) { render() }
        collect(vm.offlineSince) { at -> if (at == null) offline.visibility = View.GONE else offline.showOffline(at) }
        collect(vm.errors) { f -> Toast.makeText(requireContext(), f.messageRes(), Toast.LENGTH_LONG).show() }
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
                getString(R.string.review_search_hint)).view)
            return
        }
        val reload: View = if (refreshing) {
            ctx.shimmerCompact()
        } else {
            ctx.iconButton(R.drawable.ic_tb_refresh, UiColors.Title, getString(R.string.reload)) { vm.reload() }
        }
        val search = ctx.iconButton(R.drawable.ic_tb_search, UiColors.Title, getString(R.string.search)) { vm.setHeaderSearch(true) }
        frame.setHeader(whiteHeader(getString(R.string.products_under_review), actions = listOf(reload, search)).view)
    }

    private fun render() {
        val ctx = requireContext()
        val result = vm.products.value
        val status = vm.status.value
        val sort = ListingSort.valueOf(vm.sort.value)
        val filterOn = vm.filter.value.any { it }

        topBar.removeAllViews()
        topBar.addView(statusTabs(status, result.counts.mapKeys { it.key?.name ?: "" }))
        topBar.addView(kindTabs(vm.kind.value))
        topBar.addView(sortFilterBar(sort, vm.ascending.value, filterOn))

        // A new page, tab or order starts at the top of the list.
        val key = listOf(result.page.page, status, vm.kind.value, sort, vm.ascending.value, vm.filter.value.toList(), vm.query.value)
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
            val items: List<() -> View> = result.page.items.map { x -> { productRow(x) } }
            val tail = mutableListOf<() -> View>()
            tail += { ctx.divider() }
            if (result.page.totalPages > 1) tail += { ctx.pagination(result.page.page, result.page.totalPages, vm::setPage)!! }
            lazy.submit(head, items, tail, same)
        }
    }

    /**
     * All / Draft / Updating / Reviewing / Rejected / Trash with counts. Six tabs do not fit a phone's width, so they
     * scroll sideways; the selected one is underlined in blue.
     */
    private fun statusTabs(selected: String, counts: Map<String, Int>): View {
        val ctx = requireContext()
        val tabs: List<ReviewStatus?> = listOf(null) + ReviewStatus.entries
        val bar = ctx.hScroll(ctx.horizontal {
            setBackgroundColor(UiColors.White)
            padDp(4, 0)
            tabs.forEach { st ->
                val key = st?.name ?: ""
                val on = key == selected
                addView(ctx.vertical {
                    gravity = Gravity.CENTER_HORIZONTAL
                    background = selectable(ctx)
                    padDp(12, 0)
                    onClick { vm.setStatus(st) }
                    addView(ctx.text(getString(st.label()) + (counts[key]?.let { " $it" } ?: ""), 13,
                        if (on) UiColors.Blue else UiColors.Title, bold = on, maxLines = 1) { padDp(0, 12) }, lp(WRAP, WRAP))
                    addView(View(ctx).apply { setBackgroundColor(if (on) UiColors.Blue else 0) }, lp(MATCH, dp(2)))
                }, lp(WRAP, WRAP))
            }
        }).apply {
            setBackgroundColor(UiColors.White)
            isHorizontalScrollBarEnabled = false
            viewTreeObserver.addOnScrollChangedListener { tabsScrollX = scrollX }
            val x = tabsScrollX
            post { scrollTo(x, 0) }
        }
        return ctx.vertical {
            addView(bar)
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

    /** Sort on the left (shows the current order), Filter on the right (blue with a dot when the filter is on). */
    private fun sortFilterBar(sort: ListingSort, ascending: Boolean, filterActive: Boolean): View {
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
     * One product. Left: picture with its review status below. Right: name and description summary, then No. (a red
     * "!" after it on rejected products shows why), Submitted, Price, Inventory and, when set, Shipment: Scheduled.
     * Below: the actions for its status.
     */
    private fun productRow(s: Submission): View {
        val ctx = requireContext()
        val editable = s.status == ReviewStatus.DRAFT || s.status == ReviewStatus.UPDATING || s.status == ReviewStatus.REJECTED
        return ctx.vertical {
            padDp(0, 12)
            background = selectable(ctx)
            // Tapping an editable product (outside its buttons) opens Product Edit.
            if (editable) onClick { openEdit(s.product.id) }
            addView(ctx.horizontal {
                gravity = Gravity.TOP
                addView(ctx.vertical {
                    gravity = Gravity.CENTER_HORIZONTAL
                    addView(ctx.productListImage(s.product, 76), lp(dp(76), dp(76)))
                    addView(reviewChip(s.status), lp(WRAP, WRAP).apply { topMargin = dp(6) })
                }, lp(dp(76), WRAP))
                addView(ctx.vertical {
                    addView(ctx.text(s.product.name, 15, UiColors.Title, bold = true, maxLines = 1))
                    if (s.product.description.isNotBlank())
                        addView(ctx.text(s.product.description, 12, UiColors.Grey, maxLines = 2), lp().apply { topMargin = dp(2) })
                    addView(infoLine(R.string.listing_no, s.product.number).also { line ->
                        if (s.status == ReviewStatus.REJECTED && s.rejectReason != null) (line as LinearLayout).addReasonIcon(s.rejectReason)
                    })
                    addView(infoLine(R.string.review_submitted_at, s.submittedAt))
                    addView(if (s.price != null) infoLine(R.string.listing_price, s.price, PriceColor, bold = true)
                    else infoLine(R.string.listing_price, getString(R.string.no_price), UiColors.Amber))
                    addView(when (s.stock) {
                        null -> infoLine(R.string.listing_inventory, getString(R.string.no_inventory), UiColors.Amber)
                        0 -> infoLine(R.string.listing_inventory, getString(R.string.out_of_stock), PriceColor)
                        else -> infoLine(R.string.listing_inventory, s.stock.toString())
                    })
                    if (s.scheduledShipment) addView(infoLine(R.string.review_shipment, getString(R.string.review_scheduled), UiColors.Blue))
                }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
            })
            addView(actions(s), lp().apply { topMargin = dp(10) })
        }
    }

    /**
     * Same row as Approved listings: Price, Inventory, then Submit / Resubmit / Withdraw / Restore, then Trash.
     * Tapping the card still opens Edit for drafts, rejected and updating products.
     */
    private fun actions(s: Submission): View {
        val ctx = requireContext()
        val id = s.product.id
        val ra = com.healthplus.app.data.store.RoleAccess
        val inTrash = s.status == ReviewStatus.TRASH
        return ctx.horizontal {
            fun gap() = lp(0, dp(30), 1f).apply { if (childCount > 0) leftMargin = dp(6) }
            if (ra.setPrice) addView(lowButton(text = getString(R.string.sort_price)) { openPrice(s) }, gap())
            if (ra.adjustStock) addView(lowButton(text = getString(R.string.sort_inventory)) { openInventory(s) }, gap())
            if (inTrash) {
                if (ra.deleteProducts) addView(lowButton(text = getString(R.string.delete)) {
                    confirm(R.drawable.ic_tb_trash, R.string.listing_delete_confirm, s, R.string.delete) { vm.delete(id) }
                }, gap())
                if (ra.restoreProducts) addView(lowButton(text = getString(R.string.restore), textColor = UiColors.Blue) {
                    confirm(R.drawable.ic_tb_refresh, R.string.review_restore_confirm, s, R.string.restore) { vm.restore(id) }
                }, gap())
            } else {
                if (ra.loadProducts) when (s.status) {
                    ReviewStatus.DRAFT -> addView(lowButton(text = getString(R.string.review_submit), textColor = UiColors.Blue) {
                        confirm(R.drawable.ic_tb_circle_check, R.string.review_submit_confirm, s, R.string.review_submit) { vm.submit(id) }
                    }, gap())
                    ReviewStatus.REJECTED -> addView(lowButton(text = getString(R.string.review_resubmit), textColor = UiColors.Blue) {
                        confirm(R.drawable.ic_tb_circle_check, R.string.review_submit_confirm, s, R.string.review_resubmit) { vm.submit(id) }
                    }, gap())
                    ReviewStatus.UPDATING, ReviewStatus.REVIEWING -> addView(lowButton(text = getString(R.string.review_withdraw)) {
                        confirm(R.drawable.ic_tb_refresh, R.string.review_withdraw_confirm, s, R.string.review_withdraw) { vm.withdraw(id) }
                    }, gap())
                    else -> {}
                }
                if (ra.moveToTrash) addView(lowButton(icon = R.drawable.ic_tb_trash, tint = PriceColor,
                    description = getString(R.string.listing_move_to_trash)) {
                    confirm(R.drawable.ic_tb_trash, R.string.review_trash_confirm, s, R.string.listing_move_to_trash, UiColors.Price) { vm.trash(id) }
                }, gap())
            }
            // Change history, always there (as on Approved listings).
            addView(lowButton(icon = R.drawable.ic_tb_history, description = getString(R.string.listing_history)) { showHistorySheet(s) }, gap())
        }
    }

    /** History: Inventory history and Price change history, the same screens as on Approved listings. */
    private fun showHistorySheet(s: Submission) {
        val ctx = requireContext()
        var sheet: Dialog? = null
        val content = ctx.vertical {
            padDp(0, 12, 0, 16)
            addView(ctx.text(s.product.name, 16, UiColors.Title, bold = true, maxLines = 2) { padDp(16, 4, 16, 2) })
            addView(ctx.text(s.product.number, 12, UiColors.Grey, maxLines = 1) { padDp(16, 0, 16, 8) })
            addView(ctx.sheetRow(R.drawable.ic_tb_package, getString(R.string.history_inventory)) {
                sheet?.dismiss(); nav.openHistory(s.product.id, HistoryKind.INVENTORY)
            })
            addView(ctx.sheetRow(R.drawable.ic_tb_report_money, getString(R.string.history_price)) {
                sheet?.dismiss(); nav.openHistory(s.product.id, HistoryKind.PRICE)
            })
        }
        sheet = track(ctx.bottomSheet(content))
    }

    private fun openEdit(productId: Long) {
        if (vm.isCreatedDraft(productId)) nav.openDraft(productId) else nav.openProductEdit(productId)
    }

    /** Round blue button with a white "+" (no label); opens the Create draft page. */
    private fun createDraftButton(): View {
        val ctx = requireContext()
        return ctx.frame {
            background = ctx.pressable(UiColors.Blue, 26)
            contentDescription = getString(R.string.draft_create)
            onClick { nav.openDraft(null) }
            addView(ctx.icon(R.drawable.ic_tb_plus, UiColors.OnColor, 24), flp(dp(24), dp(24), Gravity.CENTER))
            // A little lift above the list on Android 5+.
            if (android.os.Build.VERSION.SDK_INT >= 21) elevation = dp(4).toFloat()
        }
    }

    private fun confirm(@DrawableRes icon: Int, @StringRes message: Int, s: Submission, @StringRes ok: Int,
                        accent: Int = UiColors.Blue, onConfirm: () -> Unit) {
        track(requireContext().confirmPopup(
            icon = icon,
            message = getString(message),
            detail = s.product.name,
            confirmLabel = getString(ok),
            cancelLabel = getString(R.string.cancel),
            accent = accent,
            onConfirm = onConfirm,
        ))
    }

    private fun reviewChip(s: ReviewStatus): View {
        val (fg, bg) = when (s) {
            ReviewStatus.DRAFT -> UiColors.Grey to UiColors.PageGrey
            ReviewStatus.UPDATING -> tone(0xFFE67700.toInt()) to tone(0xFFFFF4E6.toInt())
            ReviewStatus.REVIEWING -> UiColors.Blue to UiColors.SoftBlue
            ReviewStatus.REJECTED -> tone(0xFFD9433F.toInt()) to tone(0xFFFDECEC.toInt())
            ReviewStatus.TRASH -> UiColors.Grey to UiColors.PageGrey
        }
        return requireContext().chip(getString(s.label()), fg, bg)
    }

    /** A red "!" after the product number; tapping it shows the reject reason. */
    private fun LinearLayout.addReasonIcon(reason: String) {
        val ctx = requireContext()
        getChildAt(1).layoutParams = lp(WRAP, WRAP)
        addView(ctx.frame {
            padDp(6, 0)
            contentDescription = getString(R.string.review_reject_reason)
            addView(ctx.icon(R.drawable.ic_tb_alert_circle, PriceColor, 16), flp(dp(16), dp(16), Gravity.CENTER))
            onClick { ctx.showTooltip(this@frame, getString(R.string.review_reject_reason) + ": " + reason) }
        }, lp(WRAP, ctx.dp(24)))
        gravity = Gravity.CENTER_VERTICAL
    }

    /** "Label  value" line in the product details. */
    private fun infoLine(@StringRes label: Int, value: String, color: Int = UiColors.Title, bold: Boolean = false): View {
        val ctx = requireContext()
        return ctx.horizontal {
            addView(ctx.text(getString(label), 12, UiColors.Grey), lp(dp(84), WRAP))
            addView(ctx.text(value, 12, color, bold = bold, maxLines = 1), lp(0, WRAP, 1f))
            layoutParams = lp().apply { topMargin = dp(2) }
        }
    }

    private fun Submission.options(): List<ListingVariant> = product.variants.map { v ->
        ListingVariant(v, v.price.removePrefix("¥").removePrefix("$").toDoubleOrNull(), v.stock)
    }

    private fun openSubmissionModal(s: Submission, body: View, onOk: () -> Unit): TextView {
        val ctx = requireContext()
        val (footer, ok) = ctx.footerButtons(getString(R.string.cancel), getString(R.string.ok), onCancel = { closeModals() }, onOk = onOk)
        val content = ctx.vertical {
            addView(ctx.vertical {
                gravity = Gravity.CENTER_HORIZONTAL
                padDp(16, 16, 16, 12)
                addView(ctx.text(getString(R.string.dup_product_number, s.product.number), 18, UiColors.Title, bold = true) { gravity = Gravity.CENTER })
                addView(ctx.text(s.product.name, 15, UiColors.Title, bold = true, maxLines = 2) { gravity = Gravity.CENTER },
                    lp(WRAP, WRAP).apply { topMargin = dp(6) })
            })
            addView(ctx.divider())
            addView(ctx.vScroll(ctx.vertical { padDp(16); addView(body) }), lp(MATCH, 0, 1f))
            addView(ctx.divider())
            addView(footer)
        }
        showModal(content, dismissOnBackdrop = false) {}
        return ok
    }

    private fun openPrice(s: Submission) {
        val variants = s.options()
        if (variants.size > 1) return openVariantPrices(s, variants)
        val ctx = requireContext()
        val error = ctx.text(getString(R.string.dup_price_invalid), 12, PriceColor) { visibility = View.GONE; padDp(64, 4, 0, 0) }
        lateinit var ok: TextView
        lateinit var box: LinearLayout
        val field: EditText = ctx.plainField("0.00", 16, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL) { v ->
            val valid = v.trim().toDoubleOrNull()?.let { it > 0.0 } == true
            ok.isEnabled = valid
            error.visibility = if (v.isNotBlank() && !valid) View.VISIBLE else View.GONE
            box.setError(v.isNotBlank() && !valid)
        }
        box = ctx.inputBox(field, 48) { addView(ctx.text("¥", 16) { padDp(0, 0, 4, 0) }) }
        val body = ctx.vertical {
            addView(ctx.horizontal {
                addView(ctx.text(getString(R.string.listing_price), 15, UiColors.Title, bold = true), lp(dp(64), WRAP))
                addView(box, lp(0, WRAP, 1f))
            })
            addView(error)
        }
        ok = openSubmissionModal(s, body) {
            field.text.toString().trim().toDoubleOrNull()?.let {
                // No Price No. / Approval No. / Approval date on this page: the product keeps the ones it has.
                vm.setPrice(s.product.id, it, s.product.priceNumber, s.product.approvalNumber, s.product.priceApprovalDate)
            }
            closeModals()
        }
        field.setText(s.price?.removePrefix("¥")?.removePrefix("$").orEmpty())
        field.setSelection(field.text.length)
    }

    private fun openInventory(s: Submission) {
        val variants = s.options()
        if (variants.size > 1) return openVariantStocks(s, variants)
        val ctx = requireContext()
        lateinit var ok: TextView
        lateinit var count: EditText
        lateinit var reason: EditText
        fun check() { ok.isEnabled = count.text.toString().toIntOrNull() != null && reason.text.toString().isNotBlank() }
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
                addView(ctx.productImage(s.product, 84), lp(dp(84), dp(84)))
                addView(reviewChip(s.status), lp(WRAP, WRAP).apply { topMargin = dp(6) })
            })
            addView(ctx.vertical {
                addView(infoLine(R.string.listing_inventory_id, s.inventoryId.ifBlank { "—" }))
                addView(labeled(R.string.listing_inventory, count), lp().apply { topMargin = dp(8) })
                addView(labeled(R.string.inventory_reason, reason), lp().apply { topMargin = dp(8) })
            }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
        }
        ok = openSubmissionModal(s, body) {
            val n = count.text.toString().toIntOrNull() ?: return@openSubmissionModal
            vm.setStock(s.product.id, n, reason.text.toString().trim())
            closeModals()
        }
        count.setText(s.stock?.toString().orEmpty())
        check()
    }

    private fun variantRow(s: Submission, v: ListingVariant, field: View): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(0, 10)
            addView(ctx.vertical {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(ctx.variantImage(s.product, v.variant, 60), lp(dp(60), dp(60)))
                addView(ctx.text(v.variant.spec, 11, UiColors.Title, maxLines = 2) { gravity = Gravity.CENTER },
                    lp(WRAP, WRAP).apply { topMargin = dp(4) })
            }, lp(dp(84), WRAP))
            addView(field, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
        }
    }

    private fun openVariantPrices(s: Submission, variants: List<ListingVariant>) {
        val ctx = requireContext()
        lateinit var ok: TextView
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
                addView(variantRow(s, v, ctx.vertical {
                    addView(ctx.text(getString(R.string.listing_price), 12, UiColors.Grey), lp().apply { bottomMargin = dp(4) })
                    addView(box)
                    addView(error)
                }))
            }
        }
        ok = openSubmissionModal(s, body) {
            vm.setVariantPrices(
                s.product.id,
                fields.associate { (v, f) -> v.variant.id to f.text.toString().trim().toDouble() },
                s.product.priceNumber, s.product.approvalNumber, s.product.priceApprovalDate,
            )
            closeModals()
        }
        fields.forEach { (v, f) -> f.setText(v.price?.let { String.format(java.util.Locale.US, "%.2f", it) }.orEmpty()) }
        check()
    }

    private fun openVariantStocks(s: Submission, variants: List<ListingVariant>) {
        val ctx = requireContext()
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
                val invId = v.variant.inventoryId.ifBlank { s.inventoryId }
                addView(variantRow(s, v, ctx.vertical {
                    addView(infoLine(R.string.listing_inventory_id, invId.ifBlank { "—" }), lp().apply { bottomMargin = dp(8) })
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
        ok = openSubmissionModal(s, body) {
            val counts = fields.associate { (v, f) -> v.variant.id to (f.text.toString().toIntOrNull() ?: return@openSubmissionModal) }
            vm.setVariantStocks(s.product.id, counts, reason.text.toString().trim())
            closeModals()
        }
        fields.forEach { (v, f) -> f.setText(v.stock?.toString().orEmpty()) }
        check()
    }

    /** Low (30 dp) bordered button with a label or an icon. */
    private fun lowButton(
        text: String? = null,
        @DrawableRes icon: Int = 0,
        tint: Int = UiColors.Title,
        textColor: Int = UiColors.Title,
        description: String? = null,
        onClick: () -> Unit,
    ): View {
        val ctx = requireContext()
        return ctx.frame {
            background = ctx.pressable(UiColors.White, 12, UiColors.Border)
            contentDescription = description
            if (text != null) addView(ctx.text(text, 12, textColor, maxLines = 1), flp(WRAP, WRAP, Gravity.CENTER))
            else addView(ctx.icon(icon, tint, 16), flp(dp(16), dp(16), Gravity.CENTER))
            onClick(onClick)
        }
    }

    /** Bottom sheet of sort orders: Latest, Price, Inventory (nothing has sold yet, so no Sales). */
    private fun showSortSheet() {
        val ctx = requireContext()
        lateinit var sheet: Dialog
        val sort = ListingSort.valueOf(vm.sort.value)
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            SORTS.forEachIndexed { i, s ->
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

    /**
     * Right sidebar: Only out of stock, No inventory, No price, Only items scheduled for shipment; Reset and Filter
     * at the bottom.
     */
    private fun showFilterSidebar() {
        val ctx = requireContext()
        val current = vm.filter.value
        lateinit var dialog: Dialog
        val boxes = listOf(R.string.filter_out_of_stock, R.string.filter_no_inventory, R.string.filter_no_price,
            R.string.filter_scheduled_shipment).mapIndexed { i, label ->
            label to AppCompatCheckBox(ctx).apply { isChecked = current.getOrElse(i) { false }; isClickable = false }
        }
        val (footer, _) = ctx.footerButtons(getString(R.string.reset), getString(R.string.filter),
            onCancel = { boxes.forEach { it.second.isChecked = false } },
            onOk = {
                val on = boxes.map { it.second.isChecked }
                vm.applyFilter(ListingFilter(on[0], on[1], on[2]), on[3])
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

    private companion object {
        val SORTS = listOf(ListingSort.LATEST, ListingSort.PRICE, ListingSort.INVENTORY)
    }
}

@StringRes
private fun ReviewStatus?.label(): Int = when (this) {
    null -> R.string.status_all
    ReviewStatus.DRAFT -> R.string.review_draft
    ReviewStatus.UPDATING -> R.string.review_updating
    ReviewStatus.REVIEWING -> R.string.review_reviewing
    ReviewStatus.REJECTED -> R.string.review_rejected
    ReviewStatus.TRASH -> R.string.status_trash
}
