package com.healthplus.app.ui.kit

import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import com.healthplus.app.R
import com.healthplus.app.domain.Validation

/**
 * Turns this field into a mobile number field (11 digits starting with 199 or 197, the same rule as the server):
 * - only digits go in (pasted spaces and dashes are dropped), at most 11;
 * - a wrong start shows a red note under the box at once; a number that is too short shows one when the field is left;
 * - the note goes away as soon as the number is right (or the field is emptied).
 * The box around it (the field's parent from [inputBox]) turns red with the note. Whether an empty field is allowed is
 * still each form's call when it saves.
 */
fun EditText.mobileInput(): EditText {
    inputType = InputType.TYPE_CLASS_PHONE
    filters = arrayOf(InputFilter { src, start, end, _, _, _ ->
        val kept = src.subSequence(start, end).filter(Char::isDigit)
        if (kept.length == end - start) null else kept
    }, InputFilter.LengthFilter(11))
    val note = context.text("", 12, UiColors.Price, maxLines = 2).apply { visibility = View.GONE }
    fun show(finished: Boolean) {
        val res = Validation.mobileProblem(text?.toString().orEmpty(), finished)
        note.text = res?.let { context.getString(it, text?.length ?: 0) }.orEmpty()
        note.visibility = if (res == null) View.GONE else View.VISIBLE
        (parent as? LinearLayout)?.setError(res != null)
    }
    addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        // While typing, only a wrong start is flagged; a short number stays flagged until it is complete.
        override fun afterTextChanged(s: Editable?) = show(finished = note.visibility == View.VISIBLE)
    })
    val oldFocus = onFocusChangeListener
    setOnFocusChangeListener { v, has -> oldFocus?.onFocusChange(v, has); if (!has) show(finished = true) }
    // The note sits right under the box, and leaves with it (a removed phone row).
    addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            val box = parent as? View ?: return
            val column = box.parent as? LinearLayout ?: return
            if (column.orientation != LinearLayout.VERTICAL || note.parent != null) return
            column.addView(note, column.indexOfChild(box) + 1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = context.dp(4); leftMargin = context.dp(4)
            })
            if (text?.isNotEmpty() == true) show(finished = true)
        }
        override fun onViewDetachedFromWindow(v: View) {
            val box = parent as? View
            if (box?.parent == null) (note.parent as? ViewGroup)?.removeView(note)
        }
    })
    return this
}
