package com.healthplus.app.ui.store

import android.app.Dialog
import android.content.Context
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDialog
import com.healthplus.app.R
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.shop.StoreProductDto
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.ui.kit.BUTTON_RADIUS
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.asCard
import com.healthplus.app.ui.kit.asPressableCard
import com.healthplus.app.ui.kit.circle
import com.healthplus.app.ui.kit.elevate
import com.healthplus.app.ui.kit.PhotoSize
import com.healthplus.app.ui.kit.mediaUrl
import com.healthplus.app.ui.kit.primaryBackground
import com.healthplus.app.ui.kit.productPhoto
import com.healthplus.app.ui.kit.tag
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
import com.healthplus.app.ui.kit.tone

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
    ProductKind.VITAMIN -> Triple(tone(0xFFFFF4E0.toInt()), tone(0xFFEA8A00.toInt()), R.drawable.ic_tb_pill)
    ProductKind.DEVICE -> Triple(tone(0xFFE8F0FF.toInt()), tone(0xFF2563EB.toInt()), R.drawable.ic_tb_device_mobile)
    ProductKind.MASK -> Triple(tone(0xFFE3F7EF.toInt()), tone(0xFF12A26E.toInt()), R.drawable.ic_tb_mask)
    ProductKind.CARE -> Triple(tone(0xFFE6F5FB.toInt()), tone(0xFF0891B2.toInt()), R.drawable.ic_tb_droplet)
    ProductKind.MEDICINE, null -> Triple(tone(0xFFFDECEE.toInt()), tone(0xFFE11D48.toInt()), R.drawable.ic_tb_vaccine)
}

/** The product photo (whole package on white), or a soft-coloured placeholder with its kind's icon. */
internal fun Context.storeImage(kind: String, imageUrl: String?, iconDp: Int = 36, radiusDp: Int = 12, size: PhotoSize = PhotoSize.SMALL): View {
    if (mediaUrl(imageUrl) != null) return productPhoto(imageUrl, radiusDp, size = size)
    val (bg, fg, icon) = kindStyle(kind)
    return frame {
        background = roundedDp(bg, radiusDp)
        addView(icon(icon, fg, iconDp), flp(dp(iconDp), dp(iconDp), Gravity.CENTER))
    }
}

/** Product details: swipe or tap the sides to move through the listing's pictures. */
internal fun Context.productImageSlide(kind: String, urls: List<String>): View {
    val photos = urls.filter { mediaUrl(it) != null }.distinct()
    if (photos.size <= 1) {
        return frame {
            setBackgroundColor(UiColors.White)
            addView(storeImage(kind, photos.firstOrNull(), 96, 0, PhotoSize.MEDIUM).apply { if (this is ImageView) padDp(24, 16, 24, 36) }, flp())
        }
    }
    val host = this
    val stage = frame { setBackgroundColor(UiColors.White) }
    val dots = horizontal { gravity = Gravity.CENTER }
    var index = 0
    fun show() {
        stage.removeAllViews()
        val img = productPhoto(photos[index], 0, 0, PhotoSize.MEDIUM).apply { padDp(24, 16, 24, 36); isClickable = false }
        stage.addView(img, flp())
        dots.removeAllViews()
        photos.forEachIndexed { i, _ ->
            dots.addView(View(host).apply {
                background = circle(if (i == index) UiColors.Blue else UiColors.Border)
            }, lp(dp(6), dp(6)).apply { leftMargin = dp(3); rightMargin = dp(3) })
        }
    }
    val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            if (kotlin.math.abs(velocityX) < kotlin.math.abs(velocityY) || kotlin.math.abs(velocityX) < 400) return false
            index = if (velocityX < 0) (index + 1) % photos.size else (index - 1 + photos.size) % photos.size
            show()
            return true
        }
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            val w = stage.width.takeIf { it > 0 } ?: return false
            index = if (e.x > w / 2f) (index + 1) % photos.size else (index - 1 + photos.size) % photos.size
            show()
            return true
        }
    })
    stage.setOnTouchListener { _, e -> detector.onTouchEvent(e) }
    show()
    return vertical {
        addView(stage, lp(MATCH, dp(320)))
        addView(dots, lp(MATCH, WRAP).apply { topMargin = dp(-24); bottomMargin = dp(12) })
    }
}

/**
 * Grid card: square picture with the kind tag (and a heart when saved), name (2 lines), price with the sold count,
 * rating and shop. Sold-out products are dimmed with a tag.
 */
