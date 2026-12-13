package com.healthplus.app.ui.products

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.data.shop.ShopRepository
import com.healthplus.app.domain.ListingFilter
import com.healthplus.app.domain.ListingPage
import com.healthplus.app.domain.ListingSort
import com.healthplus.app.domain.ListingStatus
import com.healthplus.app.domain.Page
import com.healthplus.app.domain.ProductKind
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

/** Approved listings: status tab, product type, search, sort, filter and page (example data for now). */
@HiltViewModel
class ApprovedProductsViewModel @Inject constructor(
    private val shop: ShopRepository,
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

    val listings: StateFlow<ListingPage> = combine(params, filter, page, reload) { p, f, pg, _ ->
        shop.approvedListings(
            status = p.status.takeIf { it.isNotEmpty() }?.let(ListingStatus::valueOf),
            kind = p.kind.takeIf { it.isNotEmpty() }?.let(ProductKind::valueOf),
            query = p.query,
            sort = ListingSort.valueOf(p.sort),
            ascending = p.ascending,
            filter = f.toFilter(),
            page = pg,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ListingPage(Page(emptyList(), 1, 1, 0), emptyMap()))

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

    /** Save a listing's new price, then reload the list. */
    fun setPrice(productId: Long, yuan: Double) {
        shop.setListingPrice(productId, yuan)
        reload.value++
    }

    /** Save a listing's inventory with the reason, then reload the list. */
    fun variants(productId: Long) = shop.listingVariants(productId)

    fun setVariantPrices(productId: Long, prices: Map<Long, Double>) {
        shop.setVariantPrices(productId, prices)
        reload.value++
    }

    fun setVariantStocks(productId: Long, stocks: Map<Long, Int>, reason: String) {
        shop.setVariantStocks(productId, stocks, reason)
        reload.value++
    }

    fun setStock(productId: Long, stock: Int, reason: String) {
        shop.setListingStock(productId, stock, reason)
        reload.value++
    }

    /** Move a listing to Trash, then reload the list. */
    fun moveToTrash(productId: Long) {
        shop.moveToTrash(productId)
        reload.value++
    }

    /** Take a listing out of Trash, then reload the list. */
    fun restore(productId: Long) {
        shop.restoreFromTrash(productId)
        reload.value++
    }

    fun trashClasses() = shop.trashClasses()
    fun trashClassOf(productId: Long) = shop.listingTrashClass(productId)
    fun setTrashClass(productId: Long, classId: Long) = shop.setListingTrashClass(productId, classId)

    /** Reload: fetch again (example data reloads at once; the spinner shows briefly). */
    fun reload() {
        if (_refreshing.value) return
        viewModelScope.launch {
            _refreshing.value = true
            reload.value++
            delay(600)
            _refreshing.value = false
        }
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
    }
}

internal fun BooleanArray.toFilter() = ListingFilter(getOrElse(0) { false }, getOrElse(1) { false }, getOrElse(2) { false })
