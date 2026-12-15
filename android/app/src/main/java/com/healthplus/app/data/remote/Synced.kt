package com.healthplus.app.data.remote

import com.healthplus.app.core.ApiResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Where a [Synced] value stands: [loading] while a refresh runs; [savedAt] when the value shown is the saved copy
 * (offline); [failure] when the last refresh failed; [hasData] once anything was loaded (fresh or saved).
 */
data class SyncStatus(
    val loading: Boolean = false,
    val savedAt: Long? = null,
    val failure: ApiResult.Failure? = null,
    val hasData: Boolean = false,
)

/**
 * The server's copy of one shop area (bills, bundles, settings, …) held in memory for the screens' synchronous
 * getters. [refresh] fetches it through [CachedCall] (network first, the Room copy when offline); writes go to the
 * server and then refresh. Screens observe [value] and [status] (offline strip, failure box with Retry).
 */
class Synced<T>(initial: T, private val fetch: suspend () -> Loaded<T>) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _value = MutableStateFlow(initial)
    private val _status = MutableStateFlow(SyncStatus())
    private val _version = MutableStateFlow(0)
    private var job: Job? = null
    private var loadedOnce = false

    val value: StateFlow<T> = _value.asStateFlow()
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    /** Bumped every time [value] is replaced (screens with synchronous getters reload on it). */
    val version: StateFlow<Int> = _version.asStateFlow()

    /** The current value (fresh, saved, or the initial empty one). */
    val current: T get() = _value.value

    /** Loads the first time a screen opens; later opens keep the value (and refresh in the background). */
    fun ensure() {
        if (job?.isActive == true) return
        refresh(quiet = loadedOnce)
    }

    /** Loads only if nothing was loaded yet and no load runs (safe to call from synchronous getters). */
    fun loadIfNeeded() {
        if (!loadedOnce && job?.isActive != true && _status.value.failure == null) refresh()
    }

    /** Fetches again; [quiet] keeps the loading flag off (background refresh with data already shown). */
    fun refresh(quiet: Boolean = false): Job {
        job?.takeIf { it.isActive }?.let { return it }
        if (!quiet) _status.value = _status.value.copy(loading = true)
        return scope.launch {
            val l = fetch()
            val data = l.data
            if (data != null) {
                _value.value = data
                loadedOnce = true
                _version.value++
            }
            _status.value = SyncStatus(
                loading = false,
                savedAt = if (l.fromCache) l.savedAt else null,
                failure = l.failure,
                hasData = loadedOnce,
            )
        }.also { job = it }
    }

    /** Refreshes and waits (after a write, so the caller sees the new value). */
    suspend fun reload() {
        job?.join()
        refresh(quiet = true).join()
    }
}

/** Runs a write; on success refreshes [synced] (and any [also]) before returning. */
suspend fun <T> Synced<*>.write(vararg also: Synced<*>, call: suspend () -> ApiEnvelope<T>): ApiResult<T> {
    val r = safeApiCall(call)
    if (r is ApiResult.Success) {
        reload()
        also.forEach { it.reload() }
    }
    return r
}

/** The [SyncStatus] of a screen that loads with its own arguments (pages, searches) instead of through [Synced]. */
class LoadStatus {
    private val _status = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    fun loading() { _status.value = _status.value.copy(loading = true) }

    /** Records how [l] loaded (fresh, saved copy, failure) and returns its data. */
    fun <T> track(l: Loaded<T>): T? {
        _status.value = SyncStatus(
            loading = false,
            savedAt = if (l.fromCache) l.savedAt else null,
            failure = l.failure,
            hasData = l.data != null || _status.value.hasData,
        )
        return l.data
    }
}
