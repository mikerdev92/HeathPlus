package com.healthplus.app.ui.management

import com.healthplus.app.ui.kit.mobileInput
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.appcompat.widget.AppCompatRadioButton
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.viewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.ui.delivery.lockAll
import com.healthplus.app.ui.common.sheetRow
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.SyncStatus
import com.healthplus.app.ui.kit.toastResult
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.data.management.ManagementInfoRepository
import com.healthplus.app.domain.CurrencySetting
import com.healthplus.app.domain.ManagementInfo
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.ShopOrderStatus
import com.healthplus.app.domain.ShopPayMethod
import com.healthplus.app.domain.Validation
import com.healthplus.app.ui.common.confirmPopup
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.hideKeyboard
import com.healthplus.app.ui.kit.horizontal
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
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.ui.products.label
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Sidebar → Management Information Settings. From the top:
 * - Main product types: chips, two per line (tap to select, at least one); the shop's own types have × to remove them;
 *   "+ Add type" opens a modal for a new type name.
 * - Currency type: radio buttons Only RMB / Only USD / RMB and USD, shown only (set by the platform); "Company can't
 *   change the currency setting."
 * - Contact number: + inside the first box adds another (up to 5), × removes one; "This number is shown on the order page."
 * - Order status and Pay method: check boxes (at least one pay method).
 * - Max inventory value.
 * - Switches: price discussion via the Suggestions page, exceeding delivery capacity (customers are told delivery may
 *   be delayed), manage all products via Storage, manage returns (a cancelled delivery after a product edit changes
 *   stock through the return process, not at once).
 * - Save at the bottom, active once something changed. Leaving with unsaved changes asks first.
 * Loaded and saved on a worker thread.
 */
