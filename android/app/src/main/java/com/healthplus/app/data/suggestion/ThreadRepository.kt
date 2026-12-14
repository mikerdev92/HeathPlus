package com.healthplus.app.data.suggestion

import com.healthplus.app.domain.ChatMessage
import com.healthplus.app.domain.MessageSender
import com.healthplus.app.domain.SuggestionThread
import com.healthplus.app.domain.ThreadChannel
import com.healthplus.app.domain.ThreadFilter
import com.healthplus.app.domain.ThreadPage
import com.healthplus.app.domain.ThreadStatus
import com.healthplus.app.domain.ThreadTab
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Suggestion Box conversations (Users ↔ Company and Company ↔ Administration Department) and their messages: in-memory
 * example data (works offline) until the suggestion API exists. Ids are unique across the boxes.
 *
 * Nothing arrives in real time: messages the other side wrote after the page was loaded wait in [incoming] until the
 * shop checks for new messages ([checkNew]), by pulling at the top / bottom of a list or chat.
 */
@Singleton
class ThreadRepository @Inject constructor() {
    private val threads: MutableList<SuggestionThread> =
        (build(ThreadChannel.USERS, USERS, 30, 1000) + build(ThreadChannel.ADMIN, ADMIN, 34, 0) +
            build(ThreadChannel.PETITION, PETITION, 26, 2000)).toMutableList()
    /** Chat history per conversation, made on first open. */
    private val messages = mutableMapOf<Long, MutableList<ChatMessage>>()
    /** Example replies from the other side that have "arrived" but are not loaded yet (delivered by [checkNew]). */
    private val incoming: MutableMap<Long, MutableList<ChatMessage>> = threads
        .filter { (it.status == ThreadStatus.DISCUSSING || it.status == ThreadStatus.MEASURES) && it.id % 3 == 0L }
        .associate { it.id to mutableListOf(arrival(it)) }
        .toMutableMap()
    private val _changes = MutableStateFlow(0)
    /** Bumped when a message is sent or a conversation started: list and chat reload. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    /**
     * Conversations of [channel] in [tab] matching [query] (title, summary or sender) and [filter], the latest message
     * first. Call off the main thread.
     */
    fun page(channel: ThreadChannel, tab: ThreadTab, query: String, filter: ThreadFilter): ThreadPage = synchronized(this) {
        val q = query.trim()
        val matching = threads.filter {
            it.channel == channel &&
                (q.isEmpty() || it.title.contains(q, true) || it.summary.contains(q, true) || it.lastSenderName.contains(q, true)) &&
                (filter.sender == null || it.lastSender == filter.sender) &&
                (filter.from == null || it.lastAt.take(10) >= filter.from) &&
                (filter.to == null || it.lastAt.take(10) <= filter.to)
        }
        val counts = ThreadTab.of(channel).associateWith { t -> matching.count { t.status == null || it.status == t.status } }
        ThreadPage(matching.filter { tab.status == null || it.status == tab.status }.sortedByDescending { it.lastAt }, counts)
    }

    fun thread(id: Long): SuggestionThread? = synchronized(this) { threads.firstOrNull { it.id == id } }

    /**
     * The conversation's messages as our shop sees them, oldest first: ours (approved or not) and the other side's
     * approved ones (a user's message waiting for approval has not reached us). Call off the main thread.
     */
    fun messages(id: Long): List<ChatMessage> = synchronized(this) {
        val t = threads.firstOrNull { it.id == id } ?: return emptyList()
        messages.getOrPut(id) { history(t).toMutableList() }.filter { it.approved || it.sender == MessageSender.SHOP }
    }

    /**
     * Loads the messages that arrived for conversation [id] since it was last loaded; returns how many. Call off the
     * main thread.
     */
    fun checkNew(id: Long): Int = synchronized(this) { deliver(id) }

    /** Loads the messages that arrived in every conversation of [channel]; returns how many. Call off the main thread. */
    fun checkNew(channel: ThreadChannel): Int = synchronized(this) {
        threads.filter { it.channel == channel }.map { it.id }.sumOf { deliver(it) }
    }

    private fun deliver(id: Long): Int {
        val arrived = incoming.remove(id) ?: return 0
        val i = threads.indexOfFirst { it.id == id }
        if (i < 0 || arrived.isEmpty()) return 0
        val list = messages.getOrPut(id) { history(threads[i]).toMutableList() }
        val now = now()
        arrived.forEach { m -> list += m.copy(id = (list.maxOfOrNull { it.id } ?: 0) + 1, at = now) }
        val last = list.last()
        threads[i] = threads[i].copy(lastSender = last.sender, lastSenderName = last.senderName, lastAt = now,
            summary = last.text, messages = list.size)
        _changes.value++
        return arrived.size
    }

