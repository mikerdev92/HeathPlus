package com.healthplus.app.ui.components

import com.healthplus.app.ui.kit.AppFonts
import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import com.google.android.material.chip.Chip
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.healthplus.app.R
import com.healthplus.app.domain.AppLanguage
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.text

/**
 * Background for the sign-in and register screens (Details/Assets/Auth_back.png) with [content] on top.
 */
fun Context.authBackground(content: View): View = frame {
    addView(ImageView(context).apply {
        setImageResource(R.drawable.auth_background)
        scaleType = ImageView.ScaleType.CENTER_CROP
    }, flp())
    // Dark theme: dim the bright picture so the page's light text reads on it.
    if (UiColors.dark) addView(android.view.View(context).apply { setBackgroundColor(0xE00B1220.toInt()) }, flp())
    addView(content, flp())
}

/** Outlined single-line field with a label, and an error or hint underneath. */
class FormField(context: Context, label: String, hint: String? = null, password: Boolean = false,
                inputType: Int = InputType.TYPE_CLASS_TEXT, last: Boolean = false, onChange: (String) -> Unit) {
    val layout = TextInputLayout(context, null, com.google.android.material.R.attr.textInputOutlinedStyle).apply {
        boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
        setBoxBackgroundColor(ContextCompat.getColor(context, R.color.hp_auth_field))
        this.hint = label
        if (hint != null) helperText = hint
        if (password) endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
    }
    val edit = TextInputEditText(layout.context).apply {
        setSingleLine(true)
        this.inputType = if (password) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD else inputType
        // A password input type switches to monospace (text and hint): keep Poppins.
        typeface = AppFonts.regular(context)
        imeOptions = if (last) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_NEXT
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = onChange(s?.toString().orEmpty())
        })
    }
    private val hintText = hint

    init {
        layout.addView(edit, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    /** Shows [message] as the error, or the hint again when null. */
    fun setError(message: String?) {
        if (message == null) {
            layout.error = null
            layout.isErrorEnabled = false
            if (hintText != null) layout.helperText = hintText
        } else {
            layout.error = message
        }
    }

    /** Sets the text when the state changed it (e.g. upper-casing), keeping the cursor at the end. */
    fun setValue(value: String) {
        if (edit.text?.toString() == value) return
        edit.setText(value)
        edit.setSelection(value.length)
    }
}

/** Theme: System / Light / Dark chips; choosing one recreates the screen in that theme. */
fun Context.themeSwitcher(): View = horizontal {
    val current = com.healthplus.app.domain.AppTheme.current(context)
    addView(text(getString(R.string.theme), 14, UiColors.Title))
    listOf(
        com.healthplus.app.domain.AppTheme.SYSTEM to R.string.theme_system,
        com.healthplus.app.domain.AppTheme.LIGHT to R.string.theme_light,
        com.healthplus.app.domain.AppTheme.DARK to R.string.theme_dark,
    ).forEach { (theme, label) ->
        addView(Chip(context).apply {
            text = getString(label)
            isCheckable = true
            isChecked = current == theme
            setTextColor(ContextCompat.getColor(context, R.color.hp_title))
            setOnClickListener { if (theme != current) com.healthplus.app.domain.AppTheme.apply(context, theme) else isChecked = true }
        }, lp(WRAP, WRAP).apply { leftMargin = dp(8) })
    }
}

/** Language: English / 简体中文 chips; switching recreates the screen in the chosen language. */
fun Context.languageSwitcher(): View = horizontal {
    val current = AppLanguage.current()
    addView(text(getString(R.string.language), 14, UiColors.Title))
    listOf(AppLanguage.ENGLISH to R.string.language_en, AppLanguage.CHINESE to R.string.language_zh).forEach { (lang, label) ->
        addView(Chip(context).apply {
            text = getString(label)
            isCheckable = true
            isChecked = current == lang
            setTextColor(ContextCompat.getColor(context, R.color.hp_title))
            setOnClickListener { if (lang != current) AppLanguage.apply(lang) else isChecked = true }
        }, lp(WRAP, WRAP).apply { leftMargin = dp(8) })
    }
}
