package com.healthplus.app.ui.notice

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ProgressBar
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
        val badge = NoticeCornerBadge(ctx)
        val body = ctx.text("", 16, 0xFF30343A.toInt()) { padDp(16); setLineSpacing(0f, 1.25f) }
        val content = ctx.vertical {
            addView(ctx.frame {
                addView(ctx.vertical {
                    padDp(16, 16, 40, 16)
                    addView(title)
                    addView(date, lp().apply { topMargin = ctx.dp(8) })
                }, flp(MATCH, WRAP))
                addView(badge, flp(ctx.dp(34), ctx.dp(34), Gravity.BOTTOM or Gravity.END))
            })
            addView(ctx.divider())
            addView(body)
        }
        val scroll = ctx.vScroll(content)
        frame.hideNavWhileScrolling(scroll)
        val spinner = ProgressBar(ctx)
        frame.setBody(ctx.frame {
            addView(scroll, flp())
            addView(spinner, flp(ctx.dp(40), ctx.dp(40), Gravity.CENTER))
        })

        collect(vm.state) { s ->
            listOf(prev to s.previousId, next to s.nextId).forEach { (b, id) -> b.isEnabled = id != null; b.alpha = if (id != null) 1f else 0.4f }
            val n = s.notice
            spinner.visibility = if (n == null) View.VISIBLE else View.GONE
            scroll.visibility = if (n == null) View.GONE else View.VISIBLE
            if (n != null) {
                title.text = n.title
                date.text = n.publishedLabel
                body.text = n.body
                badge.bind(n)
            }
        }
    }

    companion object {
        fun of(id: Long) = NoticeDetailFragment().apply { arguments = Bundle().apply { putLong(ARG_NOTICE_ID, id) } }
    }
}

