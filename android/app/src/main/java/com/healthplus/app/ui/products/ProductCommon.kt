package com.healthplus.app.ui.products

import com.healthplus.app.ui.kit.productPhoto
import android.app.DatePickerDialog
import android.content.Context
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import androidx.annotation.StringRes
import com.healthplus.app.R
import com.healthplus.app.data.remote.shop.ShopFileDto
import com.healthplus.app.domain.ListingStatus
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.ShopProduct
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.chip
import com.healthplus.app.ui.kit.circle
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.hScroll
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.tone
import com.healthplus.app.ui.kit.vertical
import java.util.Calendar

internal val PriceColor: Int get() = UiColors.Price
internal const val DEFAULT_STOCK = 1
internal const val MAX_PRODUCT_IMAGES = 8

/** One approved picture chosen for a product gallery. */
data class ProductPic(val key: String, val url: String)

internal fun picsOf(urls: List<String>, cover: String? = null): List<ProductPic> {
    val all = (urls + listOfNotNull(cover)).distinct()
    return all.mapNotNull { url -> com.healthplus.app.data.shop.mediaKeyOf(url)?.let { ProductPic(it, url) } }
}

/** Thumbs of the product slideshow, plus Add. First picture is the cover. */
internal fun Context.productGalleryStrip(pictures: List<ProductPic>, onAdd: () -> Unit, onRemove: (String) -> Unit): View {
    val ctx = this
    return vertical {
        addView(horizontal {
            gravity = Gravity.CENTER_VERTICAL
            addView(ctx.text(getString(R.string.edit_pictures), 12, UiColors.Grey), lp(0, WRAP, 1f))
            addView(ctx.text(getString(R.string.edit_pictures_count, pictures.size, MAX_PRODUCT_IMAGES), 12, UiColors.Grey))
        })
        addView(ctx.hScroll(ctx.horizontal {
            padDp(0, 8)
            pictures.forEach { pic ->
                addView(ctx.frame {
                    addView(
                        ctx.productPhoto(pic.url, 10, 2).apply { background = ctx.roundedDp(UiColors.White, 10, UiColors.Border) },
                        flp(ctx.dp(72), ctx.dp(72)),
                    )
                    addView(ctx.frame {
                        background = ctx.roundedDp(0x99000000.toInt(), 10)
                        padDp(4)
                        addView(ctx.icon(R.drawable.ic_tb_x, UiColors.OnColor, 12), flp(ctx.dp(12), ctx.dp(12), Gravity.CENTER))
                        onClick { onRemove(pic.key) }
                    }, flp(ctx.dp(22), ctx.dp(22), Gravity.TOP or Gravity.END).apply { topMargin = ctx.dp(2); rightMargin = ctx.dp(2) })
                }, lp(ctx.dp(72), ctx.dp(72)).apply { rightMargin = ctx.dp(8) })
            }
            if (pictures.size < MAX_PRODUCT_IMAGES) addView(ctx.vertical {
                gravity = Gravity.CENTER
                background = ctx.pressable(UiColors.White, 10, UiColors.Border)
                onClick { onAdd() }
                addView(ctx.icon(R.drawable.ic_tb_plus, UiColors.Blue, 22))
                addView(ctx.text(getString(R.string.edit_add_picture), 11, UiColors.Blue, maxLines = 1) {
                    gravity = Gravity.CENTER
                    padDp(4, 4, 4, 0)
                })
            }, lp(ctx.dp(72), ctx.dp(72)))
        }))
    }
}

/** Bottom-sheet body: tick several approved pictures, then Done. */
internal fun Context.picturePickContent(
    files: List<ShopFileDto>,
    selected: List<String>,
    max: Int,
    onDone: (List<ShopFileDto>) -> Unit,
    onTooMany: () -> Unit,
): View {
    val ctx = this
    val chosen = selected.toMutableList()
    val rows = ctx.vertical()
    fun refresh() {
        rows.removeAllViews()
        files.forEach { f ->
            val on = f.key in chosen
            rows.addView(ctx.divider())
            rows.addView(ctx.horizontal {
                padDp(16, 10)
                gravity = Gravity.CENTER_VERTICAL
                background = selectable(ctx)
                onClick {
                    if (on) chosen.remove(f.key)
                    else if (chosen.size >= max) onTooMany()
                    else chosen.add(f.key)
                    refresh()
                }
                addView(ctx.productPhoto(f.url, 8, 2), lp(ctx.dp(40), ctx.dp(40)).apply { rightMargin = ctx.dp(10) })
                addView(ctx.text(f.name, 14, UiColors.Title, maxLines = 2), lp(0, WRAP, 1f))
                addView(ctx.text(if (on) "✓" else "", 16, UiColors.Blue, bold = true), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(8) })
            })
        }
    }
    refresh()
    return ctx.vertical {
        padDp(0, 8, 0, 16)
        addView(ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(16, 4, 16, 8)
            addView(ctx.text(getString(R.string.img_picture), 17, UiColors.Title, bold = true), lp(0, WRAP, 1f))
            addView(ctx.text(getString(R.string.edit_picture_done), 15, UiColors.Blue, bold = true) {
                onClick {
                    val byKey = files.associateBy { it.key }
                    onDone(chosen.mapNotNull { byKey[it] })
                }
            })
        })
        addView(rows)
    }
}

