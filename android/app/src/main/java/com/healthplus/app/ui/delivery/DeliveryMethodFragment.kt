package com.healthplus.app.ui.delivery

import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.TextWatcher
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatRadioButton
import androidx.appcompat.widget.SwitchCompat
import androidx.annotation.StringRes
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.fragment.app.viewModels
import com.healthplus.app.R
import com.healthplus.app.data.store.AppMode
import javax.inject.Inject
import com.healthplus.app.core.ApiResult
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.toastResult
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.data.delivery.DeliveryRepository
import com.healthplus.app.domain.DeliveryCurrency
import com.healthplus.app.domain.DeliveryTime
import com.healthplus.app.domain.FreeShipping
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.common.confirmPopup
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.blackButton
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.hideKeyboard
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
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
import com.healthplus.app.ui.main.DeliveryMenuItem
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.AndroidEntryPoint

/**
 * Delivery → Method. From the top: Delivery currency; Possible delivery region (pick several); a note that the fees
 * and times below apply to places Service of Region does not set (with a link to that page); Normal delivery (fee,
 * empty = free; delivery company fee; out fee; day and time); Use paid delivery (switch, then fee, delivery company
 * fee, day and time); the free shipping notice customers see (always, or from an amount). Save at the end; leaving
 * with changes asks first.
 */
@AndroidEntryPoint
class DeliveryMethodFragment : MainPageFragment() {
    private val vm: DeliveryMethodViewModel by viewModels()
    /** Set when the page is closing on purpose (saved or discarded): Back then skips the discard question. */
    private var leaving = false

    private fun exit() {
        leaving = true
        nav.back()
    }
    override val selectedItem get() = DrawerItem.DELIVERY

    private lateinit var currencyValue: TextView
    private lateinit var regionValue: TextView
    private lateinit var regionNames: TextView
    private lateinit var saveButton: TextView
    private lateinit var error: TextView
    private lateinit var paidPart: LinearLayout
    private lateinit var freeFromRow: LinearLayout
    private val radios = mutableMapOf<FreeShipping, AppCompatRadioButton>()
    private val symbols = mutableListOf<TextView>()
    private val boxes = mutableMapOf<DeliveryMethodViewModel.Problem, View>()
    private var feeEdit: EditText? = null

