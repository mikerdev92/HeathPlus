package com.healthplus.app.ui.products

import com.healthplus.app.core.ApiResult
import com.healthplus.app.ui.kit.toastResult
import com.healthplus.app.ui.kit.syncStatusView
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.core.os.ConfigurationCompat
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.Region
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.hideKeyboard
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.setError
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.annotation.StringRes
import androidx.fragment.app.viewModels
import com.healthplus.app.R
import com.healthplus.app.domain.PhotoRequest
import com.healthplus.app.domain.PhotoStatus
import com.healthplus.app.ui.common.confirmPopup
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.chip
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.hScroll
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.MainTab
import com.healthplus.app.ui.main.PageFrame
import dagger.hilt.android.AndroidEntryPoint
import com.healthplus.app.ui.kit.tone

/**
 * Photography (Products sheet → Photography): requests to have products photographed.
 * Header: sidebar button and "Photography". Below: status tabs (All, Submitted, Accepted, Progressing) with counts,
 * then the requests (number and status, requesting date, expected date, contact number, product type; submitted
 * ones can be edited or cancelled). The "+" opens the Request for a Shoot modal. A round blue "+" at the bottom right opens a new request.
 */
@AndroidEntryPoint
class PhotographyFragment : MainPageFragment() {
    private val vm: PhotographyViewModel by viewModels()
    override val selectedTab get() = MainTab.PRODUCTS
    override val selectedItem get() = DrawerItem.PRODUCTS

