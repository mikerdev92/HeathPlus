package com.healthplus.app.ui.delivery

import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.WindowManager
import android.widget.Toast
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import androidx.annotation.StringRes
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.data.order.OrderRepository
import com.healthplus.app.domain.DeliveryStage
import com.healthplus.app.domain.Order
import com.healthplus.app.domain.OrderSort
import com.healthplus.app.domain.Page
import com.healthplus.app.ui.common.pagination
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.setError
import com.healthplus.app.ui.kit.showKeyboard
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.hScroll
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onBack
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteSearchHeader
import com.healthplus.app.ui.orders.label
import androidx.lifecycle.lifecycleScope
import com.healthplus.app.ui.messageRes
import kotlinx.coroutines.flow.mapLatest
import com.healthplus.app.ui.kit.loadFailedBox
import com.healthplus.app.ui.kit.offlineStrip
import com.healthplus.app.ui.kit.showOffline
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Delivery → Service of an Order: white header with the sidebar button, page name, reload and search (search turns
 * the header into a search field; Back or its arrow closes it). Below it the tabs Waiting Delivery / Progressing /
 * Completed, then the Sort button (a bottom sheet: Creating / Updating / Arrival time), then the selection part:
 * "N selected" with Reset, and the Only Paid Delivery check box with Select all. Then the delivery list: each row
 * has its check box on the left; the order number, order counts, address, creation time, requested delivery time
 * and delivery method; and Edit delivery fee at the bottom right. From shop-service (saved for offline viewing), 50 orders a page.
 */