    @Inject lateinit var repo: DeliveryRepository
    private var formBuilt = false

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(R.string.delivery_method)).view)
        // The form starts from the saved settings: wait for the first load (or the saved copy offline).
        if (!repo.settingsSync.status.value.hasData) {
            formBuilt = false
            repo.settingsSync.ensure()
            frame.setBody(ctx.vertical {
                setBackgroundColor(UiColors.PageGrey)
                addView(syncStatusView(repo.settingsSync.status) { repo.settingsSync.refresh() })
            })
            collect(repo.settingsSync.status) { st -> if (st.hasData && !formBuilt && view != null) build(frame, savedInstanceState) }
            return
        }
        formBuilt = true
        repo.settingsSync.refresh(quiet = true)
        symbols.clear()
        boxes.clear()
        radios.clear()
        onBack({ vm.changed() && !leaving }) { confirmLeave() }
        error = ctx.text("", 13, UiColors.Price) { visibility = View.GONE; padDp(0, 0, 0, 8) }
        saveButton = ctx.blackButton(getString(R.string.save)) { save() }
        frame.setBody(ctx.vScroll(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(syncStatusView(repo.settingsSync.status) { repo.settingsSync.refresh() })
            // Room below for the bottom navigation bar.
            padDp(16, 16, 16, 96)
            // Three permissions share this page: a role changes only the parts it holds.
            if (!canMethod || !canFee || !canFree) addView(ctx.text(getString(R.string.dm_partly_locked), 12, UiColors.Grey, maxLines = 4) {
                background = ctx.roundedDp(UiColors.SoftAmber, 10)
                padDp(12, 10)
            }, lp().apply { bottomMargin = dp(12) })
            addView(card {
                currencyValue = value()
                locked(!canMethod) { addView(selectRow(R.string.dm_currency, currencyValue) { pickCurrency() }) }
            })
            addView(card {
                regionValue = value()
                regionNames = ctx.text("", 13, UiColors.Grey, maxLines = 2) { padDp(0, 4, 0, 0) }
                locked(!canMethod) { addView(selectRow(R.string.dm_regions, regionValue) { pickRegions() }.also { boxes[P.REGIONS] = it }) }
                addView(regionNames)
            }, gap())
            addView(note(), gap())
            // Normal delivery
            addView(card {
                sectionTitle(R.string.re_normal)
                locked(!canFee) {
                    label(R.string.dm_fee, top = false)
                    feeEdit = moneyField(vm.fee, P.FEE) { vm.fee = it }
                    hint(R.string.dm_fee_hint)
                    label(R.string.dm_company_fee)
                    moneyField(vm.company, P.COMPANY) { vm.company = it }
                    hint(R.string.dm_company_fee_hint)
                    label(R.string.dm_out_fee)
                    moneyField(vm.outFee, P.OUT_FEE) { vm.outFee = it }
                }
                locked(!canMethod) {
                    label(R.string.re_normal_time)
                    timeRow({ vm.normalDays }, { vm.normalDays = it }, { vm.normalBy }, { vm.normalBy = it })
                }
            }, gap())
            // Paid delivery
            addView(card {
                locked(!canMethod) { switchRow(R.string.dm_use_paid, R.string.dm_use_paid_hint, vm.usePaid) { vm.usePaid = it; refresh() } }
                paidPart = ctx.vertical {
                    addView(ctx.divider(), lp(MATCH, 1).apply { topMargin = dp(12) })
                    locked(!canFee) {
                        label(R.string.re_paid_fee)
                        moneyField(vm.paidFee, P.PAID_FEE) { vm.paidFee = it }
                        label(R.string.dm_company_fee)
                        moneyField(vm.paidCompany, P.PAID_COMPANY) { vm.paidCompany = it }
                    }
                    locked(!canMethod) {
                        label(R.string.re_paid_time)
                        timeRow({ vm.paidDays }, { vm.paidDays = it }, { vm.paidBy }, { vm.paidBy = it })
                    }
                }
                addView(paidPart)
            }, gap())
            // Free shipping notice
            addView(card {
              locked(!canFree) {
                sectionTitle(R.string.dm_free_title)
                addView(ctx.text(getString(R.string.dm_free_desc), 12, UiColors.Grey), lp().apply { topMargin = -dp(6); bottomMargin = dp(6) })
                radioRow(FreeShipping.ALWAYS, R.string.dm_free_always)
                radioRow(FreeShipping.CONDITIONAL, R.string.dm_free_conditional)
                freeFromRow = ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    padDp(40, 4, 0, 4)
                    addView(ctx.text(getString(R.string.dm_free_from), 14, UiColors.Title))
                    val box = moneyBox(vm.freeFrom, P.FREE_FROM) { vm.freeFrom = it }
                    addView(box, lp(0, WRAP, 1f).apply { leftMargin = dp(8); rightMargin = dp(8) })
                    addView(ctx.text(getString(R.string.dm_free_or_more), 14, UiColors.Title))
                }
                addView(freeFromRow)
              }
            }, gap())
            addView(error, lp().apply { topMargin = dp(12) })
            addView(saveButton, lp(MATCH, dp(48)).apply { topMargin = dp(4) })
        }))
        refresh()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        symbols.clear()
        boxes.clear()
        radios.clear()
        feeEdit = null
    }

    private fun gap() = lp().apply { topMargin = requireContext().dp(12) }

    private val canMethod get() = AppMode.can("DELIVERY_METHOD")
    private val canFee get() = AppMode.can("DELIVERY_FEE")
    private val canFree get() = AppMode.can("DELIVERY_FREE")

    /** Adds what [block] adds; when [lock], greyed out and not editable (the role lacks that permission). */
    private fun LinearLayout.locked(lock: Boolean, block: LinearLayout.() -> Unit) {
        val start = childCount
        block()
        if (lock) for (i in start until childCount) getChildAt(i).lockAll()
    }


    private fun card(content: LinearLayout.() -> Unit): View {
        val ctx = requireContext()
        return ctx.vertical { background = ctx.roundedDp(UiColors.White, 14); padDp(16, 12); content() }
    }

    private fun boldLabel(@StringRes res: Int) = requireContext().text(getString(res), 15, UiColors.Title, bold = true)
    private fun value() = requireContext().text("", 15, UiColors.Title, maxLines = 1)

    private fun LinearLayout.sectionTitle(@StringRes res: Int) {
        addView(requireContext().text(getString(res), 16, UiColors.Title, bold = true), lp().apply { bottomMargin = dp(10) })
    }

    private fun LinearLayout.label(@StringRes res: Int, top: Boolean = true) {
        addView(requireContext().text(getString(res), 14, UiColors.Title, bold = true), lp().apply { if (top) topMargin = dp(14); bottomMargin = dp(6) })
    }

    private fun LinearLayout.hint(@StringRes res: Int) {
        addView(requireContext().text(getString(res), 12, UiColors.Grey) { padDp(0, 6, 0, 0) })
    }

    /** Label on the left; the value and ▾ on the right. */
    private fun selectRow(@StringRes title: Int, value: TextView, onClick: () -> Unit): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44)
            background = selectable(ctx)
            addView(boldLabel(title), lp(0, WRAP, 1f))
            addView(value, lp(WRAP, WRAP).apply { leftMargin = dp(8) })
            addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 18), lp(dp(18), dp(18)).apply { leftMargin = dp(4) })
            setOnClickListener { onClick() }
        }
    }

    /** Bordered box with a value and ▾. */
    private fun selectBox(value: TextView, onClick: () -> Unit): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44)
            padDp(10, 0)
            background = ctx.roundedDp(UiColors.White, 12, UiColors.Border)
            addView(value, lp(0, WRAP, 1f))
            addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 18))
            setOnClickListener { onClick() }
        }
    }

    /** Day (Same day … Within 7 days) and the time it arrives by, side by side. */
    private fun LinearLayout.timeRow(days: () -> DeliveryTime, setDays: (DeliveryTime) -> Unit, by: () -> String, setBy: (String) -> Unit) {
        val ctx = requireContext()
        val dayValue = value().apply { text = getString(days().label()) }
        val byValue = value().apply { text = getString(R.string.re_by, by()) }
        addView(ctx.horizontal {
            addView(selectBox(dayValue) {
                optionSheet(R.string.re_day, DeliveryTime.entries.map { getString(it.label()) }, DeliveryTime.entries.indexOf(days())) {
                    setDays(DeliveryTime.entries[it]); dayValue.text = getString(days().label()); refresh()
                }
            }, lp(0, WRAP, 1f))
            addView(selectBox(byValue) {
                track(ctx.timeWheelSheet(by()) { setBy(it); byValue.text = getString(R.string.re_by, it); refresh() })
            }, lp(0, WRAP, 1f).apply { leftMargin = dp(8) })
        })
    }

    private fun LinearLayout.switchRow(@StringRes title: Int, @StringRes hint: Int, on: Boolean, onChange: (Boolean) -> Unit) {
        val ctx = requireContext()
        val sw = SwitchCompat(ctx).apply { isChecked = on; isClickable = false }
        addView(ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44)
            background = selectable(ctx)
            addView(ctx.vertical {
                addView(boldLabel(title))
                addView(ctx.text(getString(hint), 12, UiColors.Grey))
            }, lp(0, WRAP, 1f))
            addView(sw, lp(WRAP, WRAP).apply { leftMargin = dp(8) })
            setOnClickListener { sw.isChecked = !sw.isChecked; onChange(sw.isChecked) }
        })
    }

    private fun LinearLayout.radioRow(option: FreeShipping, @StringRes label: Int) {
        val ctx = requireContext()
        val radio = AppCompatRadioButton(ctx).apply { isClickable = false }
        radios[option] = radio
        addView(ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44)
            background = selectable(ctx)
            addView(radio, lp(WRAP, WRAP).apply { leftMargin = -dp(6) })
            addView(ctx.text(getString(label), 14, UiColors.Title), lp(0, WRAP, 1f))
            setOnClickListener { vm.freeShipping = option; refresh() }
        })
    }

    /** Money input with the currency symbol in front. */
    private fun moneyBox(initial: String, problem: P, onText: (String) -> Unit): LinearLayout {
        val ctx = requireContext()
        val field: EditText = ctx.plainField(getString(R.string.dm_fee_placeholder), 15, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL).apply {
            filters = arrayOf(InputFilter.LengthFilter(7))
            setText(initial)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { onText(s?.toString().orEmpty()); refresh() }
            })
        }
        val symbol = ctx.text(vm.currency.symbol, 15, UiColors.Grey)
        symbols += symbol
        return ctx.inputBox(field, 44) {
            gravity = Gravity.CENTER_VERTICAL
            addView(symbol, 0, lp(WRAP, WRAP).apply { rightMargin = dp(6) })
            tag = field
        }.also { boxes[problem] = it }
    }

    private fun LinearLayout.moneyField(initial: String, problem: P, onText: (String) -> Unit): EditText {
        val box = moneyBox(initial, problem, onText)
        addView(box)
        return box.tag as EditText
    }

    /** "The delivery fee and time below apply to regions not set in Service of Region." — the page name opens it. */
    private fun note(): View {
        val ctx = requireContext()
        val link = getString(R.string.delivery_region)
        val full = getString(R.string.dm_note, link)
        val start = full.indexOf(link)
        val span = SpannableString(full)
        if (start >= 0) span.setSpan(object : ClickableSpan() {
            override fun onClick(widget: View) { nav.openDeliveryMenu(DeliveryMenuItem.REGION) }
            override fun updateDrawState(ds: TextPaint) { ds.color = UiColors.Blue; ds.isUnderlineText = false; ds.isFakeBoldText = true }
        }, start, start + link.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return ctx.horizontal {
            background = ctx.roundedDp(UiColors.SoftBlue, 10)
            padDp(14, 12)
            addView(ctx.icon(R.drawable.ic_tb_alert_circle, UiColors.Blue, 18), lp(dp(18), dp(18)).apply { topMargin = dp(1) })
            addView(ctx.text("", 13, UiColors.Title) {
                text = span
                movementMethod = LinkMovementMethod.getInstance()
                highlightColor = 0
                setLineSpacing(0f, 1.2f)
            }, lp(0, WRAP, 1f).apply { leftMargin = dp(8) })
        }
    }

    private fun refresh() {
        if (!::saveButton.isInitialized) return
        currencyValue.text = currencyLabel(vm.currency)
        symbols.forEach { it.text = vm.currency.symbol }
        val n = vm.regions.size
        regionValue.text = if (n == 0) getString(R.string.dm_regions_none) else resources.getQuantityString(R.plurals.dm_regions_count, n, n)
        regionValue.setTextColor(if (n == 0) UiColors.Grey else UiColors.Title)
        regionNames.text = DeliveryRepository.REGIONS.filter { it in vm.regions }.joinToString(", ")
        regionNames.visibility = if (n == 0) View.GONE else View.VISIBLE
        paidPart.visibility = if (vm.usePaid) View.VISIBLE else View.GONE
        radios.forEach { (o, r) -> r.isChecked = o == vm.freeShipping }
        // The amount applies to the conditional option only.
        val conditional = vm.freeShipping == FreeShipping.CONDITIONAL
        freeFromRow.alpha = if (conditional) 1f else 0.4f
        (boxes[P.FREE_FROM]?.tag as? EditText)?.isEnabled = conditional
        saveButton.isEnabled = vm.changed()
        saveButton.alpha = if (saveButton.isEnabled) 1f else 0.4f
        // After a failed Save, the red marks follow what is typed.
        if (error.visibility == View.VISIBLE) showProblems(vm.problems())
    }

    private fun showProblems(problems: List<P>) {
        boxes.forEach { (p, box) ->
            val bad = p in problems
            if (p == P.REGIONS) box.setBackgroundColor(if (bad) 0x14D9433F else 0) else (box as LinearLayout).setError(bad)
        }
        val first = problems.firstOrNull()
        error.visibility = if (first == null) View.GONE else View.VISIBLE
        if (first != null) error.setText(when (first) {
            P.REGIONS -> R.string.dm_regions_required
            P.PAID_FEE -> R.string.re_paid_fee_invalid
            P.FREE_FROM -> R.string.dm_free_from_invalid
            else -> R.string.dm_fee_invalid
        })
    }

    private fun currencyLabel(c: DeliveryCurrency) = getString(c.label())

    private fun pickCurrency() {
        optionSheet(R.string.dm_currency, DeliveryCurrency.entries.map(::currencyLabel), DeliveryCurrency.entries.indexOf(vm.currency)) {
            vm.currency = DeliveryCurrency.entries[it]; refresh()
        }
    }

    /** Bottom sheet: Select all, then every region with a checkbox; Done applies. */
    private fun pickRegions() {
        val ctx = requireContext()
        lateinit var sheet: android.app.Dialog
        val chosen = vm.regions.toMutableSet()
        val boxes = mutableMapOf<String, AppCompatCheckBox>()
        val all = AppCompatCheckBox(ctx).apply { isClickable = false }
        val count = ctx.text("", 13, UiColors.Grey)
        fun sync() {
            boxes.forEach { (r, b) -> b.isChecked = r in chosen }
            all.isChecked = chosen.size == DeliveryRepository.REGIONS.size
            count.text = getString(R.string.dm_regions_selected, chosen.size)
        }
        fun row(box: AppCompatCheckBox, label: String, bold: Boolean, onClick: () -> Unit) = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(46)
            padDp(10, 0, 16, 0)
            background = selectable(ctx)
            addView(box)
            addView(ctx.text(label, 15, UiColors.Title, bold = bold), lp(0, WRAP, 1f))
            setOnClickListener { onClick(); sync() }
        }
        val content = ctx.vertical {
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                padDp(16, 14, 16, 8)
                addView(ctx.text(getString(R.string.dm_regions), 17, UiColors.Title, bold = true), lp(0, WRAP, 1f))
                addView(count)
            })
            addView(row(all, getString(R.string.dm_regions_all), true) {
                if (chosen.size == DeliveryRepository.REGIONS.size) chosen.clear() else chosen.addAll(DeliveryRepository.REGIONS)
            })
            addView(ctx.divider())
            addView(ctx.vScroll(ctx.vertical {
                DeliveryRepository.REGIONS.forEach { r ->
                    val b = AppCompatCheckBox(ctx).apply { isClickable = false }
                    boxes[r] = b
                    addView(row(b, r, false) { if (!chosen.remove(r)) chosen.add(r) })
                }
            }), lp(MATCH, (resources.displayMetrics.heightPixels * 0.5f).toInt()))
            addView(ctx.divider())
            addView(ctx.blackButton(getString(R.string.dm_done)) {
                vm.regions = chosen.toSet()
                sheet.dismiss()
                refresh()
            }, lp(MATCH, dp(48)).apply { setMargins(dp(16), dp(10), dp(16), dp(14)) })
        }
        sync()
        sheet = track(ctx.bottomSheet(content))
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

    private fun save() {
        val problems = vm.problems()
        if (problems.isNotEmpty()) {
            error.visibility = View.VISIBLE
            showProblems(problems)
            return
        }
        view?.hideKeyboard()
        vm.save { r, wasEmpty ->
            if (view == null) return@save
            requireContext().toastResult(r, if (wasEmpty) R.string.dm_saved_free else R.string.dm_saved)
            // An empty fee became 0.00 (free): show it.
            if (r is ApiResult.Success && wasEmpty) feeEdit?.setText(vm.fee)
            refresh()
        }
    }

    /** Back with changes: ask before throwing them away. */
    private fun confirmLeave() {
        view?.hideKeyboard()
        track(requireContext().confirmPopup(
            icon = R.drawable.ic_tb_alert_circle,
            message = getString(R.string.order_edit_discard),
            confirmLabel = getString(R.string.order_edit_discard_ok),
            cancelLabel = getString(R.string.order_edit_keep),
            onConfirm = { vm.discard(); exit() },
        ))
    }
}

private typealias P = DeliveryMethodViewModel.Problem

@StringRes
fun DeliveryCurrency.label(): Int = when (this) {
    DeliveryCurrency.CNY -> R.string.currency_rmb
    DeliveryCurrency.USD -> R.string.currency_usd
}

@StringRes
fun DeliveryTime.label(): Int = when (this) {
    DeliveryTime.SAME_DAY -> R.string.dtime_same_day
    DeliveryTime.NEXT_DAY -> R.string.dtime_next_day
    DeliveryTime.DAYS_2 -> R.string.dtime_2
    DeliveryTime.DAYS_3 -> R.string.dtime_3
    DeliveryTime.DAYS_5 -> R.string.dtime_5
    DeliveryTime.DAYS_7 -> R.string.dtime_7
}
