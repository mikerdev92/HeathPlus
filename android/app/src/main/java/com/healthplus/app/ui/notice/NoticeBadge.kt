package com.healthplus.app.ui.notice

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import com.healthplus.app.R
import com.healthplus.app.domain.Notice
import com.healthplus.app.ui.kit.UiColors

/**
 * Triangle badge for the bottom-right corner of a notice: red "!" for Important, blue "N" for New (unread).
 * Important wins when both apply. Draws nothing for a read, normal notice.
 */
class NoticeCornerBadge(context: Context) : View(context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = UiColors.White
        typeface = Typeface.DEFAULT_BOLD
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, resources.displayMetrics)
        textAlign = Paint.Align.RIGHT
    }
    private val path = Path()
    private var symbol: String? = null

    fun bind(notice: Notice) {
        when {
            notice.important -> { fill.color = UiColors.PanelRed; symbol = "!"; contentDescription = context.getString(R.string.badge_important) }
            !notice.read -> { fill.color = UiColors.Blue; symbol = "N"; contentDescription = context.getString(R.string.badge_new) }
            else -> { symbol = null; contentDescription = null }
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val s = symbol ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        path.reset()
        path.moveTo(w, 0f); path.lineTo(w, h); path.lineTo(0f, h); path.close()
        canvas.drawPath(path, fill)
        val d = resources.displayMetrics.density
        canvas.drawText(s, w - 6 * d, h - 4 * d, mark)
    }
}
