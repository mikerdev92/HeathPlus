package com.healthplus.app.ui.reduce

import android.app.DatePickerDialog
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.healthplus.app.R
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import com.healthplus.app.core.ApiResult
import com.healthplus.app.ui.kit.toastResult
import com.healthplus.app.data.reduce.ReduceRepository
import com.healthplus.app.domain.Listing
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.common.confirmPopup
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.hideKeyboard
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onBack
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.selectableBorderless
import com.healthplus.app.ui.kit.setError
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.PageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteHeader
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.ui.products.productImage
import com.healthplus.app.ui.reduce.AddReductionViewModel.Problem
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject

/**
 * Add price reduction (the + of Normal reduce service): back button, no bottom navigation bar. Product (picked from
 * a searchable bottom sheet of products on sale; shows its picture, number, price and inventory), Reduction price
 * (below the product price; the discount shows as you type), and Period (start and end dates). Cancel / Save at the
 * bottom; leaving with changes asks first. Saving needs the network (the server checks overlapping periods).
 */
@AndroidEntryPoint
class AddReductionFragment : PageFragment() {
    private val vm: AddReductionViewModel by viewModels()
    /** Set when the page is closing on purpose (saved or discarded): Back then skips the discard question. */
    private var leaving = false

    private fun exit() {
        leaving = true
        nav.back()
    }
    override val withDrawer get() = false
    override val showBottomArea get() = false

