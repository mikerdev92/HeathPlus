package com.healthplus.app.ui.products

import com.healthplus.app.core.ApiResult
import com.healthplus.app.ui.kit.toastResult
import com.healthplus.app.ui.kit.syncStatusView
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.fragment.app.viewModels
import com.healthplus.app.R
import com.healthplus.app.domain.ProductVariant
import com.healthplus.app.domain.ShopProduct
import com.healthplus.app.ui.common.confirmPopup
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
import com.healthplus.app.ui.kit.hideKeyboard
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onBack
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.outlineButton
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.setError
import com.healthplus.app.ui.kit.setTextKeepCursor
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.kit.withAlpha
import android.graphics.drawable.GradientDrawable
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteSearchHeader
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.merge
import com.healthplus.app.ui.kit.tone

/**
 * Product duplication.
 * - Before searching: a light-blue notice, the points to confirm and an "I agree" checkbox. Ticking it shows a search
 *   box with example search words below it.
 * - Once a search word is typed: the notice and confirmation are hidden, the results are listed, and a search icon
 *   appears at the right of the header. After the search is submitted the page's box goes away (the header search takes over).
 * - Done (with ticked products) opens step two: the ticked products with Price & Inventory and Delete, and
 *   "Duplicate items (n)" at the bottom.
 */
@AndroidEntryPoint
class DuplicateProductsFragment : MainPageFragment() {
    private val vm: DuplicateProductsViewModel by viewModels()
    override val withDrawer get() = false

    /** Intro and confirmation (before searching): a plain scrolling page. */
    private lateinit var page: LinearLayout
    private lateinit var scroll: ScrollView
    /** While searching / reviewing: the search box stays above the list. */
    private lateinit var fixedTop: LinearLayout
    /** Search results and selected products: only the rows on screen are built (see LazyList). */
    private lateinit var lazy: LazyList
    private var lastListKey: Any? = null
    private lateinit var bottomBar: FrameLayout
    private var searchField: EditText? = null
    private var headerState: Pair<Boolean, Boolean>? = null
    /** Product whose Price & Inventory modal is open. */
    private var editing: Long? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        editing = savedInstanceState?.getLong(KEY_EDITING, -1)?.takeIf { it >= 0 }
        page = ctx.vertical { padDp(16) }
        scroll = ctx.vScroll(page)
        fixedTop = ctx.vertical { padDp(16, 16, 16, 0) }
        lazy = LazyList(ctx).apply { view.padDp(16, 12, 16, 16) }
        bottomBar = ctx.frame()
        frame.hideNavWhileScrolling(scroll)
        frame.hideNavWhileScrolling(lazy.view)
        frame.setBody(ctx.vertical {
            addView(syncStatusView(vm.sync) { vm.retry() })
            addView(fixedTop)
            addView(ctx.frame {
                addView(scroll, flp())
                addView(lazy.view, flp())
                addView(bottomBar, flp(MATCH, WRAP, Gravity.BOTTOM))
            }, lp(MATCH, 0, 1f))
        })
        onBack({ vm.reviewing.value }) { vm.backToSearch() }
        onBack({ vm.headerSearch.value && !vm.reviewing.value }) { vm.setHeaderSearch(false) }

        collect(combine(vm.agreed, vm.query, vm.headerSearch, vm.reviewing) { a, q, h, r -> listOf(a, q.isNotBlank(), h, r) }) { (a, s, h, r) ->
            renderHeader(searching = a && s && !r, headerSearch = h)
        }
        collect(merge(vm.agreed, vm.query, vm.results, vm.selected, vm.submitted, vm.reviewing, vm.selectedProducts, vm.edits)) { render() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(KEY_EDITING, editing ?: -1)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        headerState = null
        lastListKey = null
        searchField = null
    }

    private fun renderHeader(searching: Boolean, headerSearch: Boolean) {
        val state = searching to (searching && headerSearch)
        if (state == headerState) return
        headerState = state
        val ctx = requireContext()
        val back = { requireActivity().onBackPressedDispatcher.onBackPressed() }
        frame.setHeader(when {
            state.second -> ctx.whiteSearchHeader(vm.query.value, vm::setQuery, { vm.setHeaderSearch(false) },
                getString(R.string.dup_search_hint), onSearch = { view?.hideKeyboard() }).view
            searching -> whiteHeader(getString(R.string.products_duplicates), onBack = back, actions = listOf(
                ctx.iconButton(R.drawable.ic_tb_search, UiColors.Title, getString(R.string.search)) { vm.setHeaderSearch(true) })).view
            else -> whiteHeader(getString(R.string.products_duplicates), onBack = back).view
        })
    }

