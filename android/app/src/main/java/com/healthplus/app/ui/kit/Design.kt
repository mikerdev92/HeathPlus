package com.healthplus.app.ui.kit

import android.content.Context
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
import androidx.core.view.ViewCompat
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.FitCenter
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.healthplus.app.BuildConfig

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

/** Primary button background: brand gradient, darker while pressed, grey while disabled. */
fun primaryBackground(context: Context): Drawable = StateListDrawable().apply {
    addState(intArrayOf(-android.R.attr.state_enabled), context.roundedDp(UiColors.Disabled, BUTTON_RADIUS))
    addState(intArrayOf(android.R.attr.state_pressed), context.gradient(intArrayOf(UiColors.Blue, UiColors.BlueDark), BUTTON_RADIUS))
    addState(intArrayOf(), context.gradient(intArrayOf(UiColors.BlueLight, UiColors.Blue), BUTTON_RADIUS, GradientDrawable.Orientation.LEFT_RIGHT))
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

/** Thin shadow line under a white header (instead of a hard divider). */
fun Context.headerShadow(): View = View(this).apply {
    background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x14000000, 0x00000000))
    layoutParams = LinearLayout.LayoutParams(MATCH, dp(4))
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
 * Pictures from the API are stored as paths ("/api/shop/media/…"); they are fetched from the API's host.
 * Full URLs are used as they are.
 */
fun mediaUrl(url: String?): String? = when {
    url.isNullOrBlank() -> null
    url.startsWith("/") -> BuildConfig.API_BASE_URL.trimEnd('/') + url
    else -> url
}

/**
 * A product picture: the whole package on white (fit, not cropped), rounded, fading in. Product photos are
 * square packshots on white, so fitting keeps the brand and name readable.
 */
fun Context.productPhoto(url: String?, radiusDp: Int = 12, paddingDp: Int = 6): ImageView = ImageView(this).apply {
    scaleType = ImageView.ScaleType.FIT_CENTER
    setBackgroundColor(UiColors.White)
    padDp(paddingDp)
    val resolved = mediaUrl(url)
    if (resolved != null) {
        // Glide's RoundedCorners refuses a radius of 0 (it throws), so square pictures (e.g. the product page's
        // full-width photo) are only fitted.
        val request = Glide.with(this).load(resolved)
        (if (radiusDp > 0) request.transform(FitCenter(), RoundedCorners(dp(radiusDp))) else request.transform(FitCenter()))
            .transition(DrawableTransitionOptions.withCrossFade())
            .into(this)
    }
}
