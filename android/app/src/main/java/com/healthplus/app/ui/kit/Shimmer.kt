package com.healthplus.app.ui.kit

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout

/**
 * Left-to-right skeleton placeholders. Colours follow [UiColors] (light / dark). Animation uses a
 * single ValueAnimator and stops when the view leaves the window or the system animator scale is 0.
 */
class ShimmerView(context: Context) : View(context) {
    var cornerRadiusPx: Float = context.dp(8).toFloat()
    var oval: Boolean = false

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val shaderMatrix = Matrix()
    private var animator: ValueAnimator? = null
    private var phase = 0f

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isFocusable = false
        isClickable = false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        start()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        bindShader(w)
        if (w > 0 && animator == null && isAttachedToWindow) start()
    }

    override fun onDraw(canvas: Canvas) {
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        fill.color = base()
        drawShape(canvas, fill)
        shine.shader?.let { shader ->
            shaderMatrix.setTranslate((phase * 2f - 0.5f) * width, 0f)
            shader.setLocalMatrix(shaderMatrix)
            drawShape(canvas, shine)
        }
    }

    private fun drawShape(canvas: Canvas, paint: Paint) {
        if (oval) canvas.drawOval(rect, paint)
        else canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, paint)
    }

    private fun start() {
        stop()
        if (!motionOn()) {
            shine.shader = null
            invalidate()
            return
        }
        bindShader(width)
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1400L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stop() {
        animator?.cancel()
        animator = null
    }

    private fun bindShader(w: Int) {
        if (w <= 0) return
        shine.shader = LinearGradient(
            -w.toFloat(), 0f, w.toFloat(), 0f,
            intArrayOf(base(), highlight(), base()),
            floatArrayOf(0.35f, 0.5f, 0.65f),
            Shader.TileMode.CLAMP,
        )
    }

    private fun motionOn(): Boolean {
        val scale = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        return scale > 0f
    }

    private fun base(): Int = if (UiColors.dark) 0xFF1E2A3C.toInt() else 0xFFE4EAF2.toInt()
    private fun highlight(): Int = if (UiColors.dark) 0xFF334560.toInt() else 0xFFF7F9FC.toInt()
}

enum class ShimmerKind {
    LIST, PRODUCT, PRODUCT_GRID, DETAIL, DASHBOARD, PROFILE, NOTICE, ORDER, CART, CHART, FORM, PAGE,
}

fun Context.shimmerBox(widthDp: Number? = null, heightDp: Number, radiusDp: Number = 8): ShimmerView =
    ShimmerView(this).apply {
        cornerRadiusPx = dp(radiusDp).toFloat()
        layoutParams = LinearLayout.LayoutParams(if (widthDp == null) MATCH else dp(widthDp), dp(heightDp))
    }