    private lateinit var productHolder: LinearLayout
    private lateinit var priceHint: TextView
    private lateinit var startValue: TextView
    private lateinit var endValue: TextView
    private lateinit var error: TextView
    private val boxes = mutableMapOf<Problem, View>()

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        boxes.clear()
        frame.setHeader(ctx.whiteHeader(getString(R.string.reduce_add), onMenu = {}, onBack = { leave() }).view)
        onBack({ vm.changed() && !leaving }) { leave() }
        productHolder = ctx.vertical()
        priceHint = ctx.text("", 12, UiColors.Grey) { padDp(0, 4, 0, 0) }
        startValue = ctx.text("", 15, UiColors.Title, maxLines = 1)
        endValue = ctx.text("", 15, UiColors.Title, maxLines = 1)
        error = ctx.text("", 13, UiColors.Price) { visibility = View.GONE; padDp(16, 8, 16, 0) }
        val (footer, _) = ctx.footerButtons(getString(R.string.cancel), getString(R.string.save), onCancel = { leave() }, onOk = { save() })
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(ctx.vScroll(ctx.vertical {
                padDp(16, 16, 16, 16)
                addView(card {
                    label(R.string.ra_product, top = false)
                    addView(productHolder)
                })
                addView(card {
                    label(R.string.reduce_reduced_price, top = false)
                    addView(priceField())
                    addView(priceHint)
                }, gap())
                addView(card {
                    label(R.string.reduce_period, top = false)
                    addView(ctx.horizontal {
                        gravity = Gravity.CENTER_VERTICAL
                        addView(dateBox(R.string.ra_start, startValue, Problem.PERIOD) { pickDate(vm.start) { vm.start = it } }, lp(0, WRAP, 1f))
                        addView(ctx.text("~", 15, UiColors.Grey) { padDp(8, 0) })
                        addView(dateBox(R.string.ra_end, endValue, Problem.PERIOD_END) { pickDate(vm.end) { vm.end = it } }, lp(0, WRAP, 1f))
                    })
                }, gap())
            }), lp(MATCH, 0, 1f))
            addView(error)
            addView(footer.apply { setBackgroundColor(UiColors.White) })
        })
        renderProduct()
        refresh()
    }

    private fun gap() = lp().apply { topMargin = requireContext().dp(12) }

    private fun card(content: LinearLayout.() -> Unit): View {
        val ctx = requireContext()
        return ctx.vertical { background = ctx.roundedDp(UiColors.White, 14); padDp(16, 14); content() }
    }

    /** Grey field name with a red * (every field here is required). */
    private fun LinearLayout.label(@StringRes res: Int, top: Boolean = true) {
        val t = SpannableStringBuilder(getString(res))
        val st = t.length
        t.append(" *")
        t.setSpan(ForegroundColorSpan(UiColors.Price), st, t.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        addView(requireContext().text("", 13, UiColors.Grey) { text = t; padDp(0, 0, 0, 6) }, lp().apply { if (top) topMargin = dp(12) })
    }

    /** "Select a product" box, or the chosen product (picture, name, number, price, inventory) with Change. */
    private fun renderProduct() {
        val ctx = requireContext()
        productHolder.removeAllViews()
        val l = vm.product
        if (l == null) {
            productHolder.addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(44)
                padDp(10, 0)
                background = ctx.roundedDp(UiColors.White, 12, UiColors.Border)
                onClick { pickProduct() }
                addView(ctx.text(getString(R.string.ra_product_select), 15, UiColors.Placeholder, maxLines = 1), lp(0, WRAP, 1f))
                addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 18))
            }.also { boxes[Problem.PRODUCT] = it })
            return
        }
        boxes.remove(Problem.PRODUCT)
        productHolder.addView(ctx.horizontal {
            gravity = Gravity.TOP
            addView(ctx.productImage(l.product, 64), lp(dp(64), dp(64)))
            addView(ctx.vertical {
                addView(ctx.text(l.product.name, 15, UiColors.Title, bold = true, maxLines = 2))
                addView(info(R.string.reduce_number, l.product.number))
                addView(info(R.string.reduce_price, money(ReduceRepository.priceOf(l))))
                addView(info(R.string.reduce_inventory, l.stock?.toString() ?: getString(R.string.reduce_inventory_none)))
            }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
            addView(ctx.text(getString(R.string.ra_product_change), 14, UiColors.Blue, maxLines = 1) {
                background = selectableBorderless(ctx)
                padDp(8, 4)
                onClick { pickProduct() }
            })
        })
    }

    private fun info(@StringRes label: Int, value: String): View {
        val ctx = requireContext()
        return ctx.horizontal {
            addView(ctx.text(getString(label), 13, UiColors.Grey, maxLines = 1), lp(WRAP, WRAP).apply { rightMargin = dp(8) })
            addView(ctx.text(value, 13, UiColors.Title, maxLines = 1), lp(0, WRAP, 1f))
            layoutParams = lp().apply { topMargin = dp(3) }
        }
    }

    private fun priceField(): View {
        val ctx = requireContext()
        val f = ctx.plainField("0.00", 15, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL).apply {
            filters = arrayOf(InputFilter.LengthFilter(8))
            setText(vm.price)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { vm.price = s?.toString().orEmpty(); refresh() }
            })
        }
        return ctx.inputBox(f, 44) {
            gravity = Gravity.CENTER_VERTICAL
            addView(ctx.text("¥", 15, UiColors.Grey), lp(WRAP, WRAP).apply { rightMargin = dp(6) })
        }.also { boxes[Problem.PRICE] = it }
    }

    /** Bordered box: "Start" / "End" above the date, a calendar icon at the right. */
    private fun dateBox(@StringRes title: Int, value: TextView, problem: Problem, onClick: () -> Unit): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(10, 6)
            background = ctx.roundedDp(UiColors.White, 12, UiColors.Border)
            onClick(onClick)
            addView(ctx.vertical {
                addView(ctx.text(getString(title), 11, UiColors.Grey, maxLines = 1))
                addView(value)
            }, lp(0, WRAP, 1f))
            addView(ctx.icon(R.drawable.ic_tb_calendar, UiColors.Grey, 18))
        }.also { boxes[problem] = it }
    }

    /** Date picker from today on. */
    private fun pickDate(current: String, onPick: (String) -> Unit) {
        val ctx = requireContext()
        val c = Calendar.getInstance()
        current.split("-").mapNotNull { it.toIntOrNull() }.takeIf { it.size == 3 }?.let { (y, m, d) -> c.set(y, m - 1, d) }
        track(DatePickerDialog(ctx, { _, y, m, d ->
            onPick("%04d-%02d-%02d".format(Locale.US, y, m + 1, d))
            refresh()
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).apply {
            datePicker.minDate = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            show()
        })
    }

    /**
     * Bottom sheet: a search box and the products on sale (picture, name, number, price), filtered as you type.
     * The current product is blue with a ✓.
     */
    private fun pickProduct() {
        val ctx = requireContext()
        view?.hideKeyboard()
        lateinit var sheet: android.app.Dialog
        val list = ctx.vertical()
        fun fill(q: String) {
            list.removeAllViews()
            val found = vm.candidates(q)
            if (found.isEmpty()) {
                list.addView(ctx.text(getString(R.string.ra_no_products), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 32) })
            }
            found.forEachIndexed { i, l ->
                if (i > 0) list.addView(ctx.divider())
                val on = l.product.id == vm.productId
                list.addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    padDp(16, 10)
                    background = selectable(ctx)
                    onClick {
                        vm.productId = l.product.id
                        sheet.dismiss()
                        renderProduct()
                        refresh()
                    }
                    addView(ctx.productImage(l.product, 44), lp(dp(44), dp(44)))
                    addView(ctx.vertical {
                        addView(ctx.text(l.product.name, 14, if (on) UiColors.Blue else UiColors.Title, bold = on, maxLines = 2))
                        addView(ctx.text("${l.product.number} · ${money(ReduceRepository.priceOf(l))}", 12, UiColors.Grey, maxLines = 1))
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
            // The list scrolls inside the sheet; the search box stays on top.
            addView(ctx.vScroll(list), lp(MATCH, resources.displayMetrics.heightPixels * 2 / 5))
        }
        fill("")
        sheet = track(ctx.bottomSheet(content))
    }

    /** Dates, the discount line and the error state, after every change. */
    private fun refresh() {
        startValue.text = vm.start
        endValue.text = vm.end
        val l = vm.product
        val p = vm.price.trim().toDoubleOrNull()
        priceHint.text = if (l != null && p != null && p > 0 && p < ReduceRepository.priceOf(l)) {
            val off = Math.round((1 - p / ReduceRepository.priceOf(l)) * 100).toInt().coerceAtLeast(1)
            getString(R.string.ra_off, off)
        } else getString(R.string.ra_price_hint)
        priceHint.setTextColor(if (priceHint.text.toString() == getString(R.string.ra_price_hint)) UiColors.Grey else UiColors.Price)
        // Errors show only after Save; a fix clears them.
        showProblem(vm.shownProblem?.takeIf { vm.problem() == it })
    }

    private fun showProblem(p: Problem?) {
        boxes.forEach { (k, v) ->
            val bad = p == k || (p == Problem.PERIOD && k == Problem.PERIOD_END) || (p == Problem.OVERLAP && k == Problem.PERIOD)
            v.background = requireContext().roundedDp(UiColors.White, 6, if (bad) UiColors.Price else UiColors.Border)
        }
        error.visibility = if (p == null) View.GONE else View.VISIBLE
        error.text = when (p) {
            Problem.PRODUCT -> getString(R.string.ra_err_product)
            Problem.PRICE -> getString(R.string.ra_err_price)
            Problem.PERIOD, Problem.PERIOD_END -> getString(R.string.ra_err_period)
            Problem.OVERLAP -> getString(R.string.ra_err_overlap)
            null -> ""
        }
        if (p == null) vm.shownProblem = null
    }

    private fun save() {
        view?.hideKeyboard()
        val p = vm.problem()
        if (p != null) {
            vm.shownProblem = p
            showProblem(p)
            return
        }
        vm.save { r ->
            if (view == null) return@save
            if (r is ApiResult.Failure && r.code == "OVERLAP") {
                vm.shownProblem = AddReductionViewModel.Problem.OVERLAP
                showProblem(AddReductionViewModel.Problem.OVERLAP)
                return@save
            }
            requireContext().toastResult(r, R.string.ra_added)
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
}

private fun money(v: Double) = "¥%.2f".format(v)

@HiltViewModel
class AddReductionViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: ReduceRepository,
) : ViewModel() {
    enum class Problem { PRODUCT, PRICE, PERIOD, PERIOD_END, OVERLAP }

    private val defaultStart = ReduceRepository.today()
    private val defaultEnd = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, 6) }.time)

    /** 0 = none chosen. */
    var productId: Long
        get() = saved[KEY_PRODUCT] ?: 0L
        set(v) { saved[KEY_PRODUCT] = v }
    var price: String
        get() = saved[KEY_PRICE] ?: ""
        set(v) { saved[KEY_PRICE] = v }
    var start: String
        get() = saved[KEY_START] ?: defaultStart
        set(v) { saved[KEY_START] = v }
    var end: String
        get() = saved[KEY_END] ?: defaultEnd
        set(v) { saved[KEY_END] = v }
    /** The problem shown after the last Save (cleared once fixed). */
    var shownProblem: Problem?
        get() = saved.get<String>(KEY_PROBLEM)?.let(Problem::valueOf)
        set(v) { saved[KEY_PROBLEM] = v?.name }

    val product: Listing? get() = repo.candidate(productId)

    fun candidates(query: String): List<Listing> = repo.candidates(query)

    fun changed(): Boolean = productId != 0L || price.isNotBlank() || start != defaultStart || end != defaultEnd

    /** The first thing that stops Save, top to bottom; null = ready. */
    fun problem(): Problem? {
        val l = product ?: return Problem.PRODUCT
        val p = price.trim().toDoubleOrNull()
        if (p == null || p <= 0.0 || p >= ReduceRepository.priceOf(l)) return Problem.PRICE
        // Days are "yyyy-MM-dd", so text order is date order.
        if (start < ReduceRepository.today()) return Problem.PERIOD
        if (end < start) return Problem.PERIOD_END
        if (repo.overlaps(productId, start, end)) return Problem.OVERLAP
        return null
    }

    init { repo.ensure() }

    /** Adds the reduction on the server; [done] gets the result on the main thread. */
    fun save(done: (ApiResult<*>) -> Unit) {
        val p = price.trim().toDoubleOrNull() ?: return
        val id = productId
        val s = start
        val e = end
        viewModelScope.launch { done(repo.add(id, Math.round(p * 100) / 100.0, s, e)) }
    }

    private companion object {
        const val KEY_PRODUCT = "product"
        const val KEY_PRICE = "price"
        const val KEY_START = "start"
        const val KEY_END = "end"
        const val KEY_PROBLEM = "problem"
    }
}
