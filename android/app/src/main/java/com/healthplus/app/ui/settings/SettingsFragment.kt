package com.healthplus.app.ui.settings

import android.os.Bundle
import com.healthplus.app.BuildConfig
import com.healthplus.app.R
import com.healthplus.app.ui.components.languageSwitcher
import com.healthplus.app.ui.components.themeSwitcher
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.hScroll
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import dagger.hilt.android.AndroidEntryPoint

/** Settings (from the sidebar): app language, theme (System / Light / Dark); app version. */
@AndroidEntryPoint
class SettingsFragment : MainPageFragment() {
    override val selectedItem get() = DrawerItem.SETTINGS

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(R.string.settings_title)).view)
        frame.setBody(ctx.vertical {
            padDp(16)
            addView(ctx.languageSwitcher())
            addView(ctx.hScroll(ctx.themeSwitcher()), lp().apply { topMargin = ctx.dp(12) })
            addView(ctx.text("${getString(R.string.app_name)} ${BuildConfig.VERSION_NAME}", 12, UiColors.Grey),
                lp().apply { topMargin = ctx.dp(16) })
        })
    }
}
