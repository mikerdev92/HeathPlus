package com.healthplus.app.ui.products

import com.healthplus.app.core.ApiResult
import com.healthplus.app.ui.kit.toastResult
import com.healthplus.app.ui.kit.syncStatusView
import android.app.Dialog
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.fragment.app.viewModels
import com.healthplus.app.R
import com.healthplus.app.domain.LowestPriceItem
import com.healthplus.app.domain.LowestPriceSort
import com.healthplus.app.domain.PriceRequestStatus
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.common.endSheet
import com.healthplus.app.ui.common.pagination
import com.healthplus.app.ui.common.showTooltip
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.blackButton
import com.healthplus.app.ui.kit.chip
import com.healthplus.app.ui.kit.circle
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.hideKeyboard
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onBack
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.roundedDp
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
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.merge
import com.healthplus.app.ui.kit.tone

/**
 * Lowest-price management (Products sheet → Lowest-price management). Header: sidebar button, title, search.
 * Below: Product list / Request change tabs; Sort (left) and Filter (right sidebar: Product type and Request
 * status, each picked in a bottom sheet); then the All checkbox (left) and Simultaneous change (right). Then every
 * product, a page at a time: checkbox, picture, request status, name and number, Price, and a Min price box with
 * More (request date, inventory, Price history). Page numbers follow the last product; Save stays at the bottom and sends the changed
 * minimum prices as change requests.
 */
@AndroidEntryPoint
class LowestPriceFragment : MainPageFragment() {
    private val vm: LowestPriceViewModel by viewModels()
    override val selectedTab get() = MainTab.PRODUCTS
    override val selectedItem get() = DrawerItem.PRODUCTS

    private lateinit var topBar: LinearLayout
    private lateinit var lazy: LazyList
    private lateinit var saveButton: TextView
    private lateinit var saveBar: View
    /**
     * The Request change tab: only reasons can be changed. Min prices are read-only and Save is hidden; each
     * request shows its Reason (instead of Inventory) with a Reason button, and Simultaneous change sets one reason
     * for every ticked request.
     */
    private val requestTab get() = vm.tab.value == 1
    private lateinit var selectAll: AppCompatCheckBox
    private lateinit var bulkButton: TextView
    private var shownSearch: Boolean? = null
    private var lastKey: Any? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        topBar = ctx.vertical()
        lazy = LazyList(ctx).apply { view.padDp(16, 0, 16, 16) }
        saveButton = ctx.blackButton(getString(R.string.save)) { confirmSave() }
        frame.setBody(ctx.vertical {
            addView(syncStatusView(vm.sync) { vm.retry() })
            addView(topBar)
            addView(lazy.view, lp(MATCH, 0, 1f))
            // Save stays at the bottom of the screen, above the navigation bar, with no strip behind it.
            saveBar = ctx.frame {
                padDp(16, 8)
                addView(saveButton, flp(MATCH, dp(44)))
            }
            addView(saveBar)
        })
        onBack({ vm.headerSearch.value }) { vm.setHeaderSearch(false) }

