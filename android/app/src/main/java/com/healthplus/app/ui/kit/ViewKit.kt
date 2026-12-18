package com.healthplus.app.ui.kit

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatEditText
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.widget.ImageViewCompat

/*
 * Small helpers for building the screens in code with plain Android Views (minSdk 19, no Compose).
 * Sizes are in dp / sp like the Compose version, so the screens keep the same look.
 */

/**
 * App colours: a vivid royal blue on soft cool greys (slate text), with red prices and teal accents. Every page is built in code from these, so each has a light and a dark value; [dark] is set by
 * the activity from its configuration (Light / Dark / System, see AppTheme) before any view is built, and a theme
 * change recreates the activity. [White] is the card / header surface (dark grey in dark mode); text and icons
 * drawn on coloured backgrounds use [OnColor], which stays white.
 */
object UiColors {
    @Volatile
    @JvmStatic
    var dark: Boolean = false

    val Blue: Int get() = if (dark) 0xFF3B82F6.toInt() else 0xFF2563EB.toInt()
    val BlueDark: Int get() = if (dark) 0xFF1E40AF.toInt() else 0xFF1E40AF.toInt()
    val BlueLight: Int get() = if (dark) 0xFF60A5FA.toInt() else 0xFF3B82F6.toInt()
    val PanelRed: Int get() = if (dark) 0xFFDC4A47.toInt() else 0xFFEF5350.toInt()
    val Title: Int get() = if (dark) 0xFFF1F5F9.toInt() else 0xFF0F172A.toInt()
    val Body: Int get() = if (dark) 0xFFCBD5E1.toInt() else 0xFF334155.toInt()
    val Grey: Int get() = if (dark) 0xFF94A3B8.toInt() else 0xFF64748B.toInt()
    val Divider: Int get() = if (dark) 0xFF1F2A3C.toInt() else 0xFFEEF2F7.toInt()
    val Border: Int get() = if (dark) 0xFF2B384D.toInt() else 0xFFE2E8F0.toInt()
    val PageGrey: Int get() = if (dark) 0xFF0B1220.toInt() else 0xFFF4F6FB.toInt()
    val Field: Int get() = if (dark) 0xFF1A2436.toInt() else 0xFFF6F8FC.toInt()
    val SoftBlue: Int get() = if (dark) 0xFF1A2A4A.toInt() else 0xFFEAF1FF.toInt()
    val Price: Int get() = if (dark) 0xFFF87171.toInt() else 0xFFEF4444.toInt()
    val SoftRed: Int get() = if (dark) 0xFF3A1E24.toInt() else 0xFFFEECEC.toInt()
    val Amber: Int get() = if (dark) 0xFFFBBF24.toInt() else 0xFFF59E0B.toInt()
    val SoftAmber: Int get() = if (dark) 0xFF372B14.toInt() else 0xFFFFF5E1.toInt()
    val Teal: Int get() = if (dark) 0xFF2DD4BF.toInt() else 0xFF0D9488.toInt()
    val SoftTeal: Int get() = if (dark) 0xFF10302E.toInt() else 0xFFE3F7F4.toInt()
    val Green: Int get() = if (dark) 0xFF4ADE80.toInt() else 0xFF16A34A.toInt()
    val SoftGreen: Int get() = if (dark) 0xFF12301F.toInt() else 0xFFE7F7EC.toInt()
    val Black: Int get() = if (dark) 0xFFF8FAFC.toInt() else 0xFF111827.toInt()
    val Disabled: Int get() = if (dark) 0xFF3A4659.toInt() else 0xFFCBD5E1.toInt()
    val Placeholder: Int get() = if (dark) 0xFF64748B.toInt() else 0xFF94A3B8.toInt()
    /** Surface of cards, headers and sheets. */
    val White: Int get() = if (dark) 0xFF141D2C.toInt() else 0xFFFFFFFF.toInt()

    /** Text and icons on coloured (blue, red, green…) backgrounds: white in both themes. */
    const val OnColor: Int = Color.WHITE
}

/**
 * A fixed colour written in a page (pastel tags, status colours…) adjusted for the dark theme: pale backgrounds
 * become a dark tint of the same hue, near-black text becomes light, and strong accents are lightened so they read
 * on dark surfaces. Translucent colours (overlays, white on blue) are left as they are.
 */
