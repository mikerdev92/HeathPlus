package com.healthplus.app.ui.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Shader
import android.util.TypedValue
import android.view.View
import kotlin.math.ceil
import kotlin.math.max
import com.healthplus.app.ui.kit.tone

class ChartLine(val color: Int, val values: List<Double>)

/**
 * Line chart: dashed grid lines with y labels (0, half, max), up to ~6 x labels (always the last), smooth lines with
 * a soft gradient fill, and a ringed dot on each line's last value.
 */
class LineChartView(context: Context) : View(context) {
    private var labels: List<String> = emptyList()
    private var lines: List<ChartLine> = emptyList()
    private var yLabel: (Double) -> String = { it.toLong().toString() }
    private val d = resources.displayMetrics.density
    private val axis = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = tone(0xFF9AA0A8.toInt())
        typeface = com.healthplus.app.ui.kit.AppFonts.regular(context)
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10f, resources.displayMetrics)
    }
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tone(0xFFE6E8EC.toInt()); strokeWidth = d; style = Paint.Style.STROKE }
    private val dash = DashPathEffect(floatArrayOf(4 * d, 4 * d), 0f)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2.5f * d; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        // Dashed lines are not drawn by the hardware renderer on old Android versions.
        if (android.os.Build.VERSION.SDK_INT < 28) setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    fun set(labels: List<String>, lines: List<ChartLine>, description: String, yLabel: (Double) -> String = { it.toLong().toString() }) {
        this.labels = labels
        this.lines = lines
        this.yLabel = yLabel
        contentDescription = description
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val top = niceMax(lines.maxOfOrNull { l -> l.values.maxOrNull() ?: 0.0 } ?: 0.0)
        val left = 36 * d
        val bottom = height - 20 * d
        val right = width - 8 * d
        val topY = 8 * d
        fun y(v: Double) = (bottom - (bottom - topY) * v / top).toFloat()
        val fm = axis.fontMetrics
        listOf(0.0, top / 2, top).forEach { v ->
            grid.pathEffect = if (v == 0.0) null else dash
            canvas.drawLine(left, y(v), right, y(v), grid)
            val s = yLabel(v)
            canvas.drawText(s, left - 6 * d - axis.measureText(s), y(v) - (fm.ascent + fm.descent) / 2, axis)
        }
        val n = labels.size
        if (n == 0) return
        fun x(i: Int) = if (n == 1) (left + right) / 2 else left + (right - left) * i / (n - 1)
        val step = max(1, ceil(n / 6.0).toInt())
        labels.forEachIndexed { i, label ->
            // Every step-th label plus the last; skip one that would crowd the last label.
            if (i == n - 1 || (i % step == 0 && n - 1 - i >= max(1, step * 2 / 3))) {
                val w = axis.measureText(label)
                val lx = (x(i) - w / 2).coerceIn(left - 8f, width - w)
                canvas.drawText(label, lx, bottom + 6 * d - fm.ascent, axis)
            }
        }
        lines.forEach { line ->
            if (line.values.isEmpty()) return@forEach
            val pts = line.values.mapIndexed { i, v -> PointF(x(i), y(v)) }
            val path = smoothPath(pts)
            val area = Path(path).apply {
                lineTo(pts.last().x, bottom); lineTo(pts.first().x, bottom); close()
            }
            fill.shader = LinearGradient(0f, topY, 0f, bottom, withAlpha(line.color, 0.18f), withAlpha(line.color, 0f), Shader.TileMode.CLAMP)
            canvas.drawPath(area, fill)
            stroke.color = line.color
            canvas.drawPath(path, stroke)
            val last = pts.last()
            dot.color = Color.WHITE
            canvas.drawCircle(last.x, last.y, 5 * d, dot)
            dot.color = line.color
            canvas.drawCircle(last.x, last.y, 3.5f * d, dot)
        }
    }

    private fun withAlpha(c: Int, a: Float) = Color.argb((a * 255).toInt(), Color.red(c), Color.green(c), Color.blue(c))

    /** Smooth curve through [pts] (cubic segments with horizontal control points, so it never overshoots in x). */
    private fun smoothPath(pts: List<PointF>) = Path().apply {
        moveTo(pts.first().x, pts.first().y)
        for (i in 1 until pts.size) {
            val p0 = pts[i - 1]
            val p1 = pts[i]
            val midX = (p0.x + p1.x) / 2
            cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
        }
    }

    /** A round axis maximum at or above [v]: 2, 4, 5 or 10 times a power of ten. */
    private fun niceMax(v: Double): Double {
        if (v <= 2) return 2.0
        var mag = 1.0
        while (true) {
            for (s in listOf(2, 4, 5, 10)) if (s * mag >= v) return s * mag
            mag *= 10
        }
    }
}
