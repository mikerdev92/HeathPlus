package com.healthplus.app.ui.products

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
import javax.inject.Inject

/** History page of one listing: inventory or price changes, filtered by period, reason and search (example data). */
@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val shop: ShopRepository,
    private val saved: SavedStateHandle,
) : ViewModel() {
    val productId: Long = checkNotNull(saved.get<Long>(ARG_PRODUCT))
    val kind: HistoryKind = HistoryKind.valueOf(checkNotNull(saved.get<String>(ARG_KIND)))
    val listing: Listing? = shop.currentListing(productId)

    val period: StateFlow<String> = saved.getStateFlow(KEY_PERIOD, HistoryPeriod.ALL.name)
    /** "" = all reasons. */
    val reason: StateFlow<String> = saved.getStateFlow(KEY_REASON, "")
    val query: StateFlow<String> = saved.getStateFlow(KEY_QUERY, "")
    val searching: StateFlow<Boolean> = saved.getStateFlow(KEY_SEARCHING, false)

    val inventory: StateFlow<InventoryHistory?> = combine(period, reason, query) { p, r, q ->
        if (kind != HistoryKind.INVENTORY) null
        else shop.inventoryHistory(productId, HistoryPeriod.valueOf(p), r.toReason(), q)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val reloads = MutableStateFlow(0)

    val prices: StateFlow<PriceHistory?> = combine(period, reason, query, reloads) { p, r, q, _ ->
        if (kind == HistoryKind.INVENTORY) null
        else shop.priceHistory(productId, HistoryPeriod.valueOf(p), r.toReason(), q)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setPeriod(p: HistoryPeriod) { saved[KEY_PERIOD] = p.name }
    fun setReason(r: HistoryReason?) { saved[KEY_REASON] = r?.name ?: "" }
    fun setQuery(q: String) { saved[KEY_QUERY] = q }

    /** Fetch the history again (example data reloads at once). */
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
