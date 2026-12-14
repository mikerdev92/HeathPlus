package com.healthplus.app.ui.ad

import android.os.Bundle
import com.healthplus.app.ui.main.AdMenuItem
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.comingSoon
import dagger.hilt.android.AndroidEntryPoint

/** Ad manage pages (Recommend products, Notice news, Image ad, Classification service, Help for good sale): placeholders until specified. */
@AndroidEntryPoint
class AdPlaceholderFragment : MainPageFragment() {
    private val item get() = AdMenuItem.valueOf(requireArguments().getString(ARG_ITEM)!!)
    override val selectedItem get() = DrawerItem.AD

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        frame.setHeader(whiteHeader(getString(item.label)).view)
        frame.setBody(comingSoon())
    }

    companion object {
        /** Navigation argument: the [AdMenuItem] name. */
        const val ARG_ITEM = "item"
    }
}
