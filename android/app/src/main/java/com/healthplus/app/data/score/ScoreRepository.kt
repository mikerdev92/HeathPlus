package com.healthplus.app.data.score

import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.remote.shop.PAGE_SIZE
import com.healthplus.app.data.remote.shop.ScoreEntryDto
import com.healthplus.app.data.remote.shop.ShopFeatureApi
import com.healthplus.app.data.remote.shop.allPages
import com.healthplus.app.data.remote.shop.enumOr
import com.healthplus.app.data.remote.shop.map
import com.healthplus.app.data.shop.IsoTime
import com.healthplus.app.domain.ScoreEntry
import com.healthplus.app.domain.ScoreQuery
import com.healthplus.app.domain.ScoreReason
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Score history from shops-service: completed orders add to the shop's score and accepted orders that are canceled
 * take from it. The date range is loaded from the server (saved for offline viewing); the search filters it here.
 */
@Singleton
class ScoreRepository @Inject constructor(private val api: ShopFeatureApi, private val cached: CachedCall) {

    /** Changes in [q]'s date range matching its search, newest first. */
    suspend fun history(q: ScoreQuery): Loaded<List<ScoreEntry>> =
        cached.allPages("score.${q.from}.${q.to}", ScoreEntryDto.serializer(), maxPages = 20) { api.score(q.from, q.to, it, PAGE_SIZE) }
            .map { list ->
                val s = q.query.trim()
                list.map { it.toEntry() }.filter { s.isEmpty() || it.product.contains(s, true) || it.orderNo.contains(s, true) }
            }
}

private fun ScoreEntryDto.toEntry() = ScoreEntry(
    id = id, reason = enumOr(reason, ScoreReason.ORDER), product = product, orderNo = orderNo, amount = amount, change = change, total = total,
    at = IsoTime.localMinute(at),
)
