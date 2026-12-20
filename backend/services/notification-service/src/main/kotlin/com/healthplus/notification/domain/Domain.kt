package com.healthplus.notification.domain

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Id
import javax.persistence.Table
import javax.persistence.Version

enum class QuestionStatus { PENDING, ACCEPTED, DISCUSSING, RESOLVED }

enum class ThreadChannel { USERS, ADMIN, PETITION;

    /** Messages wait for the Administration Department's approval (all but ADMIN). */
    val reviewed: Boolean get() = this != ADMIN
}

enum class ThreadStatus { WAITING, DISCUSSING, MEASURES, SOLVED, COMPLETED }

enum class MessageSender { SHOP, OTHER }

enum class MessageReview { PENDING, APPROVED, REJECTED }

@Entity
@Table(name = "product_questions")
class ProductQuestion(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "product_name") val productName: String,
    @Column(name = "user_name") val userName: String,
    @Column(name = "user_age") val userAge: Int?,
    val content: String,
    @Enumerated(EnumType.STRING) var status: QuestionStatus,
    @Column(name = "asked_at") val askedAt: Instant = Instant.now(),
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
    /** The product asked about and the asker (null for questions from before shoppers could ask in the app). */
    @Column(name = "product_id") val productId: Long? = null,
    @Column(name = "user_id") val userId: Long? = null,
) {
    /** PENDING until an admin approves; the shop only sees APPROVED questions. */
    @Enumerated(EnumType.STRING) var review: MessageReview = MessageReview.APPROVED
    @Column(name = "reject_reason") var rejectReason: String? = null
    /** Users ↔ Company message created for the same ask, so admin can decide it there too. */
    @Column(name = "thread_message_id") var threadMessageId: Long? = null
    /** The shop's reply, shown to every shopper on the product's page. */
    var answer: String? = null
    @Column(name = "answered_by") var answeredBy: Long? = null
    @Column(name = "answered_at") var answeredAt: Instant? = null
}

@Entity
@Table(name = "threads")
class SuggestionThread(
    @Column(name = "shop_id") val shopId: Long,
    @Enumerated(EnumType.STRING) val channel: ThreadChannel,
    @Enumerated(EnumType.STRING) var status: ThreadStatus,
    val title: String,
    /** The customer (USERS / PETITION) or "Administration Department" (ADMIN). */
    @Column(name = "counterpart_name") val counterpartName: String,
    @Enumerated(EnumType.STRING) @Column(name = "last_sender") var lastSender: MessageSender,
    /** Null = the shop itself ("Me"); Oracle stores '' as NULL. */
    @Column(name = "last_sender_name") var lastSenderName: String?,
    @Column(name = "last_at") var lastAt: Instant,
    var summary: String,
    @Column(name = "message_count") var messageCount: Int = 0,
    @Column(name = "created_at") val createdAt: Instant = Instant.now(),
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0
}

@Entity
@Table(name = "thread_messages")
class ThreadMessage(
    @Column(name = "thread_id") val threadId: Long,
    @Column(name = "shop_id") val shopId: Long,
    @Enumerated(EnumType.STRING) val sender: MessageSender,
    /** Null = the shop itself ("Me"). */
    @Column(name = "sender_name") val senderName: String?,
    val body: String,
    @Enumerated(EnumType.STRING) var review: MessageReview,
    @Column(name = "reviewed_by") var reviewedBy: Long? = null,
    @Column(name = "reviewed_at") var reviewedAt: Instant? = null,
    @Column(name = "created_at") val createdAt: Instant = Instant.now(),
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

interface ProductQuestionRepository : JpaRepository<ProductQuestion, Long>, JpaSpecificationExecutor<ProductQuestion> {
    fun findByShopIdAndReview(shopId: Long, review: MessageReview, pageable: Pageable): Page<ProductQuestion>
    fun findByShopIdAndReviewAndStatusIn(shopId: Long, review: MessageReview, statuses: Collection<QuestionStatus>, pageable: Pageable): Page<ProductQuestion>
    fun findByThreadMessageId(threadMessageId: Long): ProductQuestion?

    /** A product page: answered questions (approved), plus the caller's own still waiting or rejected. */
    @Query(
        "select q from ProductQuestion q where q.productId = :productId and (q.answer is not null or q.userId = :userId)",
    )
    fun visibleOn(productId: Long, userId: Long, pageable: Pageable): Page<ProductQuestion>

    fun countByUserIdAndAskedAtAfter(userId: Long, after: Instant): Long
    fun countByReview(review: MessageReview): Long
}

interface ThreadRepository : JpaRepository<SuggestionThread, Long>, JpaSpecificationExecutor<SuggestionThread> {
    fun findByIdAndShopId(id: Long, shopId: Long): SuggestionThread?
}

interface ThreadMessageRepository : JpaRepository<ThreadMessage, Long>, JpaSpecificationExecutor<ThreadMessage> {
    /** Newest first, older than [beforeId] (paging back through the chat). */
    @Query("select m from ThreadMessage m where m.threadId = :threadId and m.id < :beforeId order by m.id desc")
    fun pageBefore(@Param("threadId") threadId: Long, @Param("beforeId") beforeId: Long, pageable: Pageable): List<ThreadMessage>

    @Query("select m from ThreadMessage m where m.threadId = :threadId and m.id > :afterId order by m.id asc")
    fun after(@Param("threadId") threadId: Long, @Param("afterId") afterId: Long, pageable: Pageable): List<ThreadMessage>

    @Query("select count(m) from ThreadMessage m where m.review = 'PENDING'")
    fun countPending(): Long

    @Query("select count(m) from ThreadMessage m where m.review = 'PENDING' and m.shopId = :shopId")
    fun countPendingOf(@Param("shopId") shopId: Long): Long

    @Query("select count(m) from ThreadMessage m where m.threadId = :threadId and m.review = 'PENDING' and m.id <> :exceptId")
    fun countPendingExcept(@Param("threadId") threadId: Long, @Param("exceptId") exceptId: Long): Long
}
