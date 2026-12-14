package com.healthplus.app.ui.suggestion

import android.os.Bundle
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.ProgressBar
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.data.suggestion.ThreadRepository
import com.healthplus.app.domain.SuggestionThread
import com.healthplus.app.domain.ChatMessage
import com.healthplus.app.domain.MessageSender
import com.healthplus.app.domain.ThreadChannel
import com.healthplus.app.domain.ThreadStatus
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
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.PageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.blueHeader
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Suggestion Box (Users ↔ Company or Company ↔ Administration Department) → a conversation's chat page.
 * - Blue header with Back and the conversation's title (no sidebar, no bottom navigation bar).
 * - Chat history, oldest first: the other side's (user's or department's) messages on the left (white, sender name above), ours on
 *   the right (blue). The date and time are under every message.
 * - Users ↔ Company and the Petition box: a note at the top says every message is checked by the Administration Department first. Our
 *   messages waiting for approval are pale with "Waiting for approval" under them; the user only gets them once approved.
 * - No real-time updates: the latest [ThreadChatViewModel.PAGE] messages show first; **pull down at the top** loads
 *   earlier ones, **pull up at the bottom** checks for new messages (a spinner while checking; "No new messages" if none).
 * - At the bottom the message box and Send; a **completed** conversation shows a note instead (no sending).
 */