internal fun Context.productCard(p: StoreProductDto, onClick: () -> Unit): View = vertical {
    asPressableCard(16, 3)
    onClick(onClick)
    val (kindBg, kindFg, _) = kindStyle(p.kind)
    addView(frame {
        addView(storeImage(p.kind, p.imageUrl, 48, 14), flp())
        addView(tag(context.getString(kindLabel(p.kind)), kindFg, kindBg), flp(WRAP, WRAP, Gravity.TOP or Gravity.START) { leftMargin = dp(8); topMargin = dp(8) })
        if (p.favorite) addView(frame {
            background = circle(UiColors.White)
            elevate(2)
            addView(icon(R.drawable.ic_tb_heart_filled, UiColors.Price, 14), flp(dp(14), dp(14), Gravity.CENTER))
        }, flp(dp(26), dp(26), Gravity.TOP or Gravity.END) { rightMargin = dp(8); topMargin = dp(8) })
        if (p.stock <= 0) {
            addView(View(context).apply { background = roundedDp(0x99FFFFFF.toInt(), 14) }, flp())
            addView(tag(context.getString(R.string.sp_out_of_stock), UiColors.OnColor, 0xCC0F172A.toInt()), flp(WRAP, WRAP, Gravity.CENTER))
        }
    }, lp(MATCH, dp(150)).apply { leftMargin = dp(6); rightMargin = dp(6); topMargin = dp(6) })
    addView(vertical {
        padDp(12, 8, 12, 12)
        addView(text(p.name, 13, UiColors.Title, bold = true, maxLines = 2) { minLines = 2; setLineSpacing(0f, 1.05f) })
        addView(horizontal {
            gravity = Gravity.BOTTOM
            addView(priceText(p.price, 17), lp(0, WRAP, 1f))
            addView(text(context.getString(R.string.sp_sold, p.sales), 10, UiColors.Grey, maxLines = 1), lp(WRAP, WRAP).apply { bottomMargin = dp(3) })
        }, lp().apply { topMargin = dp(6) })
        addView(horizontal {
            addView(icon(R.drawable.ic_tb_building_store, UiColors.Placeholder, 12))
            addView(text(p.shopName, 11, UiColors.Grey, maxLines = 1), lp(0, WRAP, 1f).apply { leftMargin = dp(4) })
            p.rating?.let { r ->
                addView(text(String.format(Locale.ROOT, "★ %.1f", r), 11, UiColors.Amber, bold = true, maxLines = 1))
            }
        }, lp().apply { topMargin = dp(4) })
    })
}

/** "¥128.00" with a smaller currency sign and cents, in the price colour. */
internal fun Context.priceText(v: Double, sizeSp: Int, color: Int = UiColors.Price): TextView {
    val whole = String.format(Locale.ROOT, "%,d", v.toLong())
    val cents = String.format(Locale.ROOT, ".%02d", Math.round((v - v.toLong()) * 100).coerceIn(0, 99))
    val s = android.text.SpannableString("¥$whole$cents")
    val small = android.text.style.RelativeSizeSpan(0.68f)
    s.setSpan(small, 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    s.setSpan(android.text.style.RelativeSizeSpan(0.68f), 1 + whole.length, s.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    return text(s, sizeSp, color, bold = true, maxLines = 1)
}

/** Two cards per row. */
internal fun Context.productGrid(items: List<StoreProductDto>, onOpen: (StoreProductDto) -> Unit): LinearLayout = vertical {
    items.chunked(2).forEachIndexed { i, row ->
        addView(horizontal {
            gravity = Gravity.TOP
            row.forEachIndexed { j, p ->
                addView(productCard(p) { onOpen(p) }, lp(0, WRAP, 1f).apply { if (j == 1) leftMargin = dp(12) })
            }
            if (row.size == 1) addView(View(context), lp(0, 1, 1f).apply { leftMargin = dp(12) })
        }, lp().apply { if (i > 0) topMargin = dp(12) })
    }
}

/** − count + ; [onChange] gets the new count (kept between [min] and [max]). */
internal fun Context.stepper(value: Int, min: Int, max: Int, enabled: Boolean = true, onChange: (Int) -> Unit): LinearLayout = horizontal {
    background = roundedDp(UiColors.PageGrey, 18)
    padDp(3)
    fun button(icon: Int, active: Boolean, change: Int) = frame {
        background = circle(if (active) UiColors.White else UiColors.PageGrey)
        if (active) elevate(1)
        addView(icon(icon, if (active) UiColors.Blue else UiColors.Disabled, 14), flp(dp(14), dp(14), Gravity.CENTER))
        if (active) onClick { onChange((value + change).coerceIn(min, max)) }
    }
    addView(button(R.drawable.ic_tb_minus, enabled && value > min, -1), lp(dp(30), dp(30)))
    addView(text(value.toString(), 14, UiColors.Title, bold = true, maxLines = 1) { gravity = Gravity.CENTER }, lp(dp(38), WRAP))
    addView(button(R.drawable.ic_tb_plus, enabled && value < max, +1), lp(dp(30), dp(30)))
}

/** White section card. */
internal fun Context.card(block: LinearLayout.() -> Unit): LinearLayout = vertical {
    asCard(16, 1)
    padDp(16, 14)
    block()
}

/** Pill-shaped choice (filters, delivery / payment method, options). */
internal fun Context.choiceChip(label: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit): TextView =
    text(label, 13, if (!enabled) UiColors.Disabled else if (selected) UiColors.OnColor else UiColors.Body, bold = selected, maxLines = 1) {
        gravity = Gravity.CENTER
        padDp(14, 7)
        background = if (selected) primaryBackground(context) else roundedDp(if (enabled) UiColors.White else UiColors.PageGrey, BUTTON_RADIUS, UiColors.Border)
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
    "TOO_MANY_QUESTIONS" -> R.string.qa_too_many
    "RETURN_NOT_ALLOWED" -> R.string.se_return_not_allowed
    "RETURN_PENDING" -> R.string.se_return_pending
    "TOO_MANY_RETURNED" -> R.string.se_too_many_returned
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
        background = roundedDp(UiColors.White, 20)
        padDp(20, 22, 20, 14)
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
