package com.healthplus.app.data.shop

import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.remote.shop.OrderStatsDto
import com.healthplus.app.data.remote.shop.PageDto
import com.healthplus.app.data.remote.shop.QuestionDto
import com.healthplus.app.data.remote.shop.SalesStatsDto
import com.healthplus.app.data.remote.shop.ShopApi
import com.healthplus.app.data.remote.shop.ShopOverviewDto
import com.healthplus.app.domain.DateRange
import com.healthplus.app.domain.OrderChartPoint
import com.healthplus.app.domain.OrderSeries
import com.healthplus.app.domain.OrderStats
import com.healthplus.app.domain.OrderTotals
import com.healthplus.app.domain.ProductQuestion
import com.healthplus.app.domain.QuestionStatus
import com.healthplus.app.domain.SalesPoint
import com.healthplus.app.domain.SalesStats
import com.healthplus.app.domain.ShopInfo
import com.healthplus.app.domain.ShopOverview
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.util.TimeZone
import javax.inject.Inject
import javax.inject.Singleton

/** Home dashboard from shops-service, cached for offline use. Charts are bucketed in the phone's time zone. */
@Singleton
class HomeRepository @Inject constructor(
    private val api: ShopApi,
    private val cached: CachedCall,
) {
    private val tz: String get() = TimeZone.getDefault().id

    /** Shop header/info and the newest product questions, fetched together. */
    suspend fun overview(): Loaded<ShopOverview> = coroutineScope {
        val me = async { cached.get("shop.me", ShopOverviewDto.serializer()) { api.me(tz) } }
        // A staff role without Q&A access gets an empty list instead of a refusal.
        val asks = async {
            if (com.healthplus.app.data.store.RoleAccess.homeQuestions) cached.get("shop.questions", PageDto.serializer(QuestionDto.serializer())) { api.questions(1, QUESTIONS) }
            else Loaded<PageDto<QuestionDto>>(null, false, 0L, null)
        }
        val m = me.await()
        val q = asks.await()
        Loaded(
            data = m.data?.let { dto -> dto.toDomain(q.data?.items.orEmpty().map { it.toDomain() }) },
            fromCache = m.fromCache || q.fromCache,
            savedAt = minOf(m.savedAt, q.savedAt.takeIf { it > 0 } ?: m.savedAt),
            failure = m.failure ?: q.failure,
        )
    }

    /** Answers (or re-answers) a product question; the shopper is notified the first time. */
    suspend fun answer(id: Long, text: String): com.healthplus.app.core.ApiResult<ProductQuestion> =
        com.healthplus.app.data.remote.safeApiCall { api.answerQuestion(id, com.healthplus.app.data.remote.shop.AnswerDto(text.trim())) }.mapOk { it.toDomain() }

    /** Marks an unanswered question ACCEPTED or DISCUSSING. */
    suspend fun setStatus(id: Long, status: QuestionStatus): com.healthplus.app.core.ApiResult<ProductQuestion> =
        com.healthplus.app.data.remote.safeApiCall { api.questionStatus(id, com.healthplus.app.data.remote.shop.QuestionStatusDto(status.name)) }.mapOk { it.toDomain() }

    suspend fun orderStats(range: DateRange): Loaded<OrderStats> =
        cached.get("shop.orders.${range.name}", OrderStatsDto.serializer()) { api.orderStats(range.name, tz) }.mapData { it.toDomain(range) }

    suspend fun salesStats(range: DateRange): Loaded<SalesStats> =
        cached.get("shop.sales.${range.name}", SalesStatsDto.serializer()) { api.salesStats(range.name, tz) }.mapData { it.toDomain(range) }

    private companion object {
        const val QUESTIONS = 20
    }
}

private inline fun <A, B> Loaded<A>.mapData(f: (A) -> B): Loaded<B> = Loaded(data?.let(f), fromCache, savedAt, failure)

private fun ShopOverviewDto.toDomain(questions: List<ProductQuestion>) = ShopOverview(
    info = ShopInfo(
        name = name, owner = owner, phone = phone, address = address, hours = hours,
        rating = Money.rating(rating), productsPermitted = productsPermitted, productsCurrent = productsCurrent,
        productsInUse = productsInUse, lowStock = lowStock, outOfStock = outOfStock,
        visitorsWired = visitorsWired, visitorsMobile = visitorsMobile,
    ),
    balance = Money.yuan(balance),
    questions = questions,
)

private fun QuestionDto.toDomain() = ProductQuestion(
    id = id,
    status = runCatching { QuestionStatus.valueOf(status) }.getOrDefault(QuestionStatus.PENDING),
    userName = userName, userAge = userAge, askedAt = IsoTime.localMinute(askedAt), product = product, content = content,
    answer = answer, answeredAt = answeredAt?.let { IsoTime.localMinute(it) },
)

private fun OrderStatsDto.toDomain(range: DateRange) = OrderStats(
    range = range,
    points = points.map {
        OrderChartPoint(it.label, mapOf(OrderSeries.SUBMITTED to it.submitted, OrderSeries.COMPLETED to it.completed, OrderSeries.CANCELED to it.canceled))
    },
    totals = mapOf(
        OrderSeries.SUBMITTED to OrderTotals(submitted.orders, submitted.products),
        OrderSeries.COMPLETED to OrderTotals(completed.orders, completed.products),
        OrderSeries.CANCELED to OrderTotals(canceled.orders, canceled.products),
    ),
    deliveryFee = Money.yuan(deliveryFee),
    unpaidDeliveryOrders = unpaidDeliveryOrders,
    freeDeliveryOrders = freeDeliveryOrders,
)

private fun SalesStatsDto.toDomain(range: DateRange) = SalesStats(
    range = range,
    points = points.map { SalesPoint(it.label, it.amount) },
    periodStart = periodStart,
    periodEnd = periodEnd,
    turnover = Money.yuan(turnover),
    orders = orders,
)

private inline fun <A, B> com.healthplus.app.core.ApiResult<A>.mapOk(f: (A) -> B): com.healthplus.app.core.ApiResult<B> = when (this) {
    is com.healthplus.app.core.ApiResult.Success -> com.healthplus.app.core.ApiResult.Success(f(data))
    is com.healthplus.app.core.ApiResult.Failure -> this
}
