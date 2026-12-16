package com.healthplus.app.ui.suggestion

import android.app.DatePickerDialog
import android.app.Dialog
import android.os.Bundle
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.recyclerview.widget.RecyclerView
import android.widget.Toast
import android.view.ViewGroup
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.data.suggestion.ThreadRepository
import com.healthplus.app.domain.SuggestionThread
import com.healthplus.app.domain.MessageSender
import com.healthplus.app.domain.ThreadChannel
import com.healthplus.app.domain.ThreadFilter
import com.healthplus.app.domain.ThreadPage
import com.healthplus.app.domain.ThreadStatus
import com.healthplus.app.domain.ThreadTab
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.common.endSheet
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.circle
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.hideKeyboard
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.MainTab
import com.healthplus.app.ui.main.SuggestionBoxItem
import com.healthplus.app.ui.main.whiteSearchHeader
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.suggestion.ThreadLoad
import com.healthplus.app.ui.kit.loadFailedBox
import com.healthplus.app.ui.kit.offlineStrip
import com.healthplus.app.ui.kit.showOffline
import com.healthplus.app.ui.messageRes
import kotlinx.coroutines.flow.map
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject
import com.healthplus.app.ui.kit.tone

/**
 * Suggestion Box list page, one per box ([ARG_CHANNEL]): **Users ↔ Company** (also the bottom navigation's Suggestions
 * tab), **Company ↔ Administration Department** and **Petition / Proposal / Special Opinion Box**. All are the same page
 * with their own conversations and nav bar ([ThreadTab.of]).
 * - Header: sidebar button, page name, **search** and **reload** (a spinner while reloading). Search turns the header
 *   into a search field (title, content or sender).
 * - Nav bar **All / Discussing / Solved / Completed**, each with its count; under it the count of threads shown and the
 *   **Filter** button at the right (right side panel: last message from, date of the last message).
 * - One card per thread: **status badge** at the top left, then the **last message's sender**, then its **date and
 *   time**; below, the **content summary**. Tapping a card opens its chat page.
 * - A round **phone** button at the bottom right opens a modal (Purpose, Content); Submit starts a new conversation and
 *   opens its chat.
 * From shop-service, saved for offline viewing.
 */