    /**
     * Sends [text] from the signed-in user. Refused (false) for a completed conversation.
     * - Company ↔ Administration Department: delivered at once; the conversation becomes Discussing.
     * - Users ↔ Company: sent to the Administration Department first and delivered once approved; the conversation is
     *   Waiting meanwhile (Measures needed stays, since the measures still apply).
     * - Petition box: also approved first, but the box has no Waiting tab, so the conversation becomes Discussing.
     */
    fun send(id: Long, text: String): Boolean = synchronized(this) {
        val i = threads.indexOfFirst { it.id == id }
        if (i < 0 || threads[i].status == ThreadStatus.COMPLETED) return false
        val list = messages.getOrPut(id) { history(threads[i]).toMutableList() }
        val now = now()
        val review = threads[i].channel.reviewed
        list += ChatMessage((list.maxOfOrNull { it.id } ?: 0) + 1, MessageSender.SHOP, "", text.trim(), now, approved = !review)
        val status = when {
            threads[i].status == ThreadStatus.MEASURES -> ThreadStatus.MEASURES
            threads[i].channel == ThreadChannel.USERS -> ThreadStatus.WAITING
            else -> ThreadStatus.DISCUSSING
        }
        threads[i] = threads[i].copy(status = status, lastSender = MessageSender.SHOP, lastSenderName = "",
            lastAt = now, summary = text.trim(), messages = list.size)
        _changes.value++
        true
    }

    /**
     * Starts a conversation in [channel] about [purpose] with [content] as its first message; returns its id. In Users ↔
     * Company the first message waits for the Administration Department's approval like any other.
     */
    fun start(channel: ThreadChannel, purpose: String, content: String): Long = synchronized(this) {
        val id = (threads.maxOfOrNull { it.id } ?: 0) + 1
        val now = now()
        val review = channel.reviewed
        threads += SuggestionThread(id, channel, if (channel == ThreadChannel.USERS) ThreadStatus.WAITING else ThreadStatus.DISCUSSING, purpose.trim(),
            MessageSender.SHOP, "", now, content.trim(), 1)
        messages[id] = mutableListOf(ChatMessage(1, MessageSender.SHOP, "", content.trim(), now, approved = !review))
        _changes.value++
        id
    }

    /** Example content of one box. [first] says who opened the conversation (wrote the summary). */
    private class Script(
        val topics: List<Pair<String, String>>,
        val first: MessageSender,
        val shopNames: List<String>,
        val otherNames: List<String>,
        val shopReplies: List<String>,
        val otherReplies: List<String>,
    )

    private companion object {
        fun now(): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())

        /** Our staff by name. */
        val SHOP_NAMES = listOf("Wang Lei", "Li Na", "Chen Tao", "Zhou Min")

        /** Users ↔ Company: customers write in with suggestions and complaints; our staff answer. */
        val USERS = Script(
            topics = listOf(
                "Late delivery" to "My order arrived two days later than the delivery time shown. Could you please deliver on time or tell us when it will be late?",
                "Add more vitamin brands" to "Please add more vitamin brands for children. I can only find one brand in your shop at the moment.",
                "Pharmacist advice by chat" to "It would be helpful if a pharmacist could answer questions by chat before I place an order.",
                "Wrong item received" to "I ordered 500 mg tablets but received 250 mg. How can I exchange them?",
                "Packaging suggestion" to "The cold box for my insulin was damaged. Please use stronger packaging for cold-chain items.",
                "Night delivery" to "Could you offer delivery after 9 pm? I work late and cannot receive orders during the day.",
                "Price higher than other shops" to "The blood pressure monitor is cheaper in other shops. Will you lower the price or offer a coupon?",
                "Prescription upload" to "Uploading my prescription photo fails every time on my phone. Is there another way to send it?",
                "Points not added" to "My points from last week's order were not added to my account.",
                "Opening hours" to "Your shop page says you open at 8 am but the shop was closed at 8:30. Please update the hours.",
                "Thank you to the deliverer" to "The deliverer was very kind and called before arriving. Please pass on my thanks.",
                "Refund still pending" to "I returned an item ten days ago but the refund has not arrived yet.",
            ),
            first = MessageSender.OTHER,
            shopNames = SHOP_NAMES,
            otherNames = listOf("Zhang Wei", "Liu Yang", "Huang Xin", "Zhao Mei", "Wu Hao", "Xu Jing", "Sun Li", "Ma Rui"),
            shopReplies = listOf(
                "Thank you for telling us. We are sorry for the trouble and are checking it now.",
                "Could you send us your order number so we can look into it?",
                "We have passed your suggestion to the manager. Thank you!",
                "This has been fixed. Please let us know if anything else goes wrong.",
                "We have issued a coupon to your account as an apology.",
            ),
            otherReplies = listOf(
                "The order number is in my order history, the one from last Monday.",
                "Thank you for the quick answer.",
                "OK, I will wait for your update.",
                "It works now, thank you.",
            ),
        )

