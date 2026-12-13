package com.healthplus.app.ui.kit

import android.content.Context
import android.widget.FrameLayout

/** FrameLayout that never grows past [maxHeightPx] (bottom sheets: at most two thirds of the screen). */
class MaxHeightFrame(context: Context, private val maxHeightPx: Int) : FrameLayout(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = MeasureSpec.getMode(heightMeasureSpec)
        val size = MeasureSpec.getSize(heightMeasureSpec)
        val limit = if (mode == MeasureSpec.UNSPECIFIED) maxHeightPx else minOf(size, maxHeightPx)
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST))
    }
}

fun Context.screenHeight(): Int = resources.displayMetrics.heightPixels
fun Context.screenWidth(): Int = resources.displayMetrics.widthPixels
