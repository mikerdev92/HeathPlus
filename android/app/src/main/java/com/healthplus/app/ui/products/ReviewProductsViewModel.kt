package com.healthplus.app.ui.products

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.shop.ProductRepository
import com.healthplus.app.domain.ListingFilter
import com.healthplus.app.domain.ListingSort
import com.healthplus.app.domain.Page
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.ReviewStatus
import com.healthplus.app.domain.SubmissionPage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Under review, from shops-service: status tab, product type, search, sort, filter and page. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@HiltViewModel
class ReviewProductsViewModel @Inject constructor(
    private val repo: ProductRepository,
    private val saved: SavedStateHandle,
) : ViewModel() {
    /** Status tab: "" = All, else the [ReviewStatus] name. */
    val status: StateFlow<String> = saved.getStateFlow(KEY_STATUS, "")
    val kind: StateFlow<String> = saved.getStateFlow(KEY_KIND, "")
    val query: StateFlow<String> = saved.getStateFlow(KEY_QUERY, "")
    val sort: StateFlow<String> = saved.getStateFlow(KEY_SORT, ListingSort.LATEST.name)
    val ascending: StateFlow<Boolean> = saved.getStateFlow(KEY_ASC, false)
    /** Filter boxes: Only out of stock, No inventory, No price, Only items scheduled for shipment. */
    val filter: StateFlow<BooleanArray> = saved.getStateFlow(KEY_FILTER, BooleanArray(4))
    val page: StateFlow<Int> = saved.getStateFlow(KEY_PAGE, 1)
    val headerSearch: StateFlow<Boolean> = saved.getStateFlow(KEY_HEADER_SEARCH, false)

    private val reload = MutableStateFlow(0)
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val params = combine(status, kind, query, sort, ascending) { st, k, q, so, asc -> Params(st, k, q, so, asc) }

    private val loaded: StateFlow<Loaded<SubmissionPage>?> = combine(params, filter, page, reload, repo.changes) { p, f, pg, _, _ -> Triple(p, f, pg) }
        .mapLatest { (p, f, pg) ->
            try {
                repo.reviewProducts(
                    status = p.status.takeIf { it.isNotEmpty() }?.let(ReviewStatus::valueOf),
                    kind = p.kind.takeIf { it.isNotEmpty() }?.let(ProductKind::valueOf),
                    query = p.query,
                    sort = ListingSort.valueOf(p.sort),
                    ascending = p.ascending,
                    filter = f.toFilter(),
                    scheduledOnly = f.getOrElse(3) { false },
                    page = pg,
                )
            } finally { _refreshing.value = false }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val products: StateFlow<SubmissionPage> = loaded.map { it?.data ?: EMPTY }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EMPTY)

    /** True until the first load ends. */
    val loading: StateFlow<Boolean> = loaded.map { it == null }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    /** Set when the page could not be loaded and nothing was saved. */
    val failure: StateFlow<ApiResult.Failure?> =
        loaded.map { l -> l?.failure?.takeIf { l.data == null } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** When showing a saved page (offline): when it was saved. */
    val offlineSince: StateFlow<Long?> =
        loaded.map { l -> l?.takeIf { it.fromCache }?.savedAt }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _errors = MutableSharedFlow<ApiResult.Failure>(extraBufferCapacity = 4)

    /** A change the server refused or that could not be sent (shown as a toast). */
    val errors: SharedFlow<ApiResult.Failure> = _errors.asSharedFlow()

    fun setStatus(s: ReviewStatus?) = set(KEY_STATUS, s?.name ?: "")
    fun setKind(k: ProductKind?) = set(KEY_KIND, k?.name ?: "")
    fun setQuery(q: String) = set(KEY_QUERY, q)
    fun applyFilter(f: ListingFilter, scheduledOnly: Boolean) =
        set(KEY_FILTER, booleanArrayOf(f.outOfStock, f.noInventory, f.noPrice, scheduledOnly))
    fun setHeaderSearch(open: Boolean) {
        saved[KEY_HEADER_SEARCH] = open
    }

    /** Picking the current Price or Inventory sort again flips its direction; other sorts start high-to-low. */
    fun setSort(s: ListingSort) {
        saved[KEY_ASC] = sort.value == s.name && (s == ListingSort.PRICE || s == ListingSort.INVENTORY) && !ascending.value
        set(KEY_SORT, s.name)
    }

    fun setPage(p: Int) {
        saved[KEY_PAGE] = p
    }

    /** Products under review are edited on the Create draft page (Product Edit is for approved listings). */
    fun isCreatedDraft(productId: Long): Boolean = repo.draftInput(productId) != null

    fun submit(productId: Long) = act { repo.submitForReview(productId) }
    fun withdraw(productId: Long) = act { repo.withdrawReview(productId) }
    fun trash(productId: Long) = act { repo.trashSubmission(productId) }
    fun restore(productId: Long) = act { repo.restoreSubmission(productId) }
    fun delete(productId: Long) = act { repo.deleteSubmission(productId) }

    fun setPrice(productId: Long, yuan: Double, priceNumber: String, priceApprovalNumber: String, priceApprovalDate: String) =
        act { repo.setSubmissionPrice(productId, yuan, priceNumber, priceApprovalNumber, priceApprovalDate) }
    fun setStock(productId: Long, stock: Int, reason: String) = act { repo.setSubmissionStock(productId, stock, reason) }
    fun setVariantPrices(productId: Long, prices: Map<Long, Double>, priceNumber: String, priceApprovalNumber: String, priceApprovalDate: String) =
        act { repo.setSubmissionVariantPrices(productId, prices, priceNumber, priceApprovalNumber, priceApprovalDate) }
    fun setVariantStocks(productId: Long, stocks: Map<Long, Int>, reason: String) =
        act { repo.setSubmissionVariantStocks(productId, stocks, reason) }

    /** Fetch the page again from the server (the spinner shows until it arrives). */
    fun reload() {
        if (_refreshing.value) return
        _refreshing.value = true
        reload.value++
    }

    /** Runs a change on the server; the list reloads once it is saved. */
    private fun act(block: suspend () -> ApiResult<*>) {
        viewModelScope.launch { (block() as? ApiResult.Failure)?.let { _errors.tryEmit(it) } }
    }

    /** Changing what is listed starts again at page 1. */
    private fun set(key: String, value: Any) {
        saved[key] = value
        saved[KEY_PAGE] = 1
    }

    private data class Params(val status: String, val kind: String, val query: String, val sort: String, val ascending: Boolean)

    private companion object {
        const val KEY_STATUS = "status"
        const val KEY_KIND = "kind"
        const val KEY_QUERY = "query"
        const val KEY_SORT = "sort"
        const val KEY_ASC = "ascending"
        const val KEY_FILTER = "filter"
        const val KEY_PAGE = "page"
        const val KEY_HEADER_SEARCH = "header_search"
        val EMPTY = SubmissionPage(Page(emptyList(), 1, 1, 0), emptyMap())
    }
}
