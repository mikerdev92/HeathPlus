package com.healthplus.app.ui.notice

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.TypedValue
import android.view.View
import com.healthplus.app.R
import com.healthplus.app.domain.Notice
import com.healthplus.app.ui.kit.UiColors

/**
 * Folded-corner badge at the bottom-left of a notice row. Tiny letters (e.g. IM) instead of "!".
 * Drawn only for an unread important notice.
 */
class NoticeCornerBadge(context: Context) : View(context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = UiColors.OnColor
        typeface = com.healthplus.app.ui.kit.AppFonts.bold(context)
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 8f, resources.displayMetrics)
        textAlign = Paint.Align.LEFT
    }
    private val path = Path()
    private var symbol: String? = null

    fun bind(notice: Notice) {
        if (notice.important && !notice.read) {
            fill.color = UiColors.PanelRed
            symbol = context.getString(R.string.badge_important_mark)
            contentDescription = context.getString(R.string.badge_important)
            visibility = VISIBLE
        } else {
            symbol = null
            contentDescription = null
            visibility = GONE
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val s = symbol ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        path.reset()
        path.moveTo(0f, 0f)
        path.lineTo(0f, h)
        path.lineTo(w, h)
        path.close()
        canvas.drawPath(path, fill)
        val d = resources.displayMetrics.density
        canvas.drawText(s, 4 * d, h - 4 * d, mark)
    }
}
