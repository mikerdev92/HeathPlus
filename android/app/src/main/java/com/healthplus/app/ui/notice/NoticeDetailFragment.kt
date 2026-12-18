package com.healthplus.app.ui.notice

import android.os.Bundle
import android.view.Gravity
import android.view.View
import com.healthplus.app.ui.kit.ShimmerKind
import com.healthplus.app.ui.kit.shimmer
import androidx.fragment.app.viewModels
import com.healthplus.app.R
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.PageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.arrowIconButton
import com.healthplus.app.ui.main.blueHeader
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.AndroidEntryPoint
import com.healthplus.app.ui.kit.tone

/** One notice. Header: back, "Notice Detail", and Previous / Next notice buttons on the right. */
@AndroidEntryPoint
class NoticeDetailFragment : PageFragment() {
    private val vm: NoticeDetailViewModel by viewModels()
    override val withDrawer get() = false
    override val blueStatusBar get() = true

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        val prev = ctx.arrowIconButton(left = true, getString(R.string.previous_notice)) { vm.state.value.previousId?.let(nav::openNotice) }
        val next = ctx.arrowIconButton(left = false, getString(R.string.next_notice)) { vm.state.value.nextId?.let(nav::openNotice) }
        frame.setHeader(ctx.blueHeader(getString(R.string.notice_detail_title), onBack = { nav.back() }, actions = listOf(prev, next)).view)

        val title = ctx.text("", 22, UiColors.Title, bold = true)
        val date = ctx.text("", 12, UiColors.Grey)
        val body = ctx.text("", 16, tone(0xFF30343A.toInt())) { padDp(16); setLineSpacing(0f, 1.25f) }
        val content = ctx.vertical {
            addView(ctx.vertical {
                padDp(16)
                addView(title)
                addView(ctx.horizontal {
                    addView(ctx.icon(R.drawable.ic_tb_clock, UiColors.Grey, 12), lp(ctx.dp(12), ctx.dp(12)))
                    addView(date, lp(WRAP, WRAP).apply { leftMargin = ctx.dp(4) })
                }, lp().apply { topMargin = ctx.dp(8) })
            })
            addView(ctx.divider())
            addView(body)
        }
        val scroll = ctx.vScroll(content)
        frame.hideNavWhileScrolling(scroll)
        val skeleton = ctx.shimmer(ShimmerKind.FORM, 4)
        frame.setBody(ctx.frame {
            addView(scroll, flp())
            addView(skeleton, flp())
        })

        collect(vm.state) { s ->
            listOf(prev to s.previousId, next to s.nextId).forEach { (b, id) -> b.isEnabled = id != null; b.alpha = if (id != null) 1f else 0.4f }
            val n = s.notice
            skeleton.visibility = if (n == null) View.VISIBLE else View.GONE
            scroll.visibility = if (n == null) View.GONE else View.VISIBLE
            if (n != null) {
                title.text = n.title
                date.text = n.publishedLabel
                body.text = n.body
            }
        }
    }
}