fun Context.shimmerCircle(sizeDp: Number): ShimmerView =
    ShimmerView(this).apply {
        oval = true
        cornerRadiusPx = dp(sizeDp).toFloat()
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

fun Context.shimmerLine(fraction: Float, heightDp: Number = 12, radiusDp: Number = 6): View = horizontal {
    addView(shimmerBox(heightDp = heightDp, radiusDp = radiusDp), lp(0, dp(heightDp), fraction.coerceIn(0.15f, 1f)))
    if (fraction < 1f) addView(View(context), lp(0, 1, 1f - fraction))
}

/** Header reload control (replaces the 18 dp spinner in a 48 dp slot). */
fun Context.shimmerCompact(): View = frame {
    layoutParams = lp(dp(48), dp(48))
    addView(shimmerCircle(18), flp(dp(18), dp(18), Gravity.CENTER))
}

/** Thin row used at the bottom of a scrolling list while the next page loads. */
fun Context.shimmerFooter(): View = vertical {
    gravity = Gravity.CENTER_HORIZONTAL
    padDp(24, 12)
    addView(shimmerBox(widthDp = 160, heightDp = 12, radiusDp = 6), lp(dp(160), dp(12)))
}

fun Context.shimmer(kind: ShimmerKind, count: Int = 6): View = when (kind) {
    ShimmerKind.LIST, ShimmerKind.CART, ShimmerKind.ORDER, ShimmerKind.NOTICE, ShimmerKind.PAGE ->
        vertical { shimmerRows(kind, count).forEach { addView(it()) } }
    ShimmerKind.PRODUCT, ShimmerKind.PRODUCT_GRID -> shimmerProductGrid(maxOf(count, 4))
    ShimmerKind.DETAIL -> shimmerProductDetail()
    ShimmerKind.DASHBOARD -> shimmerDashboard()
    ShimmerKind.PROFILE -> shimmerProfile()
    ShimmerKind.CHART -> shimmerChart()
    ShimmerKind.FORM -> shimmerForm()
}

fun Context.shimmerRows(kind: ShimmerKind, count: Int = 6): List<() -> View> = List(count) {
    {
        when (kind) {
            ShimmerKind.NOTICE -> shimmerNoticeRow()
            ShimmerKind.ORDER -> shimmerOrderRow()
            ShimmerKind.CART -> shimmerCartRow()
            ShimmerKind.PRODUCT -> shimmerProductRow()
            ShimmerKind.PROFILE -> shimmerProfile()
            ShimmerKind.FORM -> shimmerForm()
            ShimmerKind.CHART -> shimmerChart()
            else -> shimmerListRow()
        }
    }
}

private fun Context.shimmerListRow(): View = horizontal {
    padDp(16, 12)
    gravity = Gravity.CENTER_VERTICAL
    addView(shimmerBox(widthDp = 56, heightDp = 56, radiusDp = 12), lp(dp(56), dp(56)))
    addView(vertical {
        addView(shimmerLine(0.75f, 14))
        addView(shimmerLine(0.45f, 11), lp().apply { topMargin = dp(8) })
    }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
}

private fun Context.shimmerNoticeRow(): View = vertical {
    padDp(16, 14)
    addView(shimmerLine(0.85f, 15))
    addView(shimmerLine(0.4f, 11), lp().apply { topMargin = dp(10) })
}

private fun Context.shimmerCartRow(): View = horizontal {
    asCard(16, 1)
    padDp(12)
    layoutParams = lp().apply { bottomMargin = dp(10) }
    addView(shimmerBox(widthDp = 72, heightDp = 72, radiusDp = 12), lp(dp(72), dp(72)))
    addView(vertical {
        addView(shimmerLine(0.8f, 14))
        addView(shimmerLine(0.4f, 12), lp().apply { topMargin = dp(10) })
        addView(shimmerBox(widthDp = 72, heightDp = 22, radiusDp = 11), lp(dp(72), dp(22)).apply { topMargin = dp(12) })
    }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
}

private fun Context.shimmerOrderRow(): View = vertical {
    asCard(16, 1)
    padDp(14)
    layoutParams = lp().apply { bottomMargin = dp(10) }
    addView(horizontal {
        addView(shimmerLine(0.4f, 12), lp(0, WRAP, 1f))
        addView(shimmerBox(widthDp = 64, heightDp = 18, radiusDp = 9), lp(dp(64), dp(18)))
    })
    addView(horizontal {
        addView(shimmerBox(widthDp = 56, heightDp = 56, radiusDp = 10), lp(dp(56), dp(56)))
        addView(vertical {
            addView(shimmerLine(0.7f, 13))
            addView(shimmerLine(0.35f, 11), lp().apply { topMargin = dp(8) })
        }, lp(0, WRAP, 1f).apply { leftMargin = dp(10) })
    }, lp().apply { topMargin = dp(12) })
}

private fun Context.shimmerProductRow(): View = horizontal {
    padDp(16, 10)
    addView(shimmerBox(widthDp = 64, heightDp = 64, radiusDp = 12), lp(dp(64), dp(64)))
    addView(vertical {
        addView(shimmerLine(0.8f, 13))
        addView(shimmerLine(0.4f, 16), lp().apply { topMargin = dp(8) })
        addView(shimmerLine(0.3f, 11), lp().apply { topMargin = dp(8) })
    }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
}

fun Context.shimmerProductCard(): View = vertical {
    asCard(16, 1)
    addView(shimmerBox(heightDp = 150, radiusDp = 14), lp(MATCH, dp(150)).apply {
        leftMargin = dp(6); rightMargin = dp(6); topMargin = dp(6)
    })
    addView(vertical {
        padDp(12, 8, 12, 12)
        addView(shimmerLine(0.9f, 12))
        addView(shimmerLine(0.55f, 12), lp().apply { topMargin = dp(6) })
        addView(shimmerLine(0.4f, 16), lp().apply { topMargin = dp(10) })
        addView(shimmerLine(0.5f, 11), lp().apply { topMargin = dp(8) })
    })
}

fun Context.shimmerProductGrid(count: Int = 4): View = vertical {
    (0 until (count + 1) / 2).forEach { i ->
        addView(horizontal {
            gravity = Gravity.TOP
            addView(shimmerProductCard(), lp(0, WRAP, 1f))
            addView(if (i * 2 + 1 < count) shimmerProductCard() else View(context), lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
        }, lp().apply { if (i > 0) topMargin = dp(12) })
    }
}

fun Context.shimmerProductDetail(): View = vertical {
    setBackgroundColor(UiColors.PageGrey)
    addView(shimmerBox(heightDp = 320, radiusDp = 0), lp(MATCH, dp(320)))
    addView(vertical {
        asCard(16, 1)
        padDp(16)
        addView(shimmerLine(0.7f, 18))
        addView(shimmerLine(0.4f, 22), lp().apply { topMargin = dp(12) })
        addView(shimmerLine(0.3f, 12), lp().apply { topMargin = dp(10) })
        addView(horizontal {
            addView(shimmerBox(widthDp = 72, heightDp = 32, radiusDp = 8), lp(dp(72), dp(32)))
            addView(shimmerBox(widthDp = 72, heightDp = 32, radiusDp = 8), lp(dp(72), dp(32)).apply { leftMargin = dp(8) })
        }, lp().apply { topMargin = dp(16) })
    }, lp().apply { topMargin = dp(-20); leftMargin = dp(12); rightMargin = dp(12) })
    addView(vertical {
        asCard(16, 1)
        padDp(16)
        addView(shimmerLine(0.35f, 14))
        addView(shimmerLine(1f, 11), lp().apply { topMargin = dp(12) })
        addView(shimmerLine(0.9f, 11), lp().apply { topMargin = dp(8) })
        addView(shimmerLine(0.6f, 11), lp().apply { topMargin = dp(8) })
    }, lp().apply { topMargin = dp(12); leftMargin = dp(12); rightMargin = dp(12) })
}

fun Context.shimmerDashboard(): View = vertical {
    addView(shimmerBox(heightDp = 92, radiusDp = 24), lp(MATCH, dp(92)))
    addView(horizontal {
        repeat(3) { i ->
            addView(vertical {
                asCard(16, 1)
                padDp(12)
                addView(shimmerLine(0.6f, 11))
                addView(shimmerLine(0.5f, 20), lp().apply { topMargin = dp(10) })
            }, lp(0, WRAP, 1f).apply { if (i > 0) leftMargin = dp(8) })
        }
    }, lp().apply { topMargin = dp(14) })
    addView(shimmerChart(), lp().apply { topMargin = dp(14) })
    addView(vertical {
        asCard(16, 1)
        padDp(8, 4)
        repeat(3) { addView(shimmerListRow()) }
    }, lp().apply { topMargin = dp(14) })
}

fun Context.shimmerChart(heightDp: Number = 180): View = vertical {
    asCard(16, 1)
    padDp(12)
    addView(shimmerLine(0.3f, 12))
    addView(shimmerBox(heightDp = heightDp, radiusDp = 10), lp(MATCH, dp(heightDp)).apply { topMargin = dp(12) })
}

fun Context.shimmerProfile(): View = horizontal {
    asCard(16, 1)
    padDp(16)
    addView(shimmerCircle(56), lp(dp(56), dp(56)))
    addView(vertical {
        addView(shimmerLine(0.55f, 16))
        addView(shimmerLine(0.4f, 12), lp().apply { topMargin = dp(8) })
        addView(shimmerLine(0.7f, 11), lp().apply { topMargin = dp(8) })
    }, lp(0, WRAP, 1f).apply { leftMargin = dp(14) })
}

fun Context.shimmerForm(): View = vertical {
    padDp(16)
    repeat(6) { i ->
        addView(shimmerLine(0.28f, 11))
        addView(shimmerBox(heightDp = 44, radiusDp = 10), lp(MATCH, dp(44)).apply { topMargin = dp(8); bottomMargin = dp(if (i == 5) 0 else 14) })
    }
}
