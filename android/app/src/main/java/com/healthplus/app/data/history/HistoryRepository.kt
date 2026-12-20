package com.healthplus.app.data.history

import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.remote.shop.HistoryEntryDto
import com.healthplus.app.data.remote.shop.PAGE_SIZE
import com.healthplus.app.data.remote.shop.ShopFeatureApi
import com.healthplus.app.data.remote.shop.allPages
import java.util.TimeZone
import javax.inject.Inject
import javax.inject.Singleton

/**
 * History from shops-service, one list per type and date range: loaded from the server (saved for offline viewing),
 * newest first, at most [MAX] entries; the search filters them on the phone.
 */
@Singleton
class HistoryRepository @Inject constructor(private val api: ShopFeatureApi, private val cached: CachedCall) {

    suspend fun entries(type: String, from: String, to: String): Loaded<List<HistoryEntryDto>> =
        cached.allPages("history.$type.$from.$to", HistoryEntryDto.serializer(), maxPages = MAX / PAGE_SIZE) {
            api.history(type, from, to, TimeZone.getDefault().id, it, PAGE_SIZE)
        }

    companion object {
        /** More than this: the page asks to narrow the dates. */
        const val MAX = 500
    }
}
