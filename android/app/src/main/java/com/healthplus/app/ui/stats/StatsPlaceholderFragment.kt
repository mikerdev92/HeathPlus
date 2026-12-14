package com.healthplus.app.ui.stats

import android.os.Bundle
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.StatsMenuItem
import com.healthplus.app.ui.main.comingSoon
import dagger.hilt.android.AndroidEntryPoint

/** Analytical statistics pages: placeholders until each page is specified. */
@AndroidEntryPoint
class StatsPlaceholderFragment : MainPageFragment() {
    private val item get() = StatsMenuItem.valueOf(requireArguments().getString(ARG_ITEM)!!)
    override val selectedItem get() = DrawerItem.STATS

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        frame.setHeader(whiteHeader(getString(item.label)).view)
        frame.setBody(comingSoon())
    }

    companion object {
        /** Navigation argument: the [StatsMenuItem] name. */
        const val ARG_ITEM = "item"
    }
}
