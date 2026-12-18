package com.healthplus.app.ui.kit

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat

/*
 * The app's design language on top of ViewKit: gradients, soft shadows, rounded cards, section titles and
 * product pictures loaded from the API. Shadows use elevation (API 21+); on API 19 cards get a hairline border.
 */

/** Corner radius of buttons (dp). */
const val BUTTON_RADIUS = 12

/** Corner radius of cards (dp). */
const val CARD_RADIUS = 16

/** Top-left → bottom-right gradient with rounded corners. */
fun Context.gradient(colors: IntArray, radiusDp: Number = 0, orientation: GradientDrawable.Orientation = GradientDrawable.Orientation.TL_BR) =
    GradientDrawable(orientation, colors).apply { cornerRadius = dp(radiusDp).toFloat() }

/** The brand gradient (royal blue → deep blue). */
fun Context.brandGradient(radiusDp: Number = 0, orientation: GradientDrawable.Orientation = GradientDrawable.Orientation.TL_BR) =
    gradient(intArrayOf(UiColors.BlueLight, UiColors.Blue, UiColors.BlueDark), radiusDp, orientation)

/** Opacity of coloured action-button fills so the page shows through a little, like Done. */
private const val BUTTON_FILL_ALPHA = 0xE6

fun withAlpha(c: Int, alpha: Int = BUTTON_FILL_ALPHA): Int =
    Color.argb(alpha, Color.red(c), Color.green(c), Color.blue(c))

private fun lighten(c: Int, by: Float = 0.12f): Int {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(c, hsl)
    hsl[2] = (hsl[2] + by).coerceAtMost(0.92f)
    return ColorUtils.HSLToColor(hsl)
}

/** Pale cards and outlines stay solid; vivid fills (Blue, red …) get the Done-button opacity gradient. */
private fun isSurfaceFill(c: Int): Boolean {
    if (Color.alpha(c) == 0) return true
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(c, hsl)
    return hsl[2] >= 0.82f || hsl[1] < 0.15f
}

/**
 * Button fill: a left→right opacity gradient for action colours (same look as Done),
 * a flat colour for white/grey surfaces and outlined chips.
 */
fun Context.opacityFill(
    fill: Int,
    radiusDp: Number,
    stroke: Int? = null,
    strokeDp: Number = 1,
    pressed: Boolean = false,
    pressedFill: Int? = null,
): Drawable {
    if (isSurfaceFill(fill)) {
        val c = if (pressed) (pressedFill ?: fill) else fill
        return roundedDp(c, radiusDp, stroke, strokeDp)
    }
    val a = if (pressed) 0xC8 else BUTTON_FILL_ALPHA
    val start = withAlpha(if (pressed) fill else lighten(fill), a)
    val end = withAlpha(fill, if (pressed) 0xD4 else 0xF2)
    return gradient(intArrayOf(start, end), radiusDp, GradientDrawable.Orientation.LEFT_RIGHT).apply {
        if (stroke != null) setStroke(maxOf(1, dp(strokeDp)), stroke)
    }
}

/** Primary button background: brand opacity gradient, darker while pressed, grey while disabled. */
fun primaryBackground(context: Context, radiusDp: Number = BUTTON_RADIUS): Drawable = StateListDrawable().apply {
    addState(intArrayOf(-android.R.attr.state_enabled), context.roundedDp(UiColors.Disabled, radiusDp))
    addState(intArrayOf(android.R.attr.state_pressed), context.opacityFill(UiColors.Blue, radiusDp, pressed = true))
    addState(intArrayOf(), context.opacityFill(UiColors.Blue, radiusDp))
}

/** Soft drop shadow (elevation on API 21+). */
fun View.elevate(dpValue: Number) {
    ViewCompat.setElevation(this, dp(dpValue).toFloat())
}

/** White rounded card with a soft shadow (a hairline border where shadows are not drawn). */
fun Context.cardBackground(radiusDp: Number = CARD_RADIUS, fill: Int = UiColors.White): Drawable =
    if (Build.VERSION.SDK_INT >= 21) roundedDp(fill, radiusDp) else roundedDp(fill, radiusDp, UiColors.Border)

