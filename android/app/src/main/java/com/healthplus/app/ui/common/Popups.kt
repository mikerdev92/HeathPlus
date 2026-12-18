package com.healthplus.app.ui.common

import com.healthplus.app.ui.kit.iconBadge
import android.widget.PopupWindow
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.annotation.DrawableRes
import androidx.appcompat.app.AppCompatDialog
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.healthplus.app.R
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.MaxHeightFrame
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.chip
import com.healthplus.app.ui.kit.circle
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.screenHeight
import com.healthplus.app.ui.kit.screenWidth
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical

/**
 * Bottom sheet (white, no drag handle, opened fully) holding [content], at most two thirds of the screen high.
 * It is its own window, so it shows above whatever is open below it (the sidebar included).
 */
fun Context.bottomSheet(content: View, onDismiss: () -> Unit = {}): BottomSheetDialog {
    val dialog = BottomSheetDialog(this)
    val holder = MaxHeightFrame(this, screenHeight() * 2 / 3).apply { addView(content, FrameLayout.LayoutParams(MATCH, WRAP)) }
    dialog.setContentView(holder)
    dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
    dialog.behavior.skipCollapsed = true
    dialog.setOnDismissListener { onDismiss() }
    dialog.show()
    return dialog
}

/**
 * Centred confirmation pop-up: an icon in a tinted circle, the question (and optional detail) below it,
 * then Cancel and the confirm button side by side.
 */
fun Context.confirmPopup(
    @DrawableRes icon: Int,
    message: String,
    confirmLabel: String,
    cancelLabel: String,
    onConfirm: () -> Unit,
    detail: String? = null,
    accent: Int = UiColors.Price,
    onDismiss: () -> Unit = {},
): Dialog {
    val dialog = AppCompatDialog(this, R.style.HealthPlus_PopupDialog)
    val tintedBg = Color.argb(31, Color.red(accent), Color.green(accent), Color.blue(accent))
    val body = vertical {
        gravity = Gravity.CENTER_HORIZONTAL
        background = roundedDp(UiColors.White, 24)
        padDp(22, 28, 22, 20)
        addView(frame {
            background = circle(tintedBg)
            addView(icon(icon, accent, 32), flp(dp(32), dp(32), Gravity.CENTER))
        }, lp(dp(68), dp(68)))
        addView(text(message, 16, UiColors.Title, bold = true) { gravity = Gravity.CENTER }, lp().apply { topMargin = dp(16) })
        if (detail != null) {
            addView(text(detail, 13, UiColors.Grey, maxLines = 2) { gravity = Gravity.CENTER }, lp().apply { topMargin = dp(6) })
        }
        val (buttons, ok) = footerButtons(cancelLabel, confirmLabel, onCancel = { dialog.dismiss() }, onOk = {
            dialog.dismiss()
            onConfirm()
        })
        ok.background = if (accent == UiColors.Blue) com.healthplus.app.ui.kit.primaryBackground(context)
        else pressable(accent, com.healthplus.app.ui.kit.BUTTON_RADIUS)
        buttons.setPadding(0, 0, 0, 0)
        addView(buttons, lp().apply { topMargin = dp(20) })
    }
    dialog.setContentView(body)
    dialog.window?.setLayout(screenWidth() - dp(64), WRAP)
    dialog.setOnDismissListener { onDismiss() }
    dialog.show()
    return dialog
}

/**
 * Sidebar that comes in from the right over a dimmed full screen ([widthFraction] of the width).
 * Tapping the dimmed part or Back closes it.
 */
fun Context.endSheet(content: View, widthFraction: Float = 0.8f, onDismiss: () -> Unit = {}): Dialog {
    val dialog = AppCompatDialog(this, R.style.HealthPlus_EndSheetDialog)
    val root = frame {
        setBackgroundColor(0x73000000)
        onClick { dialog.dismiss() }
        addView(vertical {
            setBackgroundColor(UiColors.White)
            isClickable = true // taps inside do not close it
            addView(content, lp(MATCH, MATCH))
        }, flp((screenWidth() * widthFraction).toInt(), MATCH, Gravity.END))
    }
    dialog.setContentView(root)
    dialog.window?.setLayout(MATCH, MATCH)
    dialog.setOnDismissListener { onDismiss() }
    dialog.show()
    return dialog
}

