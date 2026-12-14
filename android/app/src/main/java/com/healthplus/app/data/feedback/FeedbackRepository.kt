package com.healthplus.app.data.feedback

import com.healthplus.app.data.shop.ShopRepository
import com.healthplus.app.domain.FeedbackFilter
import com.healthplus.app.domain.FeedbackPage
import com.healthplus.app.domain.FeedbackStatus
import com.healthplus.app.domain.FeedbackSource
import com.healthplus.app.domain.FeedbackSummary
import com.healthplus.app.domain.FeedbackTab
import com.healthplus.app.domain.Page
import com.healthplus.app.domain.ProductFeedback
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Feedback → Product feedback and Company feedback: customers' reviews, view only. Each page has its own list. In-memory example data (works offline) until the
 * feedback API exists.
 */
@Singleton
class FeedbackRepository @Inject constructor() {
    private val lists: Map<FeedbackSource, List<ProductFeedback>> = FeedbackSource.entries.associateWith { build(it) }

    /**
     * [source]'s reviews of [tab] matching [filter], newest first, [pageSize] a page; tab counts and the average use the same
     * filter. Call off the main thread.
     */
    fun page(source: FeedbackSource, tab: FeedbackTab, filter: FeedbackFilter, page: Int, pageSize: Int): FeedbackPage {
        val matching = lists.getValue(source).filter { it.matches(filter) }
        fun of(t: FeedbackTab) = matching.filter { t.status == null || it.status == t.status }
        val all = of(tab).sortedByDescending { it.createdAt }
        val totalPages = maxOf(1, (all.size + pageSize - 1) / pageSize)
        val p = page.coerceIn(1, totalPages)
        return FeedbackPage(
            Page(all.drop((p - 1) * pageSize).take(pageSize), p, totalPages, all.size),
            FeedbackTab.entries.associateWith { of(it).size },
            summary(all),
        )
    }

    fun feedback(source: FeedbackSource, id: Long): ProductFeedback? = lists.getValue(source).firstOrNull { it.id == id }

    private fun ProductFeedback.matches(f: FeedbackFilter): Boolean {
        val q = f.query.trim()
        val r = f.reviewer.trim()
        val day = createdAt.take(10)
        return (q.isEmpty() || product.name.contains(q, true) || product.number.contains(q, true) || content.contains(q, true) ||
            orderNumber.contains(q, true)) &&
            (f.stars == null || rating == f.stars) &&
            (f.kind == null || product.kind == f.kind) &&
            (r.isEmpty() || userName.contains(r, true)) &&
            (f.from == null || day >= f.from) &&
            (f.to == null || day <= f.to)
    }

    private fun summary(list: List<ProductFeedback>): FeedbackSummary {
        val byStar = (1..5).associateWith { s -> list.count { it.rating == s } }
        fun mean(score: (ProductFeedback) -> Int) = if (list.isEmpty()) 0.0 else list.sumOf(score).toDouble() / list.size
        return FeedbackSummary(mean { it.rating }, list.size, byStar, mean { it.explainScore }, mean { it.priceScore },
            mean { it.deliveryScore })
    }

    private companion object {
        val NAMES = listOf("Li Na", "Wang Wei", "Zhang Min", "Chen Jie", "Liu Yang", "Zhao Lei", "Huang Fang", "Zhou Qiang",
            "Wu Hui", "Xu Jing", "Sun Hao", "Ma Li", "Zhu Tao", "Hu Xin", "Guo Ping")

        /** Example messages by rating (1–5 stars); some are long, to show the summary and Read more. */
        val TEXTS = mapOf(
            5 to listOf(
                "Excellent quality, exactly as described. Delivery was fast and the packaging was very careful.",
                "I have bought this three times now. It works well for my whole family and the price is fair. The shop " +
                    "answered my questions quickly before I ordered, and the parcel arrived a day earlier than expected. " +
                    "Highly recommended to anyone looking for a reliable product.",
                "Very good, will buy again.",
            ),
            4 to listOf(
                "Good product and it does the job. The box was slightly dented but nothing inside was damaged.",
                "Works as expected. I would give five stars if the instructions were also printed in larger text for " +
                    "elderly users, my parents found them hard to read.",
            ),
            3 to listOf(
                "It is okay. Delivery took longer than the shop said, about five days in total.",
                "Average. The product is fine but the size is smaller than I thought from the pictures.",
            ),
            2 to listOf(
                "The seal on one of the bottles was broken when it arrived. I am not sure whether it is safe to use, " +
                    "please tell me how I can exchange it. I have kept the original packaging and the delivery note.",
                "Not as good as the last batch I bought.",
            ),
            1 to listOf(
                "The item did not work at all. I tried new batteries and it still does not turn on. Please contact me " +
                    "about a refund or a replacement as soon as possible.",
            ),
        )

        val REJECT_REASONS = listOf(
            "Contains contact details or advertising.",
            "Not about the product.",
            "Contains offensive language.",
        )

        fun unitPrice(formatted: String): Double =
            formatted.filter { it.isDigit() || it == '.' }.toDoubleOrNull()?.takeIf { it > 0 } ?: 39.90

        /** Example reviews of [source]; each page has its own list. */
        fun build(source: FeedbackSource): List<ProductFeedback> {
            val seed = source.ordinal
            val products = ShopRepository.LISTINGS.map { it.product }.distinctBy { it.id }
            if (products.isEmpty()) return emptyList()
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
            return (0 until 64).map { i ->
                val k = i * 37 + 13 + seed * 5
                // Mostly good ratings, like a real shop.
                val rating = when (k % 10) { 0 -> 1; 1 -> 2; 2, 3 -> 3; 4, 5, 6 -> 4; else -> 5 }
                // Company feedback: three scores near the overall feeling; the rating is their rounded average.
                // Spread differs per score, so the three averages are not all the same.
                val explain = (rating + (k / 3) % 3 - 1).coerceIn(1, 5)
                val price = (rating + (k / 5) % 4 - 2).coerceIn(1, 5)
                val delivery = (rating + (k / 7) % 4 - 1).coerceIn(1, 5)
                val shown = if (source == FeedbackSource.COMPANY) Math.round((explain + price + delivery) / 3f) else rating
                val texts = TEXTS.getValue(rating)
                val at = Calendar.getInstance().apply {
                    add(Calendar.HOUR_OF_DAY, -(i * 9 + k % 7))
                    set(Calendar.MINUTE, k % 60)
                }
                // The newest reviews are still being checked; most older ones are approved, a few rejected.
                val status = when {
                    i < 8 || k % 11 == 0 -> FeedbackStatus.UNDER_REVIEW
                    k % 7 == 0 -> FeedbackStatus.REJECTED
                    else -> FeedbackStatus.APPROVED
                }
                ProductFeedback(
                    id = (i + 1).toLong(),
                    product = products[k % products.size],
                    userName = NAMES[k % NAMES.size],
                    rating = shown,
                    createdAt = fmt.format(at.time),
                    content = texts[k % texts.size],
                    photos = if (k % 3 == 0) 1 + k % 4 else 0,
                    // 1–3 pieces at the product's price (example price when it has none).
                    paidPrice = unitPrice(products[k % products.size].price) * (1 + k % 3),
                    orderNumber = "OD" + fmt.format(at.time).take(10).replace("-", "") + "%04d".format(1000 + k % 9000),
                    explainScore = explain,
                    priceScore = price,
                    deliveryScore = delivery,
                    status = status,
                    rejectReason = if (status == FeedbackStatus.REJECTED) REJECT_REASONS[k % REJECT_REASONS.size] else null,
                )
            }
        }
    }
}
