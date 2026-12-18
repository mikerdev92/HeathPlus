package com.healthplus.app.ui.products

import android.app.DatePickerDialog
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
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.viewModels
import com.healthplus.app.R
import com.healthplus.app.domain.Currency
import android.app.Dialog
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.common.confirmPopup
import com.healthplus.app.ui.kit.productPhoto
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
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
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.setError
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.PageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteHeader
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.core.ApiResult
import com.healthplus.app.ui.kit.loadFailedBox
import com.healthplus.app.ui.messageRes
import com.healthplus.app.ui.kit.ShimmerKind
import com.healthplus.app.ui.kit.shimmer
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import dagger.hilt.android.AndroidEntryPoint
import java.util.Calendar

/**
 * Product Edit (tap a listing on Approved listings). No navigation bar.
 * Header: back, "Product Edit", Preview icon at the right.
 * Sections: 1. currency (USD / RMB), price number, price approval number and date; 2. product number, inventory ID,
 * price, inventory (empty → 1); 3. additional product info; 4. recommend switch, no-duplication switch, collateral
 * date, minimum purchase and search words. Cancel / Save at the bottom.
 */
@AndroidEntryPoint
class ProductEditFragment : PageFragment() {
    private val vm: ProductEditViewModel by viewModels()
    override val withDrawer get() = false
    override val showBottomArea get() = false

