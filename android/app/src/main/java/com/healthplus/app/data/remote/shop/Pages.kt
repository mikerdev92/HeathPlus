package com.healthplus.app.data.remote.shop

import com.healthplus.app.data.remote.ApiEnvelope
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Loaded
import kotlinx.serialization.KSerializer

/** Server pages are at most 100 items. */
const val PAGE_SIZE = 100

/**
 * Every page of a list (screens that show the whole list, filtered on the phone), each page cached for offline use;
 * stops after [maxPages] pages. A failure after the first page returns what was loaded with the failure.
 */
suspend fun <T> CachedCall.allPages(
    key: String,
    item: KSerializer<T>,
    maxPages: Int = 10,
    call: suspend (page: Int) -> ApiEnvelope<PageDto<T>>,
): Loaded<List<T>> {
    val out = mutableListOf<T>()
    var page = 1
    while (true) {
        val l = get("$key.$page", PageDto.serializer(item)) { call(page) }
        val data = l.data ?: return Loaded(out.takeIf { page > 1 }, l.fromCache, l.savedAt, l.failure)
        out += data.items
        if (out.size >= data.total || data.items.isEmpty() || page >= maxPages) return Loaded(out, l.fromCache, l.savedAt, l.failure)
        page++
    }
}

/** Maps a loaded value (keeps the cache / failure flags). */
inline fun <A, B> Loaded<A>.map(f: (A) -> B): Loaded<B> = Loaded(data?.let(f), fromCache, savedAt, failure)

/** Combines two loads: data only when both have it; the first failure wins. */
fun <A, B> Loaded<A>.zip(other: Loaded<B>): Loaded<Pair<A, B>> {
    val a = data
    val b = other.data
    return Loaded(
        if (a != null && b != null) a to b else null,
        fromCache || other.fromCache,
        if (savedAt == 0L) other.savedAt else if (other.savedAt == 0L) savedAt else minOf(savedAt, other.savedAt),
        failure ?: other.failure,
    )
}

/** Enum by name, or [default] for values this app version does not know. */
inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
    name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: default

inline fun <reified E : Enum<E>> enumOrNull(name: String?): E? = name?.let { n -> enumValues<E>().firstOrNull { it.name == n } }

/** The envelope with its data mapped (e.g. the page inside a tabbed page). */
inline fun <T, R> ApiEnvelope<T>.mapData(f: (T) -> R): ApiEnvelope<R> = ApiEnvelope(success, data?.let(f), error)
