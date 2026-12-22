package com.healthplus.app.ui.reduce

import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import java.util.Locale
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.healthplus.app.ui.kit.shimmerCompact
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.core.view.ViewCompat
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import kotlinx.coroutines.flow.first
import com.healthplus.app.core.ApiResult
import com.healthplus.app.ui.kit.toastResult
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.data.reduce.ReduceRepository
import com.healthplus.app.domain.Page
import com.healthplus.app.domain.PriceReduction
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.ReductionDateRange
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.common.pagination
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.circle
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.hScroll
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onBack
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.hideKeyboard
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.showKeyboard
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.selectableBorderless
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteSearchHeader
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.ui.products.label
import com.healthplus.app.ui.products.productImage
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Reduce service → Normal reduce service ("Price reduction"): white header with the sidebar button, page name,
 * reload and search; the product-type tabs; "Date: Select" (a bottom sheet of ranges) with Reset; then the
 * reduced products, 50 a page. Each row: the product picture with its check box on the top-left corner, its name, number,
 * reduction price and price with More, which shows the period and inventory. The blue + at the bottom right adds
 * a reduction. From shops-service, saved for offline viewing.
 */
@AndroidEntryPoint
class NormalReduceFragment : MainPageFragment() {
    private val vm: NormalReduceViewModel by viewModels()
    override val selectedItem get() = DrawerItem.REDUCE
    private var shownHeader: Pair<Boolean, Boolean>? = null
    private lateinit var topBar: LinearLayout
    private lateinit var lazy: LazyList
    private var lastKey: Any? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        topBar = ctx.vertical { setBackgroundColor(UiColors.White) }
        // Room at the end of the list so the + button does not cover the last row.
        lazy = LazyList(ctx).apply { view.padDp(16, 0, 16, 88) }
        frame.hideNavWhileScrolling(lazy.view)
        frame.setBody(ctx.frame {
            addView(ctx.vertical {
                addView(syncStatusView(vm.sync) { vm.reload() })
                addView(topBar)
                addView(lazy.view, lp(MATCH, 0, 1f))
            }, flp())
            addView(addButton(), flp(dp(56), dp(56), Gravity.BOTTOM or Gravity.END) { rightMargin = dp(16); bottomMargin = dp(16) })
        })
        onBack({ vm.headerSearch.value }) { vm.setHeaderSearch(false) }
        collect(combine(vm.headerSearch, vm.refreshing) { s, r -> s to r }) { (s, r) -> renderHeader(s, r) }
        collect(combine(vm.kind, vm.range) { k, r -> k to r }) { (k, r) -> renderTop(k, r) }
        collect(combine(vm.page, vm.selected, vm.expanded) { p, _, _ -> p }) { renderList(it) }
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
                getString(R.string.reduce_search_hint)).view)
            return
        }
        val reload: View = if (refreshing) {
            ctx.shimmerCompact()
        } else {
            ctx.iconButton(R.drawable.ic_tb_refresh, UiColors.Title, getString(R.string.reload)) { vm.reload() }
        }
        val search = ctx.iconButton(R.drawable.ic_tb_search, UiColors.Title, getString(R.string.search)) { vm.setHeaderSearch(true) }
        frame.setHeader(whiteHeader(getString(R.string.reduce_title), actions = listOf(reload, search)).view)
    }

    /** Product-type tabs (scrolling sideways), then the Date row. */
    private fun renderTop(kind: String, range: String) {
        val ctx = requireContext()
        topBar.removeAllViews()
        val kinds: List<ProductKind?> = listOf(null) + ProductKind.entries
        topBar.addView(ctx.hScroll(ctx.horizontal {
            padDp(4, 0)
            kinds.forEach { k ->
                val on = (k?.name ?: "") == kind
                addView(ctx.vertical {
                    background = selectable(ctx)
                    padDp(12, 0)
                    onClick { vm.setKind(k) }
                    addView(ctx.text(getString(k?.label() ?: R.string.kind_all), 14, if (on) UiColors.Blue else UiColors.Title,
                        bold = on, maxLines = 1) { gravity = Gravity.CENTER; padDp(0, 12) }, lp(WRAP, WRAP))
                    addView(View(ctx).apply { setBackgroundColor(if (on) UiColors.Blue else 0) }, lp(MATCH, dp(2)))
                }, lp(WRAP, WRAP))
            }
        }))
        topBar.addView(ctx.divider())
        topBar.addView(dateRow(range.takeIf { it.isNotEmpty() }?.let(ReductionDateRange::valueOf)))
        topBar.addView(ctx.divider())
    }

    /** "Date:" and the chosen range (or Select) with a down arrow; Reset at the right. */
    private fun dateRow(range: ReductionDateRange?): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(14, 0)
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                background = selectable(ctx)
                onClick { showDateSheet() }
                addView(ctx.icon(R.drawable.ic_tb_calendar, UiColors.Title, 18))
                addView(ctx.text(getString(R.string.reduce_date), 14, UiColors.Grey, maxLines = 1) { padDp(6, 0, 0, 0) })
                addView(ctx.text(getString(range?.label() ?: R.string.reduce_date_select), 14,
                    if (range != null) UiColors.Blue else UiColors.Title, bold = range != null, maxLines = 1) { padDp(4, 0, 0, 0) })
                addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 16), lp(dp(16), dp(16)).apply { leftMargin = dp(2) })
            }, lp(0, MATCH, 1f))
            addView(textIconButton(getString(R.string.reset), R.drawable.ic_tb_rotate, UiColors.Title) { vm.setRange(null) },
                lp(WRAP, MATCH).apply { leftMargin = dp(12) })
            layoutParams = lp(MATCH, dp(44))
        }
    }

    /** Bottom sheet of date ranges; the current one is blue with a ✓. */
    private fun showDateSheet() {
        val ctx = requireContext()
        val current = vm.range.value
        lateinit var sheet: android.app.Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            addView(ctx.text(getString(R.string.reduce_date_title), 17, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            ReductionDateRange.entries.forEach { r ->
                addView(ctx.divider())
                val on = r.name == current
                addView(ctx.horizontal {
                    padDp(16, 14)
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectable(ctx)
                    onClick { vm.setRange(r); sheet.dismiss() }
                    addView(ctx.text(getString(r.label()), 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                })
            }
        }
        sheet = track(ctx.bottomSheet(content))
    }

    /** Found count, the rows, then page numbers. Ticking or expanding a row keeps the scroll position. */
    private fun renderList(page: Page<PriceReduction>) {
        val ctx = requireContext()
        val key = listOf(vm.kind.value, vm.range.value, vm.query.value, page.page, page.total)
        val same = key == lastKey
        lastKey = key
        val head = mutableListOf<() -> View>({
            ctx.text(resources.getQuantityString(R.plurals.products_found, page.total, page.total), 13, UiColors.Grey) { padDp(0, 14, 0, 4) }
        })
        if (page.items.isEmpty()) head += {
            ctx.text(getString(R.string.reduce_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) }
        }
        val selected = vm.selected.value
        val expanded = vm.expanded.value
        val items: List<() -> View> = page.items.map { r -> { reductionRow(r, r.id in selected, r.id in expanded) } }
        val tail = mutableListOf<() -> View>()
        if (page.items.isNotEmpty()) tail += { ctx.divider() }
        if (page.totalPages > 1) tail += { ctx.pagination(page.page, page.totalPages, vm::setPage)!! }
        lazy.submit(head, items, tail, same)
    }

    /**
     * One reduced product: the picture with a bare check box on its top-left corner, then the name, number, reduction
     * price and price (with More / Less at the right); More shows the period and inventory.
     */
    private fun reductionRow(r: PriceReduction, checked: Boolean, open: Boolean): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.TOP
            padDp(0, 12)
            // The picture; the check box sits on its top-left corner with no background. Tapping either ticks it.
            addView(ctx.frame {
                onClick { vm.toggle(r.id) }
                addView(ctx.productImage(r.product, 76), flp(dp(76), dp(76)))
                addView(AppCompatCheckBox(ctx).apply {
                    isChecked = checked
                    contentDescription = r.product.name
                    background = null
                    minWidth = 0
                    minHeight = 0
                    setPadding(0, 0, 0, 0)
                    setOnClickListener { vm.toggle(r.id) }
                }, flp(WRAP, WRAP, Gravity.TOP or Gravity.START) { leftMargin = dp(2); topMargin = dp(2) })
            }, lp(dp(76), dp(76)))
            addView(ctx.vertical {
                addView(ctx.text(r.product.name, 15, UiColors.Title, bold = true, maxLines = 2))
                addView(line(R.string.reduce_number, r.product.number), lp().apply { topMargin = dp(4) })
                addView(reducedPriceRow(r))
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(line(R.string.reduce_price, money(r.price)), lp(0, WRAP, 1f))
                    addView(textIconButton(getString(if (open) R.string.reduce_less else R.string.reduce_more),
                        if (open) R.drawable.ic_tb_chevron_up else R.drawable.ic_tb_chevron_down, UiColors.Blue) { vm.toggleExpanded(r.id) },
                        lp(WRAP, dp(28)).apply { leftMargin = dp(8) })
                }, lp())
                if (open) {
                    addView(line(R.string.reduce_period, "${r.start} ~ ${r.end}"))
                    addView(line(R.string.reduce_inventory, r.stock?.toString() ?: getString(R.string.reduce_inventory_none),
                        if (r.stock == 0) UiColors.Price else UiColors.Title))
                }
            }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
        }
    }

    /**
     * "Reduction price" with an editable ¥ amount. Done on the keyboard, or leaving the field, saves it when it is
     * above ¥0 and below the price; otherwise the old amount comes back with a message.
     */
    private fun reducedPriceRow(r: PriceReduction): View {
        val ctx = requireContext()
        val old = "%.2f".format(Locale.US, r.reducedPrice)
        val field = ctx.plainField("0.00", 13, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL).apply {
            filters = arrayOf(InputFilter.LengthFilter(8))
            setText(old)
            setTextColor(UiColors.Price)
            typeface = com.healthplus.app.ui.kit.AppFonts.bold(context)
            imeOptions = EditorInfo.IME_ACTION_DONE
            contentDescription = getString(R.string.reduce_reduced_price)
        }
        fun commit() {
            val text = field.text?.toString()?.trim().orEmpty()
            if (text == old) return
            val v = text.toDoubleOrNull()
            if (v == null || v <= 0.0 || v >= r.price) {
                field.setText(old)
                Toast.makeText(ctx, R.string.ra_err_price, Toast.LENGTH_SHORT).show()
                return
            }
            vm.editReducedPrice(r.id, Math.round(v * 100) / 100.0) { res ->
                if (res is ApiResult.Failure) field.setText(old)
                context?.toastResult(res)
            }
        }
        field.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) { v.clearFocus(); v.hideKeyboard(); commit(); true } else false
        }
        field.setOnFocusChangeListener { _, focused -> if (!focused) commit() }
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            addView(ctx.text(getString(R.string.reduce_reduced_price), 13, UiColors.Grey, maxLines = 1), lp(WRAP, WRAP).apply { rightMargin = dp(8) })
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                padDp(8, 4)
                background = ctx.roundedDp(UiColors.White, 12, UiColors.Border)
                addView(ctx.text("¥", 13, UiColors.Price, bold = true), lp(WRAP, WRAP).apply { rightMargin = dp(2) })
                addView(field, lp(dp(72), WRAP))
                addView(ctx.icon(R.drawable.ic_tb_pencil, UiColors.Grey, 14), lp(dp(14), dp(14)).apply { leftMargin = dp(4) })
                onClick { field.showKeyboard() }
            }, lp(WRAP, WRAP))
            layoutParams = lp().apply { topMargin = dp(4) }
        }
    }

    private fun line(@StringRes label: Int, value: String, color: Int = UiColors.Title, bold: Boolean = false): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.TOP
            // Labels take their own width so short values (prices, dates) are not cut off.
            addView(ctx.text(getString(label), 13, UiColors.Grey, maxLines = 1), lp(WRAP, WRAP).apply { rightMargin = dp(8) })
            addView(ctx.text(value, 13, color, bold = bold, maxLines = 2), lp(0, WRAP, 1f))
            layoutParams = lp().apply { topMargin = dp(3) }
        }
    }

    /** Borderless text with an icon after it. */
    private fun textIconButton(label: String, @DrawableRes icon: Int, color: Int, onClick: () -> Unit): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            background = selectableBorderless(ctx)
            contentDescription = label
            onClick(onClick)
            addView(ctx.text(label, 13, color, maxLines = 1))
            addView(ctx.icon(icon, color, 16), lp(dp(16), dp(16)).apply { leftMargin = dp(2) })
        }
    }

    /** Round blue + at the bottom right: Add price reduction. */
    private fun addButton(): View {
        val ctx = requireContext()
        return ctx.frame {
            background = circle(UiColors.Blue)
            contentDescription = getString(R.string.reduce_add)
            ViewCompat.setElevation(this, dp(6).toFloat())
            isClickable = true
            onClick { nav.openAddReduction() }
            addView(ctx.text("+", 30, UiColors.OnColor) { gravity = Gravity.CENTER; includeFontPadding = false },
                FrameLayout.LayoutParams(MATCH, MATCH))
        }
    }
}

