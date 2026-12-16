package com.healthplus.app.ui.delivery

import android.app.Dialog
import android.content.Context
import android.view.Gravity
import android.view.ViewGroup
import android.widget.NumberPicker
import com.healthplus.app.R
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.blackButton
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical

/** "Arrives by" bottom sheet: hour and minute wheels (15-minute steps); Confirm gives "HH:mm". */
fun Context.timeWheelSheet(current: String, onPick: (String) -> Unit): Dialog {
    lateinit var sheet: Dialog
    val parts = current.split(":").map { it.toIntOrNull() ?: 0 }
    fun wheel(labels: List<String>, value: Int) = NumberPicker(this).apply {
        minValue = 0
        maxValue = labels.size - 1
        displayedValues = labels.toTypedArray()
        this.value = value.coerceIn(0, labels.size - 1)
        wrapSelectorWheel = true
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
    }
    val minutes = (0 until 60 step 15).toList()
    val hour = wheel((0..23).map { "%02d".format(it) }, parts.getOrElse(0) { 18 })
    val minute = wheel(minutes.map { "%02d".format(it) }, minutes.indexOfFirst { it >= parts.getOrElse(1) { 0 } }.takeIf { it >= 0 } ?: 0)
    val content = vertical {
        padDp(16, 14, 16, 16)
        addView(text(getString(R.string.re_time_title), 17, UiColors.Title, bold = true) { gravity = Gravity.CENTER })
        addView(horizontal {
            gravity = Gravity.CENTER
            addView(hour, lp(dp(80), WRAP))
            addView(text(":", 22, UiColors.Title, bold = true) { padDp(12, 0) })
            addView(minute, lp(dp(80), WRAP))
        }, lp().apply { topMargin = dp(8) })
        addView(blackButton(getString(R.string.confirm)) {
            onPick("%02d:%02d".format(hour.value, minutes[minute.value]))
            sheet.dismiss()
        }, lp(MATCH, dp(48)).apply { topMargin = dp(12) })
    }
    sheet = bottomSheet(content)
    return sheet
}

/** Greys out a part of a form the role may not change and makes it not editable. */
internal fun android.view.View.lockAll() {
    alpha = 0.5f
    disableAll()
}

private fun android.view.View.disableAll() {
    isEnabled = false
    isClickable = false
    isFocusable = false
    if (this is android.view.ViewGroup) for (i in 0 until childCount) getChildAt(i).disableAll()
}