fun tone(color: Int): Int {
    if (!UiColors.dark || Color.alpha(color) != 0xFF) return color
    val hsl = FloatArray(3)
    androidx.core.graphics.ColorUtils.colorToHSL(color, hsl)
    val l = hsl[2]
    when {
        l >= 0.85f -> { hsl[1] = minOf(hsl[1], 0.45f); hsl[2] = 0.15f + (1f - l) * 0.5f }
        l <= 0.25f -> { hsl[1] = minOf(hsl[1], 0.3f); hsl[2] = 0.92f - l * 0.4f }
        l < 0.55f -> hsl[2] = l + (0.55f - l) * 0.3f
    }
    return androidx.core.graphics.ColorUtils.HSLToColor(hsl)
}

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun Context.dp(v: Number): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
fun View.dp(v: Number): Int = context.dp(v)

fun Context.vertical(block: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    block()
}

fun Context.horizontal(block: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    block()
}

fun Context.frame(block: FrameLayout.() -> Unit = {}) = FrameLayout(this).apply(block)

fun Context.text(
    value: CharSequence = "",
    sizeSp: Number = 14,
    color: Int = UiColors.Title,
    bold: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
    block: TextView.() -> Unit = {},
): TextView = AppCompatTextView(this).apply {
    text = value
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp.toFloat())
    setTextColor(color)
    typeface = AppFonts.of(context, bold)
    if (maxLines != Int.MAX_VALUE) {
        this.maxLines = maxLines
        ellipsize = TextUtils.TruncateAt.END
        if (maxLines == 1) setSingleLine(true)
    }
    block()
}

fun TextView.bold(on: Boolean) { typeface = AppFonts.of(context, on) }

/** A Tabler line icon (vector drawable), tinted. */
fun Context.icon(@DrawableRes res: Int, tint: Int, sizeDp: Number = 24, description: String? = null): ImageView =
    AppCompatImageView(this).apply {
        setImageDrawable(AppCompatResources.getDrawable(context, res))
        ImageViewCompat.setImageTintList(this, ColorStateList.valueOf(tint))
        contentDescription = description
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

fun ImageView.setIcon(@DrawableRes res: Int, tint: Int) {
    setImageDrawable(AppCompatResources.getDrawable(context, res))
    ImageViewCompat.setImageTintList(this, ColorStateList.valueOf(tint))
}

/** Tinted vector drawable (for compound drawables, sheets …). */
fun Context.tinted(@DrawableRes res: Int, tint: Int, sizeDp: Number = 24): Drawable {
    val d = DrawableCompat.wrap(AppCompatResources.getDrawable(this, res)!!.mutate())
    DrawableCompat.setTint(d, tint)
    d.setBounds(0, 0, dp(sizeDp), dp(sizeDp))
    return d
}

/** 48 dp touch target holding an icon (like Compose's IconButton). */
fun Context.iconButton(@DrawableRes res: Int, tint: Int, description: String?, sizeDp: Number = 24, onClick: () -> Unit) =
    frame {
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        background = selectableBorderless(context)
        isClickable = true
        contentDescription = description
        addView(icon(res, tint, sizeDp), FrameLayout.LayoutParams(dp(sizeDp), dp(sizeDp), Gravity.CENTER))
        setOnClickListener { onClick() }
    }

fun rounded(fill: Int, radius: Float, stroke: Int? = null, strokeWidth: Int = 0) = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = radius
    if (stroke != null) setStroke(strokeWidth, stroke)
}

fun Context.roundedDp(fill: Int, radiusDp: Number, stroke: Int? = null, strokeDp: Number = 1) =
    rounded(fill, dp(radiusDp).toFloat(), stroke, if (stroke != null) maxOf(1, dp(strokeDp)) else 0)

fun circle(fill: Int, stroke: Int? = null, strokeWidth: Int = 0) = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(fill)
    if (stroke != null) setStroke(strokeWidth, stroke)
}

