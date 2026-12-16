package com.healthplus.app.ui.common

import android.content.Context
import android.view.Gravity
import android.view.View
import com.healthplus.app.R
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.circle
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.primaryBackground
import com.healthplus.app.ui.kit.roundedDp

/**
 * Numbered page bar for product lists: ‹ 1 2 3 4 5 ›. Shows at most [window] page numbers around the current
 * one. Pages count from 1. Returns null when there is only one page.
 */
fun Context.pagination(page: Int, totalPages: Int, onPage: (Int) -> Unit, window: Int = 5): View? {
    if (totalPages <= 1) return null
    val first = (page - window / 2).coerceIn(1, maxOf(1, totalPages - window + 1))
    val last = minOf(totalPages, first + window - 1)
    return horizontal {
        gravity = Gravity.CENTER
        padDp(0, 8)
        addView(arrow(left = true, enabled = page > 1) { onPage(page - 1) })
        for (p in first..last) {
            val current = p == page
            addView(text(p.toString(), 14, if (current) UiColors.OnColor else UiColors.Title, bold = current) {
                gravity = Gravity.CENTER
                background = if (current) primaryBackground(context) else roundedDp(UiColors.White, 10, UiColors.Border)
                if (!current) onClick { onPage(p) }
            }, lp(dp(36), dp(36)).apply { leftMargin = dp(3); rightMargin = dp(3) })
        }
        addView(arrow(left = false, enabled = page < totalPages) { onPage(page + 1) })
    }
}

private fun Context.arrow(left: Boolean, enabled: Boolean, onClick: () -> Unit): View {
    val label = getString(if (left) R.string.page_previous else R.string.page_next)
    return iconButton(
        if (left) R.drawable.ic_tb_chevron_left else R.drawable.ic_tb_chevron_right,
        if (enabled) UiColors.Title else UiColors.Disabled, label, 20,
    ) { if (enabled) onClick() }.apply { isEnabled = enabled; layoutParams = lp(dp(40), dp(40)) }
}
