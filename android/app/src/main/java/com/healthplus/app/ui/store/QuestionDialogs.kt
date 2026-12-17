package com.healthplus.app.ui.store

import android.app.Dialog
import android.content.Context
import android.text.InputType
import android.view.View
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical

/**
 * One multi-line text in a pop-up (ask a question, answer one). [onSubmit] gets the trimmed text, at least 2
 * characters; the pop-up closes itself.
 */
internal fun Context.textDialog(
    title: String, subtitle: String?, hint: String, okLabel: String, tooShort: String,
    initial: String = "", maxLength: Int, onSubmit: (String) -> Unit,
): Dialog {
    var value = initial
    val error = text(tooShort, 12, UiColors.Price).apply { visibility = View.GONE }
    val form = vertical {
        subtitle?.let { addView(text(it, 12, UiColors.Grey, maxLines = 3)) }
        val field = plainField(hint, inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, singleLine = false) {
            value = it
        }.apply {
            filters = arrayOf(android.text.InputFilter.LengthFilter(maxLength))
            minLines = 3
            setText(initial)
        }
        addView(inputBox(field, 88), lp().apply { topMargin = dp(8) })
        addView(error, lp().apply { topMargin = dp(4) })
    }
    return formDialog(title, form, okLabel) { dialog ->
        if (value.trim().length < 2) {
            error.visibility = View.VISIBLE
            return@formDialog
        }
        dialog.dismiss()
        onSubmit(value.trim())
    }
}