/** Background that darkens while pressed (API 19 has no ripple). Coloured fills use the Done-button opacity gradient. */
fun Context.pressable(fill: Int, radiusDp: Number = 0, stroke: Int? = null, strokeDp: Number = 1, pressed: Int = pressedOf(fill)) =
    StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), opacityFill(fill, radiusDp, stroke, strokeDp, pressed = true, pressedFill = pressed))
        addState(intArrayOf(), opacityFill(fill, radiusDp, stroke, strokeDp))
    }

private fun pressedOf(c: Int): Int =
    if (Color.alpha(c) == 0) 0x14000000
    else Color.argb(Color.alpha(c), (Color.red(c) * 0.9).toInt(), (Color.green(c) * 0.9).toInt(), (Color.blue(c) * 0.9).toInt())

fun selectable(context: Context): Drawable? = themeDrawable(context, android.R.attr.selectableItemBackground)
fun selectableBorderless(context: Context): Drawable? =
    themeDrawable(context, androidx.appcompat.R.attr.selectableItemBackgroundBorderless) ?: selectable(context)

private fun themeDrawable(context: Context, attr: Int): Drawable? {
    val tv = TypedValue()
    if (!context.theme.resolveAttribute(attr, tv, true) || tv.resourceId == 0) return null
    return AppCompatResources.getDrawable(context, tv.resourceId)
}

fun View.onClick(block: () -> Unit) {
    isClickable = true
    setOnClickListener { block() }
}

/** Plain clickable row/area with the platform press feedback. */
fun View.clickableArea(block: () -> Unit) {
    background = selectable(context)
    onClick(block)
}

fun Context.divider(color: Int = UiColors.Divider, verticalMarginDp: Number = 0): View = View(this).apply {
    setBackgroundColor(color)
    layoutParams = LinearLayout.LayoutParams(MATCH, maxOf(1, dp(1))).apply {
        topMargin = dp(verticalMarginDp); bottomMargin = dp(verticalMarginDp)
    }
}

fun Context.space(widthDp: Number = 0, heightDp: Number = 0): View = View(this).apply {
    layoutParams = LinearLayout.LayoutParams(dp(widthDp), dp(heightDp))
}

/** Weighted filler for a horizontal LinearLayout. */
fun Context.spring(): View = View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }

fun lp(width: Int = MATCH, height: Int = WRAP, weight: Float = 0f, block: LinearLayout.LayoutParams.() -> Unit = {}) =
    LinearLayout.LayoutParams(width, height, weight).apply(block)

fun flp(width: Int = MATCH, height: Int = MATCH, gravity: Int = Gravity.NO_GRAVITY, block: FrameLayout.LayoutParams.() -> Unit = {}) =
    FrameLayout.LayoutParams(width, height, gravity).apply(block)

fun LinearLayout.LayoutParams.margins(context: Context, start: Number = 0, top: Number = 0, end: Number = 0, bottom: Number = 0) = apply {
    leftMargin = context.dp(start); topMargin = context.dp(top); rightMargin = context.dp(end); bottomMargin = context.dp(bottom)
}

fun View.padDp(all: Number) = setPadding(dp(all), dp(all), dp(all), dp(all))
fun View.padDp(h: Number, v: Number) = setPadding(dp(h), dp(v), dp(h), dp(v))
fun View.padDp(start: Number, top: Number, end: Number, bottom: Number) = setPadding(dp(start), dp(top), dp(end), dp(bottom))

fun Context.vScroll(child: View, block: ScrollView.() -> Unit = {}) = ScrollView(this).apply {
    isFillViewport = true
    addView(child, FrameLayout.LayoutParams(MATCH, WRAP))
    block()
}

fun Context.hScroll(child: View) = HorizontalScrollView(this).apply {
    isHorizontalScrollBarEnabled = false
    addView(child, FrameLayout.LayoutParams(WRAP, WRAP))
}

/**
 * Primary button (Done, Duplicate, OK, Save …): blue gradient pill with white bold text; grey while disabled.
 * The name is kept from the first design, when primary buttons were black.
 */
fun Context.blackButton(label: String, onClick: () -> Unit): TextView = text(label, 15, UiColors.OnColor, bold = true, maxLines = 1) {
    gravity = Gravity.CENTER
    padDp(14, 0)
    background = primaryBackground(this@blackButton)
    layoutParams = lp(MATCH, dp(44))
    onClick(onClick)
}

