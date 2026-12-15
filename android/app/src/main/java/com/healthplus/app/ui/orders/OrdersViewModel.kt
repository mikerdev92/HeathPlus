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
import com.healthplus.app.domain.ShopOperation
import dagger.hilt.android.lifecycle.HiltViewModel
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.remote.NetworkMonitor
import com.healthplus.app.domain.Page
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class OrdersViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: OrderRepository,
    network: NetworkMonitor,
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

    // Declared before the loaders below: they start at once (SharingStarted.Eagerly) and write it while this
    // view model is still being constructed.
    private val _loading = MutableStateFlow(true)
    /** A request is running (the list keeps showing the previous page meanwhile). */
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    /** Latest server answer (null while the first one loads). */
    private val result: StateFlow<Loaded<OrderPage>?> =
        combine(tab, query, page, combine(reload, repo.changes) { a, b -> a to b }, paidOptions) { t, q, p, _, _ -> Triple(t, q, p) }
            .mapLatest { (t, q, p) ->
                _loading.value = true
                try { load(t, q, p) } finally { _loading.value = false; _refreshing.value = false }
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The page shown; empty until something has loaded. */
    val orders: StateFlow<OrderPage> = result.map { it?.data ?: EMPTY }.stateIn(viewModelScope, SharingStarted.Eagerly, EMPTY)

    /** Set when the page could not be loaded and nothing was saved for it. */
    val failure: StateFlow<ApiResult.Failure?> =
        result.map { r -> r?.failure?.takeIf { r.data == null } }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** When showing saved data because the server could not be reached: when it was saved. */
    val offlineSince: StateFlow<Long?> =
        result.map { r -> r?.takeIf { it.fromCache }?.savedAt }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Whether the shop is running (the notice); reloads with the list and after every order change. */
    private val operationResult: StateFlow<Loaded<ShopOperation>?> =
        combine(reload, repo.changes) { a, b -> a to b }
            .mapLatest { repo.operation() }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Last known operation state (saved copy while offline); null until the first answer. */
    val operation: StateFlow<ShopOperation?> = operationResult.map { it?.data }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _resuming = MutableStateFlow(false)
    val resuming: StateFlow<Boolean> = _resuming.asStateFlow()

    /** Return to Operations. On ORDERS_OVERDUE the Not processed tab opens, where the overdue orders are. */
    fun resume(onResult: (ApiResult<ShopOperation>) -> Unit) {
        if (_resuming.value) return
        _resuming.value = true
        viewModelScope.launch {
            val r = try { repo.resumeOperations() } finally { _resuming.value = false }
            if (r is ApiResult.Failure && r.code == "ORDERS_OVERDUE") setTab(OrderStatus.NOT_PROCESSED)
            onResult(r)
        }
    }

    init {
        // Back online: reload if the last attempt failed.
        viewModelScope.launch { network.online.drop(1).filter { it }.collect { if (result.value?.failure != null) reload.value++ } }
    }

    /** Sort and filter apply to every tab but Not processed, which stays newest first. */
    private suspend fun load(tab: String, query: String, page: Int): Loaded<OrderPage> {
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
        _refreshing.value = true
        reload.value++
    }

    private companion object {
        val EMPTY = OrderPage(Page(emptyList(), 1, 1, 0), emptyMap(), 0)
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