@AndroidEntryPoint
class OrderServiceFragment : MainPageFragment() {
    private val vm: OrderServiceViewModel by viewModels()
    override val selectedItem get() = DrawerItem.DELIVERY
    private var shownHeader: Pair<Boolean, Boolean>? = null
    private lateinit var tabBar: LinearLayout
    private lateinit var selectionHolder: LinearLayout
    /** Only the rows on screen are built (see LazyList). */
    private lateinit var lazy: LazyList
    private var lastKey: Any? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        tabBar = ctx.vertical { setBackgroundColor(UiColors.White) }
        selectionHolder = ctx.vertical { setBackgroundColor(UiColors.White) }
        lazy = LazyList(ctx).apply { view.padDp(16, 0, 16, 16) }
        frame.hideNavWhileScrolling(lazy.view)
        frame.setBody(ctx.vertical {
            addView(tabBar)
            addView(selectionHolder)
            addView(lazy.view, lp(MATCH, 0, 1f))
        })
        onBack({ vm.headerSearch.value }) { vm.setHeaderSearch(false) }
        collect(combine(vm.headerSearch, vm.refreshing) { s, r -> s to r }) { (s, r) -> renderHeader(s, r) }
        collect(combine(vm.tab, vm.sort, vm.ascending) { t, _, _ -> t }) { renderTabs(OrderServiceTab.valueOf(it)) }
        collect(combine(vm.selected, vm.onlyPaid) { a, b -> a to b }) {
            selectionHolder.removeAllViews()
            selectionHolder.addView(selectionPart())
            selectionHolder.addView(requireContext().divider())
        }
        collect(combine(vm.page, vm.selected, vm.loading, vm.failure, vm.offlineSince) { p, _, _, _, _ -> p }) { renderList(it) }
    }

    /** Found count, the rows, then page numbers. Toggling a check box keeps the scroll position. */
    private fun renderList(page: Page<Order>) {
        val ctx = requireContext()
        val key = listOf(vm.tab.value, vm.query.value, vm.sort.value, vm.ascending.value, vm.onlyPaid.value, page.page, page.total)
        val same = key == lastKey
        lastKey = key
        val head = mutableListOf<() -> View>()
        vm.offlineSince.value?.let { saved -> head += { ctx.offlineStrip(vm::reload).apply { showOffline(saved) } } }
        val failure = vm.failure.value
        if (failure != null) {
            lazy.submit(head + listOf({ ctx.loadFailedBox(getString(failure.messageRes())) { vm.reload() } }), emptyList(), emptyList(), false)
            return
        }
        if (vm.loading.value) {
            lazy.submit(head + listOf({ ctx.frame { padDp(0, 40); addView(android.widget.ProgressBar(ctx), flp(dp(32), dp(32), Gravity.CENTER)) } }),
                emptyList(), emptyList(), false)
            return
        }
        head += {
            ctx.text(resources.getQuantityString(R.plurals.orders_found, page.total, page.total), 13, UiColors.Grey) { padDp(0, 14, 0, 4) }
        }
        if (page.items.isEmpty()) head += {
            ctx.text(getString(R.string.orders_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) }
        }
        val selected = vm.selected.value
        val items: List<() -> View> = page.items.map { o -> { deliveryRow(o, o.id in selected) } }
        val tail = mutableListOf<() -> View>()
        if (page.items.isNotEmpty()) tail += { ctx.divider() }
        if (page.totalPages > 1) tail += { ctx.pagination(page.page, page.totalPages, vm::setPage)!! }
        lazy.submit(head, items, tail, same)
    }

    /**
     * One delivery: the check box at the left centre; the order number, order counts, address, creation time and
     * requested delivery time; the delivery method with Edit delivery fee at the bottom right. Tapping the row
     * toggles the check box.
     */
    private fun deliveryRow(o: Order, checked: Boolean): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(0, 12)
            background = selectable(ctx)
            onClick { vm.toggle(o.id) }
            addView(AppCompatCheckBox(ctx).apply {
                isChecked = checked
                isClickable = false
                minWidth = 0
                minHeight = 0
                setPadding(0, 0, 0, 0)
                contentDescription = getString(R.string.order_number, o.number)
            }, lp(WRAP, WRAP))
            addView(ctx.vertical {
                addView(ctx.text(getString(R.string.order_number, o.number), 15, UiColors.Title, bold = true, maxLines = 1))
                addView(line(R.string.order_service_counts, o.items.sumOf { it.quantity }.toString()), lp().apply { topMargin = dp(6) })
                addView(line(R.string.order_address, o.address, maxLines = 2))
                addView(line(R.string.order_created, o.createdAt))
                addView(line(R.string.order_delivery_request, o.deliveryRequestAt))
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(line(R.string.order_delivery_method, getString(o.deliveryMethod.label())), lp(0, WRAP, 1f))
                    addView(textIconButton(getString(R.string.order_service_fee_edit), R.drawable.ic_tb_pencil, UiColors.Blue) {
                        showFeeSheet(o)
                    }.apply { layoutParams = lp(WRAP, dp(32)).apply { leftMargin = dp(8) } })
                }, lp())
            }, lp(0, WRAP, 1f).apply { leftMargin = dp(8) })
        }
    }

    private fun line(@StringRes label: Int, value: String, maxLines: Int = 1): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.TOP
            addView(ctx.text(getString(label), 13, UiColors.Grey, maxLines = 2), lp(dp(104), WRAP))
            addView(ctx.text(value, 13, UiColors.Title, maxLines = maxLines), lp(0, WRAP, 1f))
            layoutParams = lp().apply { topMargin = dp(3) }
        }
    }

    /**
     * Edit delivery fee: the order number and its current fee, a "¥" amount field (0–9999.99, two decimals), then
     * the "Apply to all selected orders" check box, then Cancel and Save. Save updates the order, or with the box
     * ticked this order and every order ticked in the list (each total follows). The box is off (with a hint) while
     * no other order is ticked.
     */
    private fun showFeeSheet(o: Order) {
        val ctx = requireContext()
        lateinit var sheet: android.app.Dialog
        val field = ctx.plainField("0.00", 16, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL).apply {
            filters = arrayOf(InputFilter.LengthFilter(7))
            setText("%.2f".format(java.util.Locale.US, o.deliveryFee))
            setSelection(text?.length ?: 0)
        }
        val box = ctx.inputBox(field, 44) {
            gravity = Gravity.CENTER_VERTICAL
            addView(ctx.text("¥", 16, UiColors.Title, bold = true), lp(WRAP, WRAP).apply { rightMargin = dp(6) })
        }
        val error = ctx.text(getString(R.string.order_service_fee_invalid), 12, UiColors.Price) { visibility = View.GONE }
        val fee = if (o.deliveryFee == 0.0) getString(R.string.order_fee_free) else "¥%.2f".format(o.deliveryFee)
        // This order and the ones ticked in the list.
        val targets = vm.selected.value + o.id
        val multi = targets.size > 1
        val allBox = AppCompatCheckBox(ctx).apply {
            isClickable = false
            isEnabled = multi
            minWidth = 0
            minHeight = 0
            setPadding(0, 0, 0, 0)
        }
        val allRow = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44)
            padDp(12, 0, 16, 0)
            if (multi) {
                background = selectable(ctx)
                onClick { allBox.isChecked = !allBox.isChecked }
            }
            addView(allBox)
            addView(ctx.text(
                if (multi) getString(R.string.order_service_fee_all, targets.size) else getString(R.string.order_service_fee_all_hint),
                14, if (multi) UiColors.Title else UiColors.Grey, maxLines = 2,
            ), lp(0, WRAP, 1f).apply { leftMargin = dp(6) })
        }
        val (buttons, _) = ctx.footerButtons(getString(R.string.cancel), getString(R.string.save), onCancel = { sheet.dismiss() }) {
            val v = field.text?.toString()?.trim()?.toDoubleOrNull()
            if (v == null || v < 0.0 || v > FEE_MAX) {
                box.setError(true)
                error.visibility = View.VISIBLE
                return@footerButtons
            }
            val ids = if (allBox.isChecked) targets else setOf(o.id)
            viewLifecycleOwner.lifecycleScope.launch {
                when (val r = vm.editFees(ids, Math.round(v * 100) / 100.0)) {
                    is com.healthplus.app.core.ApiResult.Success -> {
                        sheet.dismiss()
                        Toast.makeText(ctx, if (ids.size > 1) resources.getQuantityString(R.plurals.order_service_fee_saved_n, ids.size, ids.size)
                            else getString(R.string.order_service_fee_saved), Toast.LENGTH_SHORT).show()
                    }
                    is com.healthplus.app.core.ApiResult.Failure -> Toast.makeText(ctx, r.messageRes(), Toast.LENGTH_LONG).show()
                }
            }
        }
        field.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { box.setError(false); error.visibility = View.GONE }
        })
        val content = ctx.vertical {
            padDp(0, 8, 0, 8)
            addView(ctx.text(getString(R.string.order_service_fee_edit), 17, UiColors.Title, bold = true) { padDp(16, 8, 16, 2) })
            addView(ctx.text(getString(R.string.order_number, o.number) + " · " + getString(R.string.order_service_fee_now, fee),
                13, UiColors.Grey, maxLines = 2) { padDp(16, 0, 16, 12) })
            addView(box, lp(MATCH, WRAP).apply { leftMargin = dp(16); rightMargin = dp(16) })
            addView(error, lp().apply { leftMargin = dp(16); rightMargin = dp(16); topMargin = dp(4) })
            addView(allRow, lp(MATCH, WRAP).apply { topMargin = dp(4) })
            addView(buttons, lp(MATCH, WRAP).apply { topMargin = dp(8) })
        }
        sheet = track(ctx.bottomSheet(content))
        // Keep the field and buttons above the keyboard.
        sheet.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        field.showKeyboard()
    }

    /** Tabs scroll sideways when the labels do not fit (long translations, narrow screens). */
    private fun renderTabs(selected: OrderServiceTab) {
        val ctx = requireContext()
        tabBar.removeAllViews()
        tabBar.addView(ctx.hScroll(ctx.horizontal {
            padDp(4, 0)
            OrderServiceTab.entries.forEach { t ->
                val on = t == selected
                addView(ctx.vertical {
                    background = selectable(ctx)
                    padDp(12, 0)
                    onClick { vm.setTab(t) }
                    addView(ctx.text(getString(t.label), 14, if (on) UiColors.Blue else UiColors.Title, bold = on, maxLines = 1) {
                        gravity = Gravity.CENTER
                        padDp(0, 12)
                    }, lp(WRAP, WRAP))
                    addView(View(ctx).apply { setBackgroundColor(if (on) UiColors.Blue else 0) }, lp(MATCH, dp(2)))
                }, lp(WRAP, WRAP))
            }
        }))
        tabBar.addView(ctx.divider())
        tabBar.addView(sortBar())
        tabBar.addView(ctx.divider())
    }

    /** "N selected" and Reset; below it the Only Paid Delivery check box and Select all. Compact rows, no borders. */
    private fun selectionPart(): View {
        val ctx = requireContext()
        val count = vm.selected.value.size
        return ctx.vertical {
            setBackgroundColor(UiColors.White)
            // Same left edge as the Sort button's icon.
            padDp(14, 0)
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                addView(ctx.text(getString(R.string.order_service_selected, count), 14,
                    if (count > 0) UiColors.Blue else UiColors.Grey, bold = count > 0, maxLines = 1), lp(0, WRAP, 1f))
                addView(textIconButton(getString(R.string.reset), R.drawable.ic_tb_rotate, UiColors.Title) { vm.resetSelection() })
            }, lp(MATCH, dp(40)))
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                val box = AppCompatCheckBox(ctx).apply {
                    isChecked = vm.onlyPaid.value
                    isClickable = false
                    minWidth = 0
                    minHeight = 0
                    setPadding(0, 0, 0, 0)
                }
                // The check box and its label toggle together.
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectable(ctx)
                    onClick { vm.setOnlyPaid(!vm.onlyPaid.value) }
                    addView(box)
                    addView(ctx.text(getString(R.string.order_service_only_paid), 14, UiColors.Title, maxLines = 2),
                        lp(0, WRAP, 1f).apply { leftMargin = dp(6) })
                }, lp(0, MATCH, 1f))
                addView(textIconButton(getString(R.string.order_service_select_all), R.drawable.ic_tb_checks, UiColors.Blue) { vm.selectAll() })
            }, lp(MATCH, dp(40)))
        }
    }

    /** Borderless text with an icon after it; the row height is its touch area. */
    private fun textIconButton(label: String, @androidx.annotation.DrawableRes icon: Int, color: Int, onClick: () -> Unit): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            background = com.healthplus.app.ui.kit.selectableBorderless(ctx)
            contentDescription = label
            onClick(onClick)
            addView(ctx.text(label, 14, color, maxLines = 1))
            addView(ctx.icon(icon, color, 16), lp(dp(16), dp(16)).apply { leftMargin = dp(4) })
            layoutParams = lp(WRAP, MATCH).apply { leftMargin = dp(12) }
        }
    }

    /** Sort button: icon, the current sort and its direction, and a down arrow. */
    private fun sortBar(): View {
        val ctx = requireContext()
        val sort = OrderSort.valueOf(vm.sort.value)
        return ctx.horizontal {
            setBackgroundColor(UiColors.White)
            padDp(4, 0)
            addView(ctx.horizontal {
                padDp(10, 8)
                gravity = Gravity.CENTER_VERTICAL
                background = selectable(ctx)
                onClick { showSortSheet() }
                addView(ctx.icon(R.drawable.ic_tb_arrows_sort, UiColors.Title, 18))
                addView(ctx.text(getString(sort.label()), 14, maxLines = 1) { padDp(6, 0, 0, 0) })
                addView(ctx.text(getString(directionLabel(vm.ascending.value)), 12, UiColors.Grey, maxLines = 1) { padDp(4, 0, 0, 0) })
                addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 16), lp(dp(16), dp(16)).apply { leftMargin = dp(2) })
            })
        }
    }

    private fun directionLabel(ascending: Boolean): Int = if (ascending) R.string.sort_oldest_first else R.string.sort_newest_first

    /**
     * Bottom sheet: Creating, Updating, Arrival time. The current one is blue with a ✓ and shows its direction;
     * picking it again flips the direction.
     */
    private fun showSortSheet() {
        val ctx = requireContext()
        val current = OrderSort.valueOf(vm.sort.value)
        lateinit var sheet: android.app.Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            addView(ctx.text(getString(R.string.order_sort_title), 17, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            OrderSort.entries.forEach { s ->
                addView(ctx.divider())
                val on = s == current
                val label = getString(s.label()) + if (on) "  " + getString(directionLabel(vm.ascending.value)) else ""
                addView(ctx.horizontal {
                    padDp(16, 14)
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectable(ctx)
                    onClick { vm.setSort(s); sheet.dismiss() }
                    addView(ctx.text(label, 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                })
            }
        }
        sheet = track(ctx.bottomSheet(content))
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
            ctx.frame { addView(ProgressBar(ctx), flp(dp(18), dp(18), Gravity.CENTER)); layoutParams = lp(dp(48), dp(48)) }
        } else {
            ctx.iconButton(R.drawable.ic_tb_refresh, UiColors.Title, getString(R.string.reload)) { vm.reload() }
        }
        val search = ctx.iconButton(R.drawable.ic_tb_search, UiColors.Title, getString(R.string.search)) { vm.setHeaderSearch(true) }
        frame.setHeader(whiteHeader(getString(R.string.delivery_order_service), actions = listOf(reload, search)).view)
    }
}

@HiltViewModel
class OrderServiceViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: OrderRepository,
) : ViewModel() {
    val tab: StateFlow<String> = saved.getStateFlow(KEY_TAB, OrderServiceTab.WAITING.name)
    val sort: StateFlow<String> = saved.getStateFlow(KEY_SORT, OrderSort.CREATED.name)
    val ascending: StateFlow<Boolean> = saved.getStateFlow(KEY_ASC, false)
    /** Ids of the selected orders (saved as a LongArray). */
    val selected: StateFlow<Set<Long>> = saved.getStateFlow(KEY_SELECTED, LongArray(0))
        .map { it.toSet() }.stateIn(viewModelScope, SharingStarted.Eagerly, saved.get<LongArray>(KEY_SELECTED)?.toSet() ?: emptySet())
    val onlyPaid: StateFlow<Boolean> = saved.getStateFlow(KEY_ONLY_PAID, false)
    val query: StateFlow<String> = saved.getStateFlow(KEY_QUERY, "")
    val headerSearch: StateFlow<Boolean> = saved.getStateFlow(KEY_HEADER_SEARCH, false)
    private val pageNo: StateFlow<Int> = saved.getStateFlow(KEY_PAGE, 1)
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()
    private val reloadTick = MutableStateFlow(0)

    private val options = combine(tab, query, combine(sort, ascending) { s, a -> s to a }, onlyPaid, combine(reloadTick, repo.changes) { a, b -> a to b }) { _, _, _, _, _ -> }

    /** Every order of the tab that matches the search and Only Paid Delivery, from the server (null while loading). */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val all: StateFlow<com.healthplus.app.data.remote.Loaded<List<Order>>?> = options
        .mapLatest {
            try {
                repo.deliveries(DeliveryStage.valueOf(tab.value), query.value, OrderSort.valueOf(sort.value), ascending.value, onlyPaid.value)
            } finally { _refreshing.value = false }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The current page of the list. */
    val page: StateFlow<Page<Order>> = combine(all, pageNo) { a, p -> pageOf(a?.data.orEmpty(), p) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, pageOf(emptyList(), pageNo.value))

    /** Loading for the first time / failed with nothing saved / showing saved data (time saved). */
    val loading: StateFlow<Boolean> = all.map { it == null }.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val failure: StateFlow<com.healthplus.app.core.ApiResult.Failure?> =
        all.map { a -> a?.failure?.takeIf { a.data == null } }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val offlineSince: StateFlow<Long?> = all.map { a -> a?.takeIf { it.fromCache }?.savedAt }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private fun current(): List<Order> = all.value?.data.orEmpty()

    private fun pageOf(all: List<Order>, page: Int): Page<Order> {
        val totalPages = maxOf(1, (all.size + PAGE_SIZE - 1) / PAGE_SIZE)
        val p = page.coerceIn(1, totalPages)
        return Page(all.drop((p - 1) * PAGE_SIZE).take(PAGE_SIZE), p, totalPages, all.size)
    }

    fun setQuery(q: String) {
        saved[KEY_QUERY] = q
        saved[KEY_PAGE] = 1
        keepVisibleSelection()
    }

    fun setPage(p: Int) { saved[KEY_PAGE] = p }

    /** A new tab starts with nothing selected, on page 1. */
    fun setTab(t: OrderServiceTab) {
        if (t.name == tab.value) return
        resetSelection()
        saved[KEY_TAB] = t.name
        saved[KEY_PAGE] = 1
    }

    fun toggle(id: Long) {
        val now = selected.value
        saved[KEY_SELECTED] = (if (id in now) now - id else now + id).toLongArray()
    }

    fun resetSelection() { saved[KEY_SELECTED] = LongArray(0) }

    /** Selects every order in the list (all pages). */
    fun selectAll() { saved[KEY_SELECTED] = current().map { it.id }.toLongArray() }

    fun setOnlyPaid(on: Boolean) {
        saved[KEY_ONLY_PAID] = on
        saved[KEY_PAGE] = 1
        keepVisibleSelection()
    }

    /** Orders hidden by a new search or Only Paid Delivery are no longer selected. */
    private fun keepVisibleSelection() {
        val ids = current().map { it.id }.toSet()
        saved[KEY_SELECTED] = selected.value.filter { it in ids }.toLongArray()
    }

    /** A new sort starts newest first; the current one again flips the direction. */
    fun setSort(s: OrderSort) {
        if (s.name == sort.value) saved[KEY_ASC] = !ascending.value else { saved[KEY_SORT] = s.name; saved[KEY_ASC] = false }
        saved[KEY_PAGE] = 1
    }

    suspend fun editFees(ids: Collection<Long>, fee: Double) = repo.editDeliveryFees(ids, fee)

    /** Closing the search also clears it. */
    fun setHeaderSearch(open: Boolean) {
        saved[KEY_HEADER_SEARCH] = open
        if (!open) setQuery("")
    }

    /** Reloads the list from the server; the header shows a spinner until it is back. */
    fun reload() {
        if (_refreshing.value) return
        _refreshing.value = true
        reloadTick.value++
    }

    private companion object {
        const val PAGE_SIZE = 50
        const val KEY_TAB = "tab"
        const val KEY_SORT = "sort"
        const val KEY_ASC = "ascending"
        const val KEY_SELECTED = "selected"
        const val KEY_ONLY_PAID = "only_paid"
        const val KEY_QUERY = "query"
        const val KEY_HEADER_SEARCH = "header_search"
        const val KEY_PAGE = "page"
    }
}

/** Tabs of Service of an Order. */
enum class OrderServiceTab(@StringRes val label: Int) {
    WAITING(R.string.order_service_waiting),
    PROGRESSING(R.string.order_service_progressing),
    COMPLETED(R.string.order_service_completed),
}

private const val FEE_MAX = 9999.99
