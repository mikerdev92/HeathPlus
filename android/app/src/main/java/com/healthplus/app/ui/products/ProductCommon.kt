package com.healthplus.app.ui.products

import com.healthplus.app.ui.kit.productPhoto
import android.content.Context
import android.view.Gravity
import android.view.View
import com.healthplus.app.R
import com.healthplus.app.domain.ListingStatus
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.ShopProduct
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.chip
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.tone

internal val PriceColor: Int get() = UiColors.Price
internal const val DEFAULT_STOCK = 1

/** The product photo, or a soft-coloured placeholder with an icon for its kind. [sizeDp] square, 8 dp corners. */
internal fun Context.productImage(p: ShopProduct, sizeDp: Int): View {
    if (com.healthplus.app.ui.kit.mediaUrl(p.imageUrl) != null) {
        return productPhoto(p.imageUrl, 10, 2).apply {
            background = roundedDp(UiColors.White, 10, UiColors.Border)
        }
    }
    val (bg, fg, icon) = when (p.kind) {
        ProductKind.VITAMIN -> Triple(tone(0xFFFFF3E0.toInt()), tone(0xFFF08C00.toInt()), R.drawable.ic_tb_pill)
        ProductKind.DEVICE -> Triple(tone(0xFFE7F0FF.toInt()), tone(0xFF1C6DD0.toInt()), R.drawable.ic_tb_device_mobile)
        ProductKind.MASK -> Triple(tone(0xFFE6F7F1.toInt()), tone(0xFF1F9D6B.toInt()), R.drawable.ic_tb_mask)
        ProductKind.CARE -> Triple(tone(0xFFEAF6FB.toInt()), tone(0xFF1A8FBF.toInt()), R.drawable.ic_tb_droplet)
        ProductKind.MEDICINE -> Triple(tone(0xFFFDECEC.toInt()), tone(0xFFD9433F.toInt()), R.drawable.ic_tb_vaccine)
    }
    val iconSize = (sizeDp * 0.43f).toInt().coerceIn(18, 36)
    return frame {
        background = roundedDp(bg, 10)
        addView(icon(icon, fg, iconSize), flp(dp(iconSize), dp(iconSize), Gravity.CENTER))
    }
}

/** An option's picture: its photo, else the product's placeholder, with its colour as a small dot at the corner. */
internal fun Context.variantImage(p: ShopProduct, v: com.healthplus.app.domain.ProductVariant, sizeDp: Int): View = frame {
    addView(productImage(p.copy(imageUrl = v.imageUrl ?: p.imageUrl), sizeDp), flp())
    v.swatch?.let { sw ->
        addView(View(context).apply { background = com.healthplus.app.ui.kit.circle(sw.toInt(), UiColors.White, dp(1)) },
            flp(dp(14), dp(14), Gravity.BOTTOM or Gravity.END) { rightMargin = dp(4); bottomMargin = dp(4) })
    }
}

internal fun Context.statusChip(s: ListingStatus): View {
    val (label, fg, bg) = when (s) {
        ListingStatus.SELLING -> Triple(R.string.status_selling, tone(0xFF1F9D6B.toInt()), tone(0xFFE6F7F1.toInt()))
        ListingStatus.BANNED -> Triple(R.string.status_banned, tone(0xFFD9433F.toInt()), tone(0xFFFDECEC.toInt()))
        ListingStatus.TRASH -> Triple(R.string.status_trash, UiColors.Grey, UiColors.PageGrey)
    }
    return chip(getString(label), fg, bg)
}

internal fun String.toYuan(): Double = removePrefix("¥").toDoubleOrNull() ?: 0.0
internal fun ShopProduct.priceValue(): Double = price.toYuan()
internal fun formatYuan(v: Double): String = "¥" + String.format(java.util.Locale.US, "%.2f", v)
