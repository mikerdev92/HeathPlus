package com.healthplus.app.ui.store

import android.os.Bundle
import android.view.Gravity
import com.healthplus.app.R
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.AndroidEntryPoint

/** Categories (bottom tab): every product kind, and All products; a tap opens that category's products. */
@AndroidEntryPoint
class CategoriesFragment : MainPageFragment() {
    override val selectedUserTab get() = UserTab.CATEGORIES
    override val selectedUserItem get() = UserDrawerItem.CATEGORIES

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(R.string.ut_categories)).view)
        val list = ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            padDp(12)
            (ProductKind.entries.map { it.name } + listOf<String?>(null)).forEachIndexed { i, kind ->
                val (bg, fg, icon) = if (kind == null) Triple(UiColors.SoftBlue, UiColors.Blue, R.drawable.ic_tb_category) else kindStyle(kind)
                addView(ctx.horizontal {
                    padDp(14, 14)
                    background = ctx.pressable(UiColors.White, 8)
                    onClick { nav.openStoreProducts(kind) }
                    addView(ctx.frame {
                        background = ctx.roundedDp(bg, 10)
                        addView(ctx.icon(icon, fg, 28), flp(ctx.dp(28), ctx.dp(28), Gravity.CENTER))
                    }, lp(ctx.dp(52), ctx.dp(52)))
                    addView(ctx.vertical {
                        addView(ctx.text(getString(if (kind == null) R.string.sp_all_products else kindLabel(kind)), 16, UiColors.Title, bold = true, maxLines = 1))
                        addView(ctx.text(getString(categoryHint(kind)), 12, UiColors.Grey, maxLines = 2))
                    }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(14) })
                    addView(ctx.icon(R.drawable.ic_tb_chevron_right, UiColors.Grey, 18))
                }, lp(MATCH, WRAP).apply { if (i > 0) topMargin = ctx.dp(10) })
            }
        }
        val scroll = ctx.vScroll(list).apply { setBackgroundColor(UiColors.PageGrey) }
        frame.hideNavWhileScrolling(scroll)
        frame.setBody(scroll)
    }

    private fun categoryHint(kind: String?): Int = when (kind?.let { kindOf(it) }) {
        ProductKind.VITAMIN -> R.string.cat_hint_vitamin
        ProductKind.DEVICE -> R.string.cat_hint_device
        ProductKind.MASK -> R.string.cat_hint_mask
        ProductKind.CARE -> R.string.cat_hint_care
        ProductKind.MEDICINE -> R.string.cat_hint_medicine
        null -> R.string.cat_hint_all
    }
}