        /** Company ↔ Administration Department: our shop writes to the department; department staff answer ("Admin"). */
        val ADMIN = Script(
            topics = listOf(
                "Business licence renewal" to "We uploaded the renewed business licence. Please confirm the new expiry date has been updated on our shop profile.",
                "Cold-chain delivery rules" to "Could you clarify whether vaccines may be delivered by third-party couriers, or only by our own deliverers with cold boxes?",
                "Price check on insulin pens" to "Our insulin pen prices were flagged as above the regional guide price. We have attached the supplier invoice for review.",
                "Prescription upload issue" to "Customers report that prescription photos fail to upload on older phones. Is there a size limit we should tell them about?",
                "Holiday opening hours" to "Please approve our Spring Festival opening hours so they can be shown to customers on the shop page.",
                "Refund dispute #8841" to "A customer asked for a refund after opening a sealed product. We would like the department's ruling before we answer.",
                "Ad placement request" to "We would like to place our vitamins promotion in the home page banner for two weeks next month. What documents are needed?",
                "Settlement delay" to "Last week's settlement has not reached our wallet. Could you check whether anything is missing from our bank details?",
                "New product category" to "We plan to sell medical devices (blood pressure monitors). Do we need a separate permit to list them?",
                "Inspection report" to "The routine inspection report mentions storage temperature logs. We have now added daily logs and attached photos.",
                "Delivery region change" to "We want to add two districts to our delivery regions. Please confirm whether the delivery fee rules need approval.",
                "Account access for staff" to "One of our pharmacists cannot sign in after changing phones. Can the department reset the device binding?",
            ),
            first = MessageSender.SHOP,
            shopNames = SHOP_NAMES,
            otherNames = listOf("Admin · Liu Fang", "Admin · Zhao Jie", "Admin · Sun Hao"),
            shopReplies = listOf(
                "Thank you. We have attached the document you asked for.",
                "Understood. Is there anything else we need to prepare?",
                "We have made the change on our side. Please check again.",
                "Could you tell us when we can expect an answer?",
            ),
            otherReplies = listOf(
                "Thank you, we have received your message and passed it to the responsible team.",
                "Could you send us a photo or scan of the related document?",
                "We checked the records. Please allow one to two working days for the update.",
                "This is allowed as long as the storage conditions are recorded. Please keep the logs for six months.",
                "The change has been approved and will show on your shop page shortly.",
            ),
        )

        /** Petition / Proposal / Special Opinion Box: users send petitions, proposals and special opinions; our staff answer. */
        val PETITION = Script(
            topics = listOf(
                "Petition: open on Sundays" to "Many people in our neighbourhood work on weekdays. We petition the shop to open on Sunday mornings.",
                "Proposal: refill reminders" to "I propose a reminder before my regular medicine runs out, so I can reorder in time.",
                "Special opinion: plastic packaging" to "In my opinion the shop uses too much plastic. Paper bags would be better for small orders.",
                "Petition: wheelchair access" to "The step at the shop entrance is hard for wheelchair users. We petition for a ramp.",
                "Proposal: elderly discount" to "I propose a small discount for customers over 65 on everyday medicines.",
                "Special opinion: product reviews" to "Some reviews on the product pages look fake. I think only buyers should be able to review.",
                "Proposal: health talks" to "Could the pharmacists hold a short monthly talk about seasonal health, such as flu prevention?",
                "Petition: more parking" to "Parking in front of the shop is always full. We ask the shop to arrange a few short-stay spaces.",
                "Special opinion: delivery fee" to "I think the delivery fee for nearby addresses is too high compared with the distance.",
                "Proposal: loyalty card for family" to "Let family members share one points account so the points add up faster.",
            ),
            first = MessageSender.OTHER,
            shopNames = SHOP_NAMES,
            otherNames = listOf("Gao Fei", "Lin Yu", "He Ping", "Tang Lan", "Guo Qiang", "Deng Hui", "Feng Yan"),
            shopReplies = listOf(
                "Thank you for your proposal. We have passed it to the manager for review.",
                "We are discussing this with our team and will reply within a week.",
                "Your petition has been accepted. We will announce the change on the shop page.",
                "Thank you for your opinion. We will consider it in our next review.",
            ),
            otherReplies = listOf(
                "Thank you, I look forward to hearing from you.",
                "Several neighbours agree with this as well.",
                "Is there any update on this?",
                "That is good news, thank you.",
            ),
        )

