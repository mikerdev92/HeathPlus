package com.healthplus.app.ui.ad

import android.os.Bundle
import android.view.Gravity
import androidx.annotation.ArrayRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.healthplus.app.R
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.blackButton
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.AdMenuItem
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.MainTab
import com.healthplus.app.ui.main.PageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.ReduceMenuItem
import com.healthplus.app.ui.main.whiteHeader
import com.healthplus.app.ui.navigation.AppNav
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.AndroidEntryPoint

/** A Help for good sale topic: its button, its help page's texts, and the page its bottom button opens. */
enum class HelpTopic(
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    @StringRes val title: Int,
    @StringRes val intro: Int,
    @ArrayRes val steps: Int,
    @ArrayRes val tips: Int,
    @StringRes val go: Int,
    val open: (AppNav) -> Unit,
) {
    SEARCH(R.string.help_search_label, R.drawable.ic_tb_search, R.string.help_search_title, R.string.help_search_intro,
        R.array.help_search_steps, R.array.help_search_tips, R.string.help_search_go, { it.openTab(MainTab.PRODUCTS) }),
    REDUCE(R.string.help_reduce_label, R.drawable.ic_tb_trending_down, R.string.help_reduce_title, R.string.help_reduce_intro,
        R.array.help_reduce_steps, R.array.help_reduce_tips, R.string.help_reduce_go, { it.openReduceMenu(ReduceMenuItem.NORMAL) }),
    POINTS(R.string.help_points_label, R.drawable.ic_tb_coin, R.string.help_points_title, R.string.help_points_intro,
        R.array.help_points_steps, R.array.help_points_tips, R.string.help_points_go, { it.openReduceMenu(ReduceMenuItem.POINTS) }),
    CLASSIFICATION(R.string.help_classification_label, R.drawable.ic_tb_category, R.string.help_classification_title,
        R.string.help_classification_intro, R.array.help_classification_steps, R.array.help_classification_tips,
        R.string.help_classification_go, { it.openAdMenu(AdMenuItem.CLASSIFICATION) }),
    NEWS(R.string.help_news_label, R.drawable.ic_tb_news, R.string.help_news_title, R.string.help_news_intro,
        R.array.help_news_steps, R.array.help_news_tips, R.string.help_news_go, { it.openAdMenu(AdMenuItem.NOTICE_NEWS) }),
    RECOMMEND(R.string.help_recommend_label, R.drawable.ic_tb_thumb_up, R.string.help_recommend_title, R.string.help_recommend_intro,
        R.array.help_recommend_steps, R.array.help_recommend_tips, R.string.help_recommend_go, { it.openAdMenu(AdMenuItem.RECOMMEND) }),
    IMAGE(R.string.help_image_label, R.drawable.ic_tb_photo, R.string.help_image_title, R.string.help_image_intro,
        R.array.help_image_steps, R.array.help_image_tips, R.string.help_image_go, { it.openAdMenu(AdMenuItem.IMAGE) }),
}

/**
 * Ad manage → Help for good sale: the topic buttons, centred in the page. Each opens its help page
 * ([SaleHelpTopicFragment]).
 */
@AndroidEntryPoint
class SaleHelpFragment : MainPageFragment() {
    override val selectedItem get() = DrawerItem.AD

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(AdMenuItem.SALE_HELP.label)).view)
        val buttons = ctx.vertical {
            padDp(24, 20)
            addView(ctx.text(getString(R.string.help_page_intro), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 0, 0, 8) })
            HelpTopic.entries.forEach { t ->
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(52)
                    padDp(16, 0)
                    background = ctx.roundedDp(UiColors.White, 12, UiColors.Border)
                    isClickable = true
                    contentDescription = getString(t.label)
                    onClick { nav.openSaleHelp(t) }
                    addView(ctx.frame {
                        background = ctx.roundedDp(UiColors.SoftBlue, 8)
                        addView(ctx.icon(t.icon, UiColors.Blue, 18), flp(dp(18), dp(18), Gravity.CENTER))
                    }, lp(dp(32), dp(32)))
                    addView(ctx.text(getString(t.label), 15, UiColors.Title, bold = true, maxLines = 2), lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
                    addView(ctx.icon(R.drawable.ic_tb_chevron_right, UiColors.Grey, 18), lp(dp(18), dp(18)))
                }, lp().apply { topMargin = dp(10) })
            }
        }
        // Centred when it fits; scrolls on small screens.
        frame.setBody(ctx.vScroll(ctx.frame {
            setBackgroundColor(UiColors.PageGrey)
            addView(buttons, flp(MATCH, WRAP, Gravity.CENTER))
        }).apply { isFillViewport = true; setBackgroundColor(UiColors.PageGrey) })
    }
}

