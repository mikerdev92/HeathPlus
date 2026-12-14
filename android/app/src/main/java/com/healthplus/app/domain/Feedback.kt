package com.healthplus.app.domain

/** Which sidebar Feedback page a review belongs to: reviews of products, or of the company (shop). */
enum class FeedbackSource { PRODUCT, COMPANY }

/** Where a customer's review stands with the platform's review check. */
enum class FeedbackStatus { APPROVED, UNDER_REVIEW, REJECTED }

/** Product feedback tabs: every review, then one per [FeedbackStatus]. */
enum class FeedbackTab(val status: FeedbackStatus?) {
    ALL(null),
    APPROVED(FeedbackStatus.APPROVED),
    UNDER_REVIEW(FeedbackStatus.UNDER_REVIEW),
    REJECTED(FeedbackStatus.REJECTED),
}

/**
 * A customer's review of a product (view only): [rating] 1–5 stars, [createdAt] "yyyy-MM-dd HH:mm", [photos]
 * pictures sent with it. [paidPrice] is what the reviewer paid for the order (¥). [rejectReason] is set for rejected
 * reviews. Company feedback also scores the order: [explainScore] (product explanation), [priceScore] and
 * [deliveryScore], 1–5 each; there [rating] is their rounded average. [orderNumber] is the reviewed order.
 */
data class ProductFeedback(
    val id: Long,
    val product: ShopProduct,
    val userName: String,
    val rating: Int,
    val createdAt: String,
    val content: String,
    val photos: Int,
    val paidPrice: Double,
    val orderNumber: String,
    val explainScore: Int,
    val priceScore: Int,
    val deliveryScore: Int,
    val status: FeedbackStatus,
    val rejectReason: String? = null,
)

/**
 * Filter panel: [query] in the product name / number or the message, [stars] score, product [kind], [reviewer] name,
 * and the review date from [from] to [to] ("yyyy-MM-dd", inclusive). Null / blank = any.
 */
data class FeedbackFilter(
    val query: String = "",
    val stars: Int? = null,
    val kind: ProductKind? = null,
    val reviewer: String = "",
    val from: String? = null,
    val to: String? = null,
) {
    val active: Boolean
        get() = query.isNotBlank() || stars != null || kind != null || reviewer.isNotBlank() || from != null || to != null
}

/**
 * Ratings of the reviews shown: [average] stars, [total] reviews, how many gave each star (1–5), and the averages of
 * the Company feedback scores. [credit] (the shop's credit score) is the mean of those three, out of 5.
 */
data class FeedbackSummary(
    val average: Double,
    val total: Int,
    val byStar: Map<Int, Int>,
    val explain: Double = 0.0,
    val price: Double = 0.0,
    val delivery: Double = 0.0,
) {
    val credit: Double get() = (explain + price + delivery) / 3
}

/** One page of the current tab and filter, each tab's count, and the ratings of the tab's filtered reviews. */
data class FeedbackPage(val page: Page<ProductFeedback>, val counts: Map<FeedbackTab, Int>, val summary: FeedbackSummary)