    private lateinit var tabs: LinearLayout
    private lateinit var lazy: LazyList
    private var lastStatus: String? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(R.string.products_photography)).view)
        tabs = ctx.vertical()
        // Bottom room so the last request can scroll clear of the "+" button.
        lazy = LazyList(ctx).apply { view.padDp(16, 0, 16, 72) }
        frame.hideNavWhileScrolling(lazy.view)
        frame.setBody(ctx.vertical {
            addView(syncStatusView(vm.sync) { vm.retry() })
            addView(tabs)
            addView(ctx.frame {
                addView(lazy.view, flp())
                if (com.healthplus.app.data.store.RoleAccess.editProducts) addView(createButton(), flp(dp(52), dp(52), Gravity.BOTTOM or Gravity.END) {
                    rightMargin = dp(16); bottomMargin = dp(16)
                })
            }, lp(MATCH, 0, 1f))
        })
        collect(vm.requests) { render() }
        // Reopen the shoot request modal after rotation (its values are kept in the view model).
        if (vm.shootOpen) showShootModal()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        lastStatus = null
    }

    private fun render() {
        val ctx = requireContext()
        val (requests, counts) = vm.requests.value
        val status = vm.status.value
        tabs.removeAllViews()
        tabs.addView(statusTabs(status, counts.mapKeys { it.key?.name ?: "" }))
        tabs.addView(ctx.divider())

        // Only the rows on screen are built; more load as the list scrolls (see LazyList).
        val same = status == lastStatus
        lastStatus = status
        if (requests.isEmpty()) {
            lazy.submit(listOf { ctx.text(getString(R.string.photo_empty), 14, UiColors.Grey) { padDp(0, 24) } }, emptyList(), emptyList(), same)
        } else {
            lazy.submit(emptyList(), requests.map { r -> { requestRow(r) } }, emptyList(), same)
        }
    }

    /** All / Submitted / Accepted / Progressing with counts; the selected tab is underlined in blue. */
    private fun statusTabs(selected: String, counts: Map<String, Int>): View {
        val ctx = requireContext()
        val all: List<PhotoStatus?> = listOf(null) + PhotoStatus.entries
        return ctx.hScroll(ctx.horizontal {
            setBackgroundColor(UiColors.White)
            padDp(4, 0)
            all.forEach { st ->
                val key = st?.name ?: ""
                val on = key == selected
                addView(ctx.vertical {
                    gravity = Gravity.CENTER_HORIZONTAL
                    background = selectable(ctx)
                    padDp(12, 0)
                    onClick { vm.setStatus(st) }
                    addView(ctx.text(getString(st.label()) + (counts[key]?.let { " $it" } ?: ""), 13,
                        if (on) UiColors.Blue else UiColors.Title, bold = on, maxLines = 1) { padDp(0, 12) }, lp(WRAP, WRAP))
                    addView(View(ctx).apply { setBackgroundColor(if (on) UiColors.Blue else 0) }, lp(MATCH, dp(2)))
                }, lp(WRAP, WRAP))
            }
        }).apply {
            setBackgroundColor(UiColors.White)
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
        }
    }

    /**
     * One request: the request number at the top left and its status at the top right; below, the requesting date,
     * the expected date, the contact number and the product type. Submitted requests can be cancelled.
     */
    private fun requestRow(r: PhotoRequest): View {
        val ctx = requireContext()
        return ctx.vertical {
            padDp(0, 12)
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                addView(ctx.text(r.number, 15, UiColors.Title, bold = true, maxLines = 1), lp(0, WRAP, 1f))
                addView(statusChip(r.status), lp(WRAP, WRAP))
            }, lp().apply { bottomMargin = dp(4) })
            addView(infoLine(R.string.photo_requesting_date, r.requestedAt))
            addView(infoLine(R.string.photo_expected_date, r.expectedDate ?: getString(R.string.photo_any_day)))
            addView(infoLine(R.string.photo_contact, r.contact))
            addView(infoLine(R.string.draft_kind, getString(r.kind.label())))
            if (r.note.isNotBlank()) addView(infoLine(R.string.photo_note, r.note, maxLines = 2))
            // Submitted (not yet accepted): Edit and Cancel request.
            if (r.status == PhotoStatus.SUBMITTED && com.healthplus.app.data.store.RoleAccess.editProducts) {
                addView(ctx.horizontal {
                    addView(rowButton(getString(R.string.edit), UiColors.Title) { openShoot(r) }, lp(0, dp(30), 1f))
                    addView(rowButton(getString(R.string.photo_cancel_request), PriceColor) { confirmCancel(r) },
                        lp(0, dp(30), 1f).apply { leftMargin = dp(8) })
                }, lp().apply { topMargin = dp(10) })
            }
        }
    }

    private fun confirmCancel(r: PhotoRequest) {
        track(requireContext().confirmPopup(
            icon = R.drawable.ic_tb_camera,
            message = getString(R.string.photo_cancel_confirm),
            detail = r.number,
            confirmLabel = getString(R.string.photo_cancel_request),
            cancelLabel = getString(R.string.photo_keep),
            onConfirm = { vm.cancel(r.id) { res -> context?.toastResult(res) } },
        ))
    }

    private fun statusChip(s: PhotoStatus): View {
        val (fg, bg) = when (s) {
            PhotoStatus.SUBMITTED -> UiColors.Grey to UiColors.PageGrey
            PhotoStatus.ACCEPTED -> UiColors.Blue to UiColors.SoftBlue
            PhotoStatus.PROGRESSING -> tone(0xFFE67700.toInt()) to tone(0xFFFFF4E6.toInt())
        }
        return requireContext().chip(getString(s.label()), fg, bg)
    }

    /** "Label  value" line in the request details. */
    private fun infoLine(@StringRes label: Int, value: String, color: Int = UiColors.Title, maxLines: Int = 1): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.TOP
            addView(ctx.text(getString(label), 13, UiColors.Grey), lp(dp(116), WRAP))
            addView(ctx.text(value, 13, color, maxLines = maxLines), lp(0, WRAP, 1f))
            layoutParams = lp().apply { topMargin = dp(2) }
        }
    }

    /** Round blue button with a white "+"; opens a new photography request. */
    private fun createButton(): View {
        val ctx = requireContext()
        return ctx.frame {
            background = ctx.pressable(UiColors.Blue, 26)
            contentDescription = getString(R.string.photo_create)
            onClick { openShoot(null) }
            addView(ctx.icon(R.drawable.ic_tb_plus, UiColors.OnColor, 24), flp(dp(24), dp(24), Gravity.CENTER))
            if (android.os.Build.VERSION.SDK_INT >= 21) elevation = dp(4).toFloat()
        }
    }

    private fun rowButton(label: String, color: Int, onClick: () -> Unit): View {
        val ctx = requireContext()
        return ctx.frame {
            background = ctx.pressable(UiColors.White, 12, UiColors.Border)
            addView(ctx.text(label, 12, color, maxLines = 1), flp(WRAP, WRAP, Gravity.CENTER))
            onClick(onClick)
        }
    }

    // ---------- Request for a Shoot (new or edit) ----------

    private fun openShoot(r: PhotoRequest?) {
        vm.startShoot(r)
        showShootModal()
    }

    /**
     * Modal: "Request for a Shoot" centred at the top with a notice that busy periods can delay processing; then
     * Product count, Product type (bottom sheet), Quantity, Address (province / city / district bottom sheet),
     * Special building, Way info and Description; a reminder to prepare the shooting environment; Cancel / Submit.
     */
    private fun showShootModal() {
        val ctx = requireContext()
        vm.shootOpen = true
        val editing = vm.editingId != null
        val f = vm.shoot.value
        lateinit var ok: TextView
        val kindValue = selectText()
        val addressValue = selectText()
        lateinit var countBox: LinearLayout
        lateinit var quantityBox: LinearLayout
        val countError = errorText()
        val quantityError = errorText()

        // Filling in the starting values fires the change listeners; nothing to refresh until the form exists.
        var ready = false
        fun refresh() {
            if (!ready) return
            val s = vm.shoot.value
            showSelect(kindValue, s.kind.takeIf { it.isNotEmpty() }?.let { getString(ProductKind.valueOf(it).label()) },
                getString(R.string.shoot_kind_hint))
            showSelect(addressValue, s.address.takeIf { it.size == 3 }?.joinToString(" / ") { regionName(it) },
                getString(R.string.shoot_address_hint))
            val countBad = s.productCount.isNotBlank() && s.productCountValue == null
            val quantityBad = s.quantity.isNotBlank() && s.quantityValue == null
            countBox.markError(countBad); countError.visibility = if (countBad) View.VISIBLE else View.GONE
            quantityBox.markError(quantityBad); quantityError.visibility = if (quantityBad) View.VISIBLE else View.GONE
            ok.isEnabled = s.valid
        }

        val count = numberField(f.productCount, R.string.shoot_product_count_hint) { vm.updateShoot { copy(productCount = it) }; refresh() }
        countBox = ctx.inputBox(count, 44) { gravity = Gravity.CENTER_VERTICAL }
        val quantity = numberField(f.quantity, R.string.shoot_quantity_hint) { vm.updateShoot { copy(quantity = it) }; refresh() }
        quantityBox = ctx.inputBox(quantity, 44) { gravity = Gravity.CENTER_VERTICAL }

        val form = ctx.vertical {
            padDp(16, 4, 16, 16)
            addView(fieldLabel(R.string.shoot_product_count, required = true))
            addView(countBox); addView(countError)
            addView(fieldLabel(R.string.draft_kind, required = true))
            addView(selectBox(kindValue) { showKindSheet { refresh() } })
            addView(fieldLabel(R.string.shoot_quantity, required = true))
            addView(quantityBox); addView(quantityError)
            addView(fieldLabel(R.string.shoot_address, required = true))
            addView(selectBox(addressValue) { showAddressSheet { refresh() } })
            addView(fieldLabel(R.string.shoot_building))
            addView(textField(f.building, R.string.shoot_building_hint, 100) { vm.updateShoot { copy(building = it) } })
            addView(fieldLabel(R.string.shoot_way))
            addView(textField(f.way, R.string.shoot_way_hint, 200, lines = 2) { vm.updateShoot { copy(way = it) } })
            addView(fieldLabel(R.string.shoot_description))
            addView(textField(f.description, R.string.shoot_description_hint, 500, lines = 3) { vm.updateShoot { copy(description = it) } })
            // What the shop has to get ready.
            addView(ctx.horizontal {
                gravity = Gravity.TOP
                background = ctx.roundedDp(UiColors.SoftBlue, 8)
                padDp(10)
                addView(ctx.icon(R.drawable.ic_tb_camera, UiColors.Blue, 16), lp(dp(16), dp(16)).apply { topMargin = dp(1) })
                addView(ctx.text(getString(R.string.shoot_prepare), 12, UiColors.Blue), lp(0, WRAP, 1f).apply { leftMargin = dp(8) })
            }, lp().apply { topMargin = dp(16) })
        }

        val (footer, okButton) = ctx.footerButtons(getString(R.string.cancel), getString(if (editing) R.string.save else R.string.series_submit),
            onCancel = { closeShoot() },
            onOk = {
                view?.hideKeyboard()
                vm.submitShoot { r ->
                    if (view == null) return@submitShoot
                    ctx.toastResult(r, if (editing) R.string.shoot_saved else R.string.photo_request_sent)
                    if (r is ApiResult.Success) {
                        vm.shootOpen = false
                        closeModals()
                    }
                }
            })
        ok = okButton
        val content = ctx.vertical {
            addView(ctx.vertical {
                gravity = Gravity.CENTER_HORIZONTAL
                padDp(16, 16, 16, 12)
                addView(ctx.text(getString(if (editing) R.string.shoot_edit_title else R.string.shoot_title), 18, UiColors.Title, bold = true) {
                    gravity = Gravity.CENTER
                }, lp(WRAP, WRAP))
                // Notice: busy periods can slow processing down.
                addView(ctx.horizontal {
                    gravity = Gravity.TOP
                    background = ctx.roundedDp(tone(0xFFFFF4E6.toInt()), 8)
                    padDp(10, 8)
                    addView(ctx.icon(R.drawable.ic_tb_alert_circle, tone(0xFFE67700.toInt()), 16), lp(dp(16), dp(16)).apply { topMargin = dp(1) })
                    addView(ctx.text(getString(R.string.shoot_notice), 12, tone(0xFFB35C00.toInt())), lp(0, WRAP, 1f).apply { leftMargin = dp(8) })
                }, lp().apply { topMargin = dp(10) })
            })
            addView(ctx.divider())
            addView(ctx.vScroll(form), lp(MATCH, 0, 1f))
            addView(ctx.divider())
            addView(footer)
        }
        ready = true
        refresh()
        showModal(content, dismissOnBackdrop = false) {
            vm.shootOpen = false
        }
    }

    /** Cancel: asks first when something was typed or changed. */
    private fun closeShoot() {
        if (!vm.shootChanged) {
            vm.shootOpen = false
            vm.clearShoot()
            closeModals()
            return
        }
        track(requireContext().confirmPopup(
            icon = R.drawable.ic_tb_alert_circle,
            message = getString(R.string.discard_changes),
            confirmLabel = getString(R.string.discard),
            cancelLabel = getString(R.string.keep_editing),
            onConfirm = {
                vm.shootOpen = false
                vm.clearShoot()
                closeModals()
            },
        ))
    }

    /** Bottom sheet of product types; the chosen one is ticked. */
    private fun showKindSheet(onPicked: () -> Unit) {
        val ctx = requireContext()
        lateinit var sheet: android.app.Dialog
        val current = vm.shoot.value.kind
        val content = ctx.vertical {
            addView(ctx.text(getString(R.string.draft_kind), 16, UiColors.Title, bold = true) { padDp(16, 20, 16, 12) })
            addView(ctx.divider())
            ProductKind.entries.forEachIndexed { i, k ->
                if (i > 0) addView(ctx.divider())
                val on = k.name == current
                addView(ctx.horizontal {
                    padDp(16, 14)
                    background = selectable(ctx)
                    onClick {
                        vm.updateShoot { copy(kind = k.name) }
                        onPicked()
                        sheet.dismiss()
                    }
                    addView(ctx.text(getString(k.label()), 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                })
            }
            addView(View(ctx), lp(MATCH, dp(12)))
        }
        sheet = track(ctx.bottomSheet(content))
    }

    /**
     * Address in three steps in one bottom sheet: Province, then City, then District. The steps at the top show
     * what is picked so far; tapping one goes back to that level. Picking a district sets the address.
     */
    private fun showAddressSheet(onPicked: () -> Unit) {
        val ctx = requireContext()
        lateinit var sheet: android.app.Dialog
        // Picked so far (starts from the current address, so it can be changed one level at a time).
        val path = vm.shoot.value.address.toMutableList()
        var level = if (path.size == 3) 2 else path.size
        val steps = ctx.horizontal { padDp(8, 0) }
        val options = ctx.vertical()
        val levels = listOf(R.string.address_province, R.string.address_city, R.string.address_district)

        fun render() {
            steps.removeAllViews()
            for (l in 0..minOf(path.size, 2)) {
                val on = l == level
                val name = path.getOrNull(l)?.let(::regionName) ?: getString(levels[l])
                steps.addView(ctx.vertical {
                    gravity = Gravity.CENTER_HORIZONTAL
                    background = selectable(ctx)
                    padDp(10, 0)
                    onClick { level = l; render() }
                    addView(ctx.text(name, 14, if (on) UiColors.Blue else UiColors.Title, bold = on, maxLines = 1) { padDp(0, 12) }, lp(WRAP, WRAP))
                    addView(View(ctx).apply { setBackgroundColor(if (on) UiColors.Blue else 0) }, lp(MATCH, dp(2)))
                }, lp(WRAP, WRAP))
            }
            options.removeAllViews()
            val choices = if (level == 0) vm.regions() else path[level - 1].children
            choices.forEachIndexed { i, region ->
                if (i > 0) options.addView(ctx.divider())
                val on = path.getOrNull(level) == region
                options.addView(ctx.horizontal {
                    padDp(16, 14)
                    background = selectable(ctx)
                    onClick {
                        // Choosing at a level clears the levels below it.
                        while (path.size > level) path.removeAt(path.size - 1)
                        path += region
                        if (level == 2) {
                            vm.updateShoot { copy(address = path.toList()) }
                            onPicked()
                            sheet.dismiss()
                        } else {
                            level++
                            render()
                        }
                    }
                    addView(ctx.text(regionName(region), 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                })
            }
        }
        val content = ctx.vertical {
            addView(ctx.text(getString(R.string.address_select), 16, UiColors.Title, bold = true) { padDp(16, 20, 16, 4) })
            addView(ctx.hScroll(steps).apply { isHorizontalScrollBarEnabled = false })
            addView(ctx.divider())
            addView(ctx.vScroll(options), lp(MATCH, dp(320)))
        }
        render()
        sheet = track(ctx.bottomSheet(content))
    }

    /** Chinese name when the app is in Chinese, else the English one. */
    private fun regionName(r: Region): String =
        if (ConfigurationCompat.getLocales(resources.configuration)[0]?.language == "zh") r.zh else r.en

    private fun fieldLabel(@StringRes text: Int, required: Boolean = false): View {
        val ctx = requireContext()
        return ctx.horizontal {
            padDp(0, 12, 0, 6)
            addView(ctx.text(getString(text), 13, UiColors.Grey))
            if (required) addView(ctx.text(" *", 13, PriceColor))
        }
    }

    private fun errorText(): TextView = requireContext().text(getString(R.string.shoot_number_invalid), 12, PriceColor) {
        padDp(0, 4, 0, 0)
        visibility = View.GONE
    }

    private fun numberField(value: String, @StringRes hint: Int, onChange: (String) -> Unit): EditText =
        requireContext().plainField(getString(hint), 15, InputType.TYPE_CLASS_NUMBER, onChange = onChange).apply {
            filters = arrayOf(InputFilter.LengthFilter(6))
            setText(value)
        }

    private fun textField(value: String, @StringRes hint: Int, max: Int, lines: Int = 1, onChange: (String) -> Unit): View {
        val ctx = requireContext()
        val multi = lines > 1
        val field = ctx.plainField(getString(hint), 15,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or (if (multi) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0),
            singleLine = !multi, onChange = onChange).apply {
            filters = arrayOf(InputFilter.LengthFilter(max))
            if (multi) minLines = lines
            setText(value)
        }
        return ctx.inputBox(field, if (multi) 24 + lines * 20 else 44) { if (multi) padDp(10, 10) else gravity = Gravity.CENTER_VERTICAL }
    }

    private fun selectText(): TextView = requireContext().text("", 15, UiColors.Title, maxLines = 1)

    private fun showSelect(view: TextView, value: String?, hint: String) {
        view.text = value ?: hint
        view.setTextColor(if (value == null) UiColors.Placeholder else UiColors.Title)
    }

    /** A box that looks like a field, with a down arrow; tapping it opens a bottom sheet. */
    private fun selectBox(value: TextView, onClick: () -> Unit): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44)
            padDp(12, 0, 8, 0)
            background = ctx.pressable(UiColors.White, 12, UiColors.Border)
            addView(value, lp(0, WRAP, 1f))
            addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 18))
            onClick(onClick)
        }
    }

    /** Red / normal border, keeping the box's padding (old Android resets it with a new background). */
    private fun LinearLayout.markError(error: Boolean) {
        val l = paddingLeft; val t = paddingTop; val r = paddingRight; val b = paddingBottom
        setError(error)
        setPadding(l, t, r, b)
    }
}
