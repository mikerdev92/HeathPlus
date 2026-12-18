package com.healthplus.app.ui.warehouse

import android.app.DatePickerDialog
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import com.healthplus.app.R
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.shop.IsoTime
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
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
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.tone
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.messageRes
import java.util.Calendar
import java.util.Locale

/**
 * Building blocks shared by the Warehouse, Consignment and consignor pages: tabs, filter chips, cards with a status
 * badge, figures, search box, and the form / reason modals (errors shown above the buttons, the modal stays open).
 */
abstract class OpsPageFragment : MainPageFragment() {

    /** Underlined tabs across the page; labels may carry a count. */
    protected fun tabsBar(labels: List<String>, selected: Int, onTab: (Int) -> Unit): View {
        val ctx = requireContext()
        val row = ctx.horizontal { setBackgroundColor(UiColors.White) }
        labels.forEachIndexed { i, label ->
            val on = i == selected
            row.addView(ctx.vertical {
                background = selectable(ctx)
                onClick { onTab(i) }
                addView(ctx.text(label, 13, if (on) UiColors.Blue else UiColors.Title, bold = on, maxLines = 2) {
                    gravity = Gravity.CENTER
                    padDp(6, 12)
                }, lp(MATCH, WRAP))
                addView(View(ctx).apply { setBackgroundColor(if (on) UiColors.Blue else 0) }, lp(MATCH, ctx.dp(2)))
            }, if (labels.size > 4) lp(WRAP, WRAP) else lp(0, WRAP, 1f))
        }
        return if (labels.size > 4) ctx.hScroll(row).apply { setBackgroundColor(UiColors.White) } else row
    }

    /** Rounded filter chips in a scrolling row. */
    protected fun chipRow(labels: List<String>, selected: Int, onPick: (Int) -> Unit): View {
        val ctx = requireContext()
        val row = ctx.horizontal { padDp(12, 8) }
        labels.forEachIndexed { i, label ->
            val on = i == selected
            row.addView(ctx.text(label, 13, if (on) UiColors.OnColor else UiColors.Body, bold = on, maxLines = 1) {
                gravity = Gravity.CENTER
                padDp(14, 6)
                background = if (on) ctx.pressable(UiColors.Blue, 16) else ctx.pressable(UiColors.White, 16, UiColors.Border)
                onClick { onPick(i) }
            }, lp(WRAP, WRAP).apply { rightMargin = ctx.dp(8) })
        }
        return ctx.hScroll(row)
    }

    /** Search box (icon + field) on white. */
    protected fun searchBox(hint: String, value: String, onChange: (String) -> Unit): View {
        val ctx = requireContext()
        val field = ctx.plainField(hint, 15, onChange = onChange).apply { setText(value) }
        return ctx.vertical {
            setBackgroundColor(UiColors.White)
            padDp(12, 4, 12, 10)
            addView(ctx.inputBox(field, 42) {
                gravity = Gravity.CENTER_VERTICAL
                padDp(12, 0)
                addView(ctx.icon(R.drawable.ic_tb_search, UiColors.Grey, 18), lp(ctx.dp(18), ctx.dp(18)).apply { rightMargin = ctx.dp(8) })
            })
        }
    }

    /** Small figure tiles in a row (label above value). */
    protected fun figures(vararg items: Triple<String, String, Int>): View {
        val ctx = requireContext()
        return ctx.horizontal {
            padDp(12, 10, 6, 2)
            items.forEach { (label, value, color) ->
                addView(ctx.vertical {
                    background = ctx.roundedDp(UiColors.White, 12)
                    padDp(10, 10)
                    addView(ctx.text(label, 11, UiColors.Grey, maxLines = 1))
                    addView(ctx.text(value, 16, color, bold = true, maxLines = 1) { padDp(0, 2, 0, 0) })
                }, lp(0, WRAP, 1f).apply { rightMargin = ctx.dp(6) })
            }
        }
    }

