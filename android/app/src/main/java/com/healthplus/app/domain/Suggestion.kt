package com.healthplus.app.domain

/**
 * Which Suggestion Box a conversation belongs to: Users ↔ Company (customers and our shop), Company ↔ Administration
 * Department, or Petition / Proposal / Special Opinion Box (users' petitions, proposals and special opinions to our
 * shop). All use the same list and chat pages.
 */
enum class ThreadChannel {
    USERS, ADMIN, PETITION;

    /** Messages go to the Administration Department for approval before the other side gets them (all but Admin). */
    val reviewed: Boolean get() = this != ADMIN
}

/**
 * Where a Suggestion Box conversation stands. Users ↔ Company only: [WAITING] = a message is waiting for the
 * Administration Department's approval; [MEASURES] = measures are needed (the shop has to act on it, e.g. fix a
 * delivery or a price).
 */
enum class ThreadStatus { WAITING, DISCUSSING, MEASURES, SOLVED, COMPLETED }

/** Nav bar of a Suggestion Box list page; [status] null = All. */
enum class ThreadTab(val status: ThreadStatus?) {
    ALL(null), WAITING(ThreadStatus.WAITING), DISCUSSING(ThreadStatus.DISCUSSING), MEASURES(ThreadStatus.MEASURES),
    SOLVED(ThreadStatus.SOLVED), COMPLETED(ThreadStatus.COMPLETED);

    companion object {
        /** The nav bar of [channel]: Users ↔ Company has every tab; the other boxes have no Waiting / Measures needed. */
        fun of(channel: ThreadChannel): List<ThreadTab> =
            if (channel == ThreadChannel.USERS) entries else listOf(ALL, DISCUSSING, SOLVED, COMPLETED)
    }
}

/** Who wrote a message: our shop, or the other side (the user, or the administration department). */
enum class MessageSender { SHOP, OTHER }

/**
 * A conversation between the shop and a user or the administration department ([channel]). [lastSenderName] wrote the
 * last message (empty = the signed-in user, shown as "Me") at [lastAt] ("yyyy-MM-dd HH:mm"); [summary] is a short summary of the content; [messages] how many messages it has.
 */
data class SuggestionThread(
    val id: Long,
    val channel: ThreadChannel,
    val status: ThreadStatus,
    val title: String,
    val lastSender: MessageSender,
    val lastSenderName: String,
    val lastAt: String,
    val summary: String,
    val messages: Int,
)

/** Filter panel: last message from [sender] (null = anyone), last message date [from]..[to] ("yyyy-MM-dd", inclusive). */
data class ThreadFilter(val sender: MessageSender? = null, val from: String? = null, val to: String? = null) {
    val active: Boolean get() = sender != null || from != null || to != null
}

/** One load of the page: the threads of the tab shown and the count of every tab (both after search and filter). */
data class ThreadPage(val items: List<SuggestionThread>, val counts: Map<ThreadTab, Int>)

/**
 * One chat message. [senderName] empty = the signed-in user ("Me"); [at] is "yyyy-MM-dd HH:mm".
 * Users ↔ Company and Petition box: every message goes to the Administration Department first and reaches the other
 * side only once [approved]; until then only its sender sees it. Company ↔ Administration Department messages are
 * approved at once.
 */
data class ChatMessage(
    val id: Long,
    val sender: MessageSender,
    val senderName: String,
    val text: String,
    val at: String,
    val approved: Boolean = true,
)
