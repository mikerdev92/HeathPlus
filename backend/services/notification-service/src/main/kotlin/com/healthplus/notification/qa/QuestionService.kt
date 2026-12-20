package com.healthplus.notification.qa

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.kit.Caller
import com.healthplus.kit.Queries
import com.healthplus.kit.SortBy
import com.healthplus.kit.Where
import com.healthplus.kit.containsAny
import com.healthplus.kit.pageRequest
import com.healthplus.kit.toResult
import com.healthplus.notification.clients.Products
import com.healthplus.notification.clients.Shops
import com.healthplus.notification.clients.UserClient
import com.healthplus.notification.domain.MessageReview
import com.healthplus.notification.domain.MessageSender
import com.healthplus.notification.domain.ProductQuestion
import com.healthplus.notification.domain.ProductQuestionRepository
import com.healthplus.notification.domain.QuestionStatus
import com.healthplus.notification.domain.SuggestionThread
import com.healthplus.notification.domain.ThreadChannel
import com.healthplus.notification.domain.ThreadMessage
import com.healthplus.notification.domain.ThreadMessageRepository
import com.healthplus.notification.domain.ThreadRepository
import com.healthplus.notification.domain.ThreadStatus
import com.healthplus.notification.inbox.Notifier
import com.healthplus.notification.outbox.Outbox
import com.healthplus.notification.thread.BulkResult
import com.healthplus.notification.thread.ThreadService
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

/** A question on the shop's Home → Products ask list. */
data class QuestionView(
    val id: Long,
    val status: QuestionStatus,
    val userName: String,
    val userAge: Int?,
    val askedAt: Instant,
    val product: String,
    val content: String,
    val productId: Long? = null,
    val answer: String? = null,
    val answeredAt: Instant? = null,
) : Serializable

fun ProductQuestion.view() = QuestionView(id!!, status, userName, userAge, askedAt, productName, content, productId, answer, answeredAt)

/** One question as shops-service's History → Comment shows it. */
data class QuestionHistoryRow(val id: Long, val askedAt: Instant, val productName: String, val content: String, val status: String, val userName: String)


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
    private val products: Products,
    private val shops: Shops,
    private val threads: ThreadRepository,
    private val threadMessages: ThreadMessageRepository,
    private val users: UserClient,
    private val notifier: Notifier,
    private val audit: Outbox,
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
        val p = products.selling(productId) ?: throw ApiException.notFound("Product")
        val shopId = p.shopId!!
        val productName = p.name!!
        if (shops.ownedBy(userId) == shopId) throw ApiException.conflict("OWN_SHOP", "You cannot ask your own shop")
        val now = Instant.now(clock)
        if (questions.countByUserIdAndAskedAtAfter(userId, now.minus(Duration.ofDays(1))) >= DAILY_LIMIT) {
            throw ApiException(429, "TOO_MANY_QUESTIONS", "You have asked $DAILY_LIMIT questions today; please try again tomorrow")
        }
        val (name, age) = asker(userId, now)
        val q = questions.save(
            ProductQuestion(shopId, productName.take(200), name, age, text, QuestionStatus.PENDING, now, productId = productId, userId = userId),
        )
        q.review = MessageReview.PENDING
        q.threadMessageId = openUsersThread(shopId, productName, name, text, now)
        audit.audit(caller, "QUESTION_ASK", "ProductQuestion", q.id, shopId, productName)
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
        audit.audit(caller, if (first) "QUESTION_ANSWER" else "QUESTION_ANSWER_EDIT", "ProductQuestion", id, shopId)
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
            audit.audit(caller, "QUESTION_STATUS", "ProductQuestion", id, shopId, status.name)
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
        val shopNames = shops.names(result.content.map { it.shopId })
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
        audit.audit(caller, if (approve) "QUESTION_APPROVE" else "QUESTION_REJECT", "ProductQuestion", q.id, q.shopId, q.productName)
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

    private fun adminView(q: ProductQuestion): AdminQuestionView = q.adminView(shops.name(q.shopId))

    /** Home → Products ask: approved questions, newest first; [open]: only those still to be answered. */
    @Transactional(readOnly = true)
    fun ofShop(shopId: Long, page: Int, size: Int, open: Boolean = false): PageResult<QuestionView> {
        val pageable = pageRequest(page, size, Sort.by(Sort.Order.desc("askedAt"), Sort.Order.desc("id")))
        val found = if (open) questions.findByShopIdAndReviewAndStatusIn(shopId, MessageReview.APPROVED, QuestionStatus.values().toList() - QuestionStatus.RESOLVED, pageable)
        else questions.findByShopIdAndReview(shopId, MessageReview.APPROVED, pageable)
        return found.toResult { it.view() }
    }

    /** History → Comment (shops-service's History page): every question of the shop asked in [from, to), newest first. */
    @Transactional(readOnly = true)
    fun history(shopId: Long, from: Instant, to: Instant, q: String?, page: Int, size: Int): PageResult<QuestionHistoryRow> {
        val where: Where<ProductQuestion> = { r, _, cb ->
            listOfNotNull(
                cb.equal(r.get<Long>("shopId"), shopId),
                cb.greaterThanOrEqualTo(r.get("askedAt"), from),
                cb.lessThan(r.get("askedAt"), to),
                q?.takeIf { it.isNotBlank() }?.let { cb.containsAny(r, it, "productName", "content", "userName") },
            )
        }
        return queries.page(ProductQuestion::class.java, where, listOf(SortBy("askedAt", false), SortBy("id", false)), pageRequest(page, size))
            .toResult { QuestionHistoryRow(it.id!!, it.askedAt, it.productName, it.content, it.status.name, it.userName) }
    }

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
