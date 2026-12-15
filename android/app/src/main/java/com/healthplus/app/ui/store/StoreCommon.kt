package com.healthplus.app.ui.store

import android.app.Dialog
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDialog
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.healthplus.app.R
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.shop.StoreProductDto
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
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
import com.healthplus.app.ui.kit.screenWidth
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.messageRes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal fun money(v: Double): String = "¥" + String.format(Locale.ROOT, "%,.2f", v)

internal fun kindOf(name: String): ProductKind? = runCatching { ProductKind.valueOf(name) }.getOrNull()

@StringRes
internal fun kindLabel(name: String): Int = when (kindOf(name)) {
    ProductKind.VITAMIN -> R.string.kind_vitamin
    ProductKind.DEVICE -> R.string.kind_device
    ProductKind.MASK -> R.string.kind_mask
    ProductKind.CARE -> R.string.kind_care
    ProductKind.MEDICINE -> R.string.kind_medicine
    null -> R.string.ut_categories
}

/** Background, foreground and icon of a product kind (the placeholder when a product has no photo). */
internal fun kindStyle(name: String): Triple<Int, Int, Int> = when (kindOf(name)) {
    ProductKind.VITAMIN -> Triple(0xFFFFF3E0.toInt(), 0xFFF08C00.toInt(), R.drawable.ic_tb_pill)
    ProductKind.DEVICE -> Triple(0xFFE7F0FF.toInt(), 0xFF1C6DD0.toInt(), R.drawable.ic_tb_device_mobile)
    ProductKind.MASK -> Triple(0xFFE6F7F1.toInt(), 0xFF1F9D6B.toInt(), R.drawable.ic_tb_mask)
    ProductKind.CARE -> Triple(0xFFEAF6FB.toInt(), 0xFF1A8FBF.toInt(), R.drawable.ic_tb_droplet)
    ProductKind.MEDICINE, null -> Triple(0xFFFDECEC.toInt(), 0xFFD9433F.toInt(), R.drawable.ic_tb_vaccine)
}

/** The product photo, or a soft-coloured placeholder with its kind's icon. */
internal fun Context.storeImage(kind: String, imageUrl: String?, iconDp: Int = 36, radiusDp: Int = 8): View {
    if (imageUrl != null) {
        return ImageView(this).also { Glide.with(it).load(imageUrl).transform(CenterCrop(), RoundedCorners(dp(radiusDp))).into(it) }
    }
    val (bg, fg, icon) = kindStyle(kind)
    return frame {
        background = roundedDp(bg, radiusDp)
        addView(icon(icon, fg, iconDp), flp(dp(iconDp), dp(iconDp), Gravity.CENTER))
    }
}

/** Grid card: picture, name (2 lines), price, sold count and shop. */
internal fun Context.productCard(p: StoreProductDto, onClick: () -> Unit): View = vertical {
    background = pressable(UiColors.White, 8)
    onClick(onClick)
    addView(storeImage(p.kind, p.imageUrl, 44), lp(MATCH, dp(132)))
    addView(vertical {
        padDp(10, 8, 10, 10)
        addView(text(p.name, 13, UiColors.Title, maxLines = 2) { minLines = 2 })
        addView(horizontal {
            addView(text(money(p.price), 15, UiColors.Price, bold = true, maxLines = 1), lp(0, WRAP, 1f))
            if (p.favorite) addView(icon(R.drawable.ic_tb_heart_filled, UiColors.Price, 14))
        }, lp().apply { topMargin = dp(4) })
        addView(text(
            listOfNotNull(
                context.getString(R.string.sp_sold, p.sales),
                p.rating?.let { String.format(Locale.ROOT, "★ %.1f", it) },
            ).joinToString("  ·  "), 11, UiColors.Grey, maxLines = 1,
        ))
        addView(text(p.shopName, 11, UiColors.Grey, maxLines = 1), lp().apply { topMargin = dp(2) })
        if (p.stock <= 0) addView(text(context.getString(R.string.sp_out_of_stock), 11, UiColors.Price, bold = true, maxLines = 1))
    })
}

/** Two cards per row. */
internal fun Context.productGrid(items: List<StoreProductDto>, onOpen: (StoreProductDto) -> Unit): LinearLayout = vertical {
    items.chunked(2).forEachIndexed { i, row ->
        addView(horizontal {
            gravity = Gravity.TOP
            row.forEachIndexed { j, p ->
                addView(productCard(p) { onOpen(p) }, lp(0, WRAP, 1f).apply { if (j == 1) leftMargin = dp(10) })
            }
            if (row.size == 1) addView(View(context), lp(0, 1, 1f).apply { leftMargin = dp(10) })
        }, lp().apply { if (i > 0) topMargin = dp(10) })
    }
}