    private fun render() {
        if (vm.reviewing.value) renderReview() else renderSearch()
    }

    private fun renderSearch() {
        val ctx = requireContext()
        val agreed = vm.agreed.value
        val query = vm.query.value
        val searching = agreed && query.isNotBlank()
        val results = vm.results.value
        val selected = vm.selected.value

        // The search box keeps its focus and cursor: it is reused while it stays on screen.
        val showBox = agreed && !(searching && vm.submitted.value)
        val box = if (showBox) searchBox() else null
        (box?.parent as? LinearLayout)?.removeView(box)
        page.removeAllViews()
        fixedTop.removeAllViews()
        fun gap() = lp().apply { topMargin = ctx.dp(16) }

        if (!searching) {
            page.addView(ctx.text(getString(R.string.dup_notice), 14, UiColors.Blue) {
                background = ctx.roundedDp(tone(0xFFF3F7FF.toInt()), 8, tone(0xFFD6E4FB.toInt()))
                padDp(14, 12)
            })
            page.addView(ctx.text(getString(R.string.dup_confirm_title), 17, UiColors.Title, bold = true), gap())
            page.addView(ctx.text(getString(R.string.dup_confirm_intro), 14, UiColors.Grey), lp().apply { topMargin = ctx.dp(8) })
            listOf(R.string.dup_point_same, R.string.dup_point_price, R.string.dup_point_inventory).forEach { point ->
                page.addView(ctx.horizontal {
                    gravity = Gravity.TOP
                    addView(ctx.text("•", 14) { padDp(0, 0, 8, 0) })
                    addView(ctx.text(getString(point), 14) { setLineSpacing(0f, 1.2f) }, lp(0, WRAP, 1f))
                }, lp().apply { topMargin = ctx.dp(8) })
            }
            page.addView(ctx.horizontal {
                val check = AppCompatCheckBox(ctx).apply { isChecked = agreed; isClickable = false }
                addView(check)
                addView(ctx.text(getString(R.string.dup_agree), 14), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(4) })
                onClick { vm.setAgreed(!vm.agreed.value) }
            }, gap())
        }
        if (searching) {
            // Results: the box above, the products in the lazy list.
            if (box != null) fixedTop.addView(box)
            val key = listOf("search", query, results.page)
            val same = key == lastListKey
            lastListKey = key
            if (results.items.isEmpty()) {
                lazy.submit(listOf { ctx.text(getString(R.string.dup_no_results), 14, UiColors.Grey) }, emptyList(), emptyList(), same)
            } else {
                val head = listOf<() -> View>({
                    ctx.text(resources.getQuantityString(R.plurals.products_found, results.total, results.total), 13, UiColors.Grey) {
                        padDp(0, 0, 0, 8)
                    }
                })
                val items: List<() -> View> = results.items.map { p -> { resultRow(p, p.id in vm.selected.value) } }
                val tail = mutableListOf<() -> View>({ ctx.divider() })
                if (results.totalPages > 1) tail += { ctx.pagination(results.page, results.totalPages, vm::setPage)!! }
                lazy.submit(head, items, tail, same)
            }
        } else {
            if (box != null) page.addView(box, gap())
            if (agreed) page.addView(ctx.text(getString(R.string.dup_search_examples), 13, UiColors.Grey), gap())
        }
        showList(searching)

