package com.healthplus.app.ui.kit

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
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

/** App colours (same values as the Compose version). */
object UiColors {
    const val Blue = 0xFF1E5BD8.toInt()
    const val PanelRed = 0xFFE57373.toInt()
    const val Title = 0xFF1B1F24.toInt()
    const val Grey = 0xFF8A8F98.toInt()
    const val Divider = 0xFFE6E8EC.toInt()
    const val Border = 0xFFD0D5DC.toInt()
    const val PageGrey = 0xFFF2F4F7.toInt()
    const val SoftBlue = 0xFFEAF0FC.toInt()
    const val Price = 0xFFE5484D.toInt()
    const val Amber = 0xFFF08C00.toInt()
    const val Black = 0xFF111111.toInt()
    const val Disabled = 0xFFC6CBD1.toInt()
    const val Placeholder = 0xFFB8BEC6.toInt()
    const val White = Color.WHITE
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
    if (bold) setTypeface(typeface, Typeface.BOLD)
    if (maxLines != Int.MAX_VALUE) {
        this.maxLines = maxLines
        ellipsize = TextUtils.TruncateAt.END
        if (maxLines == 1) setSingleLine(true)
    }
    block()
}

fun TextView.bold(on: Boolean) = setTypeface(Typeface.create(typeface, if (on) Typeface.BOLD else Typeface.NORMAL))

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

/** Background that darkens while pressed (API 19 has no ripple). */
fun Context.pressable(fill: Int, radiusDp: Number = 0, stroke: Int? = null, strokeDp: Number = 1, pressed: Int = pressedOf(fill)) =
    StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), roundedDp(pressed, radiusDp, stroke, strokeDp))
        addState(intArrayOf(), roundedDp(fill, radiusDp, stroke, strokeDp))
    }

private fun pressedOf(c: Int): Int =
    if (Color.alpha(c) == 0) 0x14000000 else Color.rgb((Color.red(c) * 0.9).toInt(), (Color.green(c) * 0.9).toInt(), (Color.blue(c) * 0.9).toInt())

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

/** Black 40 dp button (Done, Duplicate, OK …); grey while disabled. */
fun Context.blackButton(label: String, onClick: () -> Unit): TextView = text(label, 15, UiColors.White, bold = true, maxLines = 1) {
    gravity = Gravity.CENTER
    padDp(12, 0)
    background = StateListDrawable().apply {
        addState(intArrayOf(-android.R.attr.state_enabled), roundedDp(UiColors.Disabled, 6))
        addState(intArrayOf(android.R.attr.state_pressed), roundedDp(0xFF333333.toInt(), 6))
        addState(intArrayOf(), roundedDp(UiColors.Black, 6))
    }
    layoutParams = lp(MATCH, dp(40))
    onClick(onClick)
}

/** Outlined 40 dp button (Cancel, Reset). */
fun Context.outlineButton(label: String, color: Int = UiColors.Title, heightDp: Number = 40, sizeSp: Number = 15, onClick: () -> Unit) =
    text(label, sizeSp, color, maxLines = 1) {
        gravity = Gravity.CENTER
        padDp(8, 0)
        background = pressable(UiColors.White, 6, UiColors.Border)
        layoutParams = lp(MATCH, dp(heightDp))
        onClick(onClick)
    }

/** Cancel + primary (black) buttons side by side, with a divider above (modal footers). */
fun Context.footerButtons(cancel: String, ok: String, onCancel: () -> Unit, onOk: () -> Unit): Pair<LinearLayout, TextView> {
    lateinit var okButton: TextView
    val row = horizontal {
        padDp(12, 8)
        addView(outlineButton(cancel, onClick = onCancel), lp(0, dp(40), 1f))
        addView(space(widthDp = 8))
        okButton = blackButton(ok, onOk)
        addView(okButton, lp(0, dp(40), 1f))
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

/** Bordered box holding an input (turns red on error). */
fun Context.inputBox(field: View, minHeightDp: Number = 40, block: LinearLayout.() -> Unit = {}): LinearLayout = horizontal {
    minimumHeight = dp(minHeightDp)
    padDp(10, 6)
    background = roundedDp(UiColors.White, 6, UiColors.Border)
    block()
    addView(field, lp(0, WRAP, 1f))
}

fun LinearLayout.setError(error: Boolean) {
    background = context.roundedDp(UiColors.White, 6, if (error) UiColors.Price else UiColors.Border)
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
fun Context.chip(label: String, fg: Int, bg: Int, sizeSp: Number = 10, radiusDp: Number = 4): TextView =
    text(label, sizeSp, fg, bold = true, maxLines = 1) {
        padDp(6, 2)
        background = roundedDp(bg, radiusDp)
    }
