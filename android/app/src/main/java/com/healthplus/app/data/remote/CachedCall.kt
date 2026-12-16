package com.healthplus.app.data.remote

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.local.ApiCacheDao
import com.healthplus.app.data.local.ApiCacheEntity
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A value for the UI: fresh from the server, or the last saved copy when the server cannot be reached.
 * [failure] is set when the refresh failed (the UI shows an offline note over cached data, or an error
 * with Retry when there is none). [savedAt] is when [data] was fetched (epoch millis).
 */
data class Loaded<T>(val data: T?, val fromCache: Boolean, val savedAt: Long, val failure: ApiResult.Failure?)

/** Network-first reads with a Room fallback, so screens keep working offline and recover when the network returns. */
@Singleton
class CachedCall @Inject constructor(private val cache: ApiCacheDao, private val json: Json) {

    suspend fun <T> get(rawKey: String, serializer: KSerializer<T>, call: suspend () -> ApiEnvelope<T>): Loaded<T> {
        val key = scoped(rawKey)
        return when (val result = safeApiCall(call)) {
            is ApiResult.Success -> {
                val now = System.currentTimeMillis()
                cache.put(ApiCacheEntity(key, json.encodeToString(serializer, result.data), now))
                Loaded(result.data, fromCache = false, savedAt = now, failure = null)
            }
            is ApiResult.Failure -> {
                val saved = cache.get(key)
                val data = saved?.let { runCatching { json.decodeFromString(serializer, it.json) }.getOrNull() }
                Loaded(data, fromCache = data != null, savedAt = saved?.savedAt ?: 0L, failure = result)
            }
        }
    }

    /** The saved copy only (for showing something at once before the network answers). */
    suspend fun <T> peek(key: String, serializer: KSerializer<T>): T? =
        cache.get(scoped(key))?.let { runCatching { json.decodeFromString(serializer, it.json) }.getOrNull() }

    suspend fun clear() = cache.clear()

    /**
     * On a role page the shop's data belongs to the shop the user works for, not their own: keep the saved copies
     * apart (the store's and the inbox's stay the user's own).
     */
    private fun scoped(key: String): String {
        val shop = com.healthplus.app.data.store.AppMode.actingShopId ?: return key
        return if (key.startsWith("store.") || key.startsWith("notifications")) key else "role$shop:$key"
    }
}
