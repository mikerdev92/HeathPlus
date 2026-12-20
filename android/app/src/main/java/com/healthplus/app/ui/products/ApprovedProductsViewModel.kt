package com.healthplus.app.ui.products

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.core.ApiResult
import com.healthplus.app.ui.kit.isPendingChange
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.shop.ProductRepository
import com.healthplus.app.data.shop.ShopRepository
import com.healthplus.app.domain.ListingFilter
import com.healthplus.app.domain.ListingPage
import com.healthplus.app.domain.ListingSort
import com.healthplus.app.domain.ListingStatus
import com.healthplus.app.domain.Page
import com.healthplus.app.domain.ProductKind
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

/**
 * Approved listings from shops-service: status tab, product type, search, sort, filter and page. Trash
 * classifications come from shops-service ([ShopRepository]).
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@HiltViewModel
class ApprovedProductsViewModel @Inject constructor(
    private val shop: ShopRepository,
    private val products: ProductRepository,
    private val saved: SavedStateHandle,
) : ViewModel() {
    /** Status tab: null = All. Stored as the enum name, "" for All. */
    val status: StateFlow<String> = saved.getStateFlow(KEY_STATUS, "")
    val kind: StateFlow<String> = saved.getStateFlow(KEY_KIND, "")
    val query: StateFlow<String> = saved.getStateFlow(KEY_QUERY, "")
    val sort: StateFlow<String> = saved.getStateFlow(KEY_SORT, ListingSort.LATEST.name)
    val ascending: StateFlow<Boolean> = saved.getStateFlow(KEY_ASC, false)
    val filter: StateFlow<BooleanArray> = saved.getStateFlow(KEY_FILTER, BooleanArray(3))
    val page: StateFlow<Int> = saved.getStateFlow(KEY_PAGE, 1)
    val headerSearch: StateFlow<Boolean> = saved.getStateFlow(KEY_HEADER_SEARCH, false)

    private val reload = MutableStateFlow(0)
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val params = combine(status, kind, query, sort, ascending) { st, k, q, so, asc -> Params(st, k, q, so, asc) }

    private val loaded: StateFlow<Loaded<ListingPage>?> = combine(params, filter, page, reload, products.changes) { p, f, pg, _, _ -> Triple(p, f, pg) }
        .mapLatest { (p, f, pg) ->
            try {
                products.approvedListings(
                    status = p.status.takeIf { it.isNotEmpty() }?.let(ListingStatus::valueOf),
                    kind = p.kind.takeIf { it.isNotEmpty() }?.let(ProductKind::valueOf),
                    query = p.query,
                    sort = ListingSort.valueOf(p.sort),
                    ascending = p.ascending,
                    filter = f.toFilter(),
                    page = pg,
                )
            } finally { _refreshing.value = false }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The page shown (empty until loaded, or when it could not be loaded). */
    val listings: StateFlow<ListingPage> = loaded.map { it?.data ?: EMPTY }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EMPTY)

    /** Null until the first load ends. */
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

    private fun run(call: suspend () -> ApiResult<*>) {
        viewModelScope.launch {
            when (val r = call()) {
                is ApiResult.Failure -> _errors.tryEmit(r)
                is ApiResult.Success -> if (r.data.isPendingChange()) {
                    _errors.tryEmit(ApiResult.Failure(ApiResult.Kind.UNKNOWN, "PENDING_CHANGE"))
                }
            }
        }
    }

    fun setStatus(s: ListingStatus?) = set(KEY_STATUS, s?.name ?: "")
    fun setKind(k: ProductKind?) = set(KEY_KIND, k?.name ?: "")
    fun setQuery(q: String) = set(KEY_QUERY, q)
    fun setHeaderSearch(open: Boolean) {
        saved[KEY_HEADER_SEARCH] = open
    }

    /** Picking the current Price or Inventory sort again flips its direction; other sorts start high-to-low. */
    fun setSort(s: ListingSort) {
        if (sort.value == s.name && (s == ListingSort.PRICE || s == ListingSort.INVENTORY)) {
            saved[KEY_ASC] = !ascending.value
        } else {
            saved[KEY_ASC] = false
        }
        set(KEY_SORT, s.name)
    }

    fun applyFilter(f: ListingFilter) = set(KEY_FILTER, booleanArrayOf(f.outOfStock, f.noInventory, f.noPrice))

    fun setPage(p: Int) {
        saved[KEY_PAGE] = p
    }

    /** Each change is saved on the server; the list reloads once it is (see [ProductRepository.changes]). */
    fun setPrice(productId: Long, yuan: Double, priceNumber: String, priceApprovalNumber: String, priceApprovalDate: String) =
        run { products.setListingPrice(productId, yuan, priceNumber, priceApprovalNumber, priceApprovalDate) }

    /** A listing's options with their current price and inventory. */
    fun variants(productId: Long) = products.listingVariants(productId)

    fun setVariantPrices(productId: Long, prices: Map<Long, Double>, priceNumber: String, priceApprovalNumber: String, priceApprovalDate: String) =
        run { products.setVariantPrices(productId, prices, priceNumber, priceApprovalNumber, priceApprovalDate) }

    fun setVariantStocks(productId: Long, stocks: Map<Long, Int>, reason: String) =
        run { products.setVariantStocks(productId, stocks, reason) }

    fun setStock(productId: Long, stock: Int, reason: String) = run { products.setListingStock(productId, stock, reason) }

    fun moveToTrash(productId: Long) = run { products.moveToTrash(productId) }
    fun delete(productId: Long) = run { products.deleteListing(productId) }
    fun setFeatured(productId: Long, on: Boolean) = run { products.setFeatured(productId, on) }
    fun resetChanges(productId: Long) = run { products.resetChanges(productId) }
    fun setHints(productId: Long, hints: List<String>, done: (ApiResult<*>) -> Unit) {
        viewModelScope.launch { done(products.setHints(productId, hints)) }
    }
    suspend fun exportProducts() = products.exportProducts()
    suspend fun exportInventory() = products.exportInventory()

    /** Take a listing out of Trash: it sells again. */
    fun restore(productId: Long) = run { products.restoreFromTrash(productId) }

    /** Ask to put a banned listing back on sale. */
    fun unban(productId: Long) = run { products.unbanListing(productId) }

    fun trashClasses() = shop.trashClasses()
    fun trashClassOf(productId: Long) = shop.listingTrashClass(productId)
    fun setTrashClass(productId: Long, classId: Long, done: (com.healthplus.app.core.ApiResult<*>) -> Unit) {
        viewModelScope.launch { done(shop.setListingTrashClass(productId, classId)) }
    }

    init { shop.trashSync.ensure() }

    /** Fetch the page again from the server (the spinner shows until it arrives). */
    fun reload() {
        if (_refreshing.value) return
        _refreshing.value = true
        reload.value++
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
        val EMPTY = ListingPage(Page(emptyList(), 1, 1, 0), emptyMap())
    }
}

internal fun BooleanArray.toFilter() = ListingFilter(getOrElse(0) { false }, getOrElse(1) { false }, getOrElse(2) { false })
