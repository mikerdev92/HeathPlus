package com.healthplus.app.ui.reduce

import android.app.DatePickerDialog
import android.app.Dialog
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.core.view.ViewCompat
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import kotlinx.coroutines.launch
import com.healthplus.app.core.ApiResult
import com.healthplus.app.ui.messageRes
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.data.preferential.PreferentialRepository
import com.healthplus.app.domain.Listing
import com.healthplus.app.domain.Page
import com.healthplus.app.domain.PreferentialFilter
import com.healthplus.app.domain.PreferentialProblem
import com.healthplus.app.domain.PreferentialProduct
import com.healthplus.app.domain.PreferentialSort
import com.healthplus.app.domain.PreferentialStatus
import com.healthplus.app.domain.PreferentialType
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.common.pagination
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.blackButton
import com.healthplus.app.ui.kit.circle
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.hScroll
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
import com.healthplus.app.ui.kit.selectableBorderless
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteSearchHeader
import com.healthplus.app.ui.products.label
import com.healthplus.app.ui.products.productImage
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject
import com.healthplus.app.ui.kit.tone

/**
 * Reduce service → By preferential points: the preferential product list. Header with the sidebar button, page
 * name and search; tabs Manifestation / Waiting manifestation / Waiting request / Rejected (with counts); Sort and
 * Filter; the select-all check box with Set together; then the products (picture with its check box on the
 * top-left corner, name, number, price, preferential, period, and the reason when rejected). The blue + opens the
 * Preferential add modal (Set together opens it for the ticked products). From shops-service, saved for offline viewing.
 */
