package com.healthplus.app.ui.orders

import android.os.Bundle
import android.view.Gravity
import com.healthplus.app.R
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.PageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteHeader
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.AndroidEntryPoint
import com.healthplus.app.ui.kit.tone

/** Orders → See specifically: the order processing rules. Back button in the header, no bottom navigation bar. */
@AndroidEntryPoint
class OrderRulesFragment : PageFragment() {
    override val withDrawer get() = false
    override val showBottomArea get() = false

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(ctx.whiteHeader(getString(R.string.orders_rules_title), onMenu = {}, onBack = { nav.back() }).view)
        frame.setBody(ctx.vScroll(ctx.vertical {
            padDp(16)
            addView(ctx.text(getString(R.string.orders_notice), 14, UiColors.Title) {
                background = ctx.roundedDp(tone(0xFFFFF6E5.toInt()), 8, tone(0xFFF6D9A8.toInt()))
                padDp(14, 12)
                setLineSpacing(0f, 1.2f)
            })
            listOf(R.string.orders_rule_process, R.string.orders_rule_ship, R.string.orders_rule_requests, R.string.orders_rule_stop)
                .forEachIndexed { i, rule ->
                    addView(ctx.horizontal {
                        gravity = Gravity.TOP
                        addView(ctx.text("${i + 1}.", 15, UiColors.Title, bold = true) { padDp(0, 0, 8, 0) })
                        addView(ctx.text(getString(rule), 15) { setLineSpacing(0f, 1.25f) }, lp(0, WRAP, 1f))
                    }, lp().apply { topMargin = ctx.resources.displayMetrics.density.times(16).toInt() })
                }
        }))
    }
}
