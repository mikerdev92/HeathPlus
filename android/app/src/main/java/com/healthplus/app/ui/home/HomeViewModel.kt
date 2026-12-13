package com.healthplus.app.ui.home

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.data.shop.ShopRepository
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
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Home dashboard: shop overview and the Order status chart (example data until a shop API exists). */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val shop: ShopRepository,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val _overview = MutableStateFlow<ShopOverview?>(null)
    val overview: StateFlow<ShopOverview?> = _overview.asStateFlow()

    /** Selected date range (chips); survives rotation / process death. */
    val range: StateFlow<DateRange> = saved.getStateFlow(KEY_RANGE, DateRange.THIS_WEEK)

    /** Lines shown on the chart (checkboxes). All on by default. */
    val series: StateFlow<Set<OrderSeries>> = saved.getStateFlow(KEY_SERIES, OrderSeries.entries.toSet())

    /** Stats for the selected range; null while loading. */
    val stats: StateFlow<OrderStats?> = range.flatMapLatest { r ->
        flow {
            emit(null)
            emit(shop.orderStats(r))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Sales status: selected range and its stats (null while loading). */
    val salesRange: StateFlow<DateRange> = saved.getStateFlow(KEY_SALES_RANGE, DateRange.LAST_7_DAYS)
    val salesStats: StateFlow<SalesStats?> = salesRange.flatMapLatest { r ->
        flow {
            emit(null)
            emit(shop.salesStats(r))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setSalesRange(r: DateRange) {
        saved[KEY_SALES_RANGE] = r
    }

    init {
        viewModelScope.launch { _overview.value = shop.load() }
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