@AndroidEntryPoint
class PreferentialFragment : MainPageFragment() {
    private val vm: PreferentialViewModel by viewModels()
    override val selectedItem get() = DrawerItem.REDUCE
    private var searchShown = false
    private lateinit var topBar: LinearLayout
    private lateinit var checkBar: LinearLayout
    private lateinit var lazy: LazyList
    private var lastKey: Any? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        topBar = ctx.vertical { setBackgroundColor(UiColors.White) }
        checkBar = ctx.vertical { setBackgroundColor(UiColors.White) }
        lazy = LazyList(ctx).apply { view.padDp(16, 0, 16, 88) }
        frame.hideNavWhileScrolling(lazy.view)
        frame.setBody(ctx.frame {
            addView(ctx.vertical {
                addView(syncStatusView(vm.sync) { vm.reload() })
                addView(topBar)
                addView(checkBar)
                addView(lazy.view, lp(MATCH, 0, 1f))
            }, flp())
            addView(addButton(), flp(dp(56), dp(56), Gravity.BOTTOM or Gravity.END) { rightMargin = dp(16); bottomMargin = dp(16) })
        })
        onBack({ vm.headerSearch.value }) { vm.setHeaderSearch(false) }
        collect(vm.headerSearch) { renderHeader(it) }
        collect(combine(vm.tab, vm.sort, vm.filterType, vm.filterKind, vm.counts) { _, _, _, _, c -> c }) { renderTop(it) }
        collect(combine(vm.page, vm.selected) { p, s -> p to s }) { (p, s) ->
            renderCheckBar(s)
            renderList(p, s)
        }
        // The modal was open before a rotation / language switch: open it again with what was entered.
        if (vm.modal != PreferentialViewModel.MODAL_NONE) openModal()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        searchShown = false
        lastKey = null
    }

    private fun renderHeader(searching: Boolean) {
        // The search field is not rebuilt while open (it would lose the cursor).
        if (searching && searchShown) return
        searchShown = searching
        val ctx = requireContext()
        if (searching) {
            frame.setHeader(ctx.whiteSearchHeader(vm.query.value, vm::setQuery, { vm.setHeaderSearch(false) },
                getString(R.string.reduce_search_hint)).view)
            return
        }
        val search = ctx.iconButton(R.drawable.ic_tb_search, UiColors.Title, getString(R.string.search)) { vm.setHeaderSearch(true) }
        frame.setHeader(whiteHeader(getString(R.string.pref_title), actions = listOf(search)).view)
    }

    /** Tabs with counts (scrolling sideways), then Sort at the left and Filter at the right. */
    private fun renderTop(counts: Map<PreferentialStatus, Int>) {
        val ctx = requireContext()
        topBar.removeAllViews()
        topBar.addView(ctx.hScroll(ctx.horizontal {
            padDp(4, 0)
            PreferentialRepository.TABS.forEach { t ->
                val on = t.name == vm.tab.value
                addView(ctx.vertical {
                    background = selectable(ctx)
                    padDp(12, 0)
                    onClick { vm.setTab(t) }
                    addView(ctx.text(getString(t.label()) + " " + (counts[t] ?: 0), 14, if (on) UiColors.Blue else UiColors.Title,
                        bold = on, maxLines = 1) { gravity = Gravity.CENTER; padDp(0, 12) }, lp(WRAP, WRAP))
                    addView(View(ctx).apply { setBackgroundColor(if (on) UiColors.Blue else 0) }, lp(MATCH, dp(2)))
                }, lp(WRAP, WRAP))
            }
        }))
        topBar.addView(ctx.divider())
        val filterOn = vm.filter.active
        topBar.addView(ctx.horizontal {
            padDp(4, 0)
            addView(ctx.horizontal {
                padDp(10, 8)
                gravity = Gravity.CENTER_VERTICAL
                background = selectable(ctx)
                onClick { showSortSheet() }
                addView(ctx.icon(R.drawable.ic_tb_arrows_sort, UiColors.Title, 18))
                addView(ctx.text(getString(PreferentialSort.valueOf(vm.sort.value).label()), 14, maxLines = 1) { padDp(6, 0, 0, 0) })
                addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 16), lp(dp(16), dp(16)).apply { leftMargin = dp(2) })
            })
            addView(View(ctx), lp(0, 1, 1f))
            val color = if (filterOn) UiColors.Blue else UiColors.Title
            addView(ctx.horizontal {
                padDp(10, 8)
                gravity = Gravity.CENTER_VERTICAL
                background = selectable(ctx)
                onClick { showFilterSheet() }
                addView(ctx.text(getString(R.string.filter), 14, color, bold = filterOn))
                addView(ctx.frame {
                    addView(ctx.icon(R.drawable.ic_tb_filter, color, 18), flp(dp(18), dp(18)))
                    if (filterOn) addView(View(ctx).apply { background = circle(UiColors.Price) }, flp(dp(6), dp(6), Gravity.TOP or Gravity.END))
                }, lp(dp(18), dp(18)).apply { leftMargin = dp(6) })
            })
        })
        topBar.addView(ctx.divider())
    }

    /** Select-all check box at the left (ticks every product of the list), Set together at the right. */
    private fun renderCheckBar(selected: Set<Long>) {
        val ctx = requireContext()
        checkBar.removeAllViews()
        val ids = vm.listIds()
        val all = ids.isNotEmpty() && selected.containsAll(ids)
        checkBar.addView(ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(14, 0)
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                background = selectable(ctx)
                onClick { vm.toggleAll() }
                addView(checkBox(all))
                val label = getString(R.string.order_service_select_all) + if (selected.isNotEmpty()) " (${selected.size})" else ""
                addView(ctx.text(label, 14, if (selected.isNotEmpty()) UiColors.Blue else UiColors.Title, maxLines = 1),
                    lp(WRAP, WRAP).apply { leftMargin = dp(6) })
            }, lp(0, MATCH, 1f))
            addView(textIconButton(getString(R.string.pref_set_together), R.drawable.ic_tb_pencil, UiColors.Blue) { setTogether() },
                lp(WRAP, MATCH).apply { leftMargin = dp(12) })
            layoutParams = lp(MATCH, dp(44))
        })
        checkBar.addView(ctx.divider())
    }

    private fun checkBox(checked: Boolean): View = AppCompatCheckBox(requireContext()).apply {
        isChecked = checked
        isClickable = false
        minWidth = 0
        minHeight = 0
        setPadding(0, 0, 0, 0)
    }

    private fun renderList(page: Page<PreferentialProduct>, selected: Set<Long>) {
        val ctx = requireContext()
        val key = listOf(vm.tab.value, vm.query.value, vm.sort.value, vm.filter, page.page, page.total)
        val same = key == lastKey
        lastKey = key
        val head = mutableListOf<() -> View>({
            ctx.text(resources.getQuantityString(R.plurals.products_found, page.total, page.total), 13, UiColors.Grey) { padDp(0, 14, 0, 4) }
        })
        if (page.items.isEmpty()) head += {
            ctx.text(getString(R.string.pref_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) }
        }
        val items: List<() -> View> = page.items.map { e -> { row(e, e.id in selected) } }
        val tail = mutableListOf<() -> View>()
        if (page.items.isNotEmpty()) tail += { ctx.divider() }
        if (page.totalPages > 1) tail += { ctx.pagination(page.page, page.totalPages, vm::setPage)!! }
        lazy.submit(head, items, tail, same)
    }

    /** Picture with the check box on its top-left corner (tapping the picture ticks it), then the details. */
    private fun row(e: PreferentialProduct, checked: Boolean): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.TOP
            padDp(0, 12)
            addView(ctx.frame {
                contentDescription = e.product.name
                onClick { vm.toggle(e.id) }
                addView(ctx.productImage(e.product, 76), flp(dp(76), dp(76)))
                addView(checkBox(checked), flp(WRAP, WRAP, Gravity.TOP or Gravity.START))
            }, lp(dp(76), dp(76)))
            addView(ctx.vertical {
                addView(ctx.text(e.product.name, 15, UiColors.Title, bold = true, maxLines = 2))
                addView(line(R.string.reduce_number, e.product.number), lp().apply { topMargin = dp(4) })
                addView(line(R.string.reduce_price, money(e.price)))
                addView(line(R.string.pref_preferential, valueText(e.type, e.value), UiColors.Price, bold = true))
                addView(line(R.string.reduce_period, "${e.start} ~ ${e.end}"))
                e.rejectReason?.let { addView(line(R.string.pref_reason, it, UiColors.Price, maxLines = 3)) }
            }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
        }
    }

    private fun line(@StringRes label: Int, value: String, color: Int = UiColors.Title, bold: Boolean = false, maxLines: Int = 2): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.TOP
            addView(ctx.text(getString(label), 13, UiColors.Grey, maxLines = 1), lp(WRAP, WRAP).apply { rightMargin = dp(8) })
            addView(ctx.text(value, 13, color, bold = bold, maxLines = maxLines), lp(0, WRAP, 1f))
            layoutParams = lp().apply { topMargin = dp(3) }
        }
    }

    private fun valueText(type: PreferentialType, value: Int): String =
        if (type == PreferentialType.RATE) getString(R.string.ra_off, value) else getString(R.string.pref_value_points, value)

    /** Borderless text with an icon after it. */
    private fun textIconButton(label: String, @DrawableRes icon: Int, color: Int, onClick: () -> Unit): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            background = selectableBorderless(ctx)
            contentDescription = label
            onClick(onClick)
            addView(ctx.text(label, 14, color, maxLines = 1))
            addView(ctx.icon(icon, color, 16), lp(dp(16), dp(16)).apply { leftMargin = dp(4) })
        }
    }

    /** Round blue + at the bottom right: Preferential add. */
    private fun addButton(): View {
        val ctx = requireContext()
        return ctx.frame {
            background = circle(UiColors.Blue)
            contentDescription = getString(R.string.pref_add_title)
            ViewCompat.setElevation(this, dp(6).toFloat())
            isClickable = true
            onClick { vm.startModal(PreferentialViewModel.MODAL_ADD); openModal() }
            addView(ctx.text("+", 30, UiColors.OnColor) { gravity = Gravity.CENTER; includeFontPadding = false },
                FrameLayout.LayoutParams(MATCH, MATCH))
        }
    }

    private fun setTogether() {
        if (vm.selected.value.isEmpty()) {
            Toast.makeText(requireContext(), R.string.pref_set_none, Toast.LENGTH_SHORT).show()
            return
        }
        vm.startModal(PreferentialViewModel.MODAL_TOGETHER)
        openModal()
    }

    // ---- Sort and filter ------------------------------------------------------------------------------------

    private fun showSortSheet() {
        val current = PreferentialSort.valueOf(vm.sort.value)
        choiceSheet(getString(R.string.order_sort_title), PreferentialSort.entries.map { getString(it.label()) },
            PreferentialSort.entries.indexOf(current)) { vm.setSort(PreferentialSort.entries[it]) }
    }

    /** Bottom sheet: reduction type and product type as chips; Reset and Apply at the bottom. */
    private fun showFilterSheet() {
        val ctx = requireContext()
        var type = vm.filter.type
        var kind = vm.filter.kind
        lateinit var sheet: Dialog
        val typeRow = ctx.horizontal()
        val kindRow = ctx.horizontal()
        fun chip(label: String, on: Boolean, onTap: () -> Unit) = ctx.text(label, 13, if (on) UiColors.Blue else UiColors.Title, bold = on) {
            background = ctx.pressable(if (on) UiColors.SoftBlue else UiColors.PageGrey, 14)
            padDp(12, 6)
            onClick(onTap)
        }
        fun refresh() {
            typeRow.removeAllViews()
            (listOf<PreferentialType?>(null) + PreferentialType.entries).forEachIndexed { i, t ->
                typeRow.addView(chip(getString(t?.label() ?: R.string.pref_all), t == type) { type = t; refresh() },
                    lp(WRAP, WRAP).apply { if (i > 0) leftMargin = ctx.dp(6) })
            }
            kindRow.removeAllViews()
            (listOf<ProductKind?>(null) + ProductKind.entries).forEachIndexed { i, k ->
                kindRow.addView(chip(getString(k?.label() ?: R.string.kind_all), k == kind) { kind = k; refresh() },
                    lp(WRAP, WRAP).apply { if (i > 0) leftMargin = ctx.dp(6) })
            }
        }
        refresh()
        val (buttons, _) = ctx.footerButtons(getString(R.string.reset), getString(R.string.pref_apply),
            onCancel = { type = null; kind = null; refresh() }) {
            vm.setFilter(PreferentialFilter(type, kind))
            sheet.dismiss()
        }
        val content = ctx.vertical {
            padDp(0, 8, 0, 8)
            addView(ctx.text(getString(R.string.filter), 17, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            addView(ctx.text(getString(R.string.pref_filter_type), 13, UiColors.Grey) { padDp(16, 8, 16, 6) })
            addView(ctx.hScroll(typeRow.apply { padDp(16, 0) }))
            addView(ctx.text(getString(R.string.pref_filter_kind), 13, UiColors.Grey) { padDp(16, 16, 16, 6) })
            addView(ctx.hScroll(kindRow.apply { padDp(16, 0) }))
            addView(buttons, lp(MATCH, WRAP).apply { topMargin = dp(16) })
        }
        sheet = track(ctx.bottomSheet(content))
    }

    /** Bottom sheet with a title and one choice per row; the current one is blue with a ✓. */
    private fun choiceSheet(title: String, labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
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
                    onClick { onPick(i); sheet.dismiss() }
                    addView(ctx.text(label, 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                })
            }
        }
        sheet = track(ctx.bottomSheet(content))
    }

    // ---- Preferential add modal -----------------------------------------------------------------------------

    /**
     * "Preferential add": the 15-day notice; the product (Add only; Set together shows how many are ticked);
     * Reduction (type from a bottom sheet: Rate of reduction / Preferential points, and the amount); Reduction
     * period (start and end from a bottom sheet). Cancel / Add (or Save).
     */
    private fun openModal() {
        val ctx = requireContext()
        val adding = vm.modal == PreferentialViewModel.MODAL_ADD
        val productHolder = ctx.vertical()
        val typeValue = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val suffix = ctx.text("", 14, UiColors.Grey, maxLines = 1)
        val periodValue = ctx.text("", 15, UiColors.Title, maxLines = 2)
        val error = ctx.text("", 13, UiColors.Price) { visibility = View.GONE; padDp(0, 8, 0, 0) }
        val valueField = ctx.plainField("0", 15, InputType.TYPE_CLASS_NUMBER, onChange = { vm.mValue = it; clearError(error) }).apply {
            filters = arrayOf(InputFilter.LengthFilter(5))
            setText(vm.mValue)
        }

        fun renderFields() {
            typeValue.text = getString(vm.mType.label())
            suffix.text = if (vm.mType == PreferentialType.RATE) "%" else getString(R.string.pref_value_points, 0).replace("0", "").trim()
            periodValue.text = if (vm.mStart.isEmpty() || vm.mEnd.isEmpty()) getString(R.string.pref_period_select)
                else getString(R.string.pref_period_value, vm.mStart, vm.mEnd, PreferentialRepository.days(vm.mStart, vm.mEnd))
            periodValue.setTextColor(if (vm.mStart.isEmpty()) UiColors.Placeholder else UiColors.Title)
        }
        fun renderProduct() {
            productHolder.removeAllViews()
            val l = vm.mListing
            if (l == null) {
                productHolder.addView(selectBox(ctx.text(getString(R.string.ra_product_select), 15, UiColors.Placeholder, maxLines = 1)) {
                    pickProduct { renderProduct(); clearError(error) }
                })
                return
            }
            productHolder.addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                addView(ctx.productImage(l.product, 44), lp(dp(44), dp(44)))
                addView(ctx.vertical {
                    addView(ctx.text(l.product.name, 14, UiColors.Title, bold = true, maxLines = 2))
                    addView(ctx.text("${l.product.number} · ${money(PreferentialRepository.priceOf(l))}", 12, UiColors.Grey, maxLines = 1))
                }, lp(0, WRAP, 1f).apply { leftMargin = dp(10) })
                addView(ctx.text(getString(R.string.ra_product_change), 14, UiColors.Blue, maxLines = 1) {
                    background = selectableBorderless(ctx)
                    padDp(8, 4)
                    onClick { pickProduct { renderProduct(); clearError(error) } }
                })
            })
        }
        renderFields()
        if (adding) renderProduct()

        val (buttons, _) = ctx.footerButtons(getString(R.string.cancel), getString(if (adding) R.string.pref_add else R.string.save),
            onCancel = { closeModals() }) {
            valueField.hideKeyboard()
            val problem = vm.check()
            if (problem != null) {
                error.text = problemText(problem)
                error.visibility = View.VISIBLE
                return@footerButtons
            }
            vm.submit { r, n ->
                if (r is ApiResult.Failure) {
                    error.text = getString(r.messageRes())
                    error.visibility = View.VISIBLE
                } else {
                    closeModals()
                    Toast.makeText(ctx, resources.getQuantityString(if (adding) R.plurals.pref_added_n else R.plurals.pref_set_n, n, n),
                        Toast.LENGTH_SHORT).show()
                }
            }
        }

        val content = ctx.vScroll(ctx.vertical {
            padDp(16, 18, 16, 8)
            addView(ctx.text(getString(R.string.pref_add_title), 18, UiColors.Title, bold = true))
            addView(ctx.text(getString(R.string.pref_notice), 13, tone(0xFF9A6100.toInt())) {
                background = ctx.roundedDp(tone(0xFFFFF7E6.toInt()), 8, tone(0xFFF5C26B.toInt()))
                padDp(12, 10)
            }, lp().apply { topMargin = dp(12) })
            if (adding) {
                addView(fieldLabel(R.string.ra_product))
                addView(productHolder)
            } else {
                addView(ctx.text(getString(R.string.pref_products_n, vm.selected.value.size), 14, UiColors.Blue, bold = true),
                    lp().apply { topMargin = dp(14) })
            }
            addView(fieldLabel(R.string.pref_reduction))
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                addView(selectBox(typeValue) {
                    val types = PreferentialType.entries
                    choiceSheet(getString(R.string.pref_filter_type), types.map { getString(it.label()) }, types.indexOf(vm.mType)) {
                        vm.mType = types[it]; renderFields(); clearError(error)
                    }
                }, lp(0, WRAP, 1f))
                addView(ctx.inputBox(valueField, 44) {
                    gravity = Gravity.CENTER_VERTICAL
                }.apply { addView(suffix, lp(WRAP, WRAP).apply { leftMargin = dp(6) }) }, lp(0, WRAP, 1f).apply { leftMargin = dp(8) })
            })
            addView(fieldLabel(R.string.reduce_period))
            addView(selectBox(periodValue, R.drawable.ic_tb_calendar) { pickPeriod { renderFields(); clearError(error) } })
            addView(ctx.text(getString(R.string.pref_period_hint), 12, UiColors.Grey) { padDp(0, 4, 0, 0) })
            addView(error)
            addView(buttons, lp(MATCH, WRAP).apply { topMargin = dp(12); leftMargin = -dp(12); rightMargin = -dp(12) })
        })
        showModal(content, dismissOnBackdrop = false) { vm.endModal() }
    }

    private fun clearError(error: TextView) { error.visibility = View.GONE }

    private fun problemText(p: PreferentialProblem): String = when (p) {
        PreferentialProblem.NO_PRODUCT -> getString(R.string.ra_err_product)
        PreferentialProblem.VALUE -> getString(if (vm.mType == PreferentialType.RATE) R.string.pref_err_value_rate else R.string.pref_err_value_points)
        PreferentialProblem.NO_PERIOD -> getString(R.string.pref_err_period)
        PreferentialProblem.PAST_START -> getString(R.string.pref_err_past)
        PreferentialProblem.END_BEFORE_START -> getString(R.string.pref_err_order)
        PreferentialProblem.TOO_LONG -> getString(R.string.pref_err_long)
        PreferentialProblem.COOLDOWN -> getString(R.string.pref_err_cooldown, vm.waitUntil() ?: "")
    }

    private fun fieldLabel(@StringRes res: Int): View =
        requireContext().text(getString(res), 13, UiColors.Grey) { padDp(0, 14, 0, 6) }

    /** Bordered box showing a value and ▾ (or [icon]); tapping it opens a choice. */
    private fun selectBox(value: TextView, @DrawableRes icon: Int = R.drawable.ic_tb_chevron_down, onClick: () -> Unit): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44)
            padDp(10, 0)
            background = ctx.roundedDp(UiColors.White, 12, UiColors.Border)
            onClick(onClick)
            addView(value, lp(0, WRAP, 1f))
            addView(ctx.icon(icon, UiColors.Grey, 18))
        }
    }

    /** Bottom sheet: search and the products that can be added; picking one sets it. */
    private fun pickProduct(onPicked: () -> Unit) {
        val ctx = requireContext()
        lateinit var sheet: Dialog
        val list = ctx.vertical()
        fun fill(q: String) {
            list.removeAllViews()
            val found = vm.candidates(q)
            if (found.isEmpty()) list.addView(ctx.text(getString(R.string.ra_no_products), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 32) })
            found.forEachIndexed { i, l ->
                if (i > 0) list.addView(ctx.divider())
                val on = l.product.id == vm.mProduct
                list.addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    padDp(16, 10)
                    background = selectable(ctx)
                    onClick { vm.mProduct = l.product.id; sheet.dismiss(); onPicked() }
                    addView(ctx.productImage(l.product, 44), lp(dp(44), dp(44)))
                    addView(ctx.vertical {
                        addView(ctx.text(l.product.name, 14, if (on) UiColors.Blue else UiColors.Title, bold = on, maxLines = 2))
                        addView(ctx.text("${l.product.number} · ${money(PreferentialRepository.priceOf(l))}", 12, UiColors.Grey, maxLines = 1))
                    }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                })
            }
        }
        val search = ctx.plainField(getString(R.string.reduce_search_hint), 15, onChange = ::fill)
        val content = ctx.vertical {
            padDp(0, 8, 0, 8)
            addView(ctx.text(getString(R.string.ra_product_select), 17, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            addView(ctx.inputBox(search, 40) {
                gravity = Gravity.CENTER_VERTICAL
                addView(ctx.icon(R.drawable.ic_tb_search, UiColors.Grey, 18), lp(dp(18), dp(18)).apply { rightMargin = dp(8) })
            }, lp(MATCH, WRAP).apply { leftMargin = dp(16); rightMargin = dp(16); bottomMargin = dp(8) })
            addView(ctx.vScroll(list), lp(MATCH, resources.displayMetrics.heightPixels * 2 / 5))
        }
        fill("")
        sheet = track(ctx.bottomSheet(content))
    }

    /**
     * Bottom sheet for the reduction period: Start and End rows (each opens a date picker from today on), the
     * number of days (red past 15), then Confirm.
     */
    private fun pickPeriod(onPicked: () -> Unit) {
        val ctx = requireContext()
        var start = vm.mStart
        var end = vm.mEnd
        lateinit var sheet: Dialog
        val startValue = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val endValue = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val days = ctx.text("", 13, UiColors.Grey) { padDp(16, 10, 16, 0) }
        fun refresh() {
            startValue.text = start.ifEmpty { getString(R.string.reduce_date_select) }
            endValue.text = end.ifEmpty { getString(R.string.reduce_date_select) }
            if (start.isNotEmpty() && end.isNotEmpty() && end >= start) {
                val n = PreferentialRepository.days(start, end)
                days.text = getString(R.string.pref_period_days, n) + " · " + getString(R.string.pref_period_hint)
                days.setTextColor(if (n > PreferentialRepository.MAX_DAYS) UiColors.Price else UiColors.Grey)
            } else {
                days.text = getString(R.string.pref_period_hint)
                days.setTextColor(UiColors.Grey)
            }
        }
        fun dateRow(@StringRes label: Int, value: TextView, current: () -> String, set: (String) -> Unit): View = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(16, 14)
            background = selectable(ctx)
            onClick { pickDate(current().ifEmpty { start }) { set(it); refresh() } }
            addView(ctx.text(getString(label), 15, UiColors.Grey), lp(0, WRAP, 1f))
            addView(value)
            addView(ctx.icon(R.drawable.ic_tb_calendar, UiColors.Grey, 18), lp(dp(18), dp(18)).apply { leftMargin = dp(8) })
        }
        refresh()
        val content = ctx.vertical {
            padDp(0, 8, 0, 12)
            addView(ctx.text(getString(R.string.reduce_period), 17, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            addView(ctx.divider())
            addView(dateRow(R.string.ra_start, startValue, { start }) { start = it; if (end.isNotEmpty() && end < start) end = "" })
            addView(ctx.divider())
            addView(dateRow(R.string.ra_end, endValue, { end }) { end = it })
            addView(ctx.divider())
            addView(days)
            addView(ctx.blackButton(getString(R.string.pref_confirm)) {
                vm.mStart = start
                vm.mEnd = end
                sheet.dismiss()
                onPicked()
            }, lp(MATCH, dp(44)).apply { leftMargin = dp(16); rightMargin = dp(16); topMargin = dp(14) })
        }
        sheet = track(ctx.bottomSheet(content))
    }

    /** Date picker from today on, starting at [current] (or today). */
    private fun pickDate(current: String, onPick: (String) -> Unit) {
        val ctx = requireContext()
        val c = Calendar.getInstance()
        current.split("-").mapNotNull { it.toIntOrNull() }.takeIf { it.size == 3 }?.let { (y, m, d) -> c.set(y, m - 1, d) }
        track(DatePickerDialog(ctx, { _, y, m, d -> onPick("%04d-%02d-%02d".format(Locale.US, y, m + 1, d)) },
            c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).apply {
            datePicker.minDate = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            show()
        })
    }
}

private fun money(v: Double) = "¥%.2f".format(v)

@StringRes
private fun PreferentialStatus.label(): Int = when (this) {
    PreferentialStatus.ACTIVE -> R.string.pref_tab_active
    PreferentialStatus.WAITING_DISPLAY -> R.string.pref_tab_waiting_display
    PreferentialStatus.WAITING_REQUEST -> R.string.pref_tab_waiting_request
    PreferentialStatus.REJECTED, PreferentialStatus.ENDED -> R.string.pref_tab_rejected
}

@StringRes
private fun PreferentialSort.label(): Int = when (this) {
    PreferentialSort.LATEST -> R.string.pref_sort_latest
    PreferentialSort.START -> R.string.pref_sort_start
    PreferentialSort.REDUCTION -> R.string.pref_sort_reduction
}

@StringRes
private fun PreferentialType.label(): Int = when (this) {
    PreferentialType.RATE -> R.string.pref_type_rate
    PreferentialType.POINTS -> R.string.pref_type_points
}

@HiltViewModel
class PreferentialViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: PreferentialRepository,
) : ViewModel() {
    val tab: StateFlow<String> = saved.getStateFlow(KEY_TAB, PreferentialStatus.ACTIVE.name)
    val query: StateFlow<String> = saved.getStateFlow(KEY_QUERY, "")
    val headerSearch: StateFlow<Boolean> = saved.getStateFlow(KEY_HEADER_SEARCH, false)
    val sort: StateFlow<String> = saved.getStateFlow(KEY_SORT, PreferentialSort.LATEST.name)
    val filterType: StateFlow<String> = saved.getStateFlow(KEY_F_TYPE, "")
    val filterKind: StateFlow<String> = saved.getStateFlow(KEY_F_KIND, "")
    private val pageNo: StateFlow<Int> = saved.getStateFlow(KEY_PAGE, 1)
    val selected: StateFlow<Set<Long>> = saved.getStateFlow(KEY_SELECTED, LongArray(0)).map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, saved.get<LongArray>(KEY_SELECTED)?.toSet() ?: emptySet())
    private val tick = MutableStateFlow(0)

    val filter: PreferentialFilter
        get() = PreferentialFilter(
            filterType.value.takeIf { it.isNotEmpty() }?.let(PreferentialType::valueOf),
            filterKind.value.takeIf { it.isNotEmpty() }?.let(ProductKind::valueOf),
        )

    private val options = combine(tab, query, sort, combine(filterType, filterKind) { a, b -> a to b }, combine(tick, repo.changes) { a, b -> a to b }) { _, _, _, _, _ -> }

    val page: StateFlow<Page<PreferentialProduct>> = combine(options, pageNo) { _, p -> pageOf(p) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, pageOf(pageNo.value))
    val counts: StateFlow<Map<PreferentialStatus, Int>> = options.map { repo.counts(query.value, filter) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, repo.counts(query.value, filter))

    private fun current(): List<PreferentialProduct> =
        repo.list(PreferentialStatus.valueOf(tab.value), query.value, PreferentialSort.valueOf(sort.value), filter)

    fun listIds(): List<Long> = current().map { it.id }

    private fun pageOf(page: Int): Page<PreferentialProduct> {
        val all = current()
        val totalPages = maxOf(1, (all.size + PAGE_SIZE - 1) / PAGE_SIZE)
        val p = page.coerceIn(1, totalPages)
        return Page(all.drop((p - 1) * PAGE_SIZE).take(PAGE_SIZE), p, totalPages, all.size)
    }

    /** A new tab starts with nothing ticked, on page 1. */
    fun setTab(t: PreferentialStatus) {
        if (t.name == tab.value) return
        saved[KEY_TAB] = t.name
        saved[KEY_PAGE] = 1
        saved[KEY_SELECTED] = LongArray(0)
    }

    fun setQuery(q: String) { saved[KEY_QUERY] = q; saved[KEY_PAGE] = 1; keepVisible() }
    fun setSort(s: PreferentialSort) { saved[KEY_SORT] = s.name; saved[KEY_PAGE] = 1 }
    fun setFilter(f: PreferentialFilter) {
        saved[KEY_F_TYPE] = f.type?.name ?: ""
        saved[KEY_F_KIND] = f.kind?.name ?: ""
        saved[KEY_PAGE] = 1
        keepVisible()
    }
    fun setPage(p: Int) { saved[KEY_PAGE] = p }

    fun toggle(id: Long) {
        val now = selected.value
        saved[KEY_SELECTED] = (if (id in now) now - id else now + id).toLongArray()
    }

    /** Ticks every product of the list (all pages), or clears them when all are ticked. */
    fun toggleAll() {
        val ids = listIds()
        saved[KEY_SELECTED] = if (ids.isNotEmpty() && selected.value.containsAll(ids)) LongArray(0) else ids.toLongArray()
    }

    /** Products hidden by a new search or filter are no longer ticked. */
    private fun keepVisible() {
        val ids = listIds().toSet()
        saved[KEY_SELECTED] = selected.value.filter { it in ids }.toLongArray()
    }

    fun setHeaderSearch(open: Boolean) {
        saved[KEY_HEADER_SEARCH] = open
        if (!open) setQuery("")
    }

    // ---- Modal (kept in the saved state so it survives a rotation) ----

    val modal: String get() = saved[KEY_MODAL] ?: MODAL_NONE
    var mProduct: Long
        get() = saved[KEY_M_PRODUCT] ?: 0L
        set(v) { saved[KEY_M_PRODUCT] = v }
    var mType: PreferentialType
        get() = saved.get<String>(KEY_M_TYPE)?.let(PreferentialType::valueOf) ?: PreferentialType.RATE
        set(v) { saved[KEY_M_TYPE] = v.name }
    var mValue: String
        get() = saved[KEY_M_VALUE] ?: ""
        set(v) { saved[KEY_M_VALUE] = v }
    var mStart: String
        get() = saved[KEY_M_START] ?: ""
        set(v) { saved[KEY_M_START] = v }
    var mEnd: String
        get() = saved[KEY_M_END] ?: ""
        set(v) { saved[KEY_M_END] = v }
    val mListing: Listing? get() = repo.candidate(mProduct)

    /** Opens the modal empty; Set together starts from the first ticked product's reduction. */
    fun startModal(mode: String) {
        saved[KEY_MODAL] = mode
        mProduct = 0L
        val first = if (mode == MODAL_TOGETHER) selected.value.firstOrNull()?.let(repo::entry) else null
        mType = first?.type ?: PreferentialType.RATE
        mValue = first?.value?.toString() ?: ""
        mStart = ""
        mEnd = ""
    }

    fun endModal() { saved[KEY_MODAL] = MODAL_NONE }

    fun candidates(q: String): List<Listing> = repo.candidates(q)

    private fun productIds(): List<Long> = if (modal == MODAL_ADD) listOf(mProduct)
        else selected.value.mapNotNull { repo.entry(it)?.product?.id }

    /** The first problem, top to bottom; null = ready. */
    fun check(): PreferentialProblem? {
        if (modal == MODAL_ADD && mListing == null) return PreferentialProblem.NO_PRODUCT
        val v = mValue.trim().toIntOrNull()
        val max = if (mType == PreferentialType.RATE) 90 else 99_999
        if (v == null || v < 1 || v > max) return PreferentialProblem.VALUE
        if (mStart.isEmpty() || mEnd.isEmpty()) return PreferentialProblem.NO_PERIOD
        return repo.problem(productIds(), mStart, mEnd, except = if (modal == MODAL_TOGETHER) selected.value else emptySet())
    }

    /** The latest "can start again" day among the products (for the 15-day message). */
    fun waitUntil(): String? = productIds().mapNotNull { repo.waitUntil(it, if (modal == MODAL_TOGETHER) selected.value else emptySet()) }.maxOrNull()

    val sync = repo.status

    init { repo.ensure() }

    fun reload() {
        repo.refresh()
        tick.value++
    }

    /** Saves on the server; [done] gets the result and how many products it changed (main thread). */
    fun submit(done: (ApiResult<*>, Int) -> Unit) {
        val v = mValue.trim().toInt()
        val adding = modal == MODAL_ADD
        val ids = selected.value
        val type = mType
        val start = mStart
        val end = mEnd
        val product = mProduct
        viewModelScope.launch {
            val r = if (adding) repo.add(listOf(product), type, v, start, end) else repo.setTogether(ids, type, v, start, end)
            // The changed products moved to Waiting request.
            if (r is ApiResult.Success && !adding) saved[KEY_SELECTED] = LongArray(0)
            done(r, if (adding) 1 else ids.size)
        }
    }

    companion object {
        const val MODAL_NONE = ""
        const val MODAL_ADD = "add"
        const val MODAL_TOGETHER = "together"
        private const val PAGE_SIZE = 50
        private const val KEY_TAB = "tab"
        private const val KEY_QUERY = "query"
        private const val KEY_HEADER_SEARCH = "header_search"
        private const val KEY_SORT = "sort"
        private const val KEY_F_TYPE = "filter_type"
        private const val KEY_F_KIND = "filter_kind"
        private const val KEY_PAGE = "page"
        private const val KEY_SELECTED = "selected"
        private const val KEY_MODAL = "modal"
        private const val KEY_M_PRODUCT = "m_product"
        private const val KEY_M_TYPE = "m_type"
        private const val KEY_M_VALUE = "m_value"
        private const val KEY_M_START = "m_start"
        private const val KEY_M_END = "m_end"
    }
}
