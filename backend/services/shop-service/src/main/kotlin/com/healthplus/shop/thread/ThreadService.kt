package com.healthplus.shop.thread

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.shop.domain.MessageReview
import com.healthplus.shop.domain.MessageSender
import com.healthplus.shop.domain.ShopRepository
import com.healthplus.shop.domain.SuggestionThread
import com.healthplus.shop.domain.ThreadChannel
import com.healthplus.shop.domain.ThreadMessage
import com.healthplus.shop.domain.ThreadMessageRepository
import com.healthplus.shop.domain.ThreadRepository
import com.healthplus.shop.domain.ThreadStatus
import com.healthplus.shop.product.BulkResult
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import com.healthplus.shop.support.Queries
import com.healthplus.shop.support.SortBy
import com.healthplus.shop.support.Where
import com.healthplus.shop.support.containsAny
import com.healthplus.shop.support.pageRequest
import com.healthplus.shop.support.toResult
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.persistence.criteria.Predicate
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Size

data class ThreadView(
    val id: Long,
    val shopId: Long,
    val channel: ThreadChannel,
    val status: ThreadStatus,
    val title: String,
    val counterpartName: String,
    val lastSender: MessageSender,
    val lastSenderName: String,
    val lastAt: Instant,
    val summary: String,
    val messages: Int,
    val createdAt: Instant,
)

data class ThreadPageView(val page: PageResult<ThreadView>, val counts: Map<String, Long>)

/** [senderName] empty = the signed-in shop user ("Me" in the app). [review] PENDING = waiting for approval. */
data class MessageView(
    val id: Long,
    val threadId: Long,
    val sender: MessageSender,
    val senderName: String,
    val text: String,
    val at: Instant,
    val review: MessageReview,
    val approved: Boolean,
)

/** Approval queue row: the message and where it belongs. */
data class QueueItemView(val message: MessageView, val thread: ThreadView, val shopName: String)

data class ThreadQuery(
    val channel: ThreadChannel? = null,
    val status: ThreadStatus? = null,
    val q: String? = null,
    val sender: MessageSender? = null,
    val from: LocalDate? = null,
    val to: LocalDate? = null,
    val shopId: Long? = null,
)

data class NewThreadRequest(
    @field:NotBlank @field:Size(max = 200) val purpose: String,
    @field:NotBlank @field:Size(max = 500) val content: String,
    /** Which box; default Company ↔ Administration Department. */
    val channel: ThreadChannel? = null,
)

data class MessageRequest(@field:NotBlank @field:Size(max = 500) val text: String)

data class ThreadStatusRequest(@field:NotNull val status: ThreadStatus?)

/** A product the customer of a conversation ordered: how many in all, in how many orders, and when last. */
data class CustomerItemView(val productId: Long?, val productNo: String, val name: String, val quantity: Int, val lastOrderedAt: java.time.Instant, val orders: Int)