private fun money(v: Double) = "¥%.2f".format(v)

@StringRes
private fun ReductionDateRange.label(): Int = when (this) {
    ReductionDateRange.TODAY -> R.string.range_today
    ReductionDateRange.YESTERDAY -> R.string.range_yesterday
    ReductionDateRange.LAST_7_DAYS -> R.string.range_last_7_days
    ReductionDateRange.THIS_WEEK -> R.string.range_this_week
    ReductionDateRange.LAST_WEEK -> R.string.range_last_week
    ReductionDateRange.LAST_30_DAYS -> R.string.range_last_30_days
    ReductionDateRange.THIS_MONTH -> R.string.range_this_month
}

@HiltViewModel
class NormalReduceViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: ReduceRepository,
) : ViewModel() {
    /** Product type name; "" = all types. */
    val kind: StateFlow<String> = saved.getStateFlow(KEY_KIND, "")
    /** Date range name; "" = none chosen. */
    val range: StateFlow<String> = saved.getStateFlow(KEY_RANGE, "")
    val query: StateFlow<String> = saved.getStateFlow(KEY_QUERY, "")
    val headerSearch: StateFlow<Boolean> = saved.getStateFlow(KEY_HEADER_SEARCH, false)
    private val pageNo: StateFlow<Int> = saved.getStateFlow(KEY_PAGE, 1)
    val selected: StateFlow<Set<Long>> = idSet(KEY_SELECTED)
    /** Rows showing their period and inventory (More). */
    val expanded: StateFlow<Set<Long>> = idSet(KEY_EXPANDED)
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()
    private val reloadTick = MutableStateFlow(0)

    val page: StateFlow<Page<PriceReduction>> = combine(kind, range, query, pageNo, combine(reloadTick, repo.changes) { a, b -> a to b }) { _, _, _, p, _ -> pageOf(p) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, pageOf(pageNo.value))

    private fun idSet(key: String): StateFlow<Set<Long>> = saved.getStateFlow(key, LongArray(0)).map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, saved.get<LongArray>(key)?.toSet() ?: emptySet())

    private fun current(): List<PriceReduction> = repo.reductions(
        kind.value.takeIf { it.isNotEmpty() }?.let(ProductKind::valueOf),
        query.value,
        range.value.takeIf { it.isNotEmpty() }?.let(ReductionDateRange::valueOf),
    )

    private fun pageOf(page: Int): Page<PriceReduction> {
        val all = current()
        val totalPages = maxOf(1, (all.size + PAGE_SIZE - 1) / PAGE_SIZE)
        val p = page.coerceIn(1, totalPages)
        return Page(all.drop((p - 1) * PAGE_SIZE).take(PAGE_SIZE), p, totalPages, all.size)
    }

    fun setKind(k: ProductKind?) { saved[KEY_KIND] = k?.name ?: ""; saved[KEY_PAGE] = 1 }
    fun setRange(r: ReductionDateRange?) { saved[KEY_RANGE] = r?.name ?: ""; saved[KEY_PAGE] = 1 }
    fun setQuery(q: String) { saved[KEY_QUERY] = q; saved[KEY_PAGE] = 1 }
    fun setPage(p: Int) { saved[KEY_PAGE] = p }

    fun toggle(id: Long) = flip(KEY_SELECTED, selected.value, id)
    fun toggleExpanded(id: Long) = flip(KEY_EXPANDED, expanded.value, id)

    val sync = repo.status

    init { repo.ensure() }

    fun editReducedPrice(id: Long, price: Double, done: (ApiResult<*>) -> Unit) {
        viewModelScope.launch { done(repo.editReducedPrice(id, price)) }
    }

    private fun flip(key: String, now: Set<Long>, id: Long) {
        saved[key] = (if (id in now) now - id else now + id).toLongArray()
    }

    /** Closing the search also clears it. */
    fun setHeaderSearch(open: Boolean) {
        saved[KEY_HEADER_SEARCH] = open
        if (!open) setQuery("")
    }

    /** Fetches the reductions again; the spinner shows until the server answers. */
    fun reload() {
        if (_refreshing.value) return
        viewModelScope.launch {
            _refreshing.value = true
            repo.refresh()
            delay(300)
            sync.first { !it.loading }
            reloadTick.value++
            _refreshing.value = false
        }
    }

    private companion object {
        const val PAGE_SIZE = 50
        const val KEY_KIND = "kind"
        const val KEY_RANGE = "range"
        const val KEY_QUERY = "query"
        const val KEY_HEADER_SEARCH = "header_search"
        const val KEY_PAGE = "page"
        const val KEY_SELECTED = "selected"
        const val KEY_EXPANDED = "expanded"
    }
}
