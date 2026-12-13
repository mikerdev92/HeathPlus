package com.healthplus.app.ui.products

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.data.shop.ShopRepository
import com.healthplus.app.domain.Page
import com.healthplus.app.domain.ShopProduct
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** Price (yuan) and inventory chosen for one option of a duplicated product. */
data class VariantSetting(val variantId: Long, val price: Double, val stock: Int)

/** Product duplication: "I agree" state and the product search (example catalogue for now). */
@HiltViewModel
class DuplicateProductsViewModel @Inject constructor(
    private val shop: ShopRepository,
    private val saved: SavedStateHandle,
) : ViewModel() {
    val agreed: StateFlow<Boolean> = saved.getStateFlow(KEY_AGREED, false)
    val query: StateFlow<String> = saved.getStateFlow(KEY_QUERY, "")
    val page: StateFlow<Int> = saved.getStateFlow(KEY_PAGE, 1)
    val results: StateFlow<Page<ShopProduct>> =
        combine(query, page) { q, p -> shop.searchProducts(q, p) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Page(emptyList(), 1, 1, 0))

    fun setPage(p: Int) {
        saved[KEY_PAGE] = p
    }

    /** Clears the ticked products (after Done). */
    fun clearSelected() {
        saved[KEY_SELECTED] = LongArray(0)
    }

    /** Ids of the products ticked in the result list. */
    val selected: StateFlow<Set<Long>> =
        saved.getStateFlow(KEY_SELECTED, LongArray(0)).map { it.toSet() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    fun toggleSelected(id: Long) {
        val now = saved.get<LongArray>(KEY_SELECTED)?.toSet() ?: emptySet()
        saved[KEY_SELECTED] = (if (id in now) now - id else now + id).toLongArray()
    }

    /** True on the second step: the ticked products, each with Price & Stock and Delete. */
    val reviewing: StateFlow<Boolean> = saved.getStateFlow(KEY_REVIEWING, false)

    val selectedProducts: StateFlow<List<ShopProduct>> =
        selected.map { shop.productsByIds(it) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _edits = MutableStateFlow<Map<Long, List<VariantSetting>>>(emptyMap())

    /** Options kept, with price and inventory, for each selected product; without an entry the defaults apply. */
    val edits: StateFlow<Map<Long, List<VariantSetting>>> = _edits.asStateFlow()

    /** Done: go to the selected products. */
    fun startReview() {
        if (selected.value.isNotEmpty() || saved.get<LongArray>(KEY_SELECTED)?.isNotEmpty() == true) {
            saved[KEY_REVIEWING] = true
            saved[KEY_HEADER_SEARCH] = false
        }
    }

    fun backToSearch() {
        saved[KEY_REVIEWING] = false
    }

    /** Delete a product from the selection; with none left, return to the search. */
    fun remove(id: Long) {
        val now = (saved.get<LongArray>(KEY_SELECTED)?.toSet() ?: emptySet()) - id
        saved[KEY_SELECTED] = now.toLongArray()
        _edits.value = _edits.value - id
        if (now.isEmpty()) backToSearch()
    }

    fun setVariants(id: Long, value: List<VariantSetting>) {
        _edits.value = _edits.value + (id to value)
    }

    /** Duplicate the selected products: clears the selection and returns to the search. Returns how many. */
    fun duplicate(): Int {
        val n = saved.get<LongArray>(KEY_SELECTED)?.size ?: 0
        clearSelected()
        _edits.value = emptyMap()
        backToSearch()
        return n
    }

    /** True once a search has been submitted: the page's own search box is then replaced by the header search. */
    val submitted: StateFlow<Boolean> = saved.getStateFlow(KEY_SUBMITTED, false)

    /** Whether the header is showing its search field. */
    val headerSearch: StateFlow<Boolean> = saved.getStateFlow(KEY_HEADER_SEARCH, false)

    fun submit() {
        if (query.value.isNotBlank()) saved[KEY_SUBMITTED] = true
    }

    fun setHeaderSearch(open: Boolean) {
        saved[KEY_HEADER_SEARCH] = open
    }

    fun setAgreed(v: Boolean) {
        saved[KEY_AGREED] = v
    }

    fun setQuery(v: String) {
        saved[KEY_QUERY] = v
        saved[KEY_PAGE] = 1
    }

    private companion object {
        const val KEY_AGREED = "agreed"
        const val KEY_QUERY = "query"
        const val KEY_SELECTED = "selected"
        const val KEY_PAGE = "page"
        const val KEY_SUBMITTED = "submitted"
        const val KEY_HEADER_SEARCH = "header_search"
        const val KEY_REVIEWING = "reviewing"
    }
}