        // Done appears once at least one product is ticked; it opens the selected products.
        bottomBar.removeAllViews()
        if (selected.isNotEmpty()) {
            bottomBar.addView(bottomButton(getString(R.string.dup_done, selected.size)) {
                view?.hideKeyboard()
                vm.startReview()
            })
        }
        padListForBar(selected.isNotEmpty())
    }

    /** The page's search box (search icon + field); Search on the keyboard submits. */
    /** The lazy list (searching, reviewing) or the plain page (intro). */
    private fun showList(on: Boolean) {
        lazy.view.visibility = if (on) View.VISIBLE else View.GONE
        scroll.visibility = if (on) View.GONE else View.VISIBLE
        fixedTop.visibility = if (fixedTop.childCount > 0) View.VISIBLE else View.GONE
    }

    private fun searchBox(): View {
        val ctx = requireContext()
        val field = searchField ?: ctx.plainField(getString(R.string.dup_search_hint), 15) { vm.setQuery(it) }.apply {
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { v, action, event ->
                if (action == EditorInfo.IME_ACTION_SEARCH || event?.keyCode == KeyEvent.KEYCODE_ENTER) {
                    v.hideKeyboard()
                    vm.submit()
                    true
                } else false
            }
        }.also { searchField = it }
        field.setTextKeepCursor(vm.query.value)
        (field.parent as? LinearLayout)?.let { return it }
        return ctx.inputBox(field, 48) {
            addView(ctx.icon(R.drawable.ic_tb_search, UiColors.Grey, 20), lp(ctx.dp(20), ctx.dp(20)).apply { rightMargin = ctx.dp(8) })
        }.apply { gravity = Gravity.CENTER_VERTICAL }
    }

    /**
     * One search result: picture with a small checkbox at its top-left corner; on the right the name and a
     * description summary, the product number and the price.
     */
    private fun resultRow(p: ShopProduct, checked: Boolean): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.TOP
            padDp(0, 12)
            onClick { vm.toggleSelected(p.id) }
            addView(ctx.frame {
                addView(ctx.productImage(p, 84), flp())
                addView(smallCheck(checked), flp(dp(18), dp(18), Gravity.TOP or Gravity.START).apply {
                    leftMargin = dp(4); topMargin = dp(4)
                })
            }, lp(dp(84), dp(84)))
            addView(ctx.vertical {
                addView(ctx.text(p.name, 15, UiColors.Title, bold = true, maxLines = 1))
                addView(ctx.text(p.description, 12, UiColors.Grey, maxLines = 2), lp().apply { topMargin = dp(2) })
                addView(ctx.text(getString(R.string.dup_product_number, p.number), 12), lp().apply { topMargin = dp(4) })
                addView(ctx.text(p.price, 15, PriceColor, bold = true), lp().apply { topMargin = dp(2) })
            }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
        }
    }

    /** Small square checkbox (18 dp) drawn over the product picture. */
    private fun smallCheck(checked: Boolean): View {
        val ctx = requireContext()
        return ctx.frame {
            background = ctx.roundedDp(if (checked) UiColors.Blue else UiColors.White, 4, if (checked) UiColors.Blue else tone(0xFFB8BEC6.toInt()), 1.5f)
            if (checked) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.OnColor, 14), flp(dp(14), dp(14), Gravity.CENTER))
        }
    }

    private fun padListForBar(on: Boolean) {
        val ctx = requireContext()
        lazy.view.setPadding(ctx.dp(16), ctx.dp(12), ctx.dp(16), ctx.dp(if (on) 84 else 16))
    }

    private fun bottomButton(label: String, onClick: () -> Unit): View {
        val ctx = requireContext()
        // Overlay: products show through a fade; only the pill is solid.
        return ctx.vertical {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(withAlpha(UiColors.White, 0), withAlpha(UiColors.White, 0x99)),
            )
            addView(ctx.blackButton(label, onClick), lp(MATCH, ctx.dp(40)).apply {
                leftMargin = ctx.dp(16); rightMargin = ctx.dp(16); topMargin = ctx.dp(12); bottomMargin = ctx.dp(16)
            })
        }
    }

    /** One selected product: picture, name, number, price range, options and inventory; Price & Inventory and Delete. */
    private fun reviewRow(p: ShopProduct, settings: List<VariantSetting>): View {
        val ctx = requireContext()
        return ctx.vertical {
            padDp(0, 12)
            addView(ctx.horizontal {
                gravity = Gravity.TOP
                addView(ctx.productImage(p, 72), lp(dp(72), dp(72)))
                addView(ctx.vertical {
                    addView(ctx.text(p.name, 15, UiColors.Title, bold = true, maxLines = 1))
                    addView(ctx.text(getString(R.string.dup_product_number, p.number), 12, UiColors.Grey), lp().apply { topMargin = dp(2) })
                    addView(ctx.text(priceRange(settings, p), 15, PriceColor, bold = true), lp().apply { topMargin = dp(4) })
                    addView(ctx.text(resources.getQuantityString(R.plurals.dup_options_n, settings.size, settings.size) + " · " +
                        getString(R.string.dup_inventory_n, settings.sumOf { it.stock }), 12), lp().apply { topMargin = dp(2) })
                }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
            })
            addView(ctx.horizontal {
                addView(ctx.outlineButton(getString(R.string.dup_price_stock), heightDp = 32, sizeSp = 13) { openPriceInventory(p) },
                    lp(0, dp(32), 1f))
                addView(ctx.outlineButton(getString(R.string.delete), PriceColor, heightDp = 32, sizeSp = 13) { confirmDelete(p) },
                    lp(0, dp(32), 1f).apply { leftMargin = dp(8) })
            }, lp().apply { topMargin = dp(10) })
        }
    }

    /**
     * Step two: the ticked products. Each shows its picture, name, number, price range, options and inventory,
     * with Price & Inventory and Delete below it. "Duplicate items (n)" sits at the bottom.
     */
    private fun renderReview() {
        val ctx = requireContext()
        val products = vm.selectedProducts.value
        val edits = vm.edits.value
        fixedTop.removeAllViews()
        showList(true)
        val key = "review"
        val same = key == lastListKey
        lastListKey = key
        val head = listOf<() -> View>({
            ctx.text(resources.getQuantityString(R.plurals.dup_selected_n, products.size, products.size), 13, UiColors.Grey) {
                padDp(0, 0, 0, 12)
            }
        })
        val items: List<() -> View> = products.map { p -> { reviewRow(p, edits[p.id] ?: defaultSettings(p)) } }
        lazy.submit(head, items, listOf { ctx.divider() }, same)
        bottomBar.removeAllViews()
        padListForBar(true)
        bottomBar.addView(bottomButton(getString(R.string.dup_duplicate_items, products.size)) {
            vm.duplicate { r ->
                val c = context ?: return@duplicate
                if (r is ApiResult.Success) Toast.makeText(c, resources.getQuantityString(R.plurals.dup_submitted, r.data, r.data), Toast.LENGTH_SHORT).show()
                else c.toastResult(r)
            }
        })
        editing?.let { id -> products.firstOrNull { it.id == id }?.let { if (!modalOpen) openPriceInventory(it) } }
    }

    private fun confirmDelete(p: ShopProduct) {
        track(requireContext().confirmPopup(
            icon = R.drawable.ic_tb_trash,
            message = getString(R.string.dup_delete_confirm),
            detail = p.name,
            confirmLabel = getString(R.string.delete),
            cancelLabel = getString(R.string.cancel),
            onConfirm = { vm.remove(p.id) },
        ))
    }

    private var modalOpen = false

    /** One editable option row. */
    private class OptionRow(val variant: ProductVariant, val view: View, val price: EditText, val stock: EditText, val error: () -> String?)

    /**
     * Price & Inventory for a duplicated product, over the main area. One row per option (picture with the option
     * below it; price and inventory fields; remove). Prices cannot exceed the option's original price (empty →
     * original); empty inventory → 1. Cancel and Confirm at the bottom.
     */
    private fun openPriceInventory(p: ShopProduct) {
        val ctx = requireContext()
        modalOpen = true
        editing = p.id
        val options = p.variants.ifEmpty { listOf(ProductVariant(p.id, "—", p.price, p.stock, imageUrl = p.imageUrl)) }
        val current = vm.edits.value[p.id] ?: defaultSettings(p)
        val rows = mutableListOf<OptionRow>()
        val list = ctx.vertical { padDp(16, 0) }
        lateinit var confirm: TextView
        val none = ctx.text(getString(R.string.dup_pi_none), 14, UiColors.Grey) { padDp(0, 24) }

        fun refresh() {
            val ok = rows.isNotEmpty() && rows.all { it.error() == null }
            confirm.isEnabled = ok
            none.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        }

        fun optionRow(v: ProductVariant, price: Double, stock: Int): OptionRow {
            val original = v.price.toYuan()
            lateinit var row: OptionRow
            lateinit var priceBox: LinearLayout
            val hint = ctx.text(getString(R.string.dup_price_hint, v.price), 11, UiColors.Grey)
            val priceField = ctx.plainField(String.format(java.util.Locale.US, "%.2f", original), 14,
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
            val stockField = ctx.plainField(DEFAULT_STOCK.toString(), 14, InputType.TYPE_CLASS_NUMBER)
            priceField.filters = arrayOf(android.text.InputFilter.LengthFilter(9))
            stockField.filters = arrayOf(android.text.InputFilter.LengthFilter(6))
            fun error(): String? {
                val t = priceField.text.toString()
                if (t.isBlank()) return null
                val x = t.toDoubleOrNull()
                return when {
                    x == null || x <= 0.0 -> getString(R.string.dup_price_invalid)
                    x > original -> getString(R.string.dup_price_too_high, v.price)
                    else -> null
                }
            }
            fun compact(label: Int, field: EditText, prefix: String?) = ctx.inputBox(field, 36) {
                gravity = Gravity.CENTER_VERTICAL
                padDp(10, 0)
                addView(ctx.text(getString(label), 12, UiColors.Grey), lp(ctx.dp(64), WRAP))
                if (prefix != null) addView(ctx.text(prefix, 14) { padDp(0, 0, 2, 0) })
            }
            priceBox = compact(R.string.dup_price_label, priceField, "¥")
            val view = ctx.horizontal {
                padDp(0, 12)
                addView(ctx.vertical {
                    gravity = Gravity.CENTER_HORIZONTAL
                    addView(ctx.frame {
                        addView(ctx.productImage(p.copy(imageUrl = v.imageUrl ?: p.imageUrl), 64), flp())
                        v.swatch?.let { sw ->
                            addView(View(ctx).apply { background = circle(sw.toInt(), UiColors.White, dp(1)) },
                                flp(dp(14), dp(14), Gravity.BOTTOM or Gravity.END).apply { rightMargin = dp(4); bottomMargin = dp(4) })
                        }
                    }, lp(dp(64), dp(64)))
                    addView(ctx.text(v.spec, 11, UiColors.Title, maxLines = 2) { gravity = Gravity.CENTER }, lp(WRAP, WRAP).apply { topMargin = dp(4) })
                }, lp(dp(76), WRAP))
                addView(ctx.vertical {
                    addView(priceBox)
                    addView(hint, lp().apply { topMargin = dp(4) })
                    addView(compact(R.string.dup_inventory_label, stockField, null), lp().apply { topMargin = dp(6) })
                }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
                addView(ctx.iconButton(R.drawable.ic_tb_trash, PriceColor, getString(R.string.dup_remove_option)) {
                    rows.remove(row)
                    list.removeView(row.view)
                    refresh()
                })
            }
            priceField.setText(String.format(java.util.Locale.US, "%.2f", price))
            stockField.setText(stock.toString())
            row = OptionRow(v, view, priceField, stockField, ::error)
            priceField.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) {
                    val e = error()
                    hint.text = e ?: getString(R.string.dup_price_hint, v.price)
                    hint.setTextColor(if (e != null) PriceColor else UiColors.Grey)
                    priceBox.setError(e != null)
                    priceBox.gravity = Gravity.CENTER_VERTICAL
                    priceBox.padDp(10, 0)
                    refresh()
                }
            })
            return row
        }

        list.addView(none)
        current.forEach { s ->
            options.firstOrNull { it.id == s.variantId }?.let { v ->
                val r = optionRow(v, s.price, s.stock)
                if (rows.isNotEmpty()) list.addView(ctx.divider(tone(0xFFF0F1F3.toInt())))
                rows += r
                list.addView(r.view)
            }
        }
        val (footer, ok) = ctx.footerButtons(getString(R.string.cancel), getString(R.string.confirm), onCancel = { closeModals() }) {
            vm.setVariants(p.id, rows.map { r ->
                VariantSetting(r.variant.id,
                    r.price.text.toString().toDoubleOrNull() ?: r.variant.price.toYuan(),
                    r.stock.text.toString().toIntOrNull()?.takeIf { it > 0 } ?: DEFAULT_STOCK)
            })
            closeModals()
        }
        confirm = ok
        refresh()
        val content = ctx.vertical {
            addView(ctx.vertical {
                padDp(16, 16, 16, 8)
                addView(ctx.text(getString(R.string.dup_pi_title), 18, UiColors.Title, bold = true))
                addView(ctx.text(p.name, 13, UiColors.Title, maxLines = 1), lp().apply { topMargin = dp(4) })
                addView(ctx.text(getString(R.string.dup_pi_rules), 13, UiColors.Grey), lp().apply { topMargin = dp(6) })
            })
            addView(ctx.divider())
            addView(ctx.vScroll(list), lp(MATCH, 0, 1f))
            addView(ctx.divider())
            addView(footer)
        }
        showModal(content, dismissOnBackdrop = false) {
            modalOpen = false
            editing = null
        }
    }

    private companion object {
        const val KEY_EDITING = "editing"
    }
}

/** Every option at its original price with inventory 1 (the duplication rules). */
internal fun defaultSettings(p: ShopProduct): List<VariantSetting> =
    if (p.variants.isEmpty()) listOf(VariantSetting(p.id, p.priceValue(), DEFAULT_STOCK))
    else p.variants.map { VariantSetting(it.id, it.price.toYuan(), DEFAULT_STOCK) }

private fun priceRange(settings: List<VariantSetting>, p: ShopProduct): String {
    if (settings.isEmpty()) return formatYuan(p.priceValue())
    val lo = settings.minOf { it.price }
    val hi = settings.maxOf { it.price }
    return if (lo == hi) formatYuan(lo) else "${formatYuan(lo)} – ${formatYuan(hi)}"
}
