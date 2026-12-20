package com.healthplus.app.ui.products

import kotlinx.coroutines.launch
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.shop.ProductRepository
import com.healthplus.app.data.shop.ShopRepository
import com.healthplus.app.domain.HistoryPeriod
import com.healthplus.app.domain.HistoryReason
import com.healthplus.app.domain.InventoryHistory
import com.healthplus.app.domain.Listing
import com.healthplus.app.domain.PriceHistory
import com.healthplus.app.ui.navigation.HistoryKind
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

/** History page of one listing: inventory or price changes from shops-service, filtered by period, reason and search. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val products: ProductRepository,
    private val shop: ShopRepository,
    private val saved: SavedStateHandle,
) : ViewModel() {
    val productId: Long = checkNotNull(saved.get<Long>(ARG_PRODUCT))
    val kind: HistoryKind = HistoryKind.valueOf(checkNotNull(saved.get<String>(ARG_KIND)))

    /** Lowest price history (opened from the Lowest price page): the listing's minimum price changes. */
    private val minPrice = kind == HistoryKind.MIN_PRICE

    private val _listing = MutableStateFlow(products.currentListing(productId))
    /** The listing (from the list it was opened from; Lowest price fetches it). */
    val listing: Listing? get() = _listing.value
    val listingFlow: StateFlow<Listing?> = _listing.asStateFlow()

    init {
        if (minPrice && _listing.value == null) viewModelScope.launch { shop.lowestPriceListing(productId).data?.let { _listing.value = it } }
    }

    private val _failure = MutableStateFlow<ApiResult.Failure?>(null)

    /** Set when the history could not be loaded and nothing was saved. */
    val failure: StateFlow<ApiResult.Failure?> = _failure.asStateFlow()

    private val _offlineSince = MutableStateFlow<Long?>(null)

    /** When showing a saved history (offline): when it was saved. */
    val offlineSince: StateFlow<Long?> = _offlineSince.asStateFlow()

    private fun <T> Loaded<T>.track(): T? {
        _failure.value = failure?.takeIf { data == null }
        _offlineSince.value = savedAt.takeIf { fromCache }
        return data
    }

    val period: StateFlow<String> = saved.getStateFlow(KEY_PERIOD, HistoryPeriod.ALL.name)
    /** "" = all reasons. */
    val reason: StateFlow<String> = saved.getStateFlow(KEY_REASON, "")
    val query: StateFlow<String> = saved.getStateFlow(KEY_QUERY, "")
    val searching: StateFlow<Boolean> = saved.getStateFlow(KEY_SEARCHING, false)

    private val reloads = MutableStateFlow(0)

    val inventory: StateFlow<InventoryHistory?> = combine(period, reason, query, reloads) { p, r, q, _ -> Triple(p, r, q) }
        .mapLatest { (p, r, q) ->
            if (kind != HistoryKind.INVENTORY) null
            else products.inventoryHistory(productId, HistoryPeriod.valueOf(p), r.toReason(), q).track()
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val prices: StateFlow<PriceHistory?> = combine(period, reason, query, reloads) { p, r, q, _ -> Triple(p, r, q) }
        .mapLatest { (p, r, q) ->
            when {
                kind == HistoryKind.INVENTORY -> null
                else -> products.priceHistory(productId, HistoryPeriod.valueOf(p), r.toReason(), q, minPrice).track()
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setPeriod(p: HistoryPeriod) { saved[KEY_PERIOD] = p.name }
    fun setReason(r: HistoryReason?) { saved[KEY_REASON] = r?.name ?: "" }
    fun setQuery(q: String) { saved[KEY_QUERY] = q }

    /** Fetch the history again from the server. */
    fun reload() { reloads.value++ }
    fun setSearching(on: Boolean) {
        saved[KEY_SEARCHING] = on
        if (!on) saved[KEY_QUERY] = ""
    }

    private fun String.toReason() = takeIf { it.isNotEmpty() }?.let(HistoryReason::valueOf)

    companion object {
        const val ARG_PRODUCT = "product_id"
        const val ARG_KIND = "kind"
        private const val KEY_PERIOD = "period"
        private const val KEY_REASON = "reason"
        private const val KEY_QUERY = "query"
        private const val KEY_SEARCHING = "searching"
    }
}
