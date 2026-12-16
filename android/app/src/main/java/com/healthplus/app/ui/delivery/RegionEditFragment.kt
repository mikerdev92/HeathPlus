package com.healthplus.app.ui.delivery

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
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.viewModels
import com.healthplus.app.R
import kotlinx.coroutines.flow.combine
import javax.inject.Inject
import com.healthplus.app.core.ApiResult
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.toastResult
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.data.delivery.DeliveryRepository
import com.healthplus.app.domain.DeliveryTime
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.common.confirmPopup
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.blackButton
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.hideKeyboard
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onBack
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.setError
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.PageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteHeader
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.ui.delivery.RegionEditViewModel.Problem
import dagger.hilt.android.AndroidEntryPoint

/**
 * Add / edit delivery region (from Service of Region): back button, no bottom navigation bar. From the top: Name,
 * Possible delivery places, Normal delivery fee, Delivery company fee, Normal delivery time (day, time), Paid
 * delivery fee, Delivery company fee, Paid delivery time, and the "We don't deliver to this region" switch, which
 * hides the fees and times. Cancel / Save at the bottom; editing also offers Delete in the header.
 */
@AndroidEntryPoint
class RegionEditFragment : PageFragment() {
    private val vm: RegionEditViewModel by viewModels()
    /** Set when the page is closing on purpose (saved or discarded): Back then skips the discard question. */
    private var leaving = false

    private fun exit() {
        leaving = true
        nav.back()
    }
    override val withDrawer get() = false
    override val showBottomArea get() = false

    private lateinit var error: TextView
    private lateinit var feesPart: LinearLayout
    private lateinit var noDeliveryNote: TextView
    private lateinit var placesValue: TextView
    private lateinit var placesNames: TextView
    private val boxes = mutableMapOf<Problem, View>()