/** − count + ; [onChange] gets the new count (kept between [min] and [max]). */
internal fun Context.stepper(value: Int, min: Int, max: Int, enabled: Boolean = true, onChange: (Int) -> Unit): LinearLayout = horizontal {
    background = roundedDp(UiColors.White, 6, UiColors.Border)
    fun button(icon: Int, active: Boolean, change: Int) = frame {
        addView(icon(icon, if (active) UiColors.Title else UiColors.Disabled, 16), flp(dp(16), dp(16), Gravity.CENTER))
        if (active) onClick { onChange((value + change).coerceIn(min, max)) }
    }
    addView(button(R.drawable.ic_tb_minus, enabled && value > min, -1), lp(dp(32), dp(30)))
    addView(text(value.toString(), 14, UiColors.Title, bold = true, maxLines = 1) { gravity = Gravity.CENTER }, lp(dp(40), WRAP))
    addView(button(R.drawable.ic_tb_plus, enabled && value < max, +1), lp(dp(32), dp(30)))
}

/** White section card. */
internal fun Context.card(block: LinearLayout.() -> Unit): LinearLayout = vertical {
    background = roundedDp(UiColors.White, 8)
    padDp(14, 12)
    block()
}

/** Pill-shaped choice (filters, delivery / payment method, options). */
internal fun Context.choiceChip(label: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit): TextView =
    text(label, 13, if (!enabled) UiColors.Disabled else if (selected) UiColors.Blue else UiColors.Title, bold = selected, maxLines = 1) {
        gravity = Gravity.CENTER
        padDp(12, 6)
        background = roundedDp(if (selected) UiColors.SoftBlue else UiColors.White, 16, if (selected) UiColors.Blue else UiColors.Border)
        if (enabled) onClick(onClick)
    }

/** Wrapping rows of views (chips) with [gapDp] between them. */
internal fun Context.flowRows(views: List<View>, perRow: Int, gapDp: Int = 8): LinearLayout = vertical {
    views.chunked(perRow).forEachIndexed { i, row ->
        addView(horizontal {
            row.forEachIndexed { j, v -> addView(v, lp(WRAP, WRAP).apply { if (j > 0) leftMargin = dp(gapDp) }) }
        }, lp().apply { if (i > 0) topMargin = dp(gapDp) })
    }
}

/** Localized reason for a failed store call (stock, options, own shop, order state …). */
@StringRes
internal fun ApiResult.Failure.storeMessage(): Int = when (code) {
    "OUT_OF_STOCK" -> R.string.se_out_of_stock
    "CHOOSE_OPTION" -> R.string.se_choose_option
    "OWN_SHOP" -> R.string.se_own_shop
    "NOT_AVAILABLE", "NOT_FOUND" -> R.string.se_not_available
    "NO_ADDRESS" -> R.string.se_no_address
    "NOTHING_TO_ORDER" -> R.string.se_nothing_to_order
    "BELOW_MIN_COUNT" -> R.string.se_below_min
    "CART_FULL" -> R.string.se_cart_full
    "TOO_MANY_ADDRESSES" -> R.string.se_too_many_addresses
    "INVALID_ORDER_STATE" -> R.string.se_order_state
    else -> messageRes()
}

internal fun Context.toastFailure(r: ApiResult<*>) {
    if (r is ApiResult.Failure) Toast.makeText(this, r.storeMessage(), Toast.LENGTH_SHORT).show()
}

internal fun Context.toast(@StringRes res: Int) = Toast.makeText(this, res, Toast.LENGTH_SHORT).show()

/** Centred form pop-up: title, [content], Cancel and [okLabel]; [onOk] returns false to keep it open (invalid input). */
internal fun Context.formDialog(title: String, content: View, okLabel: String, onOk: (Dialog) -> Unit): Dialog {
    val dialog = AppCompatDialog(this, R.style.HealthPlus_PopupDialog)
    val body = vertical {
        background = roundedDp(UiColors.White, 16)
        padDp(20, 20, 20, 12)
        addView(text(title, 17, UiColors.Title, bold = true))
        addView(vScroll(content), lp(MATCH, WRAP).apply { topMargin = dp(12) })
        val (buttons, _) = footerButtons(getString(R.string.cancel), okLabel, onCancel = { dialog.dismiss() }, onOk = { onOk(dialog) })
        buttons.setPadding(0, dp(12), 0, 0)
        addView(buttons)
    }
    dialog.setContentView(body)
    dialog.window?.setLayout(screenWidth() - dp(40), WRAP)
    dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    dialog.show()
    return dialog
}

/** "2026-12-16 14:05" in the phone's time zone, from an ISO-8601 UTC instant ("2026-12-16T06:05:00.123Z"). */
internal fun shortTime(iso: String?): String {
    if (iso == null) return "-"
    return runCatching {
        val utc = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val date: Date = utc.parse(iso.take(19))!!
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).apply { timeZone = TimeZone.getDefault() }.format(date)
    }.getOrDefault(iso.take(16).replace('T', ' '))
}