    private lateinit var save: TextView
    /** Set once saved or discarded: Back then leaves without asking. */
    private var leaving = false
    private val currencyViews = mutableListOf<Pair<Currency, TextView>>()
    private lateinit var pricePrefix: TextView
    private var priceBox: LinearLayout? = null
    private var priceError: TextView? = null
    private var inventoryBox: LinearLayout? = null
    private var inventoryNote: TextView? = null
    private lateinit var minBuyBox: LinearLayout
    private lateinit var minBuyError: TextView
    private lateinit var skuHost: LinearLayout
    private lateinit var galleryHost: LinearLayout
    private var skuSig = ""
    private var picSig = ""

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        val back = { requireActivity().onBackPressedDispatcher.onBackPressed() }
        // Preview has its own permission (an owner always has it).
        frame.setHeader(ctx.whiteHeader(getString(R.string.product_edit_title), onMenu = {}, onBack = back, actions = listOfNotNull(
            if (com.healthplus.app.data.store.RoleAccess.previewProducts)
                ctx.iconButton(R.drawable.ic_tb_eye, UiColors.Title, getString(R.string.preview)) { showPreview() } else null)).view)
        formBuilt = false
        // The form is built once the listing's details have loaded; a spinner or the failure (with Retry) until then.
        collect(vm.load) { r ->
            when (r) {
                null -> frame.setBody(ctx.shimmer(ShimmerKind.FORM))
                is ApiResult.Failure -> frame.setBody(ctx.frame {
                    addView(ctx.loadFailedBox(getString(r.messageRes())) { vm.reload() }, flp(MATCH, WRAP, Gravity.CENTER))
                })
                is ApiResult.Success -> {
                    val first = !formBuilt
                    formBuilt = true
                    buildForm(frame)
                    if (first) {
                        onBack({ vm.changed && !leaving }) { confirmDiscard() }
                        collect(vm.draft) { render(it) }
                    }
                }
            }
        }
    }

    private var formBuilt = false

    private fun buildForm(frame: PageFrame) {
        val ctx = requireContext()
        val back = { requireActivity().onBackPressedDispatcher.onBackPressed() }
        val listing = vm.listing
        val d = vm.draft.value
        val page = ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            padDp(12)
            // 1. Price approval.
            addView(card(R.string.edit_section_price) {
                addView(row(R.string.currency_type, currencySelector()))
                addView(row(R.string.price_number, textField(d.priceNumber, getString(R.string.price_number_hint), maxLength = 40) {
                    vm.update { copy(priceNumber = it) }
                }))
                addView(row(R.string.price_approval_number, textField(d.priceApprovalNumber, getString(R.string.price_approval_number_hint),
                    maxLength = 40) { vm.update { copy(priceApprovalNumber = it) } }))
                addView(row(R.string.price_approval_date, dateField(d.priceApprovalDate) { vm.update { copy(priceApprovalDate = it) } }))
            })
            // 2. Product: one block per option (price, inventory, inventory ID, picture).
            addView(card(R.string.edit_section_product) {
                addView(row(R.string.edit_product_number, readOnly(listing?.product?.number ?: "—")))
                galleryHost = ctx.vertical()
                addView(galleryHost)
                skuHost = ctx.vertical()
                addView(skuHost)
                rebuildGallery(d)
                rebuildSkus(d)
                addView(ctx.text(getString(R.string.edit_add_similar), 15, UiColors.Blue, bold = true) {
                    gravity = Gravity.CENTER
                    padDp(0, 12)
                    onClick { vm.addSku() }
                })
            })
            // 3. Additional info.
            addView(card(R.string.edit_section_info) {
                val counter = ctx.text("", 11, UiColors.Grey) { gravity = Gravity.END }
                val info = ctx.plainField(getString(R.string.additional_info_hint), 15,
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
                    singleLine = false) {
                    vm.update { copy(additionalInfo = it) }
                    counter.text = "${it.length}/$INFO_MAX"
                }.limit(INFO_MAX)
                info.minLines = 4
                info.setText(d.additionalInfo)
                counter.text = "${d.additionalInfo.length}/$INFO_MAX"
                addView(ctx.inputBox(info, 104) { padDp(10, 10) })
                addView(counter, lp().apply { topMargin = ctx.dp(4) })
            })
            // 4. Sales settings.
            addView(card(R.string.edit_section_sales) {
                // Featured has its own permission: without it the switch shows the setting but cannot change it.
                addView(switchRow(R.string.recommend_product, R.string.recommend_product_hint, d.recommended,
                    enabled = com.healthplus.app.data.store.RoleAccess.featureProducts) { on ->
                    vm.update { copy(recommended = on) }
                })
                addView(ctx.divider(verticalMarginDp = 4))
                addView(switchRow(R.string.no_duplication, R.string.no_duplication_hint, d.noDuplication) { on ->
                    vm.update { copy(noDuplication = on) }
                })
                addView(ctx.divider(verticalMarginDp = 4))
                addView(row(R.string.collateral_date, dateField(d.collateralDate) { vm.update { copy(collateralDate = it) } }))
                val minBuy = ctx.plainField("1", 15, InputType.TYPE_CLASS_NUMBER) { vm.update { copy(minBuyCount = it) } }.limit(5)
                minBuy.setText(d.minBuyCount)
                minBuyBox = ctx.inputBox(minBuy, 44) { gravity = Gravity.CENTER_VERTICAL }
                minBuyError = errorText(R.string.min_buy_invalid)
                addView(row(R.string.min_buy_count, ctx.vertical { addView(minBuyBox); addView(minBuyError) }))
                addView(row(R.string.search_query, textField(d.searchQuery, getString(R.string.search_query_hint), maxLength = 100) {
                    vm.update { copy(searchQuery = it) }
                }))
            })
        }
        val (footer, ok) = ctx.footerButtons(getString(R.string.cancel), getString(R.string.save), onCancel = back, onOk = ::onSave)
        save = ok
        frame.setBody(ctx.vertical {
            addView(ctx.vScroll(page).apply { setBackgroundColor(UiColors.PageGrey) }, lp(MATCH, 0, 1f))
            // Page footer: room on every side so the buttons don't touch the screen edges; no strip behind them,
            // they sit on the page's own background.
            addView(footer.apply { setBackgroundColor(UiColors.PageGrey); padDp(16, 12, 16, 16) })
        })

    }

    private fun render(d: ProductEditDraft) {
        currencyViews.forEach { (c, v) ->
            val on = c == d.currency
            v.setTextColor(if (on) UiColors.OnColor else UiColors.Title)
            v.background = requireContext().pressable(if (on) UiColors.Blue else UiColors.White, 6, if (on) UiColors.Blue else UiColors.Border)
        }
        if (::pricePrefix.isInitialized) pricePrefix.text = d.currency.symbol
        val first = d.skus.firstOrNull()
        val priceBad = first != null && first.price.isNotBlank() && first.priceValue == null
        priceBox?.setErrorKeepLayout(priceBad || (first?.price.isNullOrBlank() && vm.changed))
        priceError?.visibility = if (priceBad) View.VISIBLE else View.GONE
        inventoryBox?.setErrorKeepLayout(!d.inventoryValid)
        inventoryNote?.setTextColor(if (d.inventoryValid) UiColors.Grey else PriceColor)
        val minBad = !d.minBuyValid
        minBuyBox.setErrorKeepLayout(minBad)
        minBuyError.visibility = if (minBad) View.VISIBLE else View.GONE
        val sig = d.skus.joinToString { it.imageKey.orEmpty() } + "|n=${d.skus.size}"
        if (::skuHost.isInitialized && sig != skuSig) rebuildSkus(d)
        val pics = d.pictures.joinToString { it.key }
        if (::galleryHost.isInitialized && pics != picSig) rebuildGallery(d)
        save.isEnabled = d.valid
    }

    private fun rebuildSkus(d: ProductEditDraft) {
        val ctx = requireContext()
        val listing = vm.listing
        skuSig = d.skus.joinToString { it.imageKey.orEmpty() } + "|n=${d.skus.size}"
        skuHost.removeAllViews()
        val skus = d.skus.ifEmpty {
            listOf(ProductEditSku(listing?.product?.id ?: 0L, "", listing?.inventoryId.orEmpty(), d.price, d.inventory))
        }
        val multi = skus.size > 1
        skus.forEachIndexed { i, sku ->
            if (i > 0) skuHost.addView(ctx.divider(verticalMarginDp = 8))
            if (multi) {
                skuHost.addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ctx.text(getString(R.string.edit_option_spec), 14, UiColors.Grey), lp(0, WRAP, 1f))
                    if (sku.id <= 0L && skus.size > 1) addView(ctx.text(getString(R.string.edit_remove_option), 13, PriceColor, bold = true) {
                        onClick { vm.removeSku(i) }
                    })
                })
                skuHost.addView(row(R.string.edit_option_spec, run {
                    val field = ctx.plainField(getString(R.string.edit_option_hint), 15, InputType.TYPE_CLASS_TEXT) {
                        vm.updateSku(i) { copy(spec = it) }
                    }.limit(40)
                    field.setText(sku.spec)
                    ctx.inputBox(field, 44) { gravity = Gravity.CENTER_VERTICAL }
                }))
                skuHost.addView(pictureRow(sku.imageUrl, i))
            }
            skuHost.addView(row(R.string.listing_inventory_id, readOnly(sku.inventoryId.ifBlank { "—" })))
            val prefix = ctx.text(d.currency.symbol, 15) { padDp(0, 0, 4, 0) }
            if (i == 0) pricePrefix = prefix
            val price = ctx.plainField("0.00", 15, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL) {
                vm.updateSku(i) { copy(price = it) }
            }.limit(10)
            price.setText(sku.price)
            val pBox = ctx.inputBox(price, 44) { gravity = Gravity.CENTER_VERTICAL; addView(prefix) }
            val pErr = errorText(R.string.dup_price_invalid)
            if (i == 0) { priceBox = pBox; priceError = pErr }
            skuHost.addView(row(R.string.listing_price, ctx.vertical { addView(pBox); addView(pErr) }))
            val inventory = ctx.plainField(getString(R.string.inventory_auto_placeholder), 15, InputType.TYPE_CLASS_NUMBER) {
                vm.updateSku(i) { copy(inventory = it) }
            }.limit(7)
            inventory.setText(sku.inventory)
            val iBox = ctx.inputBox(inventory, 44) { gravity = Gravity.CENTER_VERTICAL }
            val iNote = ctx.text(getString(R.string.inventory_auto_note), 12, UiColors.Grey) { padDp(0, 4, 0, 0) }
            if (i == 0) { inventoryBox = iBox; inventoryNote = iNote }
            skuHost.addView(row(R.string.listing_inventory, ctx.vertical { addView(iBox); addView(iNote) }))
        }
    }

    private fun onSave() {
        view?.hideKeyboard()
        val started = vm.save { f ->
            if (view == null) return@save
            save.isEnabled = true
            if (f != null) { Toast.makeText(requireContext(), f.messageRes(), Toast.LENGTH_LONG).show(); return@save }
            Toast.makeText(requireContext(), R.string.product_saved, Toast.LENGTH_SHORT).show()
            leave()
        }
        if (started) save.isEnabled = false
    }

    private fun confirmDiscard() {
        track(requireContext().confirmPopup(
            icon = R.drawable.ic_tb_alert_circle,
            message = getString(R.string.discard_changes),
            confirmLabel = getString(R.string.discard),
            cancelLabel = getString(R.string.keep_editing),
            onConfirm = { leave() },
        ))
    }

    private fun leave() {
        leaving = true
        nav.back()
    }

    private fun rebuildGallery(d: ProductEditDraft) {
        val ctx = requireContext()
        picSig = d.pictures.joinToString { it.key }
        galleryHost.removeAllViews()
        galleryHost.addView(ctx.productGalleryStrip(d.pictures, onAdd = { pickGallery() }, onRemove = { vm.removePicture(it) }))
    }

    private fun pickGallery() {
        val ctx = requireContext()
        val list = vm.approvedImages()
        if (list.isEmpty()) {
            Toast.makeText(ctx, R.string.img_no_approved, Toast.LENGTH_LONG).show()
            return
        }
        lateinit var sheet: Dialog
        sheet = track(ctx.bottomSheet(ctx.picturePickContent(
            files = list,
            selected = vm.draft.value.pictures.map { it.key },
            max = MAX_PRODUCT_IMAGES,
            onDone = { chosen -> vm.setPictures(chosen); sheet.dismiss() },
            onTooMany = { Toast.makeText(ctx, R.string.error_too_many_images, Toast.LENGTH_SHORT).show() },
        )))
    }

    private fun pictureRow(imageUrl: String?, index: Int): View {
        val ctx = requireContext()
        val has = !imageUrl.isNullOrBlank()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(0, 8)
            addView(
                if (has) ctx.productPhoto(imageUrl, 10, 2).apply { background = ctx.roundedDp(UiColors.White, 10, UiColors.Border) }
                else ctx.productImage(vm.listing!!.product.copy(imageUrl = null), 72),
                lp(ctx.dp(72), ctx.dp(72)),
            )
            addView(ctx.vertical {
                addView(ctx.text(getString(R.string.edit_picture), 12, UiColors.Grey))
                addView(ctx.text(getString(if (has) R.string.edit_change_picture else R.string.edit_select_picture), 15, UiColors.Blue, bold = true) {
                    padDp(0, 6)
                    onClick { pickApprovedImage(index) }
                })
            }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(12) })
        }
    }

    private fun pickApprovedImage(index: Int) {
        val ctx = requireContext()
        val list = vm.approvedImages()
        if (list.isEmpty()) {
            Toast.makeText(ctx, R.string.img_no_approved, Toast.LENGTH_LONG).show()
            return
        }
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            addView(ctx.text(getString(R.string.img_picture), 17, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            list.forEach { f ->
                addView(ctx.divider())
                addView(ctx.horizontal {
                    padDp(16, 10)
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectable(ctx)
                    onClick {
                        vm.setSkuImage(index, f)
                        sheet.dismiss()
                    }
                    addView(ctx.productPhoto(f.url, 8, 2), lp(ctx.dp(40), ctx.dp(40)).apply { rightMargin = ctx.dp(10) })
                    addView(ctx.text(f.name, 14, UiColors.Title, maxLines = 2), lp(0, WRAP, 1f))
                })
            }
        }
        sheet = track(ctx.bottomSheet(content))
    }

    /** White rounded card with a bold title. */
    private fun card(@StringRes title: Int, block: LinearLayout.() -> Unit): View {
        val ctx = requireContext()
        return ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 16)
            padDp(16, 14, 16, 8)
            addView(ctx.text(getString(title), 16, UiColors.Title, bold = true), lp().apply { bottomMargin = ctx.dp(6) })
            block()
            layoutParams = lp().apply { bottomMargin = ctx.dp(12) }
        }
    }

    /** Label at the left (fixed width), field at the right. */
    private fun row(@StringRes label: Int, field: View): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.TOP
            padDp(0, 6)
            addView(ctx.text(getString(label), 14, UiColors.Grey) { minHeight = ctx.dp(44); gravity = Gravity.CENTER_VERTICAL },
                lp(ctx.dp(112), WRAP))
            addView(field, lp(0, WRAP, 1f))
        }
    }

    private fun readOnly(value: String): View = requireContext().text(value, 15, UiColors.Title, bold = true, maxLines = 1) {
        minHeight = dp(44)
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun textField(value: String, hint: String, maxLength: Int, onChange: (String) -> Unit): View {
        val ctx = requireContext()
        val f = ctx.plainField(hint, 15, InputType.TYPE_CLASS_TEXT, onChange = onChange).limit(maxLength)
        f.setText(value)
        return ctx.inputBox(f, 44) { gravity = Gravity.CENTER_VERTICAL }
    }

    private fun errorText(@StringRes text: Int) = requireContext().text(getString(text), 12, PriceColor) {
        padDp(0, 4, 0, 0)
        visibility = View.GONE
    }

    /** USD / RMB as two equal buttons; the chosen one is blue. */
    private fun currencySelector(): View {
        val ctx = requireContext()
        currencyViews.clear()
        return ctx.horizontal {
            listOf(Currency.USD to R.string.currency_usd, Currency.RMB to R.string.currency_rmb).forEachIndexed { i, (c, label) ->
                val v = ctx.text(getString(label), 14, UiColors.Title, maxLines = 1) {
                    gravity = Gravity.CENTER
                    onClick { vm.update { copy(currency = c) } }
                }
                currencyViews += c to v
                addView(v, lp(0, ctx.dp(40), 1f).apply { if (i > 0) leftMargin = ctx.dp(8); topMargin = ctx.dp(2); bottomMargin = ctx.dp(2) })
            }
        }
    }

    /** Date box: the date (or "Select date") with a calendar icon; an X clears it. Opens a date picker. */
    private fun dateField(value: String, onChange: (String) -> Unit): View {
        val ctx = requireContext()
        var current = value
        val label = ctx.text("", 15, UiColors.Title, maxLines = 1)
        lateinit var clear: View
        fun show() {
            label.text = current.ifEmpty { getString(R.string.select_date) }
            label.setTextColor(if (current.isEmpty()) UiColors.Placeholder else UiColors.Title)
            clear.visibility = if (current.isEmpty()) View.GONE else View.VISIBLE
        }
        clear = ctx.iconButton(R.drawable.ic_tb_x, UiColors.Grey, getString(R.string.clear_date), sizeDp = 16) {
            current = ""
            onChange(current)
            show()
        }.apply { layoutParams = lp(ctx.dp(32), ctx.dp(32)) }
        val box = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ctx.dp(44)
            padDp(10, 0, 4, 0)
            background = ctx.pressable(UiColors.White, 12, UiColors.Border)
            addView(ctx.icon(R.drawable.ic_tb_calendar, UiColors.Grey, 18), lp(ctx.dp(18), ctx.dp(18)).apply { rightMargin = ctx.dp(8) })
            addView(label, lp(0, WRAP, 1f))
            addView(clear)
            onClick {
                val c = Calendar.getInstance()
                current.split("-").takeIf { it.size == 3 }?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 3 }?.let { (y, m, d) ->
                    c.set(y, m - 1, d)
                }
                track(DatePickerDialog(ctx, { _, y, m, d ->
                    current = isoDate(y, m, d)
                    onChange(current)
                    show()
                }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).apply { show() })
            }
        }
        show()
        return box
    }

    /** Title with a short explanation below at the left, a switch at the right; the whole row toggles. */
    private fun switchRow(@StringRes title: Int, @StringRes hint: Int, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit): View {
        val ctx = requireContext()
        val sw = SwitchCompat(ctx).apply {
            isChecked = checked
            isEnabled = enabled
            setOnCheckedChangeListener { _, on -> onChange(on) }
        }
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(0, 8)
            if (enabled) onClick { sw.toggle() } else alpha = 0.6f
            addView(ctx.vertical {
                addView(ctx.text(getString(title), 15, UiColors.Title))
                addView(ctx.text(getString(hint), 12, UiColors.Grey), lp().apply { topMargin = ctx.dp(2) })
            }, lp(0, WRAP, 1f))
            addView(sw)
        }
    }

    /** How buyers will see the listing with the current (unsaved) values. */
    private fun showPreview() {
        val ctx = requireContext()
        val l = vm.listing ?: return
        val d = vm.draft.value
        val price = d.priceValue?.let { d.currency.symbol + String.format(java.util.Locale.US, "%.2f", it) } ?: getString(R.string.no_price)
        val content = ctx.vertical {
            addView(ctx.horizontal {
                padDp(16, 4, 4, 0)
                addView(ctx.text(getString(R.string.preview), 18, UiColors.Title, bold = true), lp(0, WRAP, 1f))
                addView(ctx.iconButton(R.drawable.ic_tb_x, UiColors.Title, getString(R.string.close)) { closeModals() })
            })
            addView(ctx.divider())
            addView(ctx.vScroll(ctx.vertical {
                padDp(16)
                addView(ctx.horizontal {
                    gravity = Gravity.TOP
                    addView(ctx.productImage(l.product, 96), lp(ctx.dp(96), ctx.dp(96)))
                    addView(ctx.vertical {
                        if (d.recommended) addView(ctx.text(getString(R.string.recommended_badge), 11, UiColors.OnColor, bold = true) {
                            background = ctx.roundedDp(PriceColor, 4)
                            padDp(6, 2)
                        }, lp(WRAP, WRAP).apply { bottomMargin = ctx.dp(4) })
                        addView(ctx.text(l.product.name, 16, UiColors.Title, bold = true, maxLines = 2))
                        addView(ctx.text(price, 18, PriceColor, bold = true), lp().apply { topMargin = ctx.dp(6) })
                        val min = d.minBuyCount.trim().toIntOrNull() ?: 1
                        if (min > 1) addView(ctx.text(getString(R.string.min_buy_n, min), 12, UiColors.Grey), lp().apply { topMargin = ctx.dp(2) })
                    }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(12) })
                })
                addView(ctx.text(l.product.description, 14, UiColors.Title) { setLineSpacing(0f, 1.2f) }, lp().apply { topMargin = ctx.dp(12) })
                if (d.additionalInfo.isNotBlank()) {
                    addView(ctx.divider(verticalMarginDp = 12))
                    addView(ctx.text(d.additionalInfo.trim(), 14, UiColors.Title) { setLineSpacing(0f, 1.2f) })
                }
            }), lp(MATCH, 0, 1f))
        }
        showModal(content) {}
    }

    companion object {
        private const val INFO_MAX = 500
    }
}

private fun EditText.limit(max: Int): EditText = apply { filters = arrayOf(InputFilter.LengthFilter(max)) }

/** Red / normal border; keeps the box's padding (replacing a background can reset it on old Android versions). */
private fun LinearLayout.setErrorKeepLayout(error: Boolean) {
    val l = paddingLeft; val t = paddingTop; val r = paddingRight; val b = paddingBottom
    setError(error)
    setPadding(l, t, r, b)
}
