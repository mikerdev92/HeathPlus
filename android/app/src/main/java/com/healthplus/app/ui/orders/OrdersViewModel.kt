package com.healthplus.app.ui.orders

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.data.order.OrderRepository
import com.healthplus.app.domain.OrderFilter
import com.healthplus.app.domain.OrderPage
import com.healthplus.app.domain.OrderSort
import com.healthplus.app.domain.OrderPeriod
import com.healthplus.app.domain.OrderStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class OrdersViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: OrderRepository,
) : ViewModel() {
    val tab: StateFlow<String> = saved.getStateFlow(KEY_TAB, OrderStatus.NOT_PROCESSED.name)
    val query: StateFlow<String> = saved.getStateFlow(KEY_QUERY, "")
    val headerSearch: StateFlow<Boolean> = saved.getStateFlow(KEY_HEADER_SEARCH, false)
    val page: StateFlow<Int> = saved.getStateFlow(KEY_PAGE, 1)
    private val reload = MutableStateFlow(0)
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    /** Sort and filter, shared by every tab but Not processed. */
    val sort: StateFlow<String> = saved.getStateFlow(KEY_SORT, OrderSort.CREATED.name)
    val ascending: StateFlow<Boolean> = saved.getStateFlow(KEY_ASC, false)
    val period: StateFlow<String> = saved.getStateFlow(KEY_PERIOD, OrderPeriod.ALL.name)
    val product: StateFlow<String> = saved.getStateFlow(KEY_PRODUCT, "")
    val preferentialOnly: StateFlow<Boolean> = saved.getStateFlow(KEY_PREFERENTIAL, false)
    val bundledOnly: StateFlow<Boolean> = saved.getStateFlow(KEY_BUNDLED, false)
    private val paidOptions = combine(combine(sort, ascending) { s, a -> s to a }, period, product, preferentialOnly, bundledOnly) { a, b, c, d, e ->
        listOf<Any>(a, b, c, d, e)
    }

    val filter: OrderFilter get() = OrderFilter(OrderPeriod.valueOf(period.value), product.value, preferentialOnly.value, bundledOnly.value)

    val orders: StateFlow<OrderPage> = combine(tab, query, page, combine(reload, repo.changes) { a, b -> a to b }, paidOptions) { t, q, p, _, _ ->
        load(t, q, p)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, load(tab.value, query.value, page.value))

    /** Sort and filter apply to every tab but Not processed, which stays newest first. */
    private fun load(tab: String, query: String, page: Int): OrderPage {
        val status = OrderStatus.valueOf(tab)
        return if (status != OrderStatus.NOT_PROCESSED) {
            repo.orders(status, query, page, sort = OrderSort.valueOf(sort.value), ascending = ascending.value, filter = filter)
        } else repo.orders(status, query, page)
    }

    val filterOn: Boolean get() = filter.active

    /** Picking the current sort again flips its direction; a new sort starts newest first. */
    fun setSort(s: OrderSort) {
        if (s.name == sort.value) saved[KEY_ASC] = !ascending.value else { saved[KEY_SORT] = s.name; saved[KEY_ASC] = false }
        saved[KEY_PAGE] = 1
    }

    fun applyFilter(f: OrderFilter) {
        saved[KEY_PERIOD] = f.period.name
        saved[KEY_PRODUCT] = f.product.trim()
        saved[KEY_PREFERENTIAL] = f.preferentialOnly
        saved[KEY_BUNDLED] = f.bundledOnly
        saved[KEY_PAGE] = 1
    }

    fun setTab(t: OrderStatus) { saved[KEY_TAB] = t.name; saved[KEY_PAGE] = 1 }
    fun setQuery(q: String) { saved[KEY_QUERY] = q; saved[KEY_PAGE] = 1 }
    fun setPage(p: Int) { saved[KEY_PAGE] = p }

    /** Closing the search also clears it. */
    fun setHeaderSearch(open: Boolean) {
        saved[KEY_HEADER_SEARCH] = open
        if (!open) setQuery("")
    }

    fun reload() {
        if (_refreshing.value) return
        viewModelScope.launch {
            _refreshing.value = true
            reload.value++
            delay(600)
            _refreshing.value = false
        }
    }

    private companion object {
        const val KEY_TAB = "tab"
        const val KEY_QUERY = "query"
        const val KEY_HEADER_SEARCH = "header_search"
        const val KEY_PAGE = "page"
        const val KEY_SORT = "sort"
        const val KEY_ASC = "ascending"
        const val KEY_PERIOD = "period"
        const val KEY_PRODUCT = "product"
        const val KEY_PREFERENTIAL = "preferential"
        const val KEY_BUNDLED = "bundled"
    }
}
