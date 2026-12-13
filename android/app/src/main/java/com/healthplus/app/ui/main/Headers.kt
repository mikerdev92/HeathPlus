package com.healthplus.app.ui.main

import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.healthplus.app.R
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.circle
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.selectableBorderless
import com.healthplus.app.ui.kit.setTextKeepCursor
import com.healthplus.app.ui.kit.showKeyboard
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical

/** A built header with its title view (so a page can change the title). */
class Header(val view: View, val title: TextView?)

/**
 * White header for Home and the other non-Notice pages: sidebar (menu) button on the left, or a back arrow when
 * [onBack] is set; page name; optional [actions] on the right (e.g. shop balance on Home).
 */
fun Context.whiteHeader(title: String, onMenu: () -> Unit, actions: List<View> = emptyList(), onBack: (() -> Unit)? = null): Header {
    lateinit var titleView: TextView
    val view = vertical {
        setBackgroundColor(UiColors.White)
        addView(horizontal {
            padDp(4, 0, 12, 0)
            if (onBack != null) {
                addView(circleArrowButton(left = true, getString(R.string.back), UiColors.Title, onClick = onBack))
            } else {
                addView(iconButton(R.drawable.ic_tb_menu_2, UiColors.Title, getString(R.string.open_menu), onClick = onMenu))
            }
            titleView = text(title, 18, UiColors.Title, bold = true, maxLines = 1)
            addView(titleView, lp(0, WRAP, 1f).apply { leftMargin = dp(4); rightMargin = dp(4) })
            actions.forEach { addView(it) }
        }, lp(MATCH, dp(56)))
        addView(divider())
    }
    return Header(view, titleView)
}

/** White header in search mode: back arrow (closes search) and a borderless search field, focused on open. */
fun Context.whiteSearchHeader(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    placeholder: String,
    onSearch: () -> Unit = {},
): Header {
    val field = searchField(placeholder, UiColors.Title, UiColors.Grey, onQueryChange, onSearch)
    field.setTextKeepCursor(query)
    val view = vertical {
        setBackgroundColor(UiColors.White)
        addView(horizontal {
            padDp(4, 0, 12, 0)
            addView(circleArrowButton(left = true, getString(R.string.close_search), UiColors.Title, onClick = onClose))
            addView(icon(R.drawable.ic_tb_search, UiColors.Grey, 18))
            addView(field, lp(0, WRAP, 1f).apply { leftMargin = dp(8) })
        }, lp(MATCH, dp(56)))
        addView(divider())
    }
    field.showKeyboard()
    return Header(view, null)
}

/** Blue header (Notice pages): round back button on the left, centred title, [actions] on the right. */
fun Context.blueHeader(title: String, onBack: () -> Unit, actions: List<View> = emptyList()): Header {
    lateinit var titleView: TextView
    val view = horizontal {
        setBackgroundColor(UiColors.Blue)
        padDp(8, 0)
        addView(circleArrowButton(left = true, description = getString(R.string.back), onClick = onBack))
        titleView = text(title, 18, UiColors.White, bold = true, maxLines = 1) { gravity = Gravity.CENTER }
        addView(titleView, lp(0, WRAP, 1f).apply { leftMargin = dp(8); rightMargin = dp(8) })
        actions.forEach { addView(it) }
        // Balance the back button so the title stays centred when there are no actions.
        if (actions.isEmpty()) addView(View(context), lp(dp(48), dp(48)))
        minimumHeight = dp(56)
    }
    view.layoutParams = LinearLayout.LayoutParams(MATCH, dp(56))
    return Header(view, titleView)
}

/** Blue header in search mode: back (closes search) and a search field in the header colour. */
fun Context.blueSearchHeader(query: String, onQueryChange: (String) -> Unit, onClose: () -> Unit, placeholder: String): Header {
    val field = searchField(placeholder, UiColors.White, 0xB3FFFFFF.toInt(), onQueryChange, onSearch = {})
    field.setTextKeepCursor(query)
    val view = horizontal {
        setBackgroundColor(UiColors.Blue)
        padDp(8, 0, 12, 0)
        addView(circleArrowButton(left = true, description = getString(R.string.close_search), onClick = onClose))
        addView(icon(R.drawable.ic_tb_search, UiColors.White, 20), lp(dp(20), dp(20)).apply { leftMargin = dp(4) })
        addView(field, lp(0, WRAP, 1f).apply { leftMargin = dp(10) })
    }
    view.layoutParams = LinearLayout.LayoutParams(MATCH, dp(56))
    field.showKeyboard()
    return Header(view, null)
}

private fun Context.searchField(
    placeholder: String,
    textColor: Int,
    hintColor: Int,
    onChange: (String) -> Unit,
    onSearch: () -> Unit,
): EditText = plainField(placeholder, 15, InputType.TYPE_CLASS_TEXT, onChange = onChange).apply {
    setTextColor(textColor)
    setHintTextColor(hintColor)
    imeOptions = EditorInfo.IME_ACTION_SEARCH
    setOnEditorActionListener { _, actionId, event ->
        if (actionId == EditorInfo.IME_ACTION_SEARCH || event?.keyCode == KeyEvent.KEYCODE_ENTER) {
            onSearch(); true
        } else false
    }
}

/** "<" or ">" inside a circle: every back button (white on the blue header, dark on white headers). */
fun Context.circleArrowButton(left: Boolean, description: String, color: Int = UiColors.White, onClick: () -> Unit): View = frame {
    layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
    background = selectableBorderless(context)
    isClickable = true
    contentDescription = description
    setOnClickListener { onClick() }
    addView(frame {
        background = circle(0, color, dp(1.5f))
        addView(
            icon(if (left) R.drawable.ic_tb_chevron_left else R.drawable.ic_tb_chevron_right, color, 24),
            flp(dp(24), dp(24), Gravity.CENTER),
        )
    }, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
}

/** Plain white "<" or ">" (previous / next notice); faded while disabled. */
fun Context.arrowIconButton(left: Boolean, description: String, onClick: () -> Unit): View =
    iconButton(
        if (left) R.drawable.ic_tb_chevron_left else R.drawable.ic_tb_chevron_right,
        UiColors.White, description, 28, onClick,
    )

/** Header icon button that opens a header search field. */
fun Context.headerSearchButton(tint: Int, onClick: () -> Unit): View =
    iconButton(R.drawable.ic_tb_search, tint, getString(R.string.search), onClick = onClick)
