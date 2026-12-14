package com.healthplus.app.ui.suggestion

import android.os.Bundle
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
import kotlinx.coroutines.flow.SharingStarted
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

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        list = ctx.vertical { padDp(12, 8, 12, 12) }
        scroll = ScrollView(ctx).apply {
            isFillViewport = true
            setBackgroundColor(UiColors.PageGrey)
            addView(list, android.widget.FrameLayout.LayoutParams(MATCH, WRAP))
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
            addView(scroll, lp(MATCH, 0, 1f))
            addView(bottomBar, lp(MATCH, WRAP))
        })
        collect(vm.state) { s -> if (s != null) render(s.first, s.second) }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        shownCount = -1
        shownKey = null
        headerTitle = null
        bottomStatus = null
    }

    private fun render(t: SuggestionThread?, messages: List<ChatMessage>) {
        val ctx = requireContext()
        if (t == null) { nav.back(); return }
        if (headerTitle != t.title) {
            headerTitle = t.title
            frame.setHeader(ctx.blueHeader(t.title, onBack = { nav.back() }).view)
        }
        notice.visibility = if (t.channel.reviewed) View.VISIBLE else View.GONE
        renderBottom(t.status)
        val key = messages.map { it.id to it.approved }
        if (key == shownKey) return
        shownKey = key
        shownCount = messages.size
        list.removeAllViews()
        messages.forEach { list.addView(bubble(it)) }
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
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
    saved: SavedStateHandle,
    private val repo: ThreadRepository,
) : ViewModel() {
    private val id: Long = saved[ThreadChatFragment.ARG_ID] ?: 0L

    /** The conversation (null if it does not exist) and its messages, loaded on a worker thread; null until loaded. */
    val state: StateFlow<Pair<SuggestionThread?, List<ChatMessage>>?> = repo.changes
        .mapLatest { repo.thread(id) to repo.messages(id) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private var sending = false

    /** Users ↔ Company: our messages go to the Administration Department for approval first. */
    val reviewed: Boolean get() = state.value?.first?.channel?.reviewed == true

    /** Sends on a worker thread; [done] gets false when the conversation is completed. */
    fun send(text: String, done: (Boolean) -> Unit) {
        if (sending) return
        sending = true
        viewModelScope.launch {
            val ok = withContext(Dispatchers.Default) { repo.send(id, text) }
            sending = false
            done(ok)
        }
    }
}