    /** A white card in the list with a top margin; [onTap] makes it pressable. */
    protected fun card(onTap: (() -> Unit)? = null, block: LinearLayout.() -> Unit): View {
        val ctx = requireContext()
        return ctx.frame { padDp(12, 10, 12, 0) }.apply {
            addView(ctx.vertical {
                background = if (onTap != null) ctx.pressable(UiColors.White, 14) else ctx.roundedDp(UiColors.White, 14)
                padDp(14, 12)
                onTap?.let { onClick(it) }
                block()
            }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    /** Title (bold, up to 2 lines) with a status badge at the right. */
    protected fun titleRow(title: String, badge: String?, fg: Int, bg: Int): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            addView(ctx.text(title, 15, UiColors.Title, bold = true, maxLines = 2), lp(0, WRAP, 1f))
            if (badge != null) addView(ctx.text(badge, 12, fg, bold = true, maxLines = 1) {
                background = ctx.roundedDp(bg, 4)
                padDp(8, 3)
            }, lp(WRAP, WRAP).apply { leftMargin = ctx.dp(8) })
        }
    }

    /** "Label ........ value" line inside a card. */
    protected fun line(label: String, value: String, color: Int = UiColors.Title, bold: Boolean = false): View {
        val ctx = requireContext()
        return ctx.horizontal {
            padDp(0, 3)
            addView(ctx.text(label, 13, UiColors.Grey, maxLines = 1), lp(WRAP, WRAP))
            addView(ctx.text(value, 13, color, bold = bold, maxLines = 2) { gravity = Gravity.END }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(12) })
        }
    }