@AndroidEntryPoint
class ManagementInfoFragment : MainPageFragment() {
    private val vm: ManagementInfoViewModel by viewModels()
    override val selectedItem get() = DrawerItem.MANAGEMENT_INFO
    private lateinit var body: LinearLayout
    private lateinit var typesBox: LinearLayout
    private lateinit var saveButton: TextView
    private lateinit var error: TextView
    private var phones: PhoneList? = null
    /** Set when leaving on purpose (discarded): Back then skips the question. */
    private var leaving = false
    private var built = false

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(R.string.menu_management_info)).view)
        body = ctx.vertical { padDp(12, 12, 12, 16) }
        error = ctx.text("", 13, UiColors.Price) { visibility = View.GONE; padDp(16, 8, 16, 0) }
        saveButton = ctx.text(getString(R.string.ms_save), 15, UiColors.OnColor, bold = true, maxLines = 1) {
            gravity = Gravity.CENTER
            onClick { save() }
        }
        // Company information has its own permission; without it the form is only shown (no Save).
        val canCompany = com.healthplus.app.data.store.AppMode.can("SITE_COMPANY")
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(syncStatusView(vm.sync) { vm.load() })
            addView(ctx.vScroll(body), lp(MATCH, 0, 1f))
            if (canCompany) addView(ctx.vertical {
                setBackgroundColor(UiColors.White)
                addView(ctx.divider())
                addView(error, lp(MATCH, WRAP))
                addView(saveButton, lp(MATCH, ctx.dp(48)).apply { setMargins(ctx.dp(16), ctx.dp(10), ctx.dp(16), ctx.dp(12)) })
            }, lp(MATCH, WRAP))
        })
        onBack({ canCompany && vm.changed && !leaving }) { confirmDiscard() }
        collect(vm.draft) { d -> if (d != null && !built) { built = true; renderForm(d) } }
        collect(vm.saving) { syncSave() }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        built = false
        phones = null
    }

    private fun renderForm(d: ManagementInfo) {
        val ctx = requireContext()
        body.removeAllViews()

        // About us and Team: their own page (each with its own permission).
        body.addView(ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 14)
            padDp(0, 6)
            addView(ctx.sheetRow(R.drawable.ic_tb_building_store, getString(R.string.site_about)) { nav.openSitePages(0) })
            addView(ctx.sheetRow(R.drawable.ic_tb_users, getString(R.string.site_team)) { nav.openSitePages(1) })
        }, lp().apply { bottomMargin = ctx.dp(12) })
        if (!com.healthplus.app.data.store.AppMode.can("SITE_COMPANY")) body.addView(ctx.text(getString(R.string.site_company_view_only), 13,
            UiColors.Grey, maxLines = 3) {
            background = ctx.roundedDp(UiColors.SoftAmber, 10)
            padDp(12, 10)
        }, lp().apply { bottomMargin = ctx.dp(12) })
        val formStart = body.childCount

        // Main product types
        typesBox = ctx.vertical()
        body.addView(card(R.string.ms_product_types, ctx.vertical {
            addView(ctx.text(getString(R.string.ms_product_types_hint), 12, UiColors.Grey) { padDp(0, 0, 0, 8) })
            addView(typesBox, lp(MATCH, WRAP))
        }))
        renderTypes()

        // Currency type (platform setting): radio buttons, shown only.
        body.addView(card(R.string.ms_currency, ctx.vertical {
            CurrencySetting.entries.forEach { c ->
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = ctx.dp(40)
                    addView(AppCompatRadioButton(ctx).apply { isChecked = c == d.currency; isEnabled = false })
                    addView(ctx.text(getString(c.label()), 15, if (c == d.currency) UiColors.Title else UiColors.Grey),
                        lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(4) })
                })
            }
            addView(ctx.text(getString(R.string.ms_currency_note), 12, UiColors.Grey), lp().apply { topMargin = ctx.dp(4) })
        }))

        // Contact number
        val list = PhoneList(d.contactNumbers)
        phones = list
        body.addView(card(R.string.ms_contact, ctx.vertical {
            addView(list.view, lp(MATCH, WRAP))
            addView(ctx.text(getString(R.string.ms_contact_note), 12, UiColors.Grey), lp().apply { topMargin = ctx.dp(6) })
        }))

        // Order status
        body.addView(card(R.string.ms_order_status, checkList(ShopOrderStatus.entries.map { getString(it.label()) },
            ShopOrderStatus.entries.map { it in d.orderStatuses }) { i, on ->
            val s = ShopOrderStatus.entries[i]
            vm.edit { it.copy(orderStatuses = if (on) it.orderStatuses + s else it.orderStatuses - s) }
        }))

        // Pay method
        body.addView(card(R.string.ms_pay_method, checkList(ShopPayMethod.entries.map { getString(it.label()) },
            ShopPayMethod.entries.map { it in d.payMethods }) { i, on ->
            val m = ShopPayMethod.entries[i]
            vm.edit { it.copy(payMethods = if (on) it.payMethods + m else it.payMethods - m) }
        }))

        // Max inventory value
        val max = ctx.plainField(getString(R.string.ms_max_inventory_hint), 15, InputType.TYPE_CLASS_NUMBER) { s ->
            vm.edit { it.copy(maxInventoryValue = s.toLongOrNull()) }
            hideError()
        }.apply {
            filters = arrayOf(InputFilter.LengthFilter(12))
            setText(d.maxInventoryValue?.toString().orEmpty())
        }
        body.addView(card(R.string.ms_max_inventory, ctx.inputBox(max, 44) {
            gravity = Gravity.CENTER_VERTICAL
            padDp(12, 0)
            addView(ctx.text(d.currency.symbol, 15, UiColors.Grey) { padDp(0, 0, 6, 0) })
        }))

        // Switches
        body.addView(ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 14)
            addView(switchRow(R.string.ms_sw_price, R.string.ms_sw_price_hint, d.priceDiscussion) { on -> vm.edit { it.copy(priceDiscussion = on) } })
            addView(ctx.divider())
            addView(switchRow(R.string.ms_sw_capacity, R.string.ms_sw_capacity_hint, d.exceedDeliveryCapacity) { on ->
                vm.edit { it.copy(exceedDeliveryCapacity = on) }
            })
            addView(ctx.divider())
            addView(switchRow(R.string.ms_sw_storage, R.string.ms_sw_storage_hint, d.storageManaged) { on -> vm.edit { it.copy(storageManaged = on) } })
            addView(ctx.divider())
            addView(switchRow(R.string.ms_sw_returns, R.string.ms_sw_returns_hint, d.returnsManaged) { on -> vm.edit { it.copy(returnsManaged = on) } })
            addView(switchRow(R.string.ms_sw_packing, R.string.ms_sw_packing_hint, d.packingRequired) { on -> vm.edit { it.copy(packingRequired = on) } })
        }, lp().apply { topMargin = ctx.dp(12) })
        // View only without "Modifying company information": the form is greyed out and cannot be changed.
        if (!com.healthplus.app.data.store.AppMode.can("SITE_COMPANY")) for (i in formStart until body.childCount) body.getChildAt(i).lockAll()
        syncSave()
    }

    /** White section with a bold title. */
    private fun card(@StringRes title: Int, content: View): View {
        val ctx = requireContext()
        return ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 14)
            padDp(16, 12, 16, 14)
            addView(ctx.text(getString(title), 15, UiColors.Title, bold = true) { padDp(0, 0, 0, 8) })
            addView(content, lp(MATCH, WRAP))
            layoutParams = lp().apply { if (body.childCount > 0) topMargin = ctx.dp(12) }
        }
    }

    /** One product type chip in the list: built-in, or the shop's own (then [custom] is its name). */
    private class TypeChip(val label: String, val on: Boolean, val kind: ProductKind?, val custom: String?)

    /** Product type chips, [PER_ROW] per line, then "+ Add type". Rebuilt after a type is added or removed. */
    private fun renderTypes() {
        val ctx = requireContext()
        val d = vm.draft.value ?: return
        val chips = ProductKind.entries.map { TypeChip(getString(it.label()), it in d.productKinds, it, null) } +
            d.customTypes.map { TypeChip(it, it in d.selectedCustom, null, it) }
        val cells: List<View> = chips.map { typeChip(it) } + addTypeChip()
        typesBox.removeAllViews()
        cells.chunked(PER_ROW).forEachIndexed { row, chunk ->
            typesBox.addView(ctx.horizontal {
                chunk.forEachIndexed { j, cell -> addView(cell, lp(0, ctx.dp(36), 1f).apply { if (j > 0) leftMargin = ctx.dp(8) }) }
                // Keep chip widths equal on a short last line.
                repeat(PER_ROW - chunk.size) { addView(View(ctx), lp(0, ctx.dp(36), 1f).apply { leftMargin = ctx.dp(8) }) }
            }, lp().apply { if (row > 0) topMargin = ctx.dp(8) })
        }
        // Rebuilt chips stay locked for a view-only role (the card around them is already greyed out).
        if (!com.healthplus.app.data.store.AppMode.can("SITE_COMPANY")) { typesBox.lockAll(); typesBox.alpha = 1f }
    }

    private fun typeChip(c: TypeChip): View {
        val ctx = requireContext()
        var on = c.on
        val label = ctx.text(c.label, 14, UiColors.Title, maxLines = 1) { gravity = Gravity.CENTER }
        val chip = ctx.horizontal {
            gravity = Gravity.CENTER
            padDp(10, 0, if (c.custom != null) 0 else 10, 0)
            addView(label, lp(0, WRAP, 1f))
            if (c.custom != null) addView(ctx.iconButton(R.drawable.ic_tb_x, UiColors.Grey, getString(R.string.ms_type_remove), 14) {
                confirmRemoveType(c.custom)
            }, lp(ctx.dp(32), ctx.dp(32)))
        }
        fun paint() {
            chip.background = ctx.pressable(if (on) UiColors.SoftBlue else UiColors.White, 18, if (on) UiColors.Blue else UiColors.Border)
            label.setTextColor(if (on) UiColors.Blue else UiColors.Title)
        }
        paint()
        chip.onClick {
            on = !on
            paint()
            vm.edit {
                when {
                    c.kind != null -> it.copy(productKinds = if (on) it.productKinds + c.kind else it.productKinds - c.kind)
                    else -> it.copy(selectedCustom = if (on) it.selectedCustom + c.custom!! else it.selectedCustom - c.custom!!)
                }
            }
            hideError()
        }
        return chip
    }

    /** "+ Add type": blue outline, opens the add modal. */
    private fun addTypeChip(): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER
            background = ctx.pressable(UiColors.White, 18, UiColors.Blue)
            contentDescription = getString(R.string.ms_type_add)
            onClick { showAddType() }
            addView(ctx.icon(R.drawable.ic_tb_plus, UiColors.Blue, 16), lp(ctx.dp(16), ctx.dp(16)))
            addView(ctx.text(getString(R.string.ms_type_add), 14, UiColors.Blue, bold = true, maxLines = 1),
                lp(WRAP, WRAP).apply { leftMargin = ctx.dp(4) })
        }
    }

    /** Modal: type name (up to [MAX_TYPE_LENGTH] characters, not already in the list); Add selects the new type. */
    private fun showAddType() {
        val ctx = requireContext()
        val d = vm.draft.value ?: return
        if (d.customTypes.size >= MAX_CUSTOM_TYPES) {
            Toast.makeText(ctx, getString(R.string.ms_type_max, MAX_CUSTOM_TYPES), Toast.LENGTH_SHORT).show()
            return
        }
        val err = ctx.text("", 13, UiColors.Price) { visibility = View.GONE; padDp(0, 6, 0, 0) }
        val name = ctx.plainField(getString(R.string.ms_type_name_hint), 15) { err.visibility = View.GONE }.apply {
            filters = arrayOf(InputFilter.LengthFilter(MAX_TYPE_LENGTH))
        }
        val (footer, _) = ctx.footerButtons(getString(R.string.cancel), getString(R.string.ms_type_add_ok), onCancel = {
            view?.hideKeyboard()
            closeModals()
        }, onOk = {
            val n = name.text.toString().trim()
            val current = vm.draft.value ?: return@footerButtons
            val taken = ProductKind.entries.map { getString(it.label()) } + current.customTypes
            val msg = when {
                n.isEmpty() -> R.string.ms_type_empty
                taken.any { it.equals(n, ignoreCase = true) } -> R.string.ms_type_taken
                else -> null
            }
            if (msg != null) {
                err.text = getString(msg)
                err.visibility = View.VISIBLE
                return@footerButtons
            }
            vm.edit { it.copy(customTypes = it.customTypes + n, selectedCustom = it.selectedCustom + n) }
            view?.hideKeyboard()
            closeModals()
            renderTypes()
            hideError()
        })
        showModal(ctx.vScroll(ctx.vertical {
            addView(ctx.text(getString(R.string.ms_type_add_title), 18, UiColors.Title, bold = true) { padDp(16, 14, 16, 10) })
            addView(ctx.divider())
            addView(ctx.vertical {
                padDp(16, 12, 16, 4)
                addView(ctx.inputBox(name, 44), lp(MATCH, WRAP))
                addView(err)
            })
            addView(footer)
        })) { view?.hideKeyboard() }
        name.requestFocus()
    }

    private fun confirmRemoveType(type: String) {
        val ctx = requireContext()
        track(ctx.confirmPopup(
            icon = R.drawable.ic_tb_x,
            message = getString(R.string.ms_type_remove_confirm, type),
            confirmLabel = getString(R.string.ms_type_remove),
            cancelLabel = getString(R.string.cancel),
            onConfirm = {
                vm.edit { it.copy(customTypes = it.customTypes - type, selectedCustom = it.selectedCustom - type) }
                renderTypes()
                hideError()
            },
        ))
    }

    /** One check box per label; the whole row toggles it. */
    private fun checkList(labels: List<String>, checked: List<Boolean>, onToggle: (Int, Boolean) -> Unit): View {
        val ctx = requireContext()
        return ctx.vertical {
            labels.forEachIndexed { i, label ->
                val box = AppCompatCheckBox(ctx).apply { isChecked = checked[i]; isClickable = false; isFocusable = false }
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = ctx.dp(44)
                    background = selectable(ctx)
                    onClick { box.isChecked = !box.isChecked; onToggle(i, box.isChecked); hideError() }
                    addView(box)
                    addView(ctx.text(label, 15, UiColors.Title), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(4) })
                })
            }
        }
    }

    private fun switchRow(@StringRes title: Int, @StringRes hint: Int, on: Boolean, onChange: (Boolean) -> Unit): View {
        val ctx = requireContext()
        val sw = SwitchCompat(ctx).apply { isChecked = on; isClickable = false; isFocusable = false }
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ctx.dp(56)
            padDp(16, 12)
            background = selectable(ctx)
            onClick { sw.isChecked = !sw.isChecked; onChange(sw.isChecked) }
            addView(ctx.vertical {
                addView(ctx.text(getString(title), 15, UiColors.Title, bold = true))
                addView(ctx.text(getString(hint), 12, UiColors.Grey), lp().apply { topMargin = ctx.dp(2) })
            }, lp(0, WRAP, 1f))
            addView(sw, lp(WRAP, WRAP).apply { leftMargin = ctx.dp(8) })
        }
    }

    /** Contact numbers: + inside the first box adds a box (up to [MAX_PHONES]); × removes an added one. */
    private inner class PhoneList(initial: List<String>) {
        private val ctx = requireContext()
        private val fields = mutableListOf<EditText>()
        val view: LinearLayout = ctx.vertical()
        /** False while the saved numbers are being filled in, so that does not count as a change. */
        private var ready = false

        init {
            initial.ifEmpty { listOf("") }.forEach { add(it) }
            ready = true
        }

        fun values(): List<String> = fields.map { it.text.toString().trim() }

        private fun sync() = if (!ready) Unit else vm.edit { it.copy(contactNumbers = values().filter { v -> v.isNotEmpty() }) }

        private fun add(value: String) {
            val first = fields.isEmpty()
            val f = ctx.plainField(getString(R.string.mg_emp_phone_hint), 15, InputType.TYPE_CLASS_PHONE) { sync(); hideError() }.apply {
                filters = arrayOf(InputFilter.LengthFilter(11))
                setText(value)
            }.mobileInput()
            fields += f
            val row = ctx.inputBox(f, 44) { gravity = Gravity.CENTER_VERTICAL; padDp(12, 0, 2, 0) }
            row.addView(if (first) ctx.iconButton(R.drawable.ic_tb_plus, UiColors.Blue, getString(R.string.mg_emp_phone_add), 20) {
                if (fields.size >= MAX_PHONES) {
                    Toast.makeText(ctx, getString(R.string.mg_emp_phone_max, MAX_PHONES), Toast.LENGTH_SHORT).show()
                } else { add(""); fields.last().requestFocus() }
            } else ctx.iconButton(R.drawable.ic_tb_x, UiColors.Grey, getString(R.string.mg_emp_phone_remove), 18) {
                fields -= f
                view.removeView(row)
                sync()
            }, lp(ctx.dp(40), ctx.dp(40)))
            view.addView(row, lp().apply { if (!first) topMargin = ctx.dp(8) })
        }
    }

    /** Save is black when there is something to save, grey otherwise (and while saving). */
    private fun syncSave() {
        if (!::saveButton.isInitialized) return
        val on = vm.changed && !vm.saving.value
        saveButton.background = requireContext().pressable(if (on) UiColors.Title else UiColors.Border, 8)
        saveButton.isEnabled = on
        saveButton.text = getString(if (vm.saving.value) R.string.ms_saving else R.string.ms_save)
    }

    private fun showError(@StringRes msg: Int) {
        error.text = getString(msg)
        error.visibility = View.VISIBLE
    }

    private fun hideError() {
        if (::error.isInitialized) error.visibility = View.GONE
        syncSave()
    }

    private fun save() {
        val d = vm.draft.value ?: return
        val numbers = phones?.values().orEmpty()
        when {
            d.productKinds.isEmpty() && d.selectedCustom.isEmpty() -> return showError(R.string.ms_err_product_types)
            numbers.none { it.isNotEmpty() } -> return showError(R.string.ms_err_contact_empty)
            numbers.any { it.isNotEmpty() && !Validation.MOBILE.matches(it) } -> return showError(R.string.mg_emp_phone_format)
            d.payMethods.isEmpty() -> return showError(R.string.ms_err_pay_method)
            (d.maxInventoryValue ?: 0) <= 0 -> return showError(R.string.ms_err_max_inventory)
        }
        view?.hideKeyboard()
        vm.save { r ->
            if (view != null) {
                requireContext().toastResult(r, R.string.ms_saved)
                syncSave()
            }
        }
    }

    private fun confirmDiscard() {
        val ctx = requireContext()
        track(ctx.confirmPopup(
            icon = R.drawable.ic_tb_adjustments,
            message = getString(R.string.ms_discard),
            confirmLabel = getString(R.string.ms_discard_ok),
            cancelLabel = getString(R.string.cancel),
            onConfirm = { leaving = true; nav.back() },
        ))
    }

    @StringRes
    private fun CurrencySetting.label(): Int = when (this) {
        CurrencySetting.RMB_ONLY -> R.string.ms_currency_rmb
        CurrencySetting.USD_ONLY -> R.string.ms_currency_usd
        CurrencySetting.RMB_AND_USD -> R.string.ms_currency_both
    }

    @StringRes
    private fun ShopOrderStatus.label(): Int = when (this) {
        ShopOrderStatus.SUBMITTED -> R.string.ms_status_submitted
        ShopOrderStatus.ACCEPTED -> R.string.ms_status_accepted
        ShopOrderStatus.AWAITING_PACKAGING -> R.string.ms_status_packaging
        ShopOrderStatus.DELIVERING -> R.string.ms_status_delivering
        ShopOrderStatus.COMPLETED -> R.string.ms_status_completed
        ShopOrderStatus.CANCELED -> R.string.ms_status_canceled
    }

    @StringRes
    private fun ShopPayMethod.label(): Int = when (this) {
        ShopPayMethod.PAYPAL -> R.string.ms_pay_paypal
        ShopPayMethod.PAYONEER -> R.string.ms_pay_payoneer
        ShopPayMethod.WECHAT -> R.string.pay_wechat
        ShopPayMethod.ALIPAY -> R.string.pay_alipay
        ShopPayMethod.BANK_CARD -> R.string.pay_card
        ShopPayMethod.CASH_ON_DELIVERY -> R.string.pay_cod
    }

    private companion object {
        const val MAX_PHONES = 5
        const val PER_ROW = 2
        const val MAX_CUSTOM_TYPES = 10
        const val MAX_TYPE_LENGTH = 20
    }
}

