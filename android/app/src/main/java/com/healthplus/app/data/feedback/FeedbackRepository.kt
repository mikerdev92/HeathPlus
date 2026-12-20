package com.healthplus.app.data.feedback

import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.remote.shop.FeedbackDto
import com.healthplus.app.data.remote.shop.FeedbackPageDto
import com.healthplus.app.data.remote.shop.ShopFeedbackApi
import com.healthplus.app.data.shop.IsoTime
import com.healthplus.app.data.shop.Money
import com.healthplus.app.domain.FeedbackFilter
import com.healthplus.app.domain.FeedbackPage
import com.healthplus.app.domain.FeedbackSource
import com.healthplus.app.domain.FeedbackStatus
import com.healthplus.app.domain.FeedbackSummary
import com.healthplus.app.domain.FeedbackTab
import com.healthplus.app.domain.Page
import com.healthplus.app.domain.ProductFeedback
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.ShopProduct
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil
import kotlin.math.max

/**
 * Feedback → Product feedback and Company feedback from shops-service (view only). Pages are cached for offline
 * viewing; reviews seen are kept in memory so a review opened from the list ([feedback]) shows at once.
 */
@Singleton
class FeedbackRepository @Inject constructor(
    private val api: ShopFeedbackApi,
    private val cached: CachedCall,
) {
    private val known = ConcurrentHashMap<Pair<FeedbackSource, Long>, ProductFeedback>()

    suspend fun page(source: FeedbackSource, tab: FeedbackTab, filter: FeedbackFilter, page: Int, pageSize: Int): Loaded<FeedbackPage> {
        val q = filter.query.trim().ifEmpty { null }
        val reviewer = filter.reviewer.trim().ifEmpty { null }
        val key = "feedback.$source.$tab.$q.${filter.stars}.${filter.kind}.$reviewer.${filter.from}.${filter.to}.$page.$pageSize"
        val loaded = cached.get(key, FeedbackPageDto.serializer()) {
            api.feedback(
                source.name, tab.status?.name, q, filter.stars, filter.kind?.name, reviewer, filter.from, filter.to,
                TimeZone.getDefault().id, page, pageSize,
            )
        }
        val data = loaded.data?.let { dto ->
            val items = dto.page.items.map { it.toDomain().also { f -> known[source to f.id] = f } }
            FeedbackPage(
                page = Page(items, dto.page.page, max(1, ceil(dto.page.total / pageSize.toDouble()).toInt()), dto.page.total.toInt()),
                counts = FeedbackTab.entries.associateWith { t -> (dto.counts[t.name] ?: 0L).toInt() },
                summary = FeedbackSummary(
                    average = dto.summary.average,
                    total = dto.summary.total.toInt(),
                    byStar = (1..5).associateWith { (dto.summary.byStar[it.toString()] ?: 0L).toInt() },
                    explain = dto.summary.explain,
                    price = dto.summary.price,
                    delivery = dto.summary.delivery,
                ),
            )
        }
        return Loaded(data, loaded.fromCache, loaded.savedAt, loaded.failure)
    }

    /** A review shown on a list page, or null if it has not been loaded. */
    fun feedback(source: FeedbackSource, id: Long): ProductFeedback? = known[source to id]
}

private fun FeedbackDto.toDomain() = ProductFeedback(
    id = id,
    product = ShopProduct(
        id = productId ?: -id, number = productNo, name = productName, description = "", price = Money.yuan(paidPrice), stock = 0,
        kind = runCatching { ProductKind.valueOf(kind) }.getOrDefault(ProductKind.CARE),
    ),
    userName = userName,
    rating = rating,
    createdAt = IsoTime.localMinute(createdAt),
    content = content,
    photos = photos,
    paidPrice = paidPrice,
    orderNumber = orderNo,
    explainScore = explainScore,
    priceScore = priceScore,
    deliveryScore = deliveryScore,
    status = runCatching { FeedbackStatus.valueOf(status) }.getOrDefault(FeedbackStatus.UNDER_REVIEW),
    rejectReason = rejectReason,
)
