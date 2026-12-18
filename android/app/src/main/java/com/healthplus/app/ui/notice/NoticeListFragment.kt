package com.healthplus.app.ui.notice

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.healthplus.app.R
import com.healthplus.app.domain.Notice
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.hideKeyboard
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onBack
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.ShimmerKind
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.shimmer
import com.healthplus.app.ui.kit.shimmerFooter
import com.healthplus.app.ui.kit.setIcon
import com.healthplus.app.ui.kit.spring
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.PageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.blueHeader
import com.healthplus.app.ui.main.blueSearchHeader
import com.healthplus.app.ui.main.headerSearchButton
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.AndroidEntryPoint
import com.healthplus.app.ui.kit.tone

/** Notice board: full-width rows with no outer padding or gaps between notices, only dividers. */
@AndroidEntryPoint
class NoticeListFragment : PageFragment() {
    private val vm: NoticeListViewModel by viewModels()
    override val withDrawer get() = false
    override val showStrip get() = true
    override val blueStatusBar get() = true
    private var searching = false
    private val adapter = NoticeAdapter { nav.openNotice(it) }
    private lateinit var refresh: SwipeRefreshLayout
    private lateinit var message: TextView
    private lateinit var skeleton: View

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        searching = savedInstanceState?.getBoolean(KEY_SEARCHING) ?: false
        showHeader()
        val list = RecyclerView(ctx).apply {
            layoutManager = LinearLayoutManager(ctx)
            adapter = this@NoticeListFragment.adapter
            // Keep scrolling past the last notice: refresh.
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                    if (newState == RecyclerView.SCROLL_STATE_DRAGGING && !rv.canScrollVertically(1) && rv.canScrollVertically(-1)) vm.refresh()
                }
            })
        }
        frame.hideNavWhileScrolling(list)
        message = ctx.text("", 14, UiColors.Grey) { gravity = Gravity.CENTER_HORIZONTAL; padDp(16, 120, 16, 0) }
        skeleton = ctx.shimmer(ShimmerKind.NOTICE, 8)
        refresh = SwipeRefreshLayout(ctx).apply {
            setColorSchemeColors(UiColors.Blue)
            setOnRefreshListener { vm.refresh() }
            addView(ctx.frame {
                addView(list, flp())
                addView(message, flp(MATCH, WRAP))
                addView(skeleton, flp())
            }, ViewGroup.LayoutParams(MATCH, MATCH))
        }
        frame.setBody(refresh)
        onBack({ searching }) { closeSearch() }

        collect(vm.state) { s ->
            adapter.submit(s.notices, footerSpinner = s.loading && s.notices.isNotEmpty())
            refresh.isRefreshing = false
            skeleton.visibility = if (s.loading && s.notices.isEmpty()) View.VISIBLE else View.GONE
            val empty = s.notices.isEmpty() && !s.loading
            message.visibility = if (empty) View.VISIBLE else View.GONE
            if (empty) message.text = getString(s.error ?: if (s.query.isBlank()) R.string.no_notices else R.string.no_search_results)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_SEARCHING, searching)
    }

    // Already on the full list.
    override fun onAllNotices() {}

    private fun showHeader() {
        val ctx = requireContext()
        frame.setHeader(
            if (searching) {
                ctx.blueSearchHeader(vm.state.value.query, vm::onQuery, ::closeSearch, getString(R.string.search)).view
            } else {
                ctx.blueHeader(getString(R.string.notice_title), onBack = { nav.back() },
                    actions = listOf(ctx.headerSearchButton(UiColors.OnColor) { searching = true; showHeader() })).view
            },
        )
    }

    private fun closeSearch() {
        searching = false
        vm.onQuery("")
        view?.hideKeyboard()
        showHeader()
    }

    private companion object {
        const val KEY_SEARCHING = "searching"
    }
}

/** Notice rows (read / unread shown by the text colour), then a small spinner while refreshing. */
private class NoticeAdapter(private val onOpen: (Long) -> Unit) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private var items: List<Notice> = emptyList()
    private var footer = false

    fun submit(notices: List<Notice>, footerSpinner: Boolean) {
        items = notices
        footer = footerSpinner
        notifyDataSetChanged()
    }

    override fun getItemCount() = items.size + if (footer) 1 else 0
    override fun getItemViewType(position: Int) = if (position < items.size) 0 else 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val ctx = parent.context
        if (viewType == 1) {
            return object : RecyclerView.ViewHolder(ctx.shimmerFooter().apply {
                layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            }) {}
        }
        return NoticeHolder(ctx.frame { layoutParams = RecyclerView.LayoutParams(MATCH, WRAP) })
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (holder is NoticeHolder) holder.bind(items[position], onOpen)
    }

    private class NoticeHolder(private val root: FrameLayout) : RecyclerView.ViewHolder(root) {
        private val ctx = root.context
        private val title = ctx.text("", 14, maxLines = 1)
        private val clock = ctx.icon(R.drawable.ic_tb_clock, UiColors.Grey, 12)
        private val date = ctx.text("", 11)
        private val badge = NoticeCornerBadge(ctx)

        init {
            root.addView(ctx.vertical {
                addView(ctx.vertical {
                    padDp(16, 12)
                    addView(title)
                    addView(ctx.horizontal {
                        addView(ctx.spring())
                        addView(clock, lp(ctx.dp(12), ctx.dp(12)))
                        addView(date, lp(WRAP, WRAP).apply { leftMargin = ctx.dp(4) })
                    }, lp().apply { topMargin = ctx.dp(8) })
                })
                addView(ctx.divider())
            }, flp(MATCH, WRAP))
            root.addView(badge, flp(ctx.dp(34), ctx.dp(34), Gravity.BOTTOM or Gravity.START) { bottomMargin = 1 })
            root.background = com.healthplus.app.ui.kit.selectable(ctx)
        }

        fun bind(n: Notice, onOpen: (Long) -> Unit) {
            title.text = n.title
            title.setTextColor(if (n.read) READ else UiColors.Title)
            title.typeface = com.healthplus.app.ui.kit.AppFonts.of(ctx, !n.read)
            date.text = n.publishedLabel
            val muted = if (n.read) READ else UiColors.Grey
            date.setTextColor(muted)
            clock.setIcon(R.drawable.ic_tb_clock, muted)
            badge.bind(n)
            root.onClick { onOpen(n.id) }
        }
    }

    private companion object {
        val READ get() = tone(0xFF9AA0A8.toInt())
    }
}