/**
 * Modal used across the main pages: a dimmed backdrop over the whole page (header and bottom bar included)
 * and a full-width white card exactly covering the page's main area ([area]). Back, or a tap on the backdrop when
 * [dismissOnBackdrop], calls [onDismiss]. Returns a handle to close it.
 */
class MainAreaModal(
    private val activity: ComponentActivity,
    area: View,
    content: View,
    dismissOnBackdrop: Boolean,
    private val onDismiss: () -> Unit,
) {
    private val root = activity.findViewById<ViewGroup>(android.R.id.content)
    private val overlay: FrameLayout
    private val back = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() = dismiss()
    }

    init {
        val rootPos = IntArray(2).also { root.getLocationOnScreen(it) }
        val areaPos = IntArray(2).also { area.getLocationOnScreen(it) }
        overlay = activity.frame {
            setBackgroundColor(0x73000000)
            isClickable = true
            if (dismissOnBackdrop) onClick { dismiss() }
            // The card is as tall as its content, at most the main area, centred in it.
            addView(activity.frame {
                addView(MaxHeightFrame(activity, area.height).apply {
                    background = activity.roundedDp(UiColors.White, 16)
                    isClickable = true
                    addView(content, flp(MATCH, WRAP))
                }, flp(MATCH, WRAP, Gravity.CENTER_VERTICAL) { leftMargin = dp(12); rightMargin = dp(12) })
            }, flp(MATCH, area.height) { topMargin = areaPos[1] - rootPos[1] })
        }
        root.addView(overlay, FrameLayout.LayoutParams(MATCH, MATCH))
        activity.onBackPressedDispatcher.addCallback(back)
        // Keyboard: let the window resize so the card's fields stay visible.
        activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }

    fun dismiss() {
        if (overlay.parent == null) return
        root.removeView(overlay)
        back.remove()
        onDismiss()
    }

    /** Removes the modal without calling onDismiss (the page is going away). */
    fun detach() {
        if (overlay.parent == null) return
        root.removeView(overlay)
        back.remove()
    }
}

/** Status chip colours shared by the product pages. */
fun Context.statusChip(label: String, fg: Int, bg: Int) = chip(label, fg, bg)

/** Row with an icon, label, optional count and ">" used in sheets and the sidebar sheet. */
fun Context.sheetRow(@DrawableRes iconRes: Int, label: String, trailing: String? = null, onClick: () -> Unit): LinearLayout =
    horizontal {
        padDp(16, 10)
        background = com.healthplus.app.ui.kit.selectable(context)
        onClick(onClick)
        addView(iconBadge(iconRes, UiColors.Blue, UiColors.SoftBlue, 40, 20, radiusDp = 12))
        addView(text(label, 15, UiColors.Title), lp(0, WRAP, 1f).apply { leftMargin = dp(14) })
        if (trailing != null) addView(text(trailing, 15, UiColors.Title, bold = true))
        addView(icon(R.drawable.ic_tb_chevron_right, UiColors.Grey, 18), lp(dp(18), dp(18)).apply { leftMargin = dp(6) })
    }

/** Dark tooltip with [message] just below [anchor]; tapping anywhere closes it. */
fun Context.showTooltip(anchor: View, message: String): PopupWindow {
    val tip = text(message, 13, UiColors.OnColor) {
        background = roundedDp(0xF00F172A.toInt(), 10)
        padDp(10, 6)
        maxWidth = resources.displayMetrics.widthPixels * 3 / 4
    }
    return PopupWindow(tip, WRAP, WRAP, true).apply {
        isOutsideTouchable = true
        setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0))
        showAsDropDown(anchor)
    }
}
