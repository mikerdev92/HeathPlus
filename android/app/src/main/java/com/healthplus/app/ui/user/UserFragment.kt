package com.healthplus.app.ui.user

import android.os.Bundle
import android.widget.LinearLayout
import androidx.fragment.app.viewModels
import com.healthplus.app.R
import com.healthplus.app.data.remote.UserDto
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.outlineButton
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import dagger.hilt.android.AndroidEntryPoint

/** User page (from the sidebar): the signed-in user's registration details. */
@AndroidEntryPoint
class UserFragment : MainPageFragment() {
    private val vm: UserViewModel by viewModels()
    private lateinit var list: LinearLayout

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(R.string.user_page_title)).view)
        list = ctx.vertical()
        frame.setBody(ctx.vScroll(list))
        collect(vm.profile) { render(it) }
    }

    private fun render(p: UserDto?) {
        val ctx = requireContext()
        list.removeAllViews()
        if (p == null) {
            list.addView(ctx.vertical {
                padDp(16)
                addView(ctx.text(getString(R.string.profile_unavailable), 14, UiColors.Grey))
                addView(ctx.outlineButton(getString(R.string.retry), UiColors.Blue, onClick = vm::refresh),
                    lp(WRAP, ctx.dp(40)).apply { topMargin = ctx.dp(12) })
            })
            return
        }
        val gender = when (p.gender) {
            "MALE" -> getString(R.string.gender_male)
            "FEMALE" -> getString(R.string.gender_female)
            else -> p.gender
        }
        listOf(
            R.string.name to p.displayName,
            R.string.cid to p.cid,
            R.string.net_id to p.netId,
            R.string.mobile to p.mobile,
            R.string.gender to gender,
            R.string.birthday to p.birthday,
            R.string.job to p.job,
        ).forEach { (label, value) ->
            list.addView(ctx.horizontal {
                padDp(16, 14)
                addView(ctx.text(getString(label), 14, UiColors.Grey), lp(0, WRAP, 0.4f))
                addView(ctx.text(value ?: "-", 14, UiColors.Title), lp(0, WRAP, 0.6f))
            })
            list.addView(ctx.divider())
        }
    }
}