        if (!vm.rulesShown) {
            vm.rulesShown = true
            frame.post { if (view != null) showRules() }
        }
        collect(vm.headerSearch) { renderHeader(it) }
        collect(merge(vm.items, vm.tab, vm.kind, vm.requestStatus, vm.sort, vm.ascending, vm.page)) { render() }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        shownSearch = null
        lastKey = null
    }

    private fun renderHeader(searching: Boolean) {
        // The search field is not rebuilt while open (it would lose the cursor).
        if (shownSearch == searching) return
        shownSearch = searching
        val ctx = requireContext()
        if (searching) {
            frame.setHeader(ctx.whiteSearchHeader(vm.query.value, vm::setQuery, { vm.setHeaderSearch(false) },
                getString(R.string.lowest_search_hint)).view)
            return
        }
        val search = ctx.iconButton(R.drawable.ic_tb_search, UiColors.Title, getString(R.string.search)) { vm.setHeaderSearch(true) }
        frame.setHeader(whiteHeader(getString(R.string.products_lowest_price), actions = listOf(search)).view)
    }

    private fun render() {
        val ctx = requireContext()
        val result = vm.items.value
        val page = result.page
        topBar.removeAllViews()
        topBar.addView(tabs(vm.tab.value, result.productCount, result.requestCount))
        topBar.addView(sortFilterBar())
        topBar.addView(ctx.divider())
        topBar.addView(selectBar())
        topBar.addView(ctx.divider())

        val key = listOf(page.page, vm.tab.value, vm.kind.value, vm.requestStatus.value, vm.sort.value, vm.ascending.value, vm.query.value)
        // Only the rows on screen are built; more load as the list scrolls (see LazyList).
        val same = key == lastKey
        lastKey = key
        if (page.items.isEmpty()) {
            lazy.submit(listOf { ctx.text(getString(R.string.approved_empty), 14, UiColors.Grey) { padDp(0, 24) } }, emptyList(), emptyList(), same)
        } else {
            val head = listOf<() -> View>({
                ctx.text(resources.getQuantityString(R.plurals.products_found, page.total, page.total), 12, UiColors.Grey) { padDp(0, 10, 0, 0) }
            })
            val items: List<() -> View> = page.items.map { item -> { row(item) } }
            val tail = mutableListOf<() -> View>()
            if (page.totalPages > 1) tail += { ctx.pagination(page.page, page.totalPages, vm::setPage)!! }
            lazy.submit(head, items, tail, same)
        }
        updateSelection()
        updateSave()
    }

    /** Product list / Request change, each half the width, with counts; the selected one is underlined in blue. */
    private fun tabs(selected: Int, productCount: Int, requestCount: Int): View {
        val ctx = requireContext()
        val labels = listOf(getString(R.string.lowest_tab_products) to productCount, getString(R.string.lowest_tab_requests) to requestCount)
        return ctx.vertical {
            setBackgroundColor(UiColors.White)
            addView(ctx.horizontal {
                labels.forEachIndexed { i, (label, count) ->
                    val on = i == selected
                    addView(ctx.vertical {
                        gravity = Gravity.CENTER_HORIZONTAL
                        background = selectable(ctx)
                        onClick { vm.setTab(i) }
                        addView(ctx.text("$label $count", 14, if (on) UiColors.Blue else UiColors.Title, bold = on, maxLines = 1) {
                            padDp(0, 12)
                        }, lp(WRAP, WRAP))
                        addView(View(ctx).apply { setBackgroundColor(if (on) UiColors.Blue else 0) }, lp(dp(64), dp(2)))
                    }, lp(0, WRAP, 1f))
                }
            })
            addView(ctx.divider())
        }
    }

    /** Sort on the left (shows the current order), Filter on the right (blue with a dot when the filter is on). */
    private fun sortFilterBar(): View {
        val ctx = requireContext()
        val sort = LowestPriceSort.valueOf(vm.sort.value)
        val filterOn = vm.kind.value.isNotEmpty() || vm.requestStatus.value.isNotEmpty()
        return ctx.horizontal {
            padDp(4, 0)
            addView(ctx.horizontal {
                padDp(10, 8)
                gravity = Gravity.CENTER_VERTICAL
                background = selectable(ctx)
                onClick { showSortSheet() }
                addView(ctx.icon(R.drawable.ic_tb_arrows_sort, UiColors.Title, 18))
                addView(ctx.text(getString(sort.label()), 14) { padDp(6, 0, 0, 0) })
                addView(ctx.text(getString(if (vm.ascending.value) R.string.sort_low_high else R.string.sort_high_low), 12, UiColors.Grey) {
                    padDp(4, 0, 0, 0)
                })
                addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 16), lp(dp(16), dp(16)).apply { leftMargin = dp(2) })
            })
            addView(ctx.spring())
            val color = if (filterOn) UiColors.Blue else UiColors.Title
            addView(ctx.horizontal {
                padDp(10, 8)
                gravity = Gravity.CENTER_VERTICAL
                background = selectable(ctx)
                onClick { showFilterSidebar() }
                addView(ctx.text(getString(R.string.filter), 14, color, bold = filterOn))
                addView(ctx.frame {
                    addView(ctx.icon(R.drawable.ic_tb_filter, color, 18), flp(dp(18), dp(18)))
                    if (filterOn) addView(View(ctx).apply { background = circle(PriceColor) }, flp(dp(6), dp(6), Gravity.TOP or Gravity.END))
                }, lp(dp(18), dp(18)).apply { leftMargin = dp(6) })
            })
        }
    }

    /** The All checkbox on the left (ticks every product on this page); Simultaneous change on the right. */
    private fun selectBar(): View {
        val ctx = requireContext()
        bulkButton = ctx.text(getString(R.string.lowest_bulk), 13, UiColors.Blue, bold = true, maxLines = 1) {
            gravity = Gravity.CENTER
            padDp(12, 0)
            onClick { if (requestTab) bulkReason() else showBulkSheet() }
        }
        selectAll = AppCompatCheckBox(ctx).apply { isClickable = false }
        // No padding: the All checkbox lines up with the rows' checkboxes; Simultaneous change sits on the right.
        return ctx.horizontal {
            padDp(8, 0, 16, 0)
            gravity = Gravity.CENTER_VERTICAL
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                padDp(0, 0, 8, 0)
                background = selectable(ctx)
                onClick {
                    val shown = vm.items.value.page.items.map { it.product.id }
                    vm.setSelected(shown, !selectAll.isChecked)
                    // Rows on screen are rebuilt with their new tick; the others get it when they come into view.
                    lazy.refreshVisible()
                    updateSelection()
                    updateSave()
                }
                addView(selectAll)
                addView(ctx.text(getString(R.string.lowest_select_all), 14))
            })
            addView(ctx.spring())
            addView(bulkButton, lp(WRAP, dp(32)))
        }
    }

    /**
     * One product. Checkbox at the top left, then the picture. Right: request status (Submitted / Rejected), name
     * and, at the end, the number; Price; Min price box with More. More shows Request date, Inventory and Price
     * history.
     */
    private fun row(item: LowestPriceItem): View {
        val ctx = requireContext()
        val id = item.product.id
        val box = AppCompatCheckBox(ctx).apply { isChecked = vm.isSelected(id); isClickable = false }
        val expanded = vm.isExpanded(id)
        lateinit var details: View
        lateinit var moreLabel: TextView
        lateinit var moreIcon: View
        return ctx.horizontal {
            padDp(0, 12)
            gravity = Gravity.TOP
            addView(ctx.frame {
                background = selectable(ctx)
                contentDescription = item.product.name
                onClick {
                    box.isChecked = !box.isChecked
                    vm.setSelected(listOf(id), box.isChecked)
                    updateSelection()
                    updateSave()
                }
                addView(box, flp(WRAP, WRAP, Gravity.TOP or Gravity.START))
            }, lp(WRAP, WRAP).apply { leftMargin = -dp(8); topMargin = -dp(10) })
            addView(ctx.productImage(item.product, 64), lp(dp(64), dp(64)))
            addView(ctx.vertical {
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    item.request?.let { r ->
                        addView(requestChip(r), lp(WRAP, WRAP).apply { rightMargin = dp(6) })
                        r.rejectReason?.let { reason -> addView(reasonIcon(reason), lp(WRAP, dp(20)).apply { leftMargin = -dp(4) }) }
                    }
                    addView(ctx.text(item.product.name, 14, UiColors.Title, bold = true, maxLines = 1), lp(0, WRAP, 1f))
                    addView(ctx.text(item.product.number, 11, UiColors.Grey, maxLines = 1), lp(WRAP, WRAP).apply { leftMargin = dp(6) })
                })
                addView(infoLine(R.string.lowest_price_label, formatYuan(item.price), PriceColor, bold = true), lp().apply { topMargin = dp(6) })
                // Typing a new min price ticks the product, so Save appears for it.
                val (minRow, label, arrow) = minPriceRow(item, onTyped = {
                    if (!box.isChecked) {
                        box.isChecked = true
                        vm.setSelected(listOf(id), true)
                        updateSelection()
                    }
                }) {
                    vm.toggleExpanded(id)
                    val open = vm.isExpanded(id)
                    details.visibility = if (open) View.VISIBLE else View.GONE
                    moreLabel.text = getString(if (open) R.string.lowest_less else R.string.lowest_more)
                    moreIcon.rotation = if (open) 180f else 0f
                }
                moreLabel = label
                moreIcon = arrow.apply { rotation = if (expanded) 180f else 0f }
                addView(minRow, lp().apply { topMargin = dp(6) })
                details = ctx.vertical {
                    visibility = if (expanded) View.VISIBLE else View.GONE
                    addView(infoLine(R.string.lowest_request_date, item.request?.requestedAt ?: getString(R.string.lowest_none)))
                    item.request?.let { r -> addView(infoLine(R.string.lowest_requested_price, formatYuan(r.price))) }
                    // Request change tab: the request's reason instead of the inventory.
                    if (requestTab) addView(infoLine(R.string.lowest_reason,
                        item.request?.reason?.takeIf { it.isNotBlank() } ?: getString(R.string.lowest_none), maxLines = 3))
                    else addView(infoLine(R.string.listing_inventory, when (item.stock) {
                        null -> getString(R.string.no_inventory)
                        else -> item.stock.toString()
                    }))
                    addView(ctx.horizontal {
                        if (requestTab) addView(smallButton(getString(R.string.lowest_reason)) { showReasonModal(listOf(item)) },
                            lp(WRAP, dp(30)).apply { rightMargin = dp(8) })
                        addView(smallButton(getString(R.string.lowest_price_history)) { nav.openHistory(id, HistoryKind.MIN_PRICE) }, lp(WRAP, dp(30)))
                    }, lp().apply { topMargin = dp(8) })
                }
                addView(details, lp().apply { topMargin = dp(4) })
            }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
        }
    }

    /** Low bordered button (Reason, Price history). */
    private fun smallButton(label: String, onClick: () -> Unit): View {
        val ctx = requireContext()
        return ctx.text(label, 12, UiColors.Title, maxLines = 1) {
            gravity = Gravity.CENTER
            padDp(12, 0)
            background = ctx.pressable(UiColors.White, 12, UiColors.Border)
            onClick(onClick)
        }
    }

    /** Simultaneous change on the Request change tab: one reason for every ticked request. */
    private fun bulkReason() {
        val targets = vm.selectedIn(vm.items.value.page.items).filter { it.request != null }
        if (targets.isEmpty()) Toast.makeText(requireContext(), R.string.lowest_bulk_none, Toast.LENGTH_SHORT).show()
        else showReasonModal(targets)
    }

    /** Reason button / Simultaneous change on the Request change tab: edit the reason of these requests. */
    private fun showReasonModal(items: List<LowestPriceItem>) {
        val single = items.singleOrNull()
        reasonModal(
            subtitle = single?.product?.name ?: resources.getQuantityString(R.plurals.lowest_reason_count, items.size, items.size),
            initial = single?.request?.reason.orEmpty(),
            okLabel = getString(R.string.save),
        ) { reason ->
            vm.setReason(items.map { it.product.id }, reason) { r -> context?.toastResult(r, R.string.lowest_reason_saved) }
        }
    }

    /**
     * Modal: "Request Change" centred at the top, a note that the change is made once Support approves it, what it
     * is for ([subtitle]), the reason box, then Cancel and [okLabel]. A reason is required: [okLabel] stays off
     * while the box is blank.
     */
    private fun reasonModal(subtitle: String, initial: String, okLabel: String, onSave: (String) -> Unit) {
        val ctx = requireContext()
        val field = ctx.plainField(getString(R.string.lowest_reason_hint), 15,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
            singleLine = false).apply {
            filters = arrayOf(InputFilter.LengthFilter(REASON_MAX))
            minLines = 4
            setText(initial)
        }
        val (footer, ok) = ctx.footerButtons(getString(R.string.cancel), okLabel,
            onCancel = { view?.hideKeyboard(); closeModals() },
            onOk = {
                val reason = field.text.toString().trim()
                if (reason.isEmpty()) return@footerButtons
                view?.hideKeyboard()
                onSave(reason)
                closeModals()
            })
        ok.isEnabled = initial.isNotBlank()
        field.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { ok.isEnabled = !s.isNullOrBlank() }
        })
        val content = ctx.vertical {
            addView(ctx.vertical {
                gravity = Gravity.CENTER_HORIZONTAL
                padDp(16, 16, 16, 12)
                addView(ctx.text(getString(R.string.lowest_reason_title), 18, UiColors.Title, bold = true) { gravity = Gravity.CENTER }, lp(WRAP, WRAP))
                addView(ctx.text(getString(R.string.lowest_reason_notice), 13, UiColors.Grey) { gravity = Gravity.CENTER },
                    lp(WRAP, WRAP).apply { topMargin = dp(6) })
                addView(ctx.text(subtitle, 13, UiColors.Title, maxLines = 1) { gravity = Gravity.CENTER },
                    lp(WRAP, WRAP).apply { topMargin = dp(2) })
            })
            addView(ctx.text(getString(R.string.lowest_reason_required), 12, UiColors.Grey) { padDp(16, 0, 16, 6) })
            addView(ctx.inputBox(field, 24 + 4 * 20) { padDp(10, 10) }, lp().apply {
                leftMargin = dp(16); rightMargin = dp(16); bottomMargin = dp(12)
            })
            addView(ctx.divider())
            addView(footer)
        }
        showModal(content, dismissOnBackdrop = false) {}
    }

    private fun requestChip(r: com.healthplus.app.domain.PriceRequest): View {
        val (fg, bg) = when (r.status) {
            PriceRequestStatus.SUBMITTED -> UiColors.Blue to UiColors.SoftBlue
            PriceRequestStatus.REJECTED -> tone(0xFFD9433F.toInt()) to tone(0xFFFDECEC.toInt())
        }
        return requireContext().chip(getString(r.status.label()), fg, bg)
    }

    /** A red "!"; tapping it shows why the request was rejected. */
    private fun reasonIcon(reason: String): View {
        val ctx = requireContext()
        return ctx.frame {
            padDp(4, 0)
            contentDescription = getString(R.string.review_reject_reason)
            addView(ctx.icon(R.drawable.ic_tb_alert_circle, PriceColor, 16), flp(dp(16), dp(16), Gravity.CENTER))
            onClick { ctx.showTooltip(this@frame, getString(R.string.review_reject_reason) + ": " + reason) }
        }
    }

    /**
     * "Min price" with a ¥ box (the current minimum price until changed) and More. Red with a note when the
     * typed price is not valid. Returns the row, More's label and its arrow.
     */
    private fun minPriceRow(item: LowestPriceItem, onTyped: () -> Unit, onMore: () -> Unit): Triple<View, TextView, View> {
        val ctx = requireContext()
        val note = ctx.text(getString(R.string.lowest_invalid), 11, PriceColor) { padDp(0, 3, 0, 0); visibility = View.GONE }
        lateinit var box: LinearLayout
        fun check(text: String) {
            val invalid = LowestPriceViewModel.parse(text)?.isNaN() == true
            box.setError(invalid)
            note.visibility = if (invalid) View.VISIBLE else View.GONE
        }
        val field: EditText = ctx.plainField("0.00", 14, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL).apply {
            filters = arrayOf(InputFilter.LengthFilter(9))
            // Request change tab: the current minimum price, read-only.
            if (requestTab) {
                setText(item.minPrice?.let(LowestPriceViewModel::format) ?: "—")
                isEnabled = false
                setTextColor(UiColors.Grey)
            } else setText(vm.edit(item))
        }
        if (!requestTab) field.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                val t = s?.toString().orEmpty()
                vm.setEdit(item, t)
                if (vm.changes().containsKey(item.product.id)) onTyped()
                check(t)
                updateSave()
            }
        })
        box = ctx.inputBox(field, 34) {
            gravity = Gravity.CENTER_VERTICAL
            padDp(8, 4)
            addView(ctx.text("¥", 14, UiColors.Grey) { padDp(0, 0, 4, 0) }, 0)
        }
        if (requestTab) box.background = ctx.roundedDp(UiColors.PageGrey, 6, UiColors.Border) else check(vm.edit(item))
        val moreLabel = ctx.text(getString(if (vm.isExpanded(item.product.id)) R.string.lowest_less else R.string.lowest_more), 12, UiColors.Blue, maxLines = 1)
        val moreIcon = ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Blue, 14)
        val more = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(8, 0, 4, 0)
            background = selectable(ctx)
            onClick(onMore)
            addView(moreLabel)
            addView(moreIcon, lp(dp(14), dp(14)).apply { leftMargin = dp(2) })
        }
        val view = ctx.vertical {
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                addView(ctx.text(getString(R.string.lowest_min_price), 12, UiColors.Grey), lp(dp(72), WRAP))
                addView(box, lp(0, WRAP, 1f))
                addView(more, lp(WRAP, dp(34)).apply { leftMargin = dp(4) })
            })
            addView(note, lp().apply { leftMargin = dp(72) })
        }
        return Triple(view, moreLabel, moreIcon)
    }

    /** All box: ticked when every product shown is ticked. Simultaneous change is dim until something is ticked. */
    private fun updateSelection() {
        if (!::selectAll.isInitialized) return
        val shown = vm.items.value.page.items
        val count = vm.selectedIn(shown).size
        selectAll.isChecked = shown.isNotEmpty() && count == shown.size
        bulkButton.text = if (count > 0) getString(R.string.lowest_bulk_count, count) else getString(R.string.lowest_bulk)
        bulkButton.background = requireContext().pressable(UiColors.White, 6, if (count > 0) UiColors.Blue else UiColors.Border)
        bulkButton.setTextColor(if (count > 0) UiColors.Blue else UiColors.Grey)
    }

    /** Save is on when there is at least one new price to send and none is invalid; it shows how many. */
    private fun updateSave() {
        // Save is hidden until a product is ticked (and never on Request change).
        saveBar.visibility = if (!requestTab && vm.hasSelection()) View.VISIBLE else View.GONE
        val n = vm.changes().size
        saveButton.isEnabled = n > 0 && !vm.hasInvalid()
        saveButton.text = if (n > 0) getString(R.string.lowest_save_count, n) else getString(R.string.save)
    }

    /** Save: the typed min prices go out as change requests, with the reason asked for in the Request Change modal. */
    private fun confirmSave() {
        val changes = vm.changes()
        if (changes.isEmpty() || vm.hasInvalid()) return
        lazy.view.hideKeyboardOf()
        val single = changes.keys.singleOrNull()?.let { id -> vm.items.value.page.items.firstOrNull { it.product.id == id } }
        reasonModal(
            subtitle = single?.product?.name ?: resources.getQuantityString(R.plurals.lowest_reason_count, changes.size, changes.size),
            initial = "",
            okLabel = getString(R.string.lowest_send),
        ) { reason ->
            vm.save(reason) { r, sent ->
                val c = context ?: return@save
                if (r is ApiResult.Success) Toast.makeText(c, resources.getQuantityString(R.plurals.lowest_saved, sent, sent), Toast.LENGTH_SHORT).show()
                else c.toastResult(r)
            }
        }
    }

    private fun View.hideKeyboardOf() {
        findFocus()?.let { it.hideKeyboard(); it.clearFocus() }
    }

    /**
     * Simultaneous change for the ticked products: one minimum price for all, or a percentage of each product's
     * price. Fills the Min price boxes; nothing is sent until Save.
     */
    private fun showBulkSheet() {
        val ctx = requireContext()
        val targets = vm.selectedIn(vm.items.value.page.items)
        if (targets.isEmpty()) {
            Toast.makeText(ctx, getString(R.string.lowest_bulk_none), Toast.LENGTH_SHORT).show()
            return
        }
        lateinit var sheet: Dialog
        var matchLowest = false
        lateinit var priceBox: LinearLayout
        lateinit var applyButton: TextView
        val options = mutableListOf<Pair<LinearLayout, Boolean>>()
        val field = ctx.plainField("0.00", 15, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL).apply {
            filters = arrayOf(InputFilter.LengthFilter(9))
        }
        // matchLowest = true here means "a percentage of each price"; false = one minimum price for all.
        fun value(): Double? {
            val v = LowestPriceViewModel.parse(field.text.toString()) ?: return null
            return if (v.isNaN() || (matchLowest && v > 100)) Double.NaN else v
        }
        lateinit var unit: TextView
        fun refresh() {
            options.forEach { (rowView, isMatch) ->
                val on = isMatch == matchLowest
                (rowView.getChildAt(0) as TextView).apply { setTextColor(if (on) UiColors.Blue else UiColors.Title) }
                rowView.getChildAt(1).visibility = if (on) View.VISIBLE else View.INVISIBLE
            }
            unit.text = if (matchLowest) "%" else "¥"
            field.hint = if (matchLowest) "90" else "0.00"
            val v = value()
            priceBox.setError(v?.isNaN() == true)
            applyButton.isEnabled = v != null && !v.isNaN()
        }
        field.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) = refresh()
        })
        unit = ctx.text("¥", 15, UiColors.Grey) { padDp(0, 0, 6, 0) }
        priceBox = ctx.inputBox(field, 44) {
            gravity = Gravity.CENTER_VERTICAL
            addView(unit, 0)
        }
        fun option(@StringRes label: Int, isMatch: Boolean): LinearLayout = ctx.horizontal {
            padDp(16, 14)
            gravity = Gravity.CENTER_VERTICAL
            background = selectable(ctx)
            onClick { matchLowest = isMatch; refresh() }
            addView(ctx.text(getString(label), 15), lp(0, WRAP, 1f))
            addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
        }.also { options += it to isMatch }
        val (footer, ok) = ctx.footerButtons(getString(R.string.cancel), getString(R.string.lowest_apply),
            onCancel = { sheet.dismiss() },
            onOk = {
                val v = value()?.takeIf { !it.isNaN() } ?: return@footerButtons
                if (matchLowest) vm.fillPrices(targets, null, v) else vm.fillPrices(targets, v, null)
                sheet.dismiss()
                render()
            })
        applyButton = ok
        val content = ctx.vertical {
            padDp(0, 8, 0, 8)
            addView(ctx.text(resources.getQuantityString(R.plurals.lowest_bulk_title, targets.size, targets.size), 17, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            addView(option(R.string.lowest_bulk_set, false))
            addView(ctx.divider())
            addView(option(R.string.lowest_bulk_percent, true))
            addView(priceBox, lp().apply { leftMargin = dp(16); rightMargin = dp(16); topMargin = dp(8); bottomMargin = dp(8) })
            addView(ctx.divider())
            addView(footer)
        }
        refresh()
        sheet = track(ctx.bottomSheet(content))
    }

    /**
     * Bottom sheet shown on opening the page: a request above the lowest price is rejected automatically, and a
     * change to the lowest price needs an exact reason. "I understand" closes it.
     */
    private fun showRules() {
        val ctx = requireContext()
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            padDp(20, 20, 20, 16)
            gravity = Gravity.CENTER_HORIZONTAL
            addView(ctx.frame {
                background = circle(tone(0xFFFFF4E6.toInt()))
                addView(ctx.icon(R.drawable.ic_tb_alert_circle, tone(0xFFE67700.toInt()), 28), flp(dp(28), dp(28), Gravity.CENTER))
            }, lp(dp(56), dp(56)))
            addView(ctx.text(getString(R.string.lowest_rules_title), 18, UiColors.Title, bold = true) { gravity = Gravity.CENTER },
                lp(WRAP, WRAP).apply { topMargin = dp(12) })
            listOf(R.string.lowest_rule_auto_reject, R.string.lowest_rule_reason).forEach { rule ->
                addView(ctx.horizontal {
                    gravity = Gravity.TOP
                    addView(View(ctx).apply { background = circle(UiColors.Grey) }, lp(dp(5), dp(5)).apply { topMargin = dp(8) })
                    addView(ctx.text(getString(rule), 14, UiColors.Title), lp(0, WRAP, 1f).apply { leftMargin = dp(10) })
                }, lp().apply { topMargin = dp(12) })
            }
            addView(ctx.blackButton(getString(R.string.lowest_rules_ok)) { sheet.dismiss() }, lp(MATCH, dp(44)).apply { topMargin = dp(20) })
        }
        sheet = track(ctx.bottomSheet(content))
    }

    /** Bottom sheet of sort orders: Latest request, Price, Min price; picking the current one again flips it. */
    private fun showSortSheet() {
        val ctx = requireContext()
        lateinit var sheet: Dialog
        val sort = LowestPriceSort.valueOf(vm.sort.value)
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            LowestPriceSort.entries.forEachIndexed { i, s ->
                if (i > 0) addView(ctx.divider())
                val on = s == sort
                addView(ctx.horizontal {
                    padDp(16, 14)
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectable(ctx)
                    onClick {
                        vm.setSort(s)
                        sheet.dismiss()
                    }
                    addView(ctx.text(getString(s.label()), 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on) {
                        addView(ctx.icon(if (vm.ascending.value) R.drawable.ic_tb_sort_ascending else R.drawable.ic_tb_sort_descending,
                            UiColors.Blue, 18), lp(dp(18), dp(18)).apply { rightMargin = dp(8) })
                        addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                    }
                })
            }
        }
        sheet = track(ctx.bottomSheet(content))
    }

    /**
     * Right sidebar: Product type and Request status, each opening a bottom sheet of choices; Reset and Filter at
     * the bottom.
     */
    private fun showFilterSidebar() {
        val ctx = requireContext()
        var kind: ProductKind? = vm.kind.value.takeIf { it.isNotEmpty() }?.let(ProductKind::valueOf)
        var request: PriceRequestStatus? = vm.requestStatus.value.takeIf { it.isNotEmpty() }?.let(PriceRequestStatus::valueOf)
        lateinit var dialog: Dialog
        val kindValue = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val requestValue = ctx.text("", 15, UiColors.Title, maxLines = 1)
        fun refresh() {
            kindValue.text = getString(kind?.label() ?: R.string.kind_all)
            requestValue.text = getString(request.label())
        }
        fun selectRow(@StringRes title: Int, value: TextView, onOpen: () -> Unit): View = ctx.vertical {
            padDp(16, 10)
            addView(ctx.text(getString(title), 13, UiColors.Grey))
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(44)
                padDp(12, 0)
                background = ctx.pressable(UiColors.White, 12, UiColors.Border)
                onClick(onOpen)
                addView(value, lp(0, WRAP, 1f))
                addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 18))
            }, lp().apply { topMargin = dp(6) })
        }
        val (footer, _) = ctx.footerButtons(getString(R.string.reset), getString(R.string.filter),
            onCancel = { kind = null; request = null; refresh() },
            onOk = {
                vm.applyFilter(kind, request)
                dialog.dismiss()
            })
        val content = ctx.vertical {
            addView(ctx.text(getString(R.string.filter), 18, UiColors.Title, bold = true) { padDp(16) })
            addView(ctx.divider())
            addView(ctx.vertical {
                padDp(0, 6)
                addView(selectRow(R.string.draft_kind, kindValue) {
                    val choices = listOf<ProductKind?>(null) + ProductKind.entries
                    optionSheet(getString(R.string.draft_kind), choices.map { getString(it?.label() ?: R.string.kind_all) },
                        choices.indexOf(kind)) { kind = choices[it]; refresh() }
                })
                addView(selectRow(R.string.lowest_request_status, requestValue) {
                    val choices = listOf<PriceRequestStatus?>(null) + PriceRequestStatus.entries
                    optionSheet(getString(R.string.lowest_request_status), choices.map { getString(it.label()) },
                        choices.indexOf(request)) { request = choices[it]; refresh() }
                })
            }, lp(MATCH, 0, 1f))
            addView(ctx.divider())
            addView(footer)
        }
        refresh()
        dialog = track(ctx.endSheet(content))
    }

    /** Bottom sheet with a title and one choice per row; the current one is blue with a check. */
    private fun optionSheet(title: String, labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val ctx = requireContext()
        lateinit var sheet: Dialog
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
                    onClick {
                        onPick(i)
                        sheet.dismiss()
                    }
                    addView(ctx.text(label, 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                })
            }
        }
        sheet = track(ctx.bottomSheet(content))
    }

    /** "Label  value" line in the product details. */
    private fun infoLine(@StringRes label: Int, value: String, color: Int = UiColors.Title, bold: Boolean = false, maxLines: Int = 1): View {
        val ctx = requireContext()
        return ctx.horizontal {
            addView(ctx.text(getString(label), 12, UiColors.Grey), lp(dp(84), WRAP))
            addView(ctx.text(value, 12, color, bold = bold, maxLines = maxLines), lp(0, WRAP, 1f))
            layoutParams = lp().apply { topMargin = dp(2) }
        }
    }

}

private const val REASON_MAX = 200

@StringRes
private fun LowestPriceSort.label(): Int = when (this) {
    LowestPriceSort.LATEST -> R.string.lowest_sort_latest
    LowestPriceSort.PRICE -> R.string.lowest_sort_price
    LowestPriceSort.MIN_PRICE -> R.string.lowest_sort_min
}

@StringRes
private fun PriceRequestStatus?.label(): Int = when (this) {
    null -> R.string.status_all
    PriceRequestStatus.SUBMITTED -> R.string.photo_submitted
    PriceRequestStatus.REJECTED -> R.string.review_rejected
}
