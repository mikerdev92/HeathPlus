package com.healthplus.app.ui.reduce

import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.navigation.fragment.findNavController
import com.healthplus.app.R
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import com.healthplus.app.core.ApiResult
import com.healthplus.app.ui.kit.toastResult
import com.healthplus.app.data.bundle.BundleRepository
import com.healthplus.app.domain.BundleItem
import com.healthplus.app.ui.common.confirmPopup
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.footerButtons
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
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectableBorderless
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.PageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteHeader
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.ui.products.productImage
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/**
 * Bundle edit (tap a bundle), or Add bundle (the +, id 0: starts empty and Save creates it): the bundle name, then "Select products" (to the product select page), then the
 * bundle's products. Each shows its picture and Product No., Inventory ID, Name, Reduction % (editable),
 * Inventory, Amount (editable), the "Show bundle on this product" switch, Price of sale, Cost and the Reduction
 * price, with a trash button at the bottom right. Cancel / Save; leaving with changes asks first.
 */
@AndroidEntryPoint
class BundleEditFragment : PageFragment() {
    private val vm: BundleEditViewModel by viewModels()
    /** Set when the page is closing on purpose (saved or discarded): Back then skips the discard question. */
    private var leaving = false

    private fun exit() {
        leaving = true
        nav.back()
    }
    override val withDrawer get() = false
    override val showBottomArea get() = false
    private lateinit var listHolder: LinearLayout
    private lateinit var countText: TextView
    private lateinit var error: TextView

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(ctx.whiteHeader(getString(if (vm.isNew) R.string.bundle_add else R.string.bundle_edit_title), onMenu = {}, onBack = { leave() }).view)
        onBack({ vm.changed() && !leaving }) { leave() }
        listHolder = ctx.vertical()
        countText = ctx.text("", 13, UiColors.Grey, maxLines = 1)
        error = ctx.text("", 13, UiColors.Price) { visibility = View.GONE; padDp(16, 8, 16, 0) }
        val name = ctx.plainField(getString(R.string.bundle_name_hint), 16, onChange = { vm.name = it; hideError() }).apply {
            filters = arrayOf(InputFilter.LengthFilter(40))
            setText(vm.name)
        }
        val (footer, _) = ctx.footerButtons(getString(R.string.cancel), getString(R.string.save), onCancel = { leave() }, onOk = { save() })
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(ctx.vScroll(ctx.vertical {
                padDp(12, 12, 12, 16)
                // Bundle name
                addView(ctx.vertical {
                    background = ctx.roundedDp(UiColors.White, 14)
                    padDp(14, 12)
                    if (!vm.isNew) addView(ctx.text(vm.number, 12, UiColors.Grey, maxLines = 1) { padDp(0, 0, 0, 8) })
                    addView(ctx.text(getString(R.string.bundle_name), 13, UiColors.Grey) { padDp(0, 0, 0, 6) })
                    addView(ctx.inputBox(name, 44))
                })
                // Product count at the left, Select products → at the right.
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    padDp(4, 0)
                    addView(countText, lp(0, WRAP, 1f))
                    addView(ctx.horizontal {
                        gravity = Gravity.CENTER_VERTICAL
                        background = selectableBorderless(ctx)
                        padDp(6, 10, 0, 10)
                        onClick { openSelect() }
                        addView(ctx.text(getString(R.string.bundle_select_products), 14, UiColors.Blue, bold = true, maxLines = 1))
                        addView(ctx.icon(R.drawable.ic_tb_chevron_right, UiColors.Blue, 16), lp(ctx.dp(16), ctx.dp(16)).apply { leftMargin = ctx.dp(2) })
                    })
                }, lp().apply { topMargin = dp(4) })
                addView(listHolder)
            }), lp(MATCH, 0, 1f))
            addView(error)
            addView(footer.apply { setBackgroundColor(UiColors.White) })
        })
        // Products picked on the select page.
        val result = findNavController().currentBackStackEntry?.savedStateHandle
        if (result != null) collect(result.getStateFlow<LongArray?>(BundleSelectFragment.RESULT, null)) { picked ->
            if (picked != null) {
                result[BundleSelectFragment.RESULT] = null
                vm.applyPicked(picked.toList())
            }
            renderList()
        } else renderList()
    }

    private fun openSelect() {
        view?.hideKeyboard()
        nav.openBundleSelect(vm.items.map { it.product.id })
    }

    private fun hideError() { if (::error.isInitialized) error.visibility = View.GONE }

    /** Rebuilt only when products are added or removed (typing does not rebuild, so the cursor stays). */
    private fun renderList() {
        val ctx = requireContext()
        listHolder.removeAllViews()
        countText.text = resources.getQuantityString(R.plurals.bundle_products_n, vm.items.size, vm.items.size)
        if (vm.items.isEmpty()) {
            listHolder.addView(ctx.text(getString(R.string.bundle_no_products), 14, UiColors.Grey) {
                gravity = Gravity.CENTER
                background = ctx.roundedDp(UiColors.White, 14)
                padDp(0, 32)
            })
            return
        }
        vm.items.forEach { item ->
            listHolder.addView(row(item), lp().apply { topMargin = ctx.dp(8) })
        }
    }

    private fun row(item: BundleItem): View {
        val ctx = requireContext()
        val pid = item.product.id
        val reduced = ctx.text(money(item.reducedPrice), 13, UiColors.Price, bold = true, maxLines = 1)
        return ctx.horizontal {
            gravity = Gravity.TOP
            background = ctx.roundedDp(UiColors.White, 14)
            padDp(12, 12, 8, 6)
            addView(ctx.productImage(item.product, 72), lp(dp(72), dp(72)))
            addView(ctx.vertical {
                addView(line(R.string.reduce_number, ctx.text(item.product.number, 13, UiColors.Title, maxLines = 1)))
                addView(line(R.string.bundle_inventory_id, ctx.text(item.inventoryId, 13, UiColors.Title, maxLines = 1)))
                addView(line(R.string.bundle_item_name, ctx.text(item.product.name, 13, UiColors.Title, bold = true, maxLines = 2)))
                addView(line(R.string.bundle_reduction, numberBox(item.reduction, 2, "%") { v ->
                    vm.update(pid) { it.copy(reduction = v) }
                    vm.item(pid)?.let { reduced.text = money(it.reducedPrice) }
                }))
                addView(line(R.string.reduce_inventory, ctx.text(item.stock.toString(), 13,
                    if (item.stock < item.count) UiColors.Price else UiColors.Title, maxLines = 1)))
                addView(line(R.string.bundle_amount, numberBox(item.count, 3, null) { v -> vm.update(pid) { it.copy(count = v) } }))
                addView(line(R.string.bundle_display, SwitchCompat(ctx).apply {
                    isChecked = item.display
                    setOnCheckedChangeListener { _, on -> vm.update(pid) { it.copy(display = on) } }
                }))
                addView(line(R.string.bundle_sale_price, ctx.text(money(item.price), 13, UiColors.Title, maxLines = 1)))
                addView(line(R.string.bundle_cost, ctx.text(money(item.cost), 13, UiColors.Title, maxLines = 1)))
                addView(line(R.string.reduce_reduced_price, reduced))
                addView(ctx.horizontal {
                    gravity = Gravity.END
                    addView(ctx.iconButton(R.drawable.ic_tb_trash, UiColors.Price, getString(R.string.delete)) { confirmRemove(item) })
                })
            }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
        }
    }

    private fun line(@StringRes label: Int, value: View): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(26)
            addView(ctx.text(getString(label), 13, UiColors.Grey, maxLines = 1), lp(WRAP, WRAP).apply { rightMargin = dp(8) })
            addView(android.widget.Space(ctx), lp(0, 1, 1f))
            addView(value, lp(WRAP, WRAP).apply { leftMargin = dp(4) })
            layoutParams = lp().apply { topMargin = dp(2) }
        }
    }

    /** Small bordered number field ([digits] long) with an optional unit after it; empty or 0 is fixed on Save. */
    private fun numberBox(value: Int, digits: Int, unit: String?, onChange: (Int) -> Unit): View {
        val ctx = requireContext()
        val field = EditText(ctx).apply {
            background = null
            setPadding(0, 0, 0, 0)
            textSize = 13f
            setTextColor(UiColors.Title)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(digits))
            setSingleLine()
            setText(value.toString())
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { onChange(s.toString().toIntOrNull() ?: 0); hideError() }
            })
        }
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            background = ctx.roundedDp(UiColors.White, 12, UiColors.Border)
            padDp(8, 4)
            addView(field, lp(dp(12 + digits * 9), WRAP))
            if (unit != null) addView(ctx.text(unit, 13, UiColors.Grey), lp(WRAP, WRAP).apply { leftMargin = dp(2) })
        }
    }

    private fun confirmRemove(item: BundleItem) {
        track(requireContext().confirmPopup(
            icon = R.drawable.ic_tb_trash,
            message = getString(R.string.bundle_remove_confirm),
            detail = item.product.name,
            confirmLabel = getString(R.string.delete),
            cancelLabel = getString(R.string.cancel),
            onConfirm = { vm.remove(item.product.id); renderList() },
        ))
    }

    private fun save() {
        view?.hideKeyboard()
        val problem = vm.problem()
        if (problem != null) {
            error.text = getString(problem)
            error.visibility = View.VISIBLE
            return
        }
        vm.save { r ->
            if (view == null) return@save
            requireContext().toastResult(r, if (vm.isNew) R.string.bundle_created else R.string.bundle_saved)
            if (r is ApiResult.Success) exit()
        }
    }

    private fun leave() {
        view?.hideKeyboard()
        if (!vm.changed()) { exit(); return }
        track(requireContext().confirmPopup(
            icon = R.drawable.ic_tb_alert_circle,
            message = getString(R.string.order_edit_discard),
            confirmLabel = getString(R.string.order_edit_discard_ok),
            cancelLabel = getString(R.string.order_edit_keep),
            onConfirm = { exit() },
        ))
    }

    companion object {
        const val ARG_ID = "id"
    }
}