@HiltViewModel
class ManagementInfoViewModel @Inject constructor(
    private val repo: ManagementInfoRepository,
) : ViewModel() {
    private var saved: ManagementInfo? = null
    private val _draft = MutableStateFlow<ManagementInfo?>(null)
    /** The settings as edited on the page; null until loaded. */
    val draft: StateFlow<ManagementInfo?> = _draft.asStateFlow()
    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving.asStateFlow()

    /** Whether the page differs from what is saved. */
    val changed: Boolean get() = _draft.value != null && _draft.value != saved

    private val _sync = MutableStateFlow(SyncStatus(loading = true))
    val sync: StateFlow<SyncStatus> = _sync.asStateFlow()

    init { load() }

    /** Loads the saved settings (the server's, or the saved copy offline); an edited page is kept. */
    fun load() {
        viewModelScope.launch {
            _sync.value = _sync.value.copy(loading = true)
            val l = repo.get()
            val info = l.data
            if (info != null && (saved == null || !changed)) {
                saved = info
                _draft.value = info
            }
            _sync.value = SyncStatus(false, if (l.fromCache) l.savedAt else null, l.failure, saved != null)
        }
    }

    fun edit(change: (ManagementInfo) -> ManagementInfo) {
        _draft.value = _draft.value?.let(change)
    }

    fun save(done: (ApiResult<*>) -> Unit) {
        val d = _draft.value ?: return
        if (_saving.value) return
        viewModelScope.launch {
            _saving.value = true
            val r = repo.save(d)
            if (r is ApiResult.Success) {
                saved = r.data
                _draft.value = r.data
            }
            _saving.value = false
            done(r)
        }
    }
}