    /** Buttons at the bottom of a card (first is the main one). */
    protected fun actions(vararg buttons: Pair<String, () -> Unit>, danger: Int? = null): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.END
            padDp(0, 8, 0, 0)
            buttons.forEachIndexed { i, (label, onTap) ->
                val main = i == 0
                val color = if (danger == i) UiColors.Price else if (main) UiColors.OnColor else UiColors.Blue
                addView(ctx.text(label, 13, color, bold = true, maxLines = 1) {
                    gravity = Gravity.CENTER
                    padDp(14, 0)
                    background = when {
                        main && danger != i -> ctx.pressable(UiColors.Blue, 10)
                        danger == i -> ctx.pressable(UiColors.White, 10, UiColors.Price)
                        else -> ctx.pressable(UiColors.White, 10, UiColors.Blue)
                    }
                    onClick(onTap)
                }, lp(WRAP, ctx.dp(34)).apply { leftMargin = ctx.dp(8) })
            }
        }
    }

    protected fun emptyRow(text: String): View =
        requireContext().text(text, 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(16, 40) }

    protected fun note(text: String, fg: Int = tone(0xFF8A5A00.toInt()), bg: Int = UiColors.SoftAmber): View {
        val ctx = requireContext()
        return ctx.frame { padDp(12, 10, 12, 0) }.apply {
            addView(ctx.text(text, 12, fg) { background = ctx.roundedDp(bg, 10); padDp(12, 10) }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    protected fun field(@StringRes label: Int, body: View): View {
        val ctx = requireContext()
        return ctx.vertical {
            padDp(0, 6)
            addView(ctx.text(getString(label), 13, UiColors.Grey) { padDp(0, 0, 0, 6) })
            addView(body, lp(MATCH, WRAP))
        }
    }

    protected fun input(hint: String, value: String = "", type: Int = InputType.TYPE_CLASS_TEXT, maxLength: Int = 100, singleLine: Boolean = true): EditText =
        requireContext().plainField(hint, 15, type, singleLine).apply {
            filters = arrayOf(android.text.InputFilter.LengthFilter(maxLength))
            setText(value)
        }

    protected fun box(field: EditText): View = requireContext().inputBox(field, 44) { gravity = Gravity.CENTER_VERTICAL; padDp(12, 0) }

    /** Tappable select box (value + chevron). */
    protected fun selectBox(value: TextView, onTap: () -> Unit): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ctx.dp(44)
            padDp(12, 0)
            background = ctx.pressable(UiColors.White, 12, UiColors.Border)
            onClick { view?.hideKeyboard(); onTap() }
            addView(value, lp(0, WRAP, 1f))
            addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 18), lp(ctx.dp(18), ctx.dp(18)))
        }
    }

    /** Modal form: title and ×, the fields, an error line, Cancel / [okLabel]. [onOk] calls showError to keep it open. */
    protected fun formModal(title: String, subtitle: String?, okLabel: String, fields: LinearLayout.() -> Unit, onOk: (showError: (String) -> Unit) -> Unit) {
        val ctx = requireContext()
        val error = ctx.text("", 13, UiColors.Price) { visibility = View.GONE; padDp(0, 6, 0, 0) }
        val showError: (String) -> Unit = { error.text = it; error.visibility = View.VISIBLE }
        val (footer, _) = ctx.footerButtons(getString(R.string.cancel), okLabel, onCancel = { closeForm() }, onOk = {
            view?.hideKeyboard()
            error.visibility = View.GONE
            onOk(showError)
        })
        showModal(ctx.vScroll(ctx.vertical {
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                padDp(16, 4, 4, 4)
                addView(ctx.text(title, 18, UiColors.Title, bold = true, maxLines = 1), lp(0, WRAP, 1f))
                addView(ctx.iconButton(R.drawable.ic_tb_x, UiColors.Grey, getString(R.string.close)) { closeForm() })
            })
            addView(ctx.divider())
            addView(ctx.vertical {
                padDp(16, 10, 16, 4)
                if (subtitle != null) addView(ctx.text(subtitle, 14, UiColors.Title) {
                    background = ctx.roundedDp(UiColors.SoftBlue, 8)
                    padDp(12, 10)
                }, lp().apply { bottomMargin = ctx.dp(6) })
                fields()
                addView(error)
            })
            addView(footer)
        })) { view?.hideKeyboard() }
    }

    /** Asks for a reason or note; [required] refuses an empty one. */
    protected fun reasonModal(title: String, subtitle: String?, okLabel: String, required: Boolean, onOk: (String?, (String) -> Unit) -> Unit) {
        val reason = input(getString(if (required) R.string.wh_reason_hint else R.string.wh_note_hint), maxLength = 500, singleLine = false)
        formModal(title, subtitle, okLabel, fields = { addView(field(if (required) R.string.wh_reason else R.string.wh_note, box(reason))) }) { showError ->
            val text = reason.text.toString().trim().ifEmpty { null }
            if (required && text == null) { showError(getString(R.string.wh_reason_empty)); return@formModal }
            onOk(text, showError)
        }
    }

    protected fun closeForm() {
        view?.hideKeyboard()
        closeModals()
    }

    /** After a write from a modal: close it and toast [ok], or show the server's reason in it. */
    protected fun done(r: ApiResult<*>, showError: ((String) -> Unit)?, @StringRes ok: Int) {
        if (view == null) return
        if (r is ApiResult.Failure) {
            val msg = getString(r.messageRes())
            if (showError != null) showError(msg) else android.widget.Toast.makeText(requireContext(), msg, android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        closeForm()
        android.widget.Toast.makeText(requireContext(), ok, android.widget.Toast.LENGTH_SHORT).show()
    }

    protected fun pickDate(current: String?, future: Boolean, onPick: (String) -> Unit) {
        val c = Calendar.getInstance()
        current?.split("-")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 3 }?.let { (y, m, d) -> c.set(y, m - 1, d) }
        track(DatePickerDialog(requireContext(), { _, y, m, d -> onPick(String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d)) },
            c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).apply {
            if (future) datePicker.minDate = System.currentTimeMillis() - 1000 else datePicker.maxDate = System.currentTimeMillis()
            show()
        })
    }

    protected fun money(v: Double?): String = v?.let { (if (it < 0) "−¥" else "¥") + String.format(Locale.US, "%,.2f", kotlin.math.abs(it)) } ?: "-"

    protected fun time(iso: String?): String = iso?.let(IsoTime::localMinute) ?: "-"

    /** Badge colours: pending (amber), done (green), refused (red), neutral (grey). */
    protected fun pendingColors() = UiColors.Amber to UiColors.SoftAmber
    protected fun doneColors() = UiColors.Green to UiColors.SoftGreen
    protected fun refusedColors() = UiColors.Price to UiColors.SoftRed
    protected fun neutralColors() = UiColors.Grey to UiColors.PageGrey
}