private fun money(v: Double) = "¥%.2f".format(v)

@HiltViewModel
class BundleEditViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: BundleRepository,
) : ViewModel() {
    private val id: Long = saved[BundleEditFragment.ARG_ID] ?: 0L
    private val original = repo.bundle(id)
    /** Opened from the + (no bundle yet): Save creates it. */
    val isNew: Boolean = original == null
    val number: String = original?.number ?: ""

    var name: String
        get() = saved[KEY_NAME] ?: original?.name ?: ""
        set(v) { saved[KEY_NAME] = v }

    /** The products being edited, kept in the saved state as "productId:count:reduction:display". */
    var items: List<BundleItem>
        get() = saved.get<ArrayList<String>>(KEY_ITEMS)?.mapNotNull(::decode) ?: original?.items.orEmpty()
        private set(v) { saved[KEY_ITEMS] = ArrayList(v.map { "${it.product.id}:${it.count}:${it.reduction}:${it.display}" }) }

    private fun decode(s: String): BundleItem? {
        val p = s.split(":")
        val pid = p[0].toLong()
        return repo.newItem(pid, p[1].toInt(), p[2].toInt(), p[3].toBoolean())
            ?: original?.items?.firstOrNull { it.product.id == pid }?.copy(count = p[1].toInt(), reduction = p[2].toInt(), display = p[3].toBoolean())
    }

    fun item(productId: Long): BundleItem? = items.firstOrNull { it.product.id == productId }

    fun update(productId: Long, change: (BundleItem) -> BundleItem) {
        items = items.map { if (it.product.id == productId) change(it) else it }
    }

    fun remove(productId: Long) { items = items.filter { it.product.id != productId } }

    /** The product add page's result: the new products go after the current ones. */
    fun applyPicked(ids: List<Long>) {
        val now = items.map { it.product.id }.toSet()
        items = items + ids.filter { it !in now }.mapNotNull { repo.newItem(it) }
    }

    fun changed(): Boolean = name != (original?.name ?: "") || items != original?.items.orEmpty()

    @StringRes
    fun problem(): Int? = when {
        name.isBlank() -> R.string.bundle_err_name
        items.isEmpty() -> R.string.bundle_err_products
        items.any { it.reduction !in 1..90 } -> R.string.bundle_err_reduction
        items.any { it.count < 1 } -> R.string.bundle_err_amount
        else -> null
    }

    /** Saves on the server; [done] gets the result on the main thread. */
    fun save(done: (ApiResult<*>) -> Unit) {
        val n = name
        val list = items
        viewModelScope.launch { done(if (isNew) repo.create(n, list) else repo.save(id, n, list)) }
    }

    private companion object {
        const val KEY_NAME = "name"
        const val KEY_ITEMS = "items"
    }
}
