package com.healthplus.shop.qa

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.shop.domain.ListingStatus
import com.healthplus.shop.domain.MessageReview
import com.healthplus.shop.domain.MessageSender
import com.healthplus.shop.domain.ProductQuestion
import com.healthplus.shop.domain.ProductQuestionRepository
import com.healthplus.shop.domain.ProductRepository
import com.healthplus.shop.domain.QuestionStatus
import com.healthplus.shop.domain.ShopRepository
import com.healthplus.shop.domain.SuggestionThread
import com.healthplus.shop.domain.ThreadChannel
import com.healthplus.shop.domain.ThreadMessage
import com.healthplus.shop.domain.ThreadMessageRepository
import com.healthplus.shop.domain.ThreadRepository
import com.healthplus.shop.domain.ThreadStatus
import com.healthplus.shop.notify.Notifier
import com.healthplus.shop.product.BulkResult
import com.healthplus.shop.shop.QuestionView
import com.healthplus.shop.shop.UserClient
import com.healthplus.shop.shop.view
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import com.healthplus.shop.support.Queries
import com.healthplus.shop.support.SortBy
import com.healthplus.shop.support.Where
import com.healthplus.shop.support.containsAny
import com.healthplus.shop.support.pageRequest
import com.healthplus.shop.support.toResult
import com.healthplus.shop.thread.ThreadService
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.io.Serializable
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.ZoneOffset
import javax.persistence.criteria.Predicate

/** A question on a product's page in the store. Other shoppers' names are masked. */
data class StoreQuestionView(
    val id: Long,
    val userName: String,
    val content: String,
    val askedAt: Instant,
    val answer: String?,
    val answeredAt: Instant?,
    val mine: Boolean,
    val review: MessageReview = MessageReview.APPROVED,
    val rejectReason: String? = null,
) : Serializable

/** Admin queue: a shopper's product question waiting for, or already given, a decision. */
data class AdminQuestionView(
    val id: Long,
    val shopId: Long,
    val shopName: String?,
    val productId: Long?,
    val productName: String,
    val userName: String,
    val content: String,
    val askedAt: Instant,
    val review: MessageReview,
    val rejectReason: String?,
    val status: QuestionStatus,
    val answer: String?,
    val threadMessageId: Long?,
) : Serializable

/**
 * Product Q&A: shoppers ask on a product's page (Normal user). The ask waits for the Administration Department
 * (same rule as Users ↔ Company). After approval the shop answers from Home → Products ask
 * (owner, or staff with PRODUCT_QA / SERVICE_RESPOND). Answered questions are public on the product's page.
 */