fun View.asCard(radiusDp: Number = CARD_RADIUS, elevationDp: Number = 2) {
    background = context.cardBackground(radiusDp)
    elevate(elevationDp)
}

/** Pressable card (rows that open something). */
fun View.asPressableCard(radiusDp: Number = CARD_RADIUS, elevationDp: Number = 2) {
    background = if (Build.VERSION.SDK_INT >= 21) context.pressable(UiColors.White, radiusDp, pressed = tone(0xFFF1F5F9.toInt()))
    else context.pressable(UiColors.White, radiusDp, UiColors.Border, pressed = tone(0xFFF1F5F9.toInt()))
    elevate(elevationDp)
}

/** Height of the opacity fade under the header and above the navigation bar. */
const val EDGE_SHADOW_DP = 12

/**
 * Opacity fade at the edges of the page: under the header ([down] = true) and above the
 * navigation bar ([down] = false). Same strength so both ends match.
 */
fun Context.edgeShadow(down: Boolean): View = View(this).apply {
    val dark = 0x3A000000
    background = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        if (down) intArrayOf(dark, 0) else intArrayOf(0, dark),
    )
}

/** Round soft-coloured badge holding an icon (category tiles, list rows, empty states). */
fun Context.iconBadge(@DrawableRes res: Int, fg: Int, bg: Int, sizeDp: Int = 44, iconDp: Int = 22, radiusDp: Number? = null): View = frame {
    background = if (radiusDp == null) circle(bg) else roundedDp(bg, radiusDp)
    addView(icon(res, fg, iconDp), flp(dp(iconDp), dp(iconDp), Gravity.CENTER))
    layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
}

/** Section title row: bold title, optional grey subtitle, optional blue action on the right. */
fun Context.sectionTitle(title: String, subtitle: String? = null, action: String? = null, onAction: (() -> Unit)? = null): LinearLayout = horizontal {
    addView(vertical {
        addView(text(title, 17, UiColors.Title, bold = true, maxLines = 1))
        if (subtitle != null) addView(text(subtitle, 12, UiColors.Grey, maxLines = 1))
    }, lp(0, WRAP, 1f))
    if (action != null && onAction != null) {
        addView(text(action, 13, UiColors.Blue, bold = true, maxLines = 1) {
            padDp(10, 6)
            background = pressable(UiColors.SoftBlue, 20)
            onClick(onAction)
        })
    }
}

/** Empty state: soft icon badge, title and hint, centred. */
fun Context.emptyState(@DrawableRes res: Int, title: String, hint: String? = null): View = vertical {
    gravity = Gravity.CENTER_HORIZONTAL
    padDp(24, 40)
    addView(iconBadge(res, UiColors.Blue, UiColors.SoftBlue, 72, 34))
    addView(text(title, 16, UiColors.Title, bold = true) { gravity = Gravity.CENTER }, lp(WRAP, WRAP).apply { topMargin = dp(14) })
    if (hint != null) addView(text(hint, 13, UiColors.Grey) { gravity = Gravity.CENTER }, lp(WRAP, WRAP).apply { topMargin = dp(4) })
}

/** Small pill tag drawn over a picture (kind, sold out …). */
fun Context.tag(label: String, fg: Int, bg: Int): TextView = text(label, 10, fg, bold = true, maxLines = 1) {
    padDp(8, 2)
    background = roundedDp(bg, 20)
}

/**
 * A product picture: the whole package on white (fit, not cropped), rounded. Lists load only the
 * small thumbnail; medium/large views show that thumbnail immediately then crossfade the sharper file.
 */
fun Context.productPhoto(
    url: String?,
    radiusDp: Int = 12,
    paddingDp: Int = 6,
    size: PhotoSize = PhotoSize.SMALL,
    scale: PhotoScale = PhotoScale.FIT,
): ImageView = ImageView(this).apply {
    setBackgroundColor(UiColors.White)
    padDp(paddingDp)
    loadPhoto(url, size, radiusDp, scale)
}
