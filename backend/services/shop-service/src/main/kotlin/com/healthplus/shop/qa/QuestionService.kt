package com.healthplus.shop.qa

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.shop.domain.ListingStatus
import com.healthplus.shop.domain.ProductQuestion
import com.healthplus.shop.domain.ProductQuestionRepository
import com.healthplus.shop.domain.ProductRepository
import com.healthplus.shop.domain.QuestionStatus
import com.healthplus.shop.domain.ShopRepository
import com.healthplus.shop.notify.Notifier
import com.healthplus.shop.shop.QuestionView
import com.healthplus.shop.shop.UserClient
import com.healthplus.shop.shop.view
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import com.healthplus.shop.support.pageRequest
import com.healthplus.shop.support.toResult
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

/** A question on a product's page in the store. Other shoppers' names are masked. */
data class StoreQuestionView(
    val id: Long,
    val userName: String,
    val content: String,
    val askedAt: Instant,
    val answer: String?,
    val answeredAt: Instant?,
    val mine: Boolean,
) : Serializable

/**
 * Product Q&A: shoppers ask on a product's page (Normal user), the shop answers from Home → Products ask
 * (owner, or staff with PRODUCT_QA / SERVICE_RESPOND). Answered questions are public on the product's page.
 */
@Service
class QuestionService(
    private val questions: ProductQuestionRepository,
    private val products: ProductRepository,
    private val shops: ShopRepository,
    private val users: UserClient,
    private val notifier: Notifier,
    private val audit: Auditor,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional(readOnly = true)
    fun onProduct(caller: Caller, productId: Long, page: Int, size: Int): PageResult<StoreQuestionView> {
        val userId = caller.requireUser()
        val sort = Sort.by(Sort.Order.desc("answeredAt"), Sort.Order.desc("askedAt"), Sort.Order.desc("id"))
        return questions.visibleOn(productId, userId, pageRequest(page, size, sort)).toResult { q ->
            val mine = q.userId == userId
            StoreQuestionView(q.id!!, if (mine) q.userName else mask(q.userName), q.content, q.askedAt, q.answer, q.answeredAt, mine)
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
        notifier.toShop(p.shopId, "PRODUCT_QUESTION", mapOf("product" to p.name), q.id)
        audit.record(caller, "QUESTION_ASK", "ProductQuestion", q.id, p.shopId)
        return StoreQuestionView(q.id!!, name, text, now, null, null, true)
    }

    /** Answers (or changes the answer); the question becomes RESOLVED and the asker is told. */
    @Transactional
    fun answer(caller: Caller, shopId: Long, id: Long, text: String): QuestionView {
        val q = owned(shopId, id)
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
        if (status == QuestionStatus.RESOLVED && q.answer == null) throw ApiException.conflict("ANSWER_FIRST", "Answer the question to resolve it")
        if (q.answer != null && status != QuestionStatus.RESOLVED) throw ApiException.conflict("ALREADY_ANSWERED", "This question is answered")
        if (q.status != status) {
            q.status = status
            audit.record(caller, "QUESTION_STATUS", "ProductQuestion", id, shopId, status.name)
        }
        return q.view()
    }

    private fun owned(shopId: Long, id: Long): ProductQuestion =
        questions.findById(id).orElse(null)?.takeIf { it.shopId == shopId } ?: throw ApiException.notFound("Question")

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