/** Same as [blackButton]. */
fun Context.primaryButton(label: String, onClick: () -> Unit): TextView = blackButton(label, onClick)

/** Outlined button (Cancel, Reset): white with a light border, dark text. */
fun Context.outlineButton(label: String, color: Int = UiColors.Title, heightDp: Number = 44, sizeSp: Number = 15, onClick: () -> Unit) =
    text(label, sizeSp, color, bold = color != UiColors.Title, maxLines = 1) {
        gravity = Gravity.CENTER
        padDp(10, 0)
        background = pressable(UiColors.White, BUTTON_RADIUS, if (color == UiColors.Title) UiColors.Border else color, 1.2f)
        layoutParams = lp(MATCH, dp(heightDp))
        onClick(onClick)
    }

/** Soft button: tinted fill (light blue by default) with coloured bold text, for secondary actions. */
fun Context.softButton(label: String, fg: Int = UiColors.Blue, bg: Int = UiColors.SoftBlue, heightDp: Number = 44, sizeSp: Number = 15, onClick: () -> Unit) =
    text(label, sizeSp, fg, bold = true, maxLines = 1) {
        gravity = Gravity.CENTER
        padDp(12, 0)
        background = pressable(bg, BUTTON_RADIUS)
        layoutParams = lp(MATCH, dp(heightDp))
        onClick(onClick)
    }

/** Cancel + primary (black) buttons side by side, with a divider above (modal footers). */
fun Context.footerButtons(cancel: String, ok: String, onCancel: () -> Unit, onOk: () -> Unit): Pair<LinearLayout, TextView> {
    lateinit var okButton: TextView
    val row = horizontal {
        padDp(12, 8)
        addView(outlineButton(cancel, onClick = onCancel), lp(0, dp(44), 1f))
        addView(space(widthDp = 10))
        okButton = blackButton(ok, onOk)
        addView(okButton, lp(0, dp(44), 1f))
    }
    return row to okButton
}

/** Plain text field (no Material box) for compact inputs; [onChange] gets every edit. */
fun Context.plainField(
    hint: String,
    sizeSp: Number = 14,
    inputType: Int = InputType.TYPE_CLASS_TEXT,
    singleLine: Boolean = true,
    onChange: (String) -> Unit = {},
): EditText = AppCompatEditText(this).apply {
    this.hint = hint
    setHintTextColor(UiColors.Placeholder)
    setTextColor(UiColors.Title)
    typeface = AppFonts.regular(context)
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp.toFloat())
    this.inputType = inputType
    if (singleLine) setSingleLine(true) else { minLines = 2; gravity = Gravity.TOP or Gravity.START }
    background = null
    setPadding(0, 0, 0, 0)
    addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) = onChange(s?.toString().orEmpty())
    })
}

/** Soft filled box holding an input (turns red on error). */
fun Context.inputBox(field: View, minHeightDp: Number = 44, block: LinearLayout.() -> Unit = {}): LinearLayout = horizontal {
    minimumHeight = dp(minHeightDp)
    padDp(12, 6)
    background = roundedDp(UiColors.Field, 12, UiColors.Border)
    block()
    addView(field, lp(0, WRAP, 1f))
}

fun LinearLayout.setError(error: Boolean) {
    background = context.roundedDp(if (error) UiColors.SoftRed else UiColors.Field, 12, if (error) UiColors.Price else UiColors.Border)
}

/** Replaces the field's text without moving the cursor to the start when nothing changed. */
fun EditText.setTextKeepCursor(value: String) {
    if (text?.toString() == value) return
    setText(value)
    setSelection(value.length)
}

fun View.hideKeyboard() {
    (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(windowToken, 0)
}

fun View.showKeyboard() {
    requestFocus()
    post {
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
    }
}

/** Small pill label (status chips). */
fun Context.chip(label: String, fg: Int, bg: Int, sizeSp: Number = 10, radiusDp: Number = 20): TextView =
    text(label, sizeSp, fg, bold = true, maxLines = 1) {
        padDp(8, 2)
        background = roundedDp(bg, radiusDp)
    }