/** Pictures shown on the shop product list: the gallery when there is one SKU, the first option when there are several. */
internal fun ShopProduct.listImages(): List<String> {
    val gallery = images.ifEmpty { listOfNotNull(imageUrl) }
    if (variants.size <= 1) return gallery
    val first = variants.first().imageUrl
    return if (first != null && first in gallery) gallery else listOfNotNull(first).ifEmpty { gallery }
}

/** List thumb. Several pictures: tap to move through them. */
internal fun Context.productListImage(p: ShopProduct, sizeDp: Int): View {
    val photos = p.listImages().filter { com.healthplus.app.ui.kit.mediaUrl(it) != null }.distinct()
    if (photos.size <= 1) return productImage(p.copy(imageUrl = photos.firstOrNull()), sizeDp)
    val host = this
    val stage = frame {}
    val dots = horizontal { gravity = Gravity.CENTER }
    var index = 0
    fun show() {
        stage.removeAllViews()
        stage.addView(
            host.productPhoto(photos[index], 10, 2).apply { background = host.roundedDp(UiColors.White, 10, UiColors.Border) },
            flp(MATCH, MATCH),
        )
        dots.removeAllViews()
        photos.forEachIndexed { i, _ ->
            dots.addView(View(host).apply { background = circle(if (i == index) UiColors.Blue else UiColors.Border) },
                lp(host.dp(5), host.dp(5)).apply { leftMargin = host.dp(2); rightMargin = host.dp(2) })
        }
    }
    stage.onClick {
        index = (index + 1) % photos.size
        show()
    }
    show()
    return frame {
        addView(stage, flp(MATCH, MATCH))
        addView(dots, flp(MATCH, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = host.dp(4) })
    }
}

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

/** Price No. / Approval No. / Approval date on the Price modal (Approved listings and Under review). */
internal class PriceApprovalInputs(val number: EditText, val approval: EditText, var date: String)

internal fun Context.priceApprovalBlock(number: String, approval: String, date: String): Pair<View, PriceApprovalInputs> {
    val num = plainField(getString(R.string.price_number_hint), 14, InputType.TYPE_CLASS_TEXT)
    num.filters = arrayOf(InputFilter.LengthFilter(40))
    num.setText(number)
    val appr = plainField(getString(R.string.price_approval_number_hint), 14, InputType.TYPE_CLASS_TEXT)
    appr.filters = arrayOf(InputFilter.LengthFilter(40))
    appr.setText(approval)
    val inputs = PriceApprovalInputs(num, appr, date)
    fun labeled(@StringRes label: Int, field: View) = horizontal {
        gravity = Gravity.CENTER_VERTICAL
        addView(text(getString(label), 12, UiColors.Grey), lp(dp(84), WRAP))
        addView(field, lp(0, WRAP, 1f))
    }
    val block = vertical {
        addView(labeled(R.string.price_number, inputBox(num, 40) { gravity = Gravity.CENTER_VERTICAL }), lp().apply { topMargin = dp(8) })
        addView(labeled(R.string.price_approval_number, inputBox(appr, 40) { gravity = Gravity.CENTER_VERTICAL }), lp().apply { topMargin = dp(8) })
        addView(labeled(R.string.price_approval_date, datePickField(inputs.date) { inputs.date = it }), lp().apply { topMargin = dp(8) })
    }
    return block to inputs
}

/** Date box: the date (or "Select date") with a calendar icon; an X clears it. */
internal fun Context.datePickField(value: String, onPicked: (String) -> Unit): View {
    var current = value
    val label = text("", 14, UiColors.Title, maxLines = 1)
    lateinit var clear: View
    fun show() {
        label.text = current.ifEmpty { getString(R.string.select_date) }
        label.setTextColor(if (current.isEmpty()) UiColors.Placeholder else UiColors.Title)
        clear.visibility = if (current.isEmpty()) View.GONE else View.VISIBLE
    }
    clear = iconButton(R.drawable.ic_tb_x, UiColors.Grey, getString(R.string.clear_date), sizeDp = 16) {
        current = ""
        onPicked("")
        show()
    }.apply { layoutParams = lp(dp(32), dp(32)) }
    val box = horizontal {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(40)
        padDp(10, 0, 4, 0)
        background = roundedDp(UiColors.Field, 12, UiColors.Border)
        addView(icon(R.drawable.ic_tb_calendar, UiColors.Grey, 18), lp(dp(18), dp(18)).apply { rightMargin = dp(8) })
        addView(label, lp(0, WRAP, 1f))
        addView(clear)
        onClick {
            val c = Calendar.getInstance()
            current.split("-").takeIf { it.size == 3 }?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 3 }?.let { (y, m, d) ->
                c.set(y, m - 1, d)
            }
            DatePickerDialog(this@datePickField, { _, y, m, d ->
                current = isoDate(y, m, d)
                onPicked(current)
                show()
            }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
        }
    }
    show()
    return box
}

internal fun ShopProduct.priceValue(): Double = price.toYuan()
internal fun formatYuan(v: Double): String = "¥" + String.format(java.util.Locale.US, "%.2f", v)
