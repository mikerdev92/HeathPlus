package com.healthplus.app.data.lowest

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Synced
import com.healthplus.app.data.remote.shop.LowestRequestBody
import com.healthplus.app.data.remote.shop.LowestRequestDto
import com.healthplus.app.data.remote.shop.PAGE_SIZE
import com.healthplus.app.data.remote.shop.ShopFeatureApi
import com.healthplus.app.data.remote.shop.allPages
import com.healthplus.app.data.remote.shop.enumOr
import com.healthplus.app.data.remote.shop.map
import com.healthplus.app.data.remote.write
import com.healthplus.app.data.shop.IsoTime
import com.healthplus.app.domain.LowestPosition
import com.healthplus.app.domain.LowestRequest
import com.healthplus.app.domain.LowestReview
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lowest service requests from shops-service. A request is charged once (price per day × days) through a bill; the
 * server checks that the numbers are this shop's products on sale (UNKNOWN_PRODUCTS lists the others).
 */
@Singleton
class LowestServiceRepository @Inject constructor(private val api: ShopFeatureApi, cached: CachedCall) {
    val sync = Synced(emptyList<LowestRequest>()) {
        cached.allPages("lowest.requests", LowestRequestDto.serializer()) { api.lowestRequests(it, PAGE_SIZE) }.map { l -> l.map { it.toDomain() } }
    }

    fun requests(): List<LowestRequest> = sync.current

    suspend fun request(position: LowestPosition, days: Int, start: String, numbers: List<String>): ApiResult<*> =
        sync.write { api.requestLowest(LowestRequestBody(position.name, days, start, numbers)) }

    companion object {
        const val MIN_DAYS = 10
        const val MAX_DAYS = 365
        private val DAY = SimpleDateFormat("yyyy-MM-dd", Locale.US)

        fun today(): String = DAY.format(Date())

        /** Last day of a [days]-day period starting on [start]. */
        fun endOf(start: String, days: Int): String =
            DAY.format(Calendar.getInstance().apply { time = DAY.parse(start)!!; add(Calendar.DAY_OF_MONTH, days - 1) }.time)

        /** The numbers typed, split on commas (English or Chinese), trimmed, upper case, without repeats. */
        fun parseNumbers(text: String): List<String> =
            text.split(',', '，').map { it.trim().uppercase(Locale.US) }.filter { it.isNotEmpty() }.distinct()

        /** The numbers the server named in an UNKNOWN_PRODUCTS answer ("…: P1,P2"). */
        fun unknownIn(failure: ApiResult.Failure): String? =
            failure.message?.takeIf { failure.code == "UNKNOWN_PRODUCTS" }?.substringAfter(": ", "")?.replace(",", ", ")?.ifEmpty { null }
    }
}

private fun LowestRequestDto.toDomain() = LowestRequest(
    id = id, position = enumOr(position, LowestPosition.CHOICE_1), days = days, start = start, end = end, productNumbers = productNumbers,
    requestedAt = IsoTime.localMinute(requestedAt), amount = amount, billNumber = billNumber,
    review = enumOr(review, LowestReview.PENDING), rejectReason = rejectReason,
)
