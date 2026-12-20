package com.healthplus.app.ui.products

import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.launch
import com.healthplus.app.data.remote.LoadStatus
import com.healthplus.app.core.ApiResult
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.data.shop.ShopRepository
import com.healthplus.app.domain.LowestPriceItem
import com.healthplus.app.domain.LowestPricePage
import com.healthplus.app.domain.LowestPriceSort
import com.healthplus.app.domain.Page
import com.healthplus.app.domain.PriceRequestStatus
import com.healthplus.app.domain.ProductKind
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import kotlin.math.abs

/**
 * Lowest-price management: tab (Product list / Request change), search, sort, filter (product type, request
 * status), page, the ticked and expanded products and the minimum prices typed in (sent as change requests on
 * Save). Pages are filtered, sorted and paged by shops-service.
 */
@HiltViewModel
class LowestPriceViewModel @Inject constructor(
    private val shop: ShopRepository,
    private val saved: SavedStateHandle,
) : ViewModel() {
    /** 0 = Product list, 1 = Request change. */
    val tab: StateFlow<Int> = saved.getStateFlow(KEY_TAB, 0)
    /** "" = all types, else the [ProductKind] name. */
    val kind: StateFlow<String> = saved.getStateFlow(KEY_KIND, "")
    /** "" = all, else the [PriceRequestStatus] name. */
    val requestStatus: StateFlow<String> = saved.getStateFlow(KEY_REQUEST, "")
    val query: StateFlow<String> = saved.getStateFlow(KEY_QUERY, "")
    val sort: StateFlow<String> = saved.getStateFlow(KEY_SORT, LowestPriceSort.LATEST.name)
    val ascending: StateFlow<Boolean> = saved.getStateFlow(KEY_ASC, false)
    val headerSearch: StateFlow<Boolean> = saved.getStateFlow(KEY_HEADER_SEARCH, false)
    val page: StateFlow<Int> = saved.getStateFlow(KEY_PAGE, 1)

    private val reload = MutableStateFlow(0)

    private val params = combine(tab, kind, requestStatus, query) { t, k, r, q -> Params(t, k, r, q) }

    private val load = LoadStatus()
    /** Offline strip / failure box. */
    val sync = load.status

    /** Fetches the page again (Retry). */
    fun retry() { reload.value++ }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val items: StateFlow<LowestPricePage> = combine(params, sort, ascending, page, reload) { p, so, asc, pg, _ -> Triple(p, so to asc, pg) }.mapLatest { (p, sa, pg) ->
        val (so, asc) = sa
        load.loading()
        shop.lowestPriceItems(
            requestsOnly = p.tab == 1,
            kind = p.kind.takeIf { it.isNotEmpty() }?.let(ProductKind::valueOf),
            requestStatus = p.request.takeIf { it.isNotEmpty() }?.let(PriceRequestStatus::valueOf),
            query = p.query,
            sort = LowestPriceSort.valueOf(so),
            ascending = asc,
            page = pg,
        ).let(load::track) ?: LowestPricePage(Page(emptyList(), 1, 1, 0), 0, 0)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LowestPricePage(Page(emptyList(), 1, 1, 0), 0, 0))

    /** Minimum prices typed in, by product id (raw text, kept across tabs, pages and rotation). */
    private val edits: HashMap<Long, String> = saved.get<HashMap<Long, String>>(KEY_EDITS) ?: HashMap()
    /** Ticked products. */
    private val selected: MutableSet<Long> = saved.get<LongArray>(KEY_SELECTED)?.toMutableSet() ?: mutableSetOf()

    /** Products whose More details are open. */
    private val expanded: MutableSet<Long> = saved.get<LongArray>(KEY_EXPANDED)?.toMutableSet() ?: mutableSetOf()

    /** The rules sheet is shown once each time the page is opened (not again after rotation or Back). */
    var rulesShown: Boolean
        get() = saved[KEY_RULES] ?: false
        set(value) { saved[KEY_RULES] = value }

    fun setTab(t: Int) = set(KEY_TAB, t)
    fun setQuery(q: String) = set(KEY_QUERY, q)
    fun setPage(p: Int) { saved[KEY_PAGE] = p }
    fun setHeaderSearch(open: Boolean) { saved[KEY_HEADER_SEARCH] = open }
    fun applyFilter(kind: ProductKind?, request: PriceRequestStatus?) {
        saved[KEY_KIND] = kind?.name ?: ""
        set(KEY_REQUEST, request?.name ?: "")
    }

    /** Picking the current sort again flips its direction; another sort starts high-to-low. */
    fun setSort(s: LowestPriceSort) {
        saved[KEY_ASC] = sort.value == s.name && !ascending.value
        set(KEY_SORT, s.name)
    }

    /** What the Min price box shows: the typed price, else the current minimum price (blank when not set). */
    fun edit(item: LowestPriceItem): String = edits[item.product.id] ?: item.minPrice?.let(::format).orEmpty()

    fun setEdit(item: LowestPriceItem, text: String) {
        val current = item.minPrice?.let(::format).orEmpty()
        if (text == current) edits.remove(item.product.id) else edits[item.product.id] = text
        saved[KEY_EDITS] = HashMap(edits)
    }

    fun isExpanded(id: Long): Boolean = id in expanded

    /** Save one reason on these products' change requests. */
    fun setReason(productIds: List<Long>, reason: String, done: (ApiResult<*>) -> Unit) {
        viewModelScope.launch {
            val r = shop.setRequestReason(productIds, reason)
            if (r is ApiResult.Success) reload.value++
            done(r)
        }
    }

    fun toggleExpanded(id: Long) {
        if (!expanded.remove(id)) expanded += id
        saved[KEY_EXPANDED] = expanded.toLongArray()
    }

    fun isSelected(id: Long): Boolean = id in selected

    fun setSelected(ids: Collection<Long>, on: Boolean) {
        if (on) selected += ids else selected -= ids.toSet()
        saved[KEY_SELECTED] = selected.toLongArray()
    }

    fun hasSelection(): Boolean = selected.isNotEmpty()

    fun selectedIn(shown: List<LowestPriceItem>): List<LowestPriceItem> = shown.filter { it.product.id in selected }

    /** Fill the Min price of the [targets]: one [price] for all, or [percent] of each product's price. */
    fun fillPrices(targets: List<LowestPriceItem>, price: Double?, percent: Double?) {
        targets.forEach { item ->
            val v = price ?: (kotlin.math.round(item.price * (percent ?: 100.0)) / 100)
            setEdit(item, format(v))
        }
    }

    /** Minimum prices ready to send: on ticked products, valid, and different from the current minimum price. */
    fun changes(): Map<Long, Double> = edits.filterKeys { it in selected }.mapNotNull { (id, text) ->
        val item = shop.lowestPriceItem(id) ?: return@mapNotNull null
        val v = parse(text) ?: return@mapNotNull null
        if (v.isNaN() || (item.minPrice != null && abs(v - item.minPrice) < 0.005)) null else id to v
    }.toMap()

    /** Some typed price is not valid (Save waits until it is fixed). */
    fun hasInvalid(): Boolean = edits.any { (id, t) -> id in selected && parse(t)?.isNaN() == true }

    /**
     * Sends the change requests with their [reason] (required); once the server accepts them the typed prices and
     * ticks are cleared. [done] gets the answer and how many were sent.
     */
    fun save(reason: String, done: (ApiResult<*>, Int) -> Unit) {
        val changes = changes()
        if (changes.isEmpty() || reason.isBlank()) return
        viewModelScope.launch {
            val r = shop.requestPriceChanges(changes, reason)
            if (r is ApiResult.Success) {
                edits.clear()
                selected.clear()
                saved[KEY_EDITS] = HashMap(edits)
                saved[KEY_SELECTED] = LongArray(0)
                reload.value++
            }
            done(r, changes.size)
        }
    }

    /** Changing what is listed starts again at page 1. */
    private fun set(key: String, value: Any) {
        saved[key] = value
        saved[KEY_PAGE] = 1
    }

    private data class Params(val tab: Int, val kind: String, val request: String, val query: String)

    companion object {
        private const val KEY_TAB = "tab"
        private const val KEY_KIND = "kind"
        private const val KEY_REQUEST = "request_status"
        private const val KEY_QUERY = "query"
        private const val KEY_SORT = "sort"
        private const val KEY_ASC = "ascending"
        private const val KEY_HEADER_SEARCH = "header_search"
        private const val KEY_EDITS = "edits"
        private const val KEY_SELECTED = "selected"
        private const val KEY_EXPANDED = "expanded"
        private const val KEY_PAGE = "page"
        private const val KEY_RULES = "rules_shown"
        const val MAX_PRICE = 999_999.99

        /** null when blank; NaN when not a number, not above 0 or too large. */
        fun parse(text: String): Double? {
            val t = text.trim()
            if (t.isEmpty()) return null
            val v = t.toDoubleOrNull() ?: return Double.NaN
            return if (v <= 0 || v > MAX_PRICE) Double.NaN else v
        }

        fun format(v: Double): String = String.format(java.util.Locale.US, "%.2f", v)
    }
}
