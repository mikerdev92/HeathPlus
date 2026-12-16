package com.healthplus.app.data.notify

import android.content.Context
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.remote.safeApiCall
import com.healthplus.app.data.remote.shop.NotificationApi
import com.healthplus.app.data.remote.shop.NotificationPageDto
import com.healthplus.app.data.remote.shop.ReadIdsDto
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The inbox behind the bell: the unread count (polled while the app is open, see MainActivity), the pages (saved for
 * offline use) and read marks. A mark made offline is kept on the phone and sent with the next successful poll, so
 * the badge never comes back for something the user has already read. No Google services needed.
 */
@Singleton
class NotificationRepository @Inject constructor(
    private val api: NotificationApi,
    private val cached: CachedCall,
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("notifications", Context.MODE_PRIVATE)
    private val lock = Mutex()

    private val _unread = MutableStateFlow(prefs.getLong(KEY_UNREAD, 0L))
    /** Unread notifications, for the bell's badge (the last known count while offline). */
    val unread: StateFlow<Long> = _unread.asStateFlow()

    /** Bumped when something new arrives or is read elsewhere, so an open inbox reloads. */
    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version.asStateFlow()
    private var latestId: Long? = null
    /** The newest notification id seen (poll or page), so "Read all" made offline knows what it covers. */
    private var newest: Long = 0L

    private fun setUnread(n: Long) {
        _unread.value = n.coerceAtLeast(0)
        prefs.edit().putLong(KEY_UNREAD, _unread.value).apply()
    }

    /** Sends read marks made offline, then asks for the unread count. */
    suspend fun refreshUnread() = lock.withLock {
        flushPending()
        val r = safeApiCall { api.unread() }
        if (r is ApiResult.Success) {
            setUnread(r.data.count)
            if (latestId != null && r.data.latestId != latestId) _version.value++
            latestId = r.data.latestId
            r.data.latestId?.let { newest = maxOf(newest, it) }
        }
    }

    suspend fun page(audience: String?, page: Int, size: Int = 20): Loaded<NotificationPageDto> {
        val l = cached.get("notifications.${audience.orEmpty()}.$page.$size", NotificationPageDto.serializer()) { api.list(audience, false, page, size) }
        if (!l.fromCache) l.data?.let { setUnread(it.unread) }
        l.data?.items?.maxOfOrNull { it.id }?.let { newest = maxOf(newest, it) }
        val pending = pendingIds()
        val allRead = prefs.getLong(KEY_ALL_UP_TO, 0L)
        // Offline marks show at once, before the server has them.
        return if (pending.isEmpty() && allRead == 0L) l
        else l.copy(data = l.data?.let { d -> d.copy(items = d.items.map { n -> if (n.id in pending || n.id <= allRead) n.copy(read = true) else n }) })
    }

    suspend fun markRead(id: Long) {
        if (id in pendingIds()) return
        setUnread(_unread.value - 1)
        val r = safeApiCall { api.readOne(id) }
        if (r is ApiResult.Success) setUnread(r.data.count)
        else if (r is ApiResult.Failure && !r.isNotFound()) savePending(pendingIds() + id)
    }

    suspend fun markAllRead(newestShown: Long?) {
        setUnread(0)
        val r = safeApiCall { api.readAll() }
        if (r is ApiResult.Success) setUnread(r.data.count)
        else {
            val upTo = maxOf(newestShown ?: 0L, newest)
            if (upTo > 0L) prefs.edit().putLong(KEY_ALL_UP_TO, maxOf(upTo, prefs.getLong(KEY_ALL_UP_TO, 0L))).apply()
        }
        _version.value++
    }

    private suspend fun flushPending() {
        val allUpTo = prefs.getLong(KEY_ALL_UP_TO, 0L)
        if (allUpTo > 0L) {
            // Only what the user saw when they tapped Read all; newer ones stay unread.
            if (safeApiCall { api.readAll(allUpTo) } is ApiResult.Success) prefs.edit().remove(KEY_ALL_UP_TO).apply() else return
        }
        val ids = pendingIds()
        if (ids.isNotEmpty()) {
            val r = safeApiCall { api.read(ReadIdsDto(ids.toList())) }
            // Not found: deleted on the server (older than 90 days); nothing left to mark.
            if (r is ApiResult.Success || (r is ApiResult.Failure && r.isNotFound())) savePending(emptySet())
        }
    }

    private fun pendingIds(): Set<Long> = prefs.getStringSet(KEY_PENDING, emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
    private fun savePending(ids: Set<Long>) = prefs.edit().putStringSet(KEY_PENDING, ids.map { it.toString() }.toSet()).apply()

    private fun ApiResult.Failure.isNotFound() = code == "NOT_FOUND"

    /** Sign-out: another account must not see this one's badge. */
    fun clear() {
        prefs.edit().clear().apply()
        _unread.value = 0
        latestId = null
        newest = 0L
    }

    private companion object {
        const val KEY_UNREAD = "unread"
        const val KEY_PENDING = "pending_reads"
        const val KEY_ALL_UP_TO = "all_read_up_to"
    }
}