        /** The example reply that "arrives" later in conversation [t] (from its user, or a department member). */
        fun arrival(t: SuggestionThread): ChatMessage {
            val s = script(t.channel)
            val seed = t.id.toInt()
            val name = if (t.channel == ThreadChannel.ADMIN) s.otherNames[(seed + 1) % s.otherNames.size] else s.otherNames[seed % s.otherNames.size]
            return ChatMessage(0, MessageSender.OTHER, name, s.otherReplies[(seed + 2) % s.otherReplies.size], now())
        }

        fun script(c: ThreadChannel) = when (c) {
            ThreadChannel.USERS -> USERS
            ThreadChannel.ADMIN -> ADMIN
            ThreadChannel.PETITION -> PETITION
        }

        /**
         * Example history: the opener's first message is the summary, then the two sides take turns, ending with the
         * thread's last sender.
         */
        fun history(t: SuggestionThread): List<ChatMessage> {
            val s = script(t.channel)
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
            val last = runCatching { fmt.parse(t.lastAt) }.getOrNull() ?: Date()
            val n = t.messages.coerceAtLeast(1)
            val seed = t.id.toInt()
            val opener = s.otherNames[seed % s.otherNames.size]
            return (0 until n).map { i ->
                // Walk back from the last message: newest is index n-1.
                val fromEnd = n - 1 - i
                val sender = if (i == 0) s.first
                    else if ((fromEnd % 2 == 0) == (t.lastSender == MessageSender.SHOP)) MessageSender.SHOP else MessageSender.OTHER
                val at = Calendar.getInstance().apply { time = last; add(Calendar.MINUTE, -fromEnd * (37 + (seed * 13) % 90)) }
                val name = when {
                    i == n - 1 -> t.lastSenderName
                    // A user conversation is one customer from start to end.
                    sender == MessageSender.OTHER && t.channel != ThreadChannel.ADMIN -> opener
                    sender == MessageSender.OTHER -> s.otherNames[(seed + i) % s.otherNames.size]
                    else -> s.shopNames[(seed + i) % s.shopNames.size]
                }
                val text = when {
                    i == 0 -> t.summary
                    sender == MessageSender.OTHER -> s.otherReplies[(seed + i) % s.otherReplies.size]
                    else -> s.shopReplies[(seed + i) % s.shopReplies.size]
                }
                // A waiting conversation's last message (ours) is still with the Administration Department.
                // Petition box: some ongoing conversations also end with a reply of ours still being checked.
                val pending = i == n - 1 && (t.status == ThreadStatus.WAITING ||
                    (t.channel == ThreadChannel.PETITION && t.status == ThreadStatus.DISCUSSING && t.lastSender == MessageSender.SHOP && seed % 2 == 0))
                ChatMessage((i + 1).toLong(), sender, name, text, fmt.format(at.time), approved = !pending)
            }
        }

        fun build(channel: ThreadChannel, s: Script, count: Int, idBase: Long): List<SuggestionThread> {
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
            return (0 until count).map { i ->
                val id = idBase + i + 1
                val k = i * 37 + 5 + idBase.toInt() % 7
                val (title, summary) = s.topics[i % s.topics.size]
                val at = Calendar.getInstance().apply {
                    add(Calendar.HOUR_OF_DAY, -(i * i * 2 + k % 7))
                    set(Calendar.MINUTE, k % 60)
                }
                // Newer conversations are still being discussed; older ones are solved, the oldest completed (closed).
                val status = when {
                    // Users ↔ Company: the newest are waiting for our first answer; some need measures.
                    channel == ThreadChannel.USERS && i < 4 -> ThreadStatus.WAITING
                    channel == ThreadChannel.USERS && (i in 4..13) && i % 3 == 0 -> ThreadStatus.MEASURES
                    i < 10 || k % 9 == 0 -> ThreadStatus.DISCUSSING
                    i < count * 2 / 3 -> ThreadStatus.SOLVED
                    else -> ThreadStatus.COMPLETED
                }
                // A waiting conversation ends with our reply, still waiting for the Administration Department's approval.
                val waiting = status == ThreadStatus.WAITING
                val sender = if (waiting || k % 2 == 0) MessageSender.SHOP else MessageSender.OTHER
                val name = when {
                    sender == MessageSender.SHOP -> s.shopNames[k % s.shopNames.size]
                    // A user conversation keeps the same customer as its opener (see history).
                    channel != ThreadChannel.ADMIN -> s.otherNames[id.toInt() % s.otherNames.size]
                    else -> s.otherNames[k % s.otherNames.size]
                }
                SuggestionThread(id, channel, status, title, sender, name, fmt.format(at.time), summary,
                    if (waiting) 2 + k % 5 else 4 + k % 27)
            }
        }
    }
}