/**
 * A help page: back arrow and the topic, its title and introduction, numbered steps, tips, then a button at the
 * bottom that opens the topic's page.
 */
@AndroidEntryPoint
class SaleHelpTopicFragment : PageFragment() {
    override val withDrawer get() = false
    override val showBottomArea get() = false
    private val topic get() = HelpTopic.valueOf(requireArguments().getString(ARG_TOPIC)!!)

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        val t = topic
        frame.setHeader(ctx.whiteHeader(getString(t.label), onMenu = {}, onBack = { nav.back() }).view)
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(ctx.vScroll(ctx.vertical {
                padDp(16, 16, 16, 16)
                addView(ctx.vertical {
                    background = ctx.roundedDp(UiColors.White, 16)
                    padDp(16, 16)
                    gravity = Gravity.CENTER_HORIZONTAL
                    addView(ctx.frame {
                        background = ctx.roundedDp(UiColors.SoftBlue, 14)
                        addView(ctx.icon(t.icon, UiColors.Blue, 28), flp(dp(28), dp(28), Gravity.CENTER))
                    }, lp(dp(56), dp(56)))
                    addView(ctx.text(getString(t.title), 18, UiColors.Title, bold = true) { gravity = Gravity.CENTER }, lp().apply { topMargin = dp(12) })
                    addView(ctx.text(getString(t.intro), 14, UiColors.Grey) { gravity = Gravity.CENTER; setLineSpacing(0f, 1.3f) },
                        lp().apply { topMargin = dp(8) })
                })
                addView(section(R.string.help_steps, resources.getStringArray(t.steps).toList(), numbered = true), lp().apply { topMargin = dp(12) })
                addView(section(R.string.help_tips, resources.getStringArray(t.tips).toList(), numbered = false), lp().apply { topMargin = dp(12) })
            }), lp(MATCH, 0, 1f))
            addView(ctx.divider())
            addView(ctx.vertical {
                setBackgroundColor(UiColors.White)
                addView(ctx.blackButton(getString(t.go)) { t.open(nav) }, lp(MATCH, dp(46)).apply {
                    leftMargin = dp(16); rightMargin = dp(16); topMargin = dp(10); bottomMargin = dp(10)
                })
            })
        })
    }

    /** A white card: heading, then the lines (numbered 1, 2, 3… or with a bullet). */
    private fun section(@StringRes heading: Int, lines: List<String>, numbered: Boolean) = requireContext().let { ctx ->
        ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 16)
            padDp(16, 14, 16, 8)
            addView(ctx.text(getString(heading), 15, UiColors.Title, bold = true))
            lines.forEachIndexed { i, line ->
                addView(ctx.horizontal {
                    gravity = Gravity.TOP
                    padDp(0, 8)
                    addView(ctx.text(if (numbered) "${i + 1}" else "•", 12, if (numbered) UiColors.OnColor else UiColors.Blue, bold = true) {
                        gravity = Gravity.CENTER
                        if (numbered) background = ctx.roundedDp(UiColors.Blue, 10)
                    }, lp(dp(20), dp(20)))
                    addView(ctx.text(line, 14, UiColors.Title) { setLineSpacing(0f, 1.25f) }, lp(0, WRAP, 1f).apply { leftMargin = dp(10) })
                })
            }
        }
    }

    companion object {
        const val ARG_TOPIC = "topic"
    }
}
