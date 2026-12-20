package com.healthplus.app.ui.home

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.remote.NetworkMonitor
import com.healthplus.app.data.shop.HomeRepository
import com.healthplus.app.domain.DateRange
import com.healthplus.app.domain.OrderSeries
import com.healthplus.app.domain.OrderStats
import com.healthplus.app.domain.SalesStats
import com.healthplus.app.domain.ShopOverview
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Home dashboard from shops-service. Each section shows saved data at once when offline, an error with Retry
 * when there is none, and reloads by itself when the connection returns.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val home: HomeRepository,
    network: NetworkMonitor,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val _overview = MutableStateFlow<Loaded<ShopOverview>?>(null)

    /** Null while the first load runs. */
    val overview: StateFlow<ShopOverview?> = _overview.map { it?.data }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Set when the overview could not be loaded and nothing was saved: the page shows an error with Retry. */
    val overviewFailure: StateFlow<ApiResult.Failure?> =
        _overview.map { l -> l?.failure?.takeIf { l.data == null } }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** When the page shows saved data because the server was unreachable: the time it was saved (epoch ms). */
    val offlineSince: StateFlow<Long?> =
        _overview.map { l -> l?.takeIf { it.fromCache }?.savedAt }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Bumped by Retry / reconnect to re-run every section. */
    private val reloads = MutableStateFlow(0)

    /** Selected date range (chips); survives rotation / process death. */
    val range: StateFlow<DateRange> = saved.getStateFlow(KEY_RANGE, DateRange.THIS_WEEK)

    /** Lines shown on the chart (checkboxes). All on by default. */
    val series: StateFlow<Set<OrderSeries>> = saved.getStateFlow(KEY_SERIES, OrderSeries.entries.toSet())

    private val orderLoad: StateFlow<Loaded<OrderStats>?> = combine(range, reloads) { r, _ -> r }.flatMapLatest { r ->
        flow {
            emit(null)
            emit(home.orderStats(r))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Stats for the selected range; null while loading or when loading failed with nothing saved. */
    val stats: StateFlow<OrderStats?> = orderLoad.map { it?.data }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val statsFailed: StateFlow<Boolean> = orderLoad.map { it != null && it.data == null }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Sales status: selected range and its stats (null while loading). */
    val salesRange: StateFlow<DateRange> = saved.getStateFlow(KEY_SALES_RANGE, DateRange.LAST_7_DAYS)
    private val salesLoad: StateFlow<Loaded<SalesStats>?> = combine(salesRange, reloads) { r, _ -> r }.flatMapLatest { r ->
        flow {
            emit(null)
            emit(home.salesStats(r))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val salesStats: StateFlow<SalesStats?> = salesLoad.map { it?.data }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val salesFailed: StateFlow<Boolean> = salesLoad.map { it != null && it.data == null }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    init {
        loadOverview()
        // Back online after a failure (or while showing saved data): load fresh data.
        viewModelScope.launch {
            network.online.drop(1).filter { it }.collect {
                val o = _overview.value
                if (o == null || o.failure != null || orderLoad.value?.failure != null || salesLoad.value?.failure != null) retry()
            }
        }
    }

    fun retry() {
        loadOverview()
        reloads.value++
    }

    private fun loadOverview() {
        viewModelScope.launch {
            if (_overview.value?.data == null) _overview.value = null
            _overview.value = home.overview()
        }
    }

    fun answerQuestion(id: Long, text: String, done: (ApiResult<*>) -> Unit) = questionWrite(done) { home.answer(id, text) }

    fun setQuestionStatus(id: Long, status: com.healthplus.app.domain.QuestionStatus, done: (ApiResult<*>) -> Unit) =
        questionWrite(done) { home.setStatus(id, status) }

    /** On success the Home questions reload. */
    private fun questionWrite(done: (ApiResult<*>) -> Unit, call: suspend () -> ApiResult<*>) {
        viewModelScope.launch {
            val r = call()
            if (r is ApiResult.Success) loadOverview()
            done(r)
        }
    }

    fun setSalesRange(r: DateRange) {
        saved[KEY_SALES_RANGE] = r
    }

    fun setRange(r: DateRange) {
        saved[KEY_RANGE] = r
    }

    fun toggleSeries(s: OrderSeries) {
        val current = series.value
        saved[KEY_SERIES] = if (s in current) current - s else current + s
    }

    private companion object {
        const val KEY_RANGE = "order_range"
        const val KEY_SERIES = "order_series"
        const val KEY_SALES_RANGE = "sales_range"
    }
}
