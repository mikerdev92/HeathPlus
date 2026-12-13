package com.healthplus.app.ui.products

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.data.shop.ShopRepository
import com.healthplus.app.domain.ListingFilter
import com.healthplus.app.domain.ListingSort
import com.healthplus.app.domain.Page
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.ReviewStatus
import com.healthplus.app.domain.SubmissionPage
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

/** Under review: status tab, product type, search, sort, filter and page (example data for now). */
@HiltViewModel
class ReviewProductsViewModel @Inject constructor(
    private val shop: ShopRepository,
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

    val products: StateFlow<SubmissionPage> = combine(params, filter, page, reload) { p, f, pg, _ ->
        shop.reviewProducts(
            status = p.status.takeIf { it.isNotEmpty() }?.let(ReviewStatus::valueOf),
            kind = p.kind.takeIf { it.isNotEmpty() }?.let(ProductKind::valueOf),
            query = p.query,
            sort = ListingSort.valueOf(p.sort),
            ascending = p.ascending,
            filter = f.toFilter(),
            scheduledOnly = f.getOrElse(3) { false },
            page = pg,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SubmissionPage(Page(emptyList(), 1, 1, 0), emptyMap()))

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

    /** Drafts made on the Create draft page are edited there; other products on Product Edit. */
    fun isCreatedDraft(productId: Long): Boolean = shop.draftInput(productId) != null

    fun submit(productId: Long) = act { shop.submitForReview(productId) }
    fun withdraw(productId: Long) = act { shop.withdrawReview(productId) }
    fun trash(productId: Long) = act { shop.trashSubmission(productId) }
    fun restore(productId: Long) = act { shop.restoreSubmission(productId) }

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

    private fun act(block: () -> Unit) {
        block()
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
    }
}
