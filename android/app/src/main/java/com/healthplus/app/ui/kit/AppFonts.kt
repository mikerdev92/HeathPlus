package com.healthplus.app.ui.kit

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import androidx.core.content.res.ResourcesCompat
import com.healthplus.app.R

/**
 * Poppins, the app's only font (bundled in res/font, so it works offline and on API 19). Text marked bold uses
 * Poppins SemiBold: a real weight, never Android's fake bold.
 */
object AppFonts {
    @Volatile private var regular: Typeface? = null
    @Volatile private var semiBold: Typeface? = null

    fun regular(context: Context): Typeface =
        regular ?: (ResourcesCompat.getFont(context.applicationContext, R.font.poppins_regular) ?: Typeface.DEFAULT).also { regular = it }

    fun bold(context: Context): Typeface =
        semiBold ?: (ResourcesCompat.getFont(context.applicationContext, R.font.poppins_semibold) ?: Typeface.DEFAULT_BOLD).also { semiBold = it }

    fun of(context: Context, bold: Boolean): Typeface = if (bold) bold(context) else regular(context)
}

/** Bold part of a text (use instead of StyleSpan(Typeface.BOLD), which would fake-bold Poppins Regular). */
class BoldSpan(context: Context) : MetricAffectingSpan() {
    private val typeface = AppFonts.bold(context)
    override fun updateDrawState(tp: TextPaint) = apply(tp)
    override fun updateMeasureState(tp: TextPaint) = apply(tp)
    private fun apply(p: Paint) {
        p.typeface = typeface
        p.isFakeBoldText = false
    }
}