@AndroidEntryPoint
class ThreadChatFragment : PageFragment() {
    private val vm: ThreadChatViewModel by viewModels()
    override val withDrawer get() = false
    override val showBottomArea get() = false
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var bottomBar: LinearLayout
    private lateinit var field: EditText
    private lateinit var sendButton: View
    private var shownCount = -1
    private var headerTitle: String? = null
    private var bottomStatus: ThreadStatus? = null
    private lateinit var notice: View
    /** What the list shows, to rebuild it only when a message is added or approved. */
    private var shownKey: Any? = null
    private lateinit var pull: SwipeRefreshLayout
    /** First and last message shown, to keep the place when earlier messages are added above. */
    private var firstShownId: Long? = null
    private var lastShownId: Long? = null
    /** One "check for new messages" per drag past the bottom. */
    private var bottomPullFired = false
    private var dragStartY = 0f

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        list = ctx.vertical { padDp(12, 8, 12, 12) }
        scroll = ScrollView(ctx).apply {
            isFillViewport = true
            setBackgroundColor(UiColors.PageGrey)
            addView(list, android.widget.FrameLayout.LayoutParams(MATCH, WRAP))
            // Dragging up while already at the bottom: check for new messages.
            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { dragStartY = e.y; bottomPullFired = false }
                    MotionEvent.ACTION_MOVE -> if (!bottomPullFired && !v.canScrollVertically(1) && dragStartY - e.y > ctx.dp(48)) {
                        bottomPullFired = true
                        checkNew()
                    }
                }
                false
            }
        }
        // Pulling down at the top: earlier messages.
        pull = SwipeRefreshLayout(ctx).apply {
            setColorSchemeColors(UiColors.Blue)
            setOnRefreshListener { loadOlder() }
            addView(scroll, ViewGroup.LayoutParams(MATCH, MATCH))
        }
        field = ctx.plainField(getString(R.string.sb_message_hint), 15, singleLine = false,
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
            onChange = { syncSend() }).apply {
            minLines = 1
            maxLines = 4
            filters = arrayOf(InputFilter.LengthFilter(MAX_LENGTH))
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
        }
        sendButton = ctx.frame {
            contentDescription = getString(R.string.sb_send)
            isClickable = true
            isFocusable = true
            onClick { send() }
            addView(ctx.icon(R.drawable.ic_tb_send, UiColors.White, 20), flp(ctx.dp(20), ctx.dp(20), Gravity.CENTER))
        }
        bottomBar = ctx.vertical { setBackgroundColor(UiColors.White) }
        frame.setHeader(ctx.blueHeader("", onBack = { nav.back() }).view)
        notice = ctx.horizontal {
            visibility = View.GONE
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(UiColors.SoftBlue)
            padDp(16, 8)
            addView(ctx.icon(R.drawable.ic_tb_shield_check, UiColors.Blue, 18), lp(ctx.dp(18), ctx.dp(18)))
            addView(ctx.text(getString(R.string.sb_review_note), 12, UiColors.Blue), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(8) })
        }
        frame.setBody(ctx.vertical {
            addView(notice, lp(MATCH, WRAP))
            addView(pull, lp(MATCH, 0, 1f))
            addView(bottomBar, lp(MATCH, WRAP))
        })
        collect(combine(vm.state, vm.shown, vm.checking) { s, n, c -> Triple(s, n, c) }) { (s, n, c) ->
            if (s != null) render(s.first, s.second, n, c)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        shownCount = -1
        shownKey = null
        firstShownId = null
        lastShownId = null
        headerTitle = null
        bottomStatus = null
    }

    private fun render(t: SuggestionThread?, all: List<ChatMessage>, shown: Int, checking: Boolean) {
        val ctx = requireContext()
        if (t == null) { nav.back(); return }
        if (headerTitle != t.title) {
            headerTitle = t.title
            frame.setHeader(ctx.blueHeader(t.title, onBack = { nav.back() }).view)
        }
        notice.visibility = if (t.channel.reviewed) View.VISIBLE else View.GONE
        renderBottom(t.status)
        val messages = all.takeLast(shown)
        val more = all.size > messages.size
        val key = listOf(messages.map { it.id to it.approved }, more, checking)
        if (key == shownKey) return
        shownKey = key
        shownCount = messages.size
        // Where to land: earlier messages added above → keep the old first message where it was; a new message at
        // the end (or the first load) → the bottom.
        val oldFirst = firstShownId
        val olderAdded = oldFirst != null && messages.firstOrNull()?.id != oldFirst && messages.any { it.id == oldFirst }
        val newAtEnd = messages.lastOrNull()?.id != lastShownId
        val anchorTop = if (olderAdded) list.findViewWithTag<View>(oldFirst)?.top else null
        val scrollY = scroll.scrollY
        firstShownId = messages.firstOrNull()?.id
        lastShownId = messages.lastOrNull()?.id
        list.removeAllViews()
        list.addView(ctx.text(getString(if (more) R.string.sb_pull_older else R.string.sb_chat_start), 12, UiColors.Grey) {
            gravity = Gravity.CENTER
            padDp(0, 4, 0, 8)
        }, lp(MATCH, WRAP))
        messages.forEach { m -> list.addView(bubble(m).apply { tag = m.id }) }
        list.addView(if (checking) ctx.frame {
            addView(ProgressBar(ctx), flp(ctx.dp(24), ctx.dp(24), Gravity.CENTER))
        } else ctx.text(getString(R.string.sb_pull_newer), 12, UiColors.Grey) {
            gravity = Gravity.CENTER
            padDp(0, 8, 0, 4)
        }, lp(MATCH, if (checking) ctx.dp(40) else WRAP))
        scroll.post {
            when {
                olderAdded && anchorTop != null -> {
                    val newTop = list.findViewWithTag<View>(oldFirst)?.top ?: anchorTop
                    scroll.scrollTo(0, scrollY + newTop - anchorTop)
                }
                newAtEnd || checking -> scroll.fullScroll(View.FOCUS_DOWN)
            }
        }
    }

    private fun loadOlder() {
        if (!vm.loadOlder()) Toast.makeText(requireContext(), R.string.sb_no_older, Toast.LENGTH_SHORT).show()
        pull.isRefreshing = false
    }

    private fun checkNew() {
        vm.checkNew { n ->
            if (view != null && n == 0) Toast.makeText(requireContext(), R.string.sb_no_new, Toast.LENGTH_SHORT).show()
        }
    }

    /** Message box and Send, or — for a completed conversation — a note that no more messages can be sent. */
    private fun renderBottom(status: ThreadStatus) {
        if (bottomStatus == status) return
        bottomStatus = status
        val ctx = requireContext()
        bottomBar.removeAllViews()
        bottomBar.addView(ctx.divider())
        if (status == ThreadStatus.COMPLETED) {
            bottomBar.addView(ctx.text(getString(R.string.sb_completed_note), 14, UiColors.Grey) {
                gravity = Gravity.CENTER
                padDp(16, 16)
            }, lp(MATCH, WRAP))
            return
        }
        (field.parent as? LinearLayout)?.removeView(field)
        (sendButton.parent as? LinearLayout)?.removeView(sendButton)
        bottomBar.addView(ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(12, 8)
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = ctx.dp(44)
                padDp(14, 8)
                background = ctx.roundedDp(UiColors.PageGrey, 22)
                addView(field, lp(0, WRAP, 1f))
            }, lp(0, WRAP, 1f))
            addView(sendButton, lp(ctx.dp(44), ctx.dp(44)).apply { leftMargin = ctx.dp(8) })
        })
        syncSend()
    }

    /** Send is blue when there is something to send, grey otherwise. */
    private fun syncSend() {
        if (!::sendButton.isInitialized) return
        val on = field.text.toString().isNotBlank()
        sendButton.background = requireContext().pressable(if (on) UiColors.Blue else UiColors.Border, 22)
        sendButton.isEnabled = on
    }

    private fun send() {
        val text = field.text.toString().trim()
        if (text.isEmpty()) return
        vm.send(text) { ok ->
            if (view == null) return@send
            if (ok) {
                field.setText("")
                if (vm.reviewed) Toast.makeText(requireContext(), R.string.sb_sent_for_review, Toast.LENGTH_SHORT).show()
            } else Toast.makeText(requireContext(), R.string.sb_completed_note, Toast.LENGTH_SHORT).show()
        }
    }

    /** One message: theirs on the left (white, sender name above), ours on the right (blue); date and time underneath. */
    private fun bubble(m: ChatMessage): View {
        val ctx = requireContext()
        val mine = m.sender == MessageSender.SHOP
        val name = m.senderName.ifEmpty { getString(R.string.sb_me) }
        val maxWidth = (resources.displayMetrics.widthPixels * 0.75f).toInt()
        return ctx.vertical {
            gravity = if (mine) Gravity.END else Gravity.START
            padDp(0, 6)
            addView(ctx.text(name, 12, if (mine) UiColors.Grey else UiColors.Blue, bold = !mine, maxLines = 1) { padDp(4, 0, 4, 3) }, lp(WRAP, WRAP))
            // Waiting for the Administration Department's approval: pale bubble with a dashed-looking border.
            val pending = !m.approved
            addView(ctx.text(m.text, 15, when {
                pending -> UiColors.Blue
                mine -> UiColors.White
                else -> UiColors.Title
            }) {
                background = when {
                    pending -> ctx.roundedDp(UiColors.SoftBlue, 14, UiColors.Blue)
                    mine -> ctx.roundedDp(UiColors.Blue, 14)
                    else -> ctx.roundedDp(UiColors.White, 14, UiColors.Border)
                }
                padDp(12, 9)
                this.maxWidth = maxWidth
            }, lp(WRAP, WRAP))
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                padDp(4, 3, 4, 0)
                if (pending) {
                    addView(ctx.icon(R.drawable.ic_tb_clock, 0xFFC26A00.toInt(), 12), lp(ctx.dp(12), ctx.dp(12)))
                    addView(ctx.text(getString(R.string.sb_waiting_approval), 11, 0xFFC26A00.toInt(), bold = true, maxLines = 1),
                        lp(WRAP, WRAP).apply { leftMargin = ctx.dp(3); rightMargin = ctx.dp(6) })
                }
                addView(ctx.text(m.at, 11, UiColors.Grey, maxLines = 1), lp(WRAP, WRAP))
            }, lp(WRAP, WRAP))
        }
    }

    companion object {
        /** Navigation argument: the conversation id. */
        const val ARG_ID = "id"
        private const val MAX_LENGTH = 500
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ThreadChatViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: ThreadRepository,
) : ViewModel() {
    private val id: Long = saved[ThreadChatFragment.ARG_ID] ?: 0L

    /** The conversation (null if it does not exist) and its messages, loaded on a worker thread; null until loaded. */
    val state: StateFlow<Pair<SuggestionThread?, List<ChatMessage>>?> = repo.changes
        .mapLatest { repo.thread(id) to repo.messages(id) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private var sending = false

    /** How many of the latest messages are shown; pulling down at the top shows [PAGE] more. */
    val shown: StateFlow<Int> = saved.getStateFlow(KEY_SHOWN, PAGE)
    private val _checking = MutableStateFlow(false)
    /** True while checking for new messages (spinner under the last message). */
    val checking: StateFlow<Boolean> = _checking.asStateFlow()

    /** Shows [PAGE] earlier messages; false when there were none left. */
    fun loadOlder(): Boolean {
        val total = state.value?.second?.size ?: return false
        if (shown.value >= total) return false
        saved[KEY_SHOWN] = shown.value + PAGE
        return true
    }

    /** Loads messages that arrived since the page was loaded (worker thread); [done] gets how many. */
    fun checkNew(done: (Int) -> Unit) {
        if (_checking.value) return
        viewModelScope.launch {
            _checking.value = true
            val n = withContext(Dispatchers.Default) {
                delay(600)
                repo.checkNew(id)
            }
            // New messages count on top of what was shown, so earlier ones stay on screen.
            if (n > 0) saved[KEY_SHOWN] = shown.value + n
            _checking.value = false
            done(n)
        }
    }

    /** Users ↔ Company: our messages go to the Administration Department for approval first. */
    val reviewed: Boolean get() = state.value?.first?.channel?.reviewed == true

    /** Sends on a worker thread; [done] gets false when the conversation is completed. */
    fun send(text: String, done: (Boolean) -> Unit) {
        if (sending) return
        sending = true
        viewModelScope.launch {
            val ok = withContext(Dispatchers.Default) { repo.send(id, text) }
            sending = false
            if (ok) saved[KEY_SHOWN] = shown.value + 1
            done(ok)
        }
    }

    companion object {
        /** Messages shown at first and added per pull at the top. */
        const val PAGE = 15
        private const val KEY_SHOWN = "shown"
    }
}