@AndroidEntryPoint
class ThreadsFragment : MainPageFragment() {
    private val vm: ThreadsViewModel by viewModels()
    private val channel get() = runCatching { ThreadChannel.valueOf(requireArguments().getString(ARG_CHANNEL)!!) }
        .getOrDefault(ThreadChannel.USERS)
    override val selectedItem get() = DrawerItem.SUGGESTION_BOX
    override val selectedTab: MainTab? get() = if (channel == ThreadChannel.USERS) MainTab.SUGGESTIONS else null
    private lateinit var tabsBox: LinearLayout
    private lateinit var tabsScroll: HorizontalScrollView
    private lateinit var toolBox: LinearLayout
    private lateinit var lazy: LazyList
    private lateinit var offline: android.widget.TextView
    private lateinit var pull: SwipeRefreshLayout
    private var lastKey: Any? = null
    /** Header shown: null = not built yet, else whether it is the search header. */
    private var headerSearch: Boolean? = null
    private var headerRefreshing = false

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        tabsBox = ctx.horizontal { setBackgroundColor(UiColors.White) }
        // The tabs share the width; when they do not fit (Users ↔ Company has six) the bar scrolls sideways.
        tabsScroll = HorizontalScrollView(ctx).apply {
            isFillViewport = true
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(UiColors.White)
            addView(tabsBox, FrameLayout.LayoutParams(WRAP, WRAP))
        }
        toolBox = ctx.horizontal {
            setBackgroundColor(UiColors.White)
            gravity = Gravity.CENTER_VERTICAL
            padDp(16, 8, 12, 8)
        }
        lazy = LazyList(ctx, dividers = false)
        lazy.view.clipToPadding = false
        // Room at the bottom so the phone button never covers the last card.
        lazy.view.setPadding(ctx.dp(12), 0, ctx.dp(12), ctx.dp(88))
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(tabsScroll, lp(MATCH, WRAP))
            addView(ctx.divider())
            addView(toolBox, lp(MATCH, WRAP))
            addView(ctx.divider())
            offline = ctx.offlineStrip { reload() }
            addView(offline, lp(MATCH, WRAP))
            addView(ctx.frame {
                // No real-time updates: pull down at the top, or keep dragging past the last card, to check for new messages.
                lazy.view.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                    override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                        if (newState == RecyclerView.SCROLL_STATE_DRAGGING && !rv.canScrollVertically(1) && rv.canScrollVertically(-1)) reload()
                    }
                })
                pull = SwipeRefreshLayout(ctx).apply {
                    setColorSchemeColors(UiColors.Blue)
                    setOnRefreshListener { isRefreshing = false; reload() }
                    addView(lazy.view, ViewGroup.LayoutParams(MATCH, MATCH))
                }
                addView(pull, flp(MATCH, MATCH))
                addView(ctx.frame {
                    background = ctx.pressable(UiColors.Blue, 28)
                    androidx.core.view.ViewCompat.setElevation(this, ctx.dp(6).toFloat())
                    isClickable = true
                    isFocusable = true
                    contentDescription = getString(R.string.sb_new_chat)
                    onClick { showNewChat() }
                    addView(ctx.icon(R.drawable.ic_tb_phone, UiColors.OnColor, 26), flp(ctx.dp(26), ctx.dp(26), Gravity.CENTER))
                }, flp(ctx.dp(56), ctx.dp(56), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, ctx.dp(20), ctx.dp(20)) })
            }, lp(MATCH, 0, 1f))
        })
        frame.hideNavWhileScrolling(lazy.view)
        collect(combine(vm.searching, vm.refreshing) { s, r -> s to r }) { (s, r) -> renderHeader(s, r) }
        collect(vm.state) { s -> if (s != null) render(s) }
        collect(vm.offlineSince) { at -> if (at == null) offline.visibility = View.GONE else offline.showOffline(at) }
        collect(vm.failure) { f ->
            if (f != null && vm.state.value == null) {
                lazy.submit(listOf({ requireContext().loadFailedBox(getString(f.messageRes())) { reload() } }), emptyList(), emptyList(), false)
            }
        }
        if (vm.panelOpen) showFilterPanel()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        lastKey = null
        headerSearch = null
    }

    /** Checks for new messages (header reload, pull at the top / bottom); says when there were none. */
    private fun reload() {
        vm.reload { n ->
            if (view == null) return@reload
            val msg = if (n < 0) getString(R.string.load_failed) else if (n == 0) getString(R.string.sb_no_new) else resources.getQuantityString(R.plurals.sb_new_messages, n, n)
            Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
        }
    }

    /** Normal header: page name, search, reload (spinner while reloading). Search mode: the search field. */
    private fun renderHeader(searching: Boolean, refreshing: Boolean) {
        if (headerSearch == searching && (searching || headerRefreshing == refreshing)) return
        headerSearch = searching
        headerRefreshing = refreshing
        val ctx = requireContext()
        if (searching) {
            frame.setHeader(ctx.whiteSearchHeader(vm.query.value, vm::setQuery, { vm.setSearching(false) },
                getString(R.string.sb_search_hint)).view)
            return
        }
        val search = ctx.iconButton(R.drawable.ic_tb_search, UiColors.Title, getString(R.string.search)) { vm.setSearching(true) }
        val reload: View = if (refreshing) ctx.frame {
            contentDescription = getString(R.string.reload)
            addView(ProgressBar(ctx), flp(ctx.dp(18), ctx.dp(18), Gravity.CENTER))
            layoutParams = lp(ctx.dp(48), ctx.dp(48))
        } else ctx.iconButton(R.drawable.ic_tb_refresh, UiColors.Title, getString(R.string.reload)) { reload() }
        frame.setHeader(whiteHeader(getString(when (channel) {
            ThreadChannel.USERS -> SuggestionBoxItem.USERS_COMPANY.label
            ThreadChannel.ADMIN -> SuggestionBoxItem.COMPANY_ADMIN.label
            ThreadChannel.PETITION -> SuggestionBoxItem.PETITION.label
        }), actions = listOf(search, reload)).view)
    }

    private fun render(s: ThreadPage) {
        val ctx = requireContext()
        val tab = vm.tab
        tabsBox.removeAllViews()
        // One tab per status: the name, and its count below it.
        var selected: View? = null
        val tabs = ThreadTab.of(channel)
        // Up to four tabs share the width equally; more scroll sideways with room around each name.
        val scrolls = tabs.size > 4
        val side = if (scrolls) 14 else 2
        tabs.forEach { t ->
            val on = t == tab
            tabsBox.addView(ctx.vertical {
                if (on) selected = this
                background = selectable(ctx)
                onClick { vm.setTab(t) }
                addView(ctx.text(getString(t.label()), 13, if (on) UiColors.Blue else UiColors.Title, bold = on, maxLines = 1) {
                    gravity = Gravity.CENTER
                    padDp(side, 10, side, 0)
                }, lp(MATCH, WRAP))
                addView(ctx.text("${s.counts[t] ?: 0}", 12, if (on) UiColors.Blue else UiColors.Grey, bold = on, maxLines = 1) {
                    gravity = Gravity.CENTER
                    padDp(side, 0, side, 8)
                }, lp(MATCH, WRAP))
                addView(View(ctx).apply { setBackgroundColor(if (on) UiColors.Blue else 0) }, lp(MATCH, ctx.dp(2)))
            }, lp(if (scrolls) WRAP else 0, WRAP, 1f))
        }
        // Keep the selected tab in view.
        selected?.let { v -> tabsScroll.post { if (v.right > tabsScroll.scrollX + tabsScroll.width || v.left < tabsScroll.scrollX)
            tabsScroll.smoothScrollTo(v.left - tabsScroll.width / 4, 0) } }
        renderTools(s.items.size)
        val key = listOf(tab, vm.query.value, vm.filter.value)
        val same = key == lastKey
        lastKey = key
        val tail = if (s.items.isEmpty()) listOf<() -> View>({
            ctx.text(getString(R.string.sb_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) }
        }) else emptyList()
        lazy.submit(emptyList(), s.items.map { t -> { card(t) } }, tail, same)
    }

    /** The count of threads shown on the left; the Filter button on the right (blue, with a dot, while a filter is in use). */
    private fun renderTools(count: Int) {
        val ctx = requireContext()
        val filtered = vm.filter.value.active
        toolBox.removeAllViews()
        toolBox.addView(ctx.text(resources.getQuantityString(R.plurals.sb_threads, count, count), 14, UiColors.Grey, maxLines = 1),
            lp(0, WRAP, 1f))
        val fg = if (filtered) UiColors.Blue else UiColors.Title
        toolBox.addView(ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(12, 0)
            contentDescription = getString(R.string.filter)
            background = ctx.pressable(if (filtered) UiColors.SoftBlue else UiColors.White, 8, if (filtered) UiColors.Blue else UiColors.Border)
            onClick { showFilterPanel() }
            addView(ctx.icon(R.drawable.ic_tb_filter, fg, 18), lp(ctx.dp(18), ctx.dp(18)))
            addView(ctx.text(getString(R.string.filter), 14, fg, bold = true, maxLines = 1), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(4) })
            if (filtered) addView(View(ctx).apply { background = circle(UiColors.Price) },
                lp(ctx.dp(7), ctx.dp(7)).apply { leftMargin = ctx.dp(4) })
        }, lp(WRAP, ctx.dp(36)).apply { leftMargin = ctx.dp(8) })
    }

    private fun statusBadge(status: ThreadStatus): View {
        val ctx = requireContext()
        val (fg, bg) = when (status) {
            ThreadStatus.WAITING -> tone(0xFFC26A00.toInt()) to tone(0xFFFFF1DC.toInt())
            ThreadStatus.DISCUSSING -> UiColors.Blue to UiColors.SoftBlue
            ThreadStatus.MEASURES -> tone(0xFFD93025.toInt()) to tone(0xFFFDE7E5.toInt())
            ThreadStatus.SOLVED -> tone(0xFF1E8E3E.toInt()) to tone(0xFFE6F4EA.toInt())
            ThreadStatus.COMPLETED -> UiColors.Grey to UiColors.PageGrey
        }
        return ctx.text(getString(status.label()), 12, fg, bold = true, maxLines = 1) {
            background = ctx.roundedDp(bg, 4)
            padDp(6, 2)
        }
    }

    /** Status badge, last message's sender, date and time; then the content summary. */
    private fun card(t: SuggestionThread): View {
        val ctx = requireContext()
        return ctx.frame { padDp(0, 10, 0, 0) }.apply {
            addView(ctx.vertical {
                background = ctx.pressable(UiColors.White, 14)
                padDp(14, 12)
                onClick { nav.openThreadChat(t.id) }
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(statusBadge(t.status))
                    addView(ctx.text(t.lastSenderName.ifEmpty { getString(R.string.sb_me) }, 14, if (t.lastSender == MessageSender.OTHER) UiColors.Blue else UiColors.Title,
                        bold = true, maxLines = 1), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(8) })
                    addView(ctx.text(t.lastAt, 12, UiColors.Grey, maxLines = 1), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(8) })
                })
                addView(ctx.text(t.summary, 14, UiColors.Title, maxLines = 2), lp().apply { topMargin = ctx.dp(8) })
            }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    /**
     * New conversation modal (phone button): Purpose, then Content; Submit starts the conversation with the content as
     * its first message and opens its chat.
     */
    private fun showNewChat() {
        val ctx = requireContext()
        val purpose = ctx.plainField(getString(R.string.sb_purpose_hint), 15).apply { filters = arrayOf(InputFilter.LengthFilter(40)) }
        val body = ctx.plainField(getString(R.string.sb_content_hint), 15, singleLine = false,
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES).apply {
            minLines = 5
            filters = arrayOf(InputFilter.LengthFilter(500))
        }
        val error = ctx.text("", 13, UiColors.Price) { visibility = View.GONE; padDp(0, 6, 0, 0) }
        fun field(@StringRes label: Int, input: View) = ctx.vertical {
            padDp(0, 6)
            addView(ctx.text(getString(label), 13, UiColors.Grey) { padDp(0, 0, 0, 6) })
            addView(ctx.inputBox(input, 44), lp(MATCH, WRAP))
        }
        val (footer, _) = ctx.footerButtons(getString(R.string.cancel), getString(R.string.sb_submit), onCancel = {
            view?.hideKeyboard()
            closeModals()
        }, onOk = {
            val p = purpose.text.toString().trim()
            val c = body.text.toString().trim()
            val msg = when {
                p.isEmpty() -> getString(R.string.sb_purpose_empty)
                c.isEmpty() -> getString(R.string.sb_content_empty)
                else -> null
            }
            if (msg != null) {
                error.text = msg
                error.visibility = View.VISIBLE
                return@footerButtons
            }
            view?.hideKeyboard()
            vm.start(p, c) { r ->
                if (view == null) return@start
                when (r) {
                    is ApiResult.Success -> { closeModals(); nav.openThreadChat(r.data) }
                    is ApiResult.Failure -> Toast.makeText(requireContext(), r.messageRes(), Toast.LENGTH_LONG).show()
                }
            }
        })
        showModal(ctx.vScroll(ctx.vertical {
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                padDp(16, 4, 4, 4)
                addView(ctx.text(getString(R.string.sb_new_chat), 18, UiColors.Title, bold = true, maxLines = 1), lp(0, WRAP, 1f))
                addView(ctx.iconButton(R.drawable.ic_tb_x, UiColors.Grey, getString(R.string.close)) { view?.hideKeyboard(); closeModals() })
            })
            addView(ctx.divider())
            addView(ctx.vertical {
                padDp(16, 10, 16, 4)
                addView(field(R.string.sb_purpose, purpose))
                addView(field(R.string.sb_content, body))
                addView(error)
            })
            addView(footer)
        }), dismissOnBackdrop = false) { view?.hideKeyboard() }
    }

    /** Right side panel: Last message from (bottom sheet), date of the last message (start / end). Reset / Filter. */
    private fun showFilterPanel() {
        val ctx = requireContext()
        vm.panelOpen = true
        val start = vm.filter.value
        var sender = start.sender
        var from = start.from
        var to = start.to
        val senderValue = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val fromValue = ctx.text("", 14, UiColors.Title, maxLines = 1)
        val toValue = ctx.text("", 14, UiColors.Title, maxLines = 1)
        fun refresh() {
            senderValue.text = getString(sender?.label() ?: R.string.sb_sender_all)
            fromValue.text = from ?: getString(R.string.fb_start_date)
            fromValue.setTextColor(if (from == null) UiColors.Placeholder else UiColors.Title)
            toValue.text = to ?: getString(R.string.fb_end_date)
            toValue.setTextColor(if (to == null) UiColors.Placeholder else UiColors.Title)
        }
        fun section(@StringRes title: Int, body: View) = ctx.vertical {
            padDp(16, 10)
            addView(ctx.text(getString(title), 14, UiColors.Title, bold = true))
            addView(body, lp().apply { topMargin = ctx.dp(6) })
        }
        fun select(value: TextView, @DrawableRes icon: Int, onTap: () -> Unit) = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ctx.dp(44)
            padDp(12, 0)
            background = ctx.pressable(UiColors.White, 12, UiColors.Border)
            onClick(onTap)
            addView(value, lp(0, WRAP, 1f))
            addView(ctx.icon(icon, UiColors.Grey, 18), lp(ctx.dp(18), ctx.dp(18)).apply { leftMargin = ctx.dp(4) })
        }
        lateinit var dialog: Dialog
        val (footer, _) = ctx.footerButtons(getString(R.string.reset), getString(R.string.filter),
            onCancel = { sender = null; from = null; to = null; refresh() },
            onOk = {
                vm.applyFilter(ThreadFilter(sender, from, to))
                dialog.dismiss()
            })
        val content = ctx.vertical {
            addView(ctx.horizontal {
                padDp(16, 4, 4, 4)
                gravity = Gravity.CENTER_VERTICAL
                addView(ctx.text(getString(R.string.filter), 18, UiColors.Title, bold = true), lp(0, WRAP, 1f))
                addView(ctx.iconButton(R.drawable.ic_tb_x, UiColors.Grey, getString(R.string.close)) { dialog.dismiss() })
            })
            addView(ctx.divider())
            addView(ctx.vScroll(ctx.vertical {
                padDp(0, 6)
                addView(section(R.string.sb_sender, select(senderValue, R.drawable.ic_tb_chevron_down) {
                    val options = listOf<MessageSender?>(null) + MessageSender.entries
                    choiceSheet(getString(R.string.sb_sender), options.map { getString(it?.label() ?: R.string.sb_sender_all) },
                        options.indexOf(sender)) { sender = options[it]; refresh() }
                }))
                addView(section(R.string.sb_date, ctx.horizontal {
                    addView(select(fromValue, R.drawable.ic_tb_calendar) {
                        pickDate(from ?: to) { d -> from = d; if (to != null && to!! < d) to = d; refresh() }
                    }, lp(0, WRAP, 1f))
                    addView(ctx.text("~", 14, UiColors.Grey) { padDp(6, 0) })
                    addView(select(toValue, R.drawable.ic_tb_calendar) {
                        pickDate(to ?: from) { d -> to = d; if (from != null && from!! > d) from = d; refresh() }
                    }, lp(0, WRAP, 1f))
                }))
            }), lp(MATCH, 0, 1f))
            addView(ctx.divider())
            addView(footer)
        }
        refresh()
        dialog = track(ctx.endSheet(content, widthFraction = 0.85f) { vm.panelOpen = false })
    }

    /** Bottom sheet with a title and one choice per row; the current one is blue with a check. */
    private fun choiceSheet(title: String, labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val ctx = requireContext()
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            addView(ctx.text(title, 17, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            labels.forEachIndexed { i, label ->
                addView(ctx.divider())
                val on = i == selected
                addView(ctx.horizontal {
                    padDp(16, 14)
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectable(ctx)
                    onClick { onPick(i); sheet.dismiss() }
                    addView(ctx.text(label, 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                })
            }
        }
        sheet = track(ctx.bottomSheet(ctx.vScroll(content)))
    }

    private fun pickDate(current: String?, onPick: (String) -> Unit) {
        val c = Calendar.getInstance()
        current?.split("-")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 3 }?.let { (y, m, d) -> c.set(y, m - 1, d) }
        track(DatePickerDialog(requireContext(), { _, y, m, d -> onPick(String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d)) },
            c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).apply {
            datePicker.maxDate = System.currentTimeMillis()
            show()
        })
    }

    @StringRes
    private fun ThreadTab.label(): Int = when (this) {
        ThreadTab.ALL -> R.string.sb_tab_all
        ThreadTab.WAITING -> R.string.sb_status_waiting
        ThreadTab.DISCUSSING -> R.string.sb_status_discussing
        ThreadTab.MEASURES -> R.string.sb_status_measures
        ThreadTab.SOLVED -> R.string.sb_status_solved
        ThreadTab.COMPLETED -> R.string.sb_status_completed
    }

    @StringRes
    private fun ThreadStatus.label(): Int = when (this) {
        ThreadStatus.WAITING -> R.string.sb_status_waiting
        ThreadStatus.DISCUSSING -> R.string.sb_status_discussing
        ThreadStatus.MEASURES -> R.string.sb_status_measures
        ThreadStatus.SOLVED -> R.string.sb_status_solved
        ThreadStatus.COMPLETED -> R.string.sb_status_completed
    }

    @StringRes
    private fun MessageSender.label(): Int = when (this) {
        MessageSender.SHOP -> R.string.sb_sender_shop
        MessageSender.OTHER -> if (channel == ThreadChannel.ADMIN) R.string.sb_sender_admin else R.string.sb_sender_user
    }

    companion object {
        /** Navigation argument: the [ThreadChannel] name. */
        const val ARG_CHANNEL = "channel"
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ThreadsViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: ThreadRepository,
) : ViewModel() {
    private val channel: ThreadChannel =
        runCatching { ThreadChannel.valueOf(saved.get<String>(ThreadsFragment.ARG_CHANNEL)!!) }.getOrDefault(ThreadChannel.USERS)
    private val tabName: StateFlow<String> = saved.getStateFlow(KEY_TAB, ThreadTab.ALL.name)
    /** Search mode (the header is a search field) and its text. */
    val searching: StateFlow<Boolean> = saved.getStateFlow(KEY_SEARCHING, false)
    val query: StateFlow<String> = saved.getStateFlow(KEY_QUERY, "")
    private val tick = MutableStateFlow(0)
    private val _refreshing = MutableStateFlow(false)
    /** True while a reload runs: the header shows a spinner instead of the reload button. */
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _filter = MutableStateFlow(ThreadFilter(
        saved.get<String>(KEY_SENDER)?.let { runCatching { MessageSender.valueOf(it) }.getOrNull() },
        saved[KEY_FROM],
        saved[KEY_TO],
    ))
    val filter: StateFlow<ThreadFilter> = _filter.asStateFlow()

    val tab: ThreadTab get() = runCatching { ThreadTab.valueOf(tabName.value) }.getOrDefault(ThreadTab.ALL)

    /** The threads shown, loaded on a worker thread; null until the first load ends. */
    /** Called with the new-message count when the load started by [reload] ends. */
    private var reloadDone: ((Int) -> Unit)? = null

    private val loaded: StateFlow<ThreadLoad?> = combine(tabName, query, _filter, tick, repo.changes) { t, q, f, _, _ -> Triple(t, q, f) }
        .mapLatest { (t, q, f) ->
            repo.page(channel, runCatching { ThreadTab.valueOf(t) }.getOrDefault(ThreadTab.ALL), q, f).also { l ->
                _refreshing.value = false
                reloadDone?.let { done -> reloadDone = null; done(if (l.loaded.data == null || l.loaded.fromCache) -1 else l.newMessages) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val state: StateFlow<ThreadPage?> = loaded.map { it?.loaded?.data }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Set when the list could not be loaded and nothing was saved. */
    val failure: StateFlow<ApiResult.Failure?> =
        loaded.map { l -> l?.loaded?.failure?.takeIf { l.loaded.data == null } }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** When showing a saved list (offline): when it was saved. */
    val offlineSince: StateFlow<Long?> =
        loaded.map { l -> l?.loaded?.takeIf { it.fromCache }?.savedAt }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setTab(t: ThreadTab) { saved[KEY_TAB] = t.name }

    fun setSearching(on: Boolean) {
        saved[KEY_SEARCHING] = on
        if (!on) saved[KEY_QUERY] = ""
    }

    fun setQuery(q: String) { saved[KEY_QUERY] = q }

    fun applyFilter(f: ThreadFilter) {
        saved[KEY_SENDER] = f.sender?.name
        saved[KEY_FROM] = f.from
        saved[KEY_TO] = f.to
        _filter.value = f
    }

    /** Checks for new messages in this box and loads the list again; ignored while a reload is still running. */
    /** Loads the list again from the server; [done] gets how many new messages arrived (-1 = offline / failed). */
    fun reload(done: (Int) -> Unit = {}) {
        if (_refreshing.value) return
        _refreshing.value = true
        reloadDone = done
        tick.value++
    }

    /** Starts a conversation in this box; [done] gets its id, or the failure. */
    fun start(purpose: String, content: String, done: (ApiResult<Long>) -> Unit) {
        viewModelScope.launch { done(repo.start(channel, purpose, content)) }
    }

    // Filter panel (kept so it reopens after a rotation).
    var panelOpen: Boolean
        get() = saved[KEY_PANEL] ?: false
        set(v) { saved[KEY_PANEL] = v }

    private companion object {
        const val KEY_TAB = "tab"
        const val KEY_SEARCHING = "searching"
        const val KEY_QUERY = "query"
        const val KEY_SENDER = "sender"
        const val KEY_FROM = "from"
        const val KEY_TO = "to"
        const val KEY_PANEL = "filter_panel"
    }
}