@Service
class QuestionService(
    private val questions: ProductQuestionRepository,
    private val products: ProductRepository,
    private val shops: ShopRepository,
    private val threads: ThreadRepository,
    private val threadMessages: ThreadMessageRepository,
    private val users: UserClient,
    private val notifier: Notifier,
    private val audit: Auditor,
    private val queries: Queries,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional(readOnly = true)
    fun onProduct(caller: Caller, productId: Long, page: Int, size: Int): PageResult<StoreQuestionView> {
        val userId = caller.requireUser()
        val sort = Sort.by(Sort.Order.desc("answeredAt"), Sort.Order.desc("askedAt"), Sort.Order.desc("id"))
        return questions.visibleOn(productId, userId, pageRequest(page, size, sort)).toResult { q ->
            val mine = q.userId == userId
            StoreQuestionView(
                q.id!!, if (mine) q.userName else mask(q.userName), q.content, q.askedAt, q.answer, q.answeredAt, mine,
                q.review, if (mine) q.rejectReason else null,
            )
        }
    }

    @Transactional
    fun ask(caller: Caller, productId: Long, content: String): StoreQuestionView {
        val userId = caller.requireUser()
        val text = content.trim()
        if (text.length < 2) throw ApiException.badRequest("VALIDATION_FAILED", "Please write your question")
        val p = products.findById(productId).orElse(null)?.takeIf { it.listingStatus == ListingStatus.SELLING } ?: throw ApiException.notFound("Product")
        if (shops.findByOwnerUserId(userId)?.id == p.shopId) throw ApiException.conflict("OWN_SHOP", "You cannot ask your own shop")
        val now = Instant.now(clock)
        if (questions.countByUserIdAndAskedAtAfter(userId, now.minus(Duration.ofDays(1))) >= DAILY_LIMIT) {
            throw ApiException(429, "TOO_MANY_QUESTIONS", "You have asked $DAILY_LIMIT questions today; please try again tomorrow")
        }
        val (name, age) = asker(userId, now)
        val q = questions.save(
            ProductQuestion(p.shopId, p.name.take(200), name, age, text, QuestionStatus.PENDING, now, productId = productId, userId = userId),
        )
        q.review = MessageReview.PENDING
        q.threadMessageId = openUsersThread(p.shopId, p.name, name, text, now)
        audit.record(caller, "QUESTION_ASK", "ProductQuestion", q.id, p.shopId, p.name)
        return StoreQuestionView(q.id!!, name, text, now, null, null, true, MessageReview.PENDING, null)
    }

    /** Answers (or changes the answer); the question becomes RESOLVED and the asker is told. */
    @Transactional
    fun answer(caller: Caller, shopId: Long, id: Long, text: String): QuestionView {
        val q = owned(shopId, id)
        if (q.review != MessageReview.APPROVED) throw ApiException.conflict("NOT_APPROVED", "This question is not yet approved")
        val answer = text.trim()
        if (answer.length < 2) throw ApiException.badRequest("VALIDATION_FAILED", "Please write an answer")
        val first = q.answer == null
        q.answer = answer
        q.answeredBy = caller.userId
        q.answeredAt = Instant.now(clock)
        q.status = QuestionStatus.RESOLVED
        if (first) q.userId?.let { notifier.toUser(it, "QUESTION_ANSWERED", mapOf("product" to q.productName), q.productId) }
        audit.record(caller, if (first) "QUESTION_ANSWER" else "QUESTION_ANSWER_EDIT", "ProductQuestion", id, shopId)
        return q.view()
    }

    /** Working states before the answer: PENDING, ACCEPTED (taken on), DISCUSSING. RESOLVED comes with an answer. */
    @Transactional
    fun setStatus(caller: Caller, shopId: Long, id: Long, status: QuestionStatus): QuestionView {
        val q = owned(shopId, id)
        if (q.review != MessageReview.APPROVED) throw ApiException.conflict("NOT_APPROVED", "This question is not yet approved")
        if (status == QuestionStatus.RESOLVED && q.answer == null) throw ApiException.conflict("ANSWER_FIRST", "Answer the question to resolve it")
        if (q.answer != null && status != QuestionStatus.RESOLVED) throw ApiException.conflict("ALREADY_ANSWERED", "This question is answered")
        if (q.status != status) {
            q.status = status
            audit.record(caller, "QUESTION_STATUS", "ProductQuestion", id, shopId, status.name)
        }
        return q.view()
    }

    @Transactional(readOnly = true)
    fun adminPage(review: MessageReview?, q: String?, page: Int, size: Int): PageResult<AdminQuestionView> {
        val where: Where<ProductQuestion> = { r, cq, cb ->
            val p = mutableListOf<Predicate>()
            review?.let { p += cb.equal(r.get<MessageReview>("review"), it) }
            q?.takeIf { it.isNotBlank() }?.let { p += cb.containsAny(r, it, "content", "productName", "userName") }
            p
        }
        val result = queries.page(
            ProductQuestion::class.java, where,
            listOf(SortBy("askedAt", review == MessageReview.PENDING), SortBy("id", true)),
            pageRequest(page, size),
        )
        val shopNames = shops.findAllById(result.content.map { it.shopId }.distinct()).associate { it.id to it.name }
        return result.toResult { it.adminView(shopNames[it.shopId]) }
    }

    @Transactional
    fun decide(caller: Caller, id: Long, approve: Boolean, reason: String? = null): AdminQuestionView {
        val q = questions.findById(id).orElse(null) ?: throw ApiException.notFound("Question")
        applyReview(caller, q, approve, reason, requireReason = !approve)
        syncLinkedMessage(caller, q, approve)
        return adminView(q)
    }

    @Transactional
    fun bulkDecide(caller: Caller, ids: List<Long>, approve: Boolean, reason: String? = null): BulkResult {
        val found = questions.findAllById(ids.distinct()).associateBy { it.id!! }
        val ok = mutableListOf<Long>()
        val failed = linkedMapOf<Long, String>()
        ids.distinct().forEach { id ->
            val q = found[id]
            if (q == null) failed[id] = "NOT_FOUND"
            else if (q.review != MessageReview.PENDING) failed[id] = "ALREADY_REVIEWED"
            else {
                applyReview(caller, q, approve, reason, requireReason = !approve)
                syncLinkedMessage(caller, q, approve)
                ok += id
            }
        }
        return BulkResult(ok, failed)
    }

    /** Called when the linked Users ↔ Company message is decided on the message queue. */
    @Transactional
    fun onMessageReviewed(messageId: Long, approve: Boolean, caller: Caller) {
        val q = questions.findByThreadMessageId(messageId) ?: return
        applyReview(caller, q, approve, null, requireReason = false)
    }

    private fun applyReview(caller: Caller, q: ProductQuestion, approve: Boolean, reason: String?, requireReason: Boolean) {
        if (q.review != MessageReview.PENDING) return
        if (!approve && requireReason && reason.isNullOrBlank()) {
            throw ApiException.badRequest("VALIDATION_FAILED", "reason: required to reject")
        }
        q.review = if (approve) MessageReview.APPROVED else MessageReview.REJECTED
        q.rejectReason = if (approve) null else reason?.trim()?.takeIf { it.isNotEmpty() }
        if (approve) notifier.toShop(q.shopId, "PRODUCT_QUESTION", mapOf("product" to q.productName), q.id)
        else q.userId?.let { notifier.toUser(it, "QUESTION_REJECTED", mapOf("product" to q.productName, "reason" to q.rejectReason), q.productId) }
        audit.record(caller, if (approve) "QUESTION_APPROVE" else "QUESTION_REJECT", "ProductQuestion", q.id, q.shopId, q.productName)
    }

    private fun syncLinkedMessage(caller: Caller, q: ProductQuestion, approve: Boolean) {
        val mid = q.threadMessageId ?: return
        val m = threadMessages.findById(mid).orElse(null) ?: return
        if (m.review != MessageReview.PENDING) return
        m.review = if (approve) MessageReview.APPROVED else MessageReview.REJECTED
        m.reviewedBy = caller.userId
        m.reviewedAt = Instant.now(clock)
        val t = threads.findById(m.threadId).orElse(null) ?: return
        if (t.status == ThreadStatus.WAITING && threadMessages.countPendingExcept(t.id!!, m.id!!) == 0L) {
            t.status = ThreadStatus.DISCUSSING
        }
    }

    /** A Users ↔ Company message so the ask appears on the Administration Department's message queue. */
    private fun openUsersThread(shopId: Long, productName: String, userName: String, text: String, now: Instant): Long {
        val t = threads.save(
            SuggestionThread(
                shopId = shopId, channel = ThreadChannel.USERS, status = ThreadStatus.WAITING,
                title = productName.take(200), counterpartName = userName.take(100), lastSender = MessageSender.OTHER,
                lastSenderName = userName.take(100), lastAt = now, summary = ThreadService.summary(text), messageCount = 1, createdAt = now,
            ),
        )
        val m = threadMessages.save(ThreadMessage(t.id!!, shopId, MessageSender.OTHER, userName.take(100), text, MessageReview.PENDING, createdAt = now))
        return m.id!!
    }

    private fun owned(shopId: Long, id: Long): ProductQuestion =
        questions.findById(id).orElse(null)?.takeIf { it.shopId == shopId } ?: throw ApiException.notFound("Question")

    private fun adminView(q: ProductQuestion): AdminQuestionView = q.adminView(shops.findById(q.shopId).orElse(null)?.name)

    /** Name and age from the profile; the question is still taken when user-service does not answer. */
    private fun asker(userId: Long, now: Instant): Pair<String, Int?> = try {
        val u = users.get(userId)
        val age = u.birthday?.let { Period.between(it, LocalDate.ofInstant(now, ZoneOffset.UTC)).years }?.takeIf { it in 0..150 }
        (u.displayName?.takeIf { it.isNotBlank() } ?: "User $userId").take(100) to age
    } catch (e: Exception) {
        log.warn("user-service unavailable while user {} asks a question: {}", userId, e.message)
        "User $userId" to null
    }

    private fun mask(name: String): String = when {
        name.length <= 1 -> "*"
        name.length == 2 -> "${name.first()}*"
        else -> "${name.first()}***${name.last()}"
    }

    companion object { const val DAILY_LIMIT = 20 }
}

private fun ProductQuestion.adminView(shopName: String?) = AdminQuestionView(
    id!!, shopId, shopName, productId, productName, userName, content, askedAt, review, rejectReason, status, answer, threadMessageId,
)