@Service
class ThreadService(
    private val threads: ThreadRepository,
    private val messages: ThreadMessageRepository,
    private val shops: ShopRepository,
    private val queries: Queries,
    private val audit: Auditor,
    private val clock: Clock,
    @org.springframework.context.annotation.Lazy private val questions: com.healthplus.shop.qa.QuestionService,
) {
    @Transactional(readOnly = true)
    fun page(query: ThreadQuery, zone: ZoneId, page: Int, size: Int): ThreadPageView {
        val filtered: Where<SuggestionThread> = { r, cq, cb ->
            val p = mutableListOf<Predicate>()
            query.shopId?.let { p += cb.equal(r.get<Long>("shopId"), it) }
            query.channel?.let { p += cb.equal(r.get<ThreadChannel>("channel"), it) }
            query.q?.takeIf { it.isNotBlank() }?.let { p += cb.containsAny(r, it, "title", "summary", "lastSenderName", "counterpartName") }
            query.sender?.let { p += cb.equal(r.get<MessageSender>("lastSender"), it) }
            query.from?.let { p += cb.greaterThanOrEqualTo(r.get("lastAt"), it.atStartOfDay(zone).toInstant()) }
            query.to?.let { p += cb.lessThan(r.get("lastAt"), it.plusDays(1).atStartOfDay(zone).toInstant()) }
            p
        }
        val tab: Where<SuggestionThread> = { r, cq, cb -> filtered(r, cq, cb) + listOfNotNull(query.status?.let { cb.equal(r.get<ThreadStatus>("status"), it) }) }
        val result = queries.page(SuggestionThread::class.java, tab, listOf(SortBy("lastAt", false), SortBy("id", false)), pageRequest(page, size))
        val byStatus = queries.countBy(SuggestionThread::class.java, "status", filtered)
        val counts = linkedMapOf("ALL" to byStatus.values.sum()) + ThreadStatus.values().associate { it.name to (byStatus[it.name] ?: 0L) }
        return ThreadPageView(result.toResult { it.view() }, counts)
    }

    @Transactional(readOnly = true)
    fun get(shopId: Long?, id: Long): ThreadView = thread(shopId, id).view()

    /**
     * Chat history page. The shop sees its own messages (even while waiting for approval) and the other side's
     * approved ones. [before] pages back (newest [limit] older than it); [after] checks for new messages.
     */
    @Transactional(readOnly = true)
    fun messages(shopId: Long?, id: Long, before: Long?, after: Long?, limit: Int): List<MessageView> {
        thread(shopId, id)
        val n = limit.coerceIn(1, 100)
        // Over-fetch a little: hidden messages (the other side's, not yet approved) are filtered out for the shop.
        val rows = if (after != null) messages.after(id, after, PageRequest.of(0, n * 2))
        else messages.pageBefore(id, before ?: Long.MAX_VALUE, PageRequest.of(0, n * 2)).reversed()
        val visible = if (shopId == null) rows else rows.filter { it.sender == MessageSender.SHOP || it.review == MessageReview.APPROVED }
        val page = if (after != null) visible.take(n) else visible.takeLast(n)
        return page.map { it.view() }
    }

    /**
     * New conversation (Purpose, Content). Company ↔ Administration Department (default): starts Discussing, delivered
     * at once. Reviewed boxes: the first message waits for the department's approval like any other, and the
     * conversation starts Waiting (Users ↔ Company) or Discussing (Petition box, which has no Waiting tab).
     */
    @Transactional
    fun create(caller: Caller, shopId: Long, req: NewThreadRequest): ThreadView {
        val now = Instant.now(clock)
        val channel = req.channel ?: ThreadChannel.ADMIN
        requireWrite(channel)
        val t = threads.save(
            SuggestionThread(
                shopId = shopId, channel = channel,
                status = if (channel == ThreadChannel.USERS) ThreadStatus.WAITING else ThreadStatus.DISCUSSING,
                title = req.purpose.trim(), counterpartName = counterpart(channel), lastSender = MessageSender.SHOP,
                lastSenderName = null, lastAt = now, summary = summary(req.content), messageCount = 1, createdAt = now,
            ),
        )
        val review = if (channel.reviewed) MessageReview.PENDING else MessageReview.APPROVED
        messages.save(ThreadMessage(t.id!!, shopId, MessageSender.SHOP, null, req.content.trim(), review, createdAt = now))
        audit.record(caller, "THREAD_CREATE", "Thread", t.id, shopId, t.title)
        return t.view()
    }

    /**
     * The shop sends a message. Reviewed boxes (Users, Petition): it waits for the Administration Department's
     * approval and only the shop sees it meanwhile. Users box → Waiting (Measures needed stays); Petition → Discussing.
     * Admin box: delivered at once; a Solved conversation goes back to Discussing.
     */
    @Transactional
    fun send(caller: Caller, shopId: Long, id: Long, text: String): MessageView {
        val t = thread(shopId, id)
        requireWrite(t.channel)
        if (t.status == ThreadStatus.COMPLETED) throw ApiException.conflict("THREAD_COMPLETED", "This conversation is completed. You can no longer send messages.")
        val now = Instant.now(clock)
        val review = if (t.channel.reviewed) MessageReview.PENDING else MessageReview.APPROVED
        val m = messages.save(ThreadMessage(id, shopId, MessageSender.SHOP, null, text.trim(), review, createdAt = now))
        t.status = when (t.channel) {
            ThreadChannel.USERS -> if (t.status == ThreadStatus.MEASURES) ThreadStatus.MEASURES else ThreadStatus.WAITING
            ThreadChannel.PETITION, ThreadChannel.ADMIN -> ThreadStatus.DISCUSSING
        }
        touch(t, MessageSender.SHOP, "", text, now)
        audit.record(caller, "MESSAGE_SEND", "Thread", id, shopId, review.name)
        return m.view()
    }

    // ---- Administration Department (admin panel) ----

    /** Messages waiting for approval, oldest first (first come, first served). */
    @Transactional(readOnly = true)
    fun queue(channel: ThreadChannel?, review: MessageReview, q: String?, page: Int, size: Int): PageResult<QueueItemView> {
        val where: Where<ThreadMessage> = { r, cq, cb ->
            val p = mutableListOf<Predicate>(cb.equal(r.get<MessageReview>("review"), review))
            q?.takeIf { it.isNotBlank() }?.let { p += cb.containsAny(r, it, "body", "senderName") }
            channel?.let { ch ->
                val sub = cq.subquery(Long::class.javaObjectType)
                val t = sub.from(SuggestionThread::class.java)
                sub.select(t.get("id")).where(cb.equal(t.get<ThreadChannel>("channel"), ch))
                p += r.get<Long>("threadId").`in`(sub)
            }
            p
        }
        val result = queries.page(ThreadMessage::class.java, where, listOf(SortBy("createdAt", review != MessageReview.PENDING), SortBy("id", true)), pageRequest(page, size))
        val threadById = threads.findAllById(result.content.map { it.threadId }.distinct()).associateBy { it.id }
        val shopNames = shops.findAllById(threadById.values.map { it.shopId }.distinct()).associate { it.id to it.name }
        return result.toResult { m ->
            val t = threadById.getValue(m.threadId)
            QueueItemView(m.view(), t.view(), shopNames[t.shopId].orEmpty())
        }
    }

    @Transactional
    fun review(caller: Caller, messageId: Long, approve: Boolean): MessageView {
        val m = messages.findById(messageId).orElseThrow { ApiException.notFound("Message") }
        apply(caller, m, approve)
        return m.view()
    }

    @Transactional
    fun bulkReview(caller: Caller, ids: List<Long>, approve: Boolean): BulkResult {
        val found = messages.findAllById(ids.distinct()).associateBy { it.id!! }
        val ok = mutableListOf<Long>()
        val failed = linkedMapOf<Long, String>()
        ids.distinct().forEach { id ->
            val m = found[id]
            if (m == null) failed[id] = "NOT_FOUND"
            else if (m.review != MessageReview.PENDING) failed[id] = "ALREADY_REVIEWED"
            else { apply(caller, m, approve); ok += id }
        }
        return BulkResult(ok, failed)
    }

    /** The department replies in a Company ↔ Administration Department conversation. */
    @Transactional
    fun adminReply(caller: Caller, threadId: Long, text: String, senderName: String): MessageView {
        val t = thread(null, threadId)
        if (t.channel != ThreadChannel.ADMIN) throw ApiException.conflict("NOT_ADMIN_THREAD", "Only Company ↔ Administration Department conversations take replies")
        if (t.status == ThreadStatus.COMPLETED) throw ApiException.conflict("THREAD_COMPLETED", "This conversation is completed")
        val now = Instant.now(clock)
        val m = messages.save(ThreadMessage(threadId, t.shopId, MessageSender.OTHER, senderName, text.trim(), MessageReview.APPROVED, caller.userId, now, now))
        touch(t, MessageSender.OTHER, senderName, text, now)
        audit.record(caller, "MESSAGE_REPLY", "Thread", threadId, t.shopId)
        return m.view()
    }

    @Transactional
    fun setStatus(caller: Caller, threadId: Long, status: ThreadStatus): ThreadView {
        val t = thread(null, threadId)
        if (t.channel != ThreadChannel.USERS && (status == ThreadStatus.WAITING || status == ThreadStatus.MEASURES)) {
            throw ApiException.badRequest("INVALID_STATUS", "Waiting and Measures needed exist only in the Users ↔ Company box")
        }
        t.status = status
        audit.record(caller, "THREAD_STATUS", "Thread", threadId, t.shopId, status.name)
        return t.view()
    }

    private fun apply(caller: Caller, m: ThreadMessage, approve: Boolean) {
        if (m.review != MessageReview.PENDING) throw ApiException.conflict("ALREADY_REVIEWED", "The message was already reviewed")
        m.review = if (approve) MessageReview.APPROVED else MessageReview.REJECTED
        m.reviewedBy = caller.userId
        m.reviewedAt = Instant.now(clock)
        questions.onMessageReviewed(m.id!!, approve, caller)
        val t = threads.findById(m.threadId).orElseThrow { ApiException.notFound("Thread") }
        // Users box: once nothing waits any more, the conversation is back to Discussing.
        if (t.status == ThreadStatus.WAITING && messages.count { r, _, cb ->
                cb.and(cb.equal(r.get<Long>("threadId"), t.id), cb.equal(r.get<MessageReview>("review"), MessageReview.PENDING), cb.notEqual(r.get<Long>("id"), m.id))
            } == 0L
        ) {
            t.status = ThreadStatus.DISCUSSING
        }
        audit.record(caller, if (approve) "MESSAGE_APPROVE" else "MESSAGE_REJECT", "ThreadMessage", m.id, m.shopId)
    }

    private fun touch(t: SuggestionThread, sender: MessageSender, name: String, text: String, now: Instant) {
        t.lastSender = sender
        t.lastSenderName = name.ifEmpty { null }
        t.lastAt = now
        t.summary = summary(text)
        t.messageCount += 1
    }

    /**
     * Writing to the Administration Department or the Petition box is "Write feedback for management department";
     * answering customers (Users) is "Respond". An owner may do both.
     */
    private fun requireWrite(channel: ThreadChannel) =
        com.healthplus.shop.staff.ActingPermissions.require(if (channel == ThreadChannel.USERS) "SERVICE_RESPOND" else "SERVICE_WRITE_FEEDBACK")

    /**
     * Show more items: the products the customer of a Users conversation ordered from the shop (by the customer's
     * name, as orders carry it), most recent first. Other conversations have none.
     */
    @Transactional(readOnly = true)
    fun customerItems(shopId: Long, id: Long, jdbc: org.springframework.jdbc.core.JdbcTemplate): List<CustomerItemView> {
        val t = thread(shopId, id)
        if (t.channel != ThreadChannel.USERS) return emptyList()
        return jdbc.query(
            "SELECT i.product_id, i.product_no, i.product_name, SUM(i.quantity), MAX(o.created_at), COUNT(DISTINCT o.id) " +
                "FROM order_items i JOIN orders o ON o.id = i.order_id WHERE o.shop_id = ? AND o.client_name = ? AND o.status <> 'CANCELED' " +
                "GROUP BY i.product_id, i.product_no, i.product_name ORDER BY MAX(o.created_at) DESC FETCH FIRST 30 ROWS ONLY",
            { rs, _ ->
                CustomerItemView(rs.getLong(1).takeIf { !rs.wasNull() }, rs.getString(2), rs.getString(3), rs.getInt(4),
                    rs.getTimestamp(5).toLocalDateTime().toInstant(java.time.ZoneOffset.UTC), rs.getInt(6))
            },
            shopId, t.counterpartName,
        )
    }

    private fun thread(shopId: Long?, id: Long): SuggestionThread =
        (if (shopId == null) threads.findById(id).orElse(null) else threads.findByIdAndShopId(id, shopId)) ?: throw ApiException.notFound("Conversation")

    companion object {
        const val ADMIN_DEPARTMENT = "Administration Department"

        /** Who a shop-started conversation is with (NOT NULL; a customer-started one names the customer). */
        fun counterpart(channel: ThreadChannel) = when (channel) {
            ThreadChannel.ADMIN -> ADMIN_DEPARTMENT
            ThreadChannel.USERS -> "Users"
            ThreadChannel.PETITION -> "Petition / Proposal / Special Opinion Box"
        }
        fun summary(text: String) = text.trim().replace(Regex("\\s+"), " ").take(300)
    }
}

fun SuggestionThread.view() = ThreadView(id!!, shopId, channel, status, title, counterpartName, lastSender, lastSenderName.orEmpty(), lastAt, summary, messageCount, createdAt)

fun ThreadMessage.view() = MessageView(id!!, threadId, sender, senderName.orEmpty(), body, createdAt, review, review == MessageReview.APPROVED)