    @Inject lateinit var repo: DeliveryRepository
    private var formBuilt = false

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        // The form starts from the saved region and settings: wait for the first load (or the saved copy offline).
        val loads = listOf(repo.settingsSync, repo.regionSync)
        if (loads.any { !it.status.value.hasData }) {
            formBuilt = false
            loads.forEach { it.ensure() }
            frame.setHeader(ctx.whiteHeader(getString(R.string.re_edit_title), onMenu = {}, onBack = { nav.back() }).view)
            frame.setBody(ctx.vertical {
                setBackgroundColor(UiColors.PageGrey)
                addView(syncStatusView(repo.regionSync.status) { loads.forEach { it.refresh() } })
            })
            collect(combine(repo.settingsSync.status, repo.regionSync.status) { a, b -> a.hasData && b.hasData }) { ready ->
                if (ready && !formBuilt && view != null) build(frame, savedInstanceState)
            }
            return
        }
        formBuilt = true
        boxes.clear()
        // Adding, deleting and the places are Shipping region settings; fees and times, Region-based shipping management.
        val canRegion = com.healthplus.app.data.store.AppMode.can("DELIVERY_REGION")
        val canShipping = vm.isNew || com.healthplus.app.data.store.AppMode.can("DELIVERY_REGION_SHIPPING")
        val actions = if (vm.isNew || !canRegion) emptyList() else listOf(
            ctx.iconButton(R.drawable.ic_tb_trash, UiColors.Price, getString(R.string.rs_delete)) { confirmDelete() })
        frame.setHeader(ctx.whiteHeader(getString(if (vm.isNew) R.string.re_add_title else R.string.re_edit_title),
            onMenu = {}, actions = actions, onBack = { leave() }).view)
        if (!vm.isNew && vm.existing == null) {
            frame.setBody(ctx.text(getString(R.string.re_gone), 14, UiColors.Grey) { gravity = Gravity.CENTER })
            return
        }
        onBack({ vm.changed() && !leaving }) { leave() }
        error = ctx.text("", 13, UiColors.Price) { visibility = View.GONE; padDp(16, 0, 16, 4) }
        val (footer, _) = ctx.footerButtons(getString(R.string.cancel), getString(R.string.save), onCancel = { leave() }, onOk = { save() })
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(ctx.vScroll(ctx.vertical {
                padDp(16, 16, 16, 16)
                addView(card {
                    label(R.string.re_name, required = true, top = false)
                    addView(textField(vm.name, R.string.re_name_hint, Problem.NAME) { vm.name = it })
                    label(R.string.re_places, required = true)
                    placesValue = ctx.text("", 15, UiColors.Title, maxLines = 1)
                    placesNames = ctx.text("", 13, UiColors.Grey, maxLines = 3) { padDp(0, 6, 0, 0) }
                    addView(selectBox(placesValue, Problem.PLACES) { pickPlaces() })
                    addView(placesNames)
                }.also { if (!canRegion) it.lockAll() })
                feesPart = ctx.vertical {
                    addView(card {
                        sectionTitle(R.string.re_normal)
                        label(R.string.re_normal_fee, top = false)
                        addView(moneyField(vm.normalFee, Problem.NORMAL_FEE) { vm.normalFee = it })
                        hint(R.string.dm_fee_hint)
                        label(R.string.dm_company_fee)
                        addView(moneyField(vm.normalCompany, Problem.NORMAL_COMPANY) { vm.normalCompany = it })
                        label(R.string.re_normal_time)
                        timeRow({ vm.normalDays }, { vm.normalDays = it }, { vm.normalBy }, { vm.normalBy = it })
                    }, gap())
                    addView(card {
                        sectionTitle(R.string.re_paid)
                        label(R.string.re_paid_fee, top = false)
                        addView(moneyField(vm.paidFee, Problem.PAID_FEE) { vm.paidFee = it })
                        hint(R.string.re_paid_fee_hint)
                        label(R.string.dm_company_fee)
                        addView(moneyField(vm.paidCompany, Problem.PAID_COMPANY) { vm.paidCompany = it })
                        label(R.string.re_paid_time)
                        timeRow({ vm.paidDays }, { vm.paidDays = it }, { vm.paidBy }, { vm.paidBy = it })
                    }, gap())
                }
                addView(feesPart)
                if (!canShipping) feesPart.lockAll()
                addView(card { noDeliveryRow() }.also { if (!canRegion) it.lockAll() }, gap())
                noDeliveryNote = ctx.text(getString(R.string.re_no_delivery_note), 13, UiColors.Grey) { padDp(4, 8, 4, 0) }
                addView(noDeliveryNote)
            }), lp(MATCH, 0, 1f))
            addView(error)
            addView(footer.apply { padDp(16, 4, 16, 12) })
        })
        boxes[Problem.NAME_TAKEN] = boxes.getValue(Problem.NAME)
        boxes[Problem.PAID_FEE_MISSING] = boxes.getValue(Problem.PAID_FEE)
        refresh()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        boxes.clear()
    }

    private fun gap() = lp().apply { topMargin = requireContext().dp(12) }

    private fun card(content: LinearLayout.() -> Unit): View {
        val ctx = requireContext()
        return ctx.vertical { background = ctx.roundedDp(UiColors.White, 14); padDp(16, 14); content() }
    }

    private fun LinearLayout.sectionTitle(@StringRes res: Int) {
        addView(requireContext().text(getString(res), 16, UiColors.Title, bold = true), lp().apply { bottomMargin = dp(10) })
    }

    private fun LinearLayout.label(@StringRes res: Int, required: Boolean = false, top: Boolean = true) {
        val t = SpannableStringBuilder(getString(res))
        if (required) {
            val st = t.length
            t.append(" *")
            t.setSpan(ForegroundColorSpan(UiColors.Price), st, t.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        addView(requireContext().text("", 13, UiColors.Grey) { text = t; padDp(0, 0, 0, 6) }, lp().apply { if (top) topMargin = dp(12) })
    }

    private fun LinearLayout.hint(@StringRes res: Int) {
        addView(requireContext().text(getString(res), 12, UiColors.Grey) { padDp(0, 4, 0, 0) })
    }

    private fun watcher(onText: (String) -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: Editable?) { onText(s?.toString().orEmpty()); refresh() }
    }

    private fun textField(value: String, @StringRes hint: Int, problem: Problem, onText: (String) -> Unit): View {
        val ctx = requireContext()
        val f = ctx.plainField(getString(hint), 15, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS).apply {
            filters = arrayOf(InputFilter.LengthFilter(NAME_MAX))
            setText(value)
            addTextChangedListener(watcher(onText))
        }
        return ctx.inputBox(f, 44).apply { gravity = Gravity.CENTER_VERTICAL }.also { boxes[problem] = it }
    }

    private fun moneyField(value: String, problem: Problem, onText: (String) -> Unit): View {
        val ctx = requireContext()
        val f: EditText = ctx.plainField(getString(R.string.dm_fee_placeholder), 15, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL).apply {
            filters = arrayOf(InputFilter.LengthFilter(7))
            setText(value)
            addTextChangedListener(watcher(onText))
        }
        return ctx.inputBox(f, 44) {
            gravity = Gravity.CENTER_VERTICAL
            addView(ctx.text(vm.currency.symbol, 15, UiColors.Grey), 0, lp(WRAP, WRAP).apply { rightMargin = dp(6) })
        }.also { boxes[problem] = it }
    }

    /** Bordered box showing a value and ▾; tapping it opens a choice. */
    private fun selectBox(value: TextView, problem: Problem? = null, onClick: () -> Unit): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44)
            padDp(10, 0)
            background = ctx.roundedDp(UiColors.White, 12, UiColors.Border)
            addView(value, lp(0, WRAP, 1f))
            addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 18))
            setOnClickListener { onClick() }
        }.also { if (problem != null) boxes[problem] = it }
    }

    /** Day (Same day … Within 7 days) and the time of day it arrives by, side by side. */
    private fun LinearLayout.timeRow(days: () -> DeliveryTime, setDays: (DeliveryTime) -> Unit, by: () -> String, setBy: (String) -> Unit) {
        val ctx = requireContext()
        val dayValue = ctx.text(getString(days().label()), 15, UiColors.Title, maxLines = 1)
        val byValue = ctx.text(getString(R.string.re_by, by()), 15, UiColors.Title, maxLines = 1)
        addView(ctx.horizontal {
            addView(selectBox(dayValue) {
                optionSheet(R.string.re_day, DeliveryTime.entries.map { getString(it.label()) }, DeliveryTime.entries.indexOf(days())) {
                    setDays(DeliveryTime.entries[it]); dayValue.text = getString(days().label()); refresh()
                }
            }, lp(0, WRAP, 1f))
            addView(selectBox(byValue) {
                pickTime(by()) { setBy(it); byValue.text = getString(R.string.re_by, it); refresh() }
            }, lp(0, WRAP, 1f).apply { leftMargin = dp(8) })
        })
    }

    private fun LinearLayout.noDeliveryRow() {
        val ctx = requireContext()
        val sw = SwitchCompat(ctx).apply { isChecked = vm.noDelivery; isClickable = false }
        addView(ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44)
            background = selectable(ctx)
            addView(ctx.vertical {
                addView(ctx.text(getString(R.string.re_no_delivery), 15, UiColors.Title, bold = true))
                addView(ctx.text(getString(R.string.re_no_delivery_hint), 12, UiColors.Grey))
            }, lp(0, WRAP, 1f))
            addView(sw, lp(WRAP, WRAP).apply { leftMargin = dp(8) })
            setOnClickListener {
                sw.isChecked = !sw.isChecked
                vm.noDelivery = sw.isChecked
                refresh()
            }
        })
    }

    private fun refresh() {
        if (!::error.isInitialized) return
        feesPart.visibility = if (vm.noDelivery) View.GONE else View.VISIBLE
        noDeliveryNote.visibility = if (vm.noDelivery) View.VISIBLE else View.GONE
        val n = vm.places.size
        placesValue.text = if (n == 0) getString(R.string.re_places_pick) else resources.getQuantityString(R.plurals.re_places_count, n, n)
        placesValue.setTextColor(if (n == 0) UiColors.Placeholder else UiColors.Title)
        placesNames.text = DeliveryRepository.REGIONS.filter { it in vm.places }.joinToString(", ")
        placesNames.visibility = if (n == 0) View.GONE else View.VISIBLE
        // After a failed Save, the marks follow what is typed.
        if (error.visibility == View.VISIBLE) showProblems(vm.problems())
    }

    private fun showProblems(problems: List<Problem>) {
        val ctx = requireContext()
        boxes.forEach { (p, box) ->
            val bad = p in problems || (p == Problem.NAME && Problem.NAME_TAKEN in problems) || (p == Problem.PAID_FEE && Problem.PAID_FEE_MISSING in problems)
            if (box is LinearLayout && p != Problem.PLACES) box.setError(bad)
            else box.background = ctx.roundedDp(UiColors.White, 6, if (bad) UiColors.Price else UiColors.Border)
        }
        val first = problems.firstOrNull()
        error.visibility = if (first == null) View.GONE else View.VISIBLE
        if (first != null) error.setText(first.message())
    }

    private fun Problem.message(): Int = when (this) {
        Problem.NAME -> R.string.re_name_required
        Problem.NAME_TAKEN -> R.string.re_name_taken
        Problem.PLACES -> R.string.re_places_required
        Problem.NORMAL_FEE, Problem.NORMAL_COMPANY, Problem.PAID_COMPANY -> R.string.dm_fee_invalid
        Problem.PAID_FEE -> R.string.re_paid_fee_invalid
        Problem.PAID_FEE_MISSING -> R.string.re_paid_fee_missing
    }

    private fun save() {
        val problems = vm.problems()
        if (problems.isNotEmpty()) {
            error.visibility = View.VISIBLE
            showProblems(problems)
            return
        }
        view?.hideKeyboard()
        vm.save { r ->
            if (view == null) return@save
            requireContext().toastResult(r, R.string.rs_saved)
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

    private fun confirmDelete() {
        val name = vm.existing?.name ?: return
        track(requireContext().confirmPopup(
            icon = R.drawable.ic_tb_alert_circle,
            message = getString(R.string.rs_delete_confirm, name),
            detail = getString(R.string.rs_delete_detail),
            confirmLabel = getString(R.string.rs_delete),
            cancelLabel = getString(R.string.cancel),
            onConfirm = {
                vm.delete { r ->
                    if (view == null) return@delete
                    requireContext().toastResult(r, R.string.rs_deleted)
                    if (r is ApiResult.Success) exit()
                }
            },
        ))
    }

    /**
     * Places: Select all, then every place with a checkbox. A place another setting covers is greyed out with
     * that setting's name (a place belongs to one setting). Done applies.
     */
    private fun pickPlaces() {
        val ctx = requireContext()
        lateinit var sheet: android.app.Dialog
        val taken = vm.takenElsewhere()
        val open = DeliveryRepository.REGIONS.filter { it !in taken }
        val chosen = vm.places.toMutableSet()
        val checks = mutableMapOf<String, AppCompatCheckBox>()
        val all = AppCompatCheckBox(ctx).apply { isClickable = false }
        val count = ctx.text("", 13, UiColors.Grey)
        fun sync() {
            checks.forEach { (r, b) -> b.isChecked = r in chosen }
            all.isChecked = open.isNotEmpty() && chosen.containsAll(open)
            count.text = getString(R.string.dm_regions_selected, chosen.size)
        }
        fun row(box: AppCompatCheckBox, label: String, note: String?, enabled: Boolean, onClick: () -> Unit) = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(46)
            padDp(10, 0, 16, 0)
            if (enabled) background = selectable(ctx) else alpha = 0.45f
            addView(box)
            addView(ctx.text(label, 15, UiColors.Title), lp(0, WRAP, 1f))
            note?.let { addView(ctx.text(it, 12, UiColors.Grey, maxLines = 1)) }
            if (enabled) setOnClickListener { onClick(); sync() }
        }
        val content = ctx.vertical {
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                padDp(16, 14, 16, 8)
                addView(ctx.text(getString(R.string.re_places), 17, UiColors.Title, bold = true), lp(0, WRAP, 1f))
                addView(count)
            })
            addView(row(all, getString(R.string.dm_regions_all), null, open.isNotEmpty()) {
                if (chosen.containsAll(open)) chosen.removeAll(open.toSet()) else chosen.addAll(open)
            })
            addView(ctx.divider())
            addView(ctx.vScroll(ctx.vertical {
                DeliveryRepository.REGIONS.forEach { r ->
                    val b = AppCompatCheckBox(ctx).apply { isClickable = false }
                    val owner = taken[r]
                    if (owner == null) checks[r] = b
                    addView(row(b, r, owner?.let { getString(R.string.re_place_in, it) }, owner == null) { if (!chosen.remove(r)) chosen.add(r) })
                }
            }), lp(MATCH, (resources.displayMetrics.heightPixels * 0.5f).toInt()))
            addView(ctx.divider())
            addView(ctx.blackButton(getString(R.string.dm_done)) {
                vm.places = chosen.toSet()
                sheet.dismiss()
                refresh()
            }, lp(MATCH, dp(48)).apply { setMargins(dp(16), dp(10), dp(16), dp(14)) })
        }
        sync()
        sheet = track(ctx.bottomSheet(content))
    }

    private fun pickTime(current: String, onPick: (String) -> Unit) {
        track(requireContext().timeWheelSheet(current, onPick))
    }

    private fun optionSheet(@StringRes title: Int, labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val ctx = requireContext()
        lateinit var sheet: android.app.Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            addView(ctx.text(getString(title), 17, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            labels.forEachIndexed { i, l ->
                addView(ctx.divider())
                val on = i == selected
                addView(ctx.horizontal {
                    padDp(16, 14)
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectable(ctx)
                    setOnClickListener { onPick(i); sheet.dismiss() }
                    addView(ctx.text(l, 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                })
            }
        }
        sheet = track(ctx.bottomSheet(content))
    }

    companion object {
        const val ARG_ID = "id"
        private const val NAME_MAX = 30
    }
}
