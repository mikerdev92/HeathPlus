package com.healthplus.app.ui.products

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.shop.ProductRepository
import com.healthplus.app.domain.Currency
import com.healthplus.app.domain.Listing
import com.healthplus.app.domain.ListingDetails
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlinx.coroutines.launch
import androidx.lifecycle.viewModelScope
import javax.inject.Inject

/** What the Product Edit page's fields hold, as typed. */
data class ProductEditDraft(
    val currency: Currency,
    val priceNumber: String,
    val priceApprovalNumber: String,
    val priceApprovalDate: String,
    val price: String,
    val inventory: String,
    val additionalInfo: String,
    val recommended: Boolean,
    val noDuplication: Boolean,
    val collateralDate: String,
    val minBuyCount: String,
    val searchQuery: String,
) {
    /** Null when the price is empty or not a positive number. */
    val priceValue: Double? get() = price.trim().toDoubleOrNull()?.takeIf { it > 0.0 }
    /** Empty inventory is allowed (saved as 1); otherwise a whole number, 0 or more. */
    val inventoryValid: Boolean get() = inventory.isBlank() || inventory.trim().toIntOrNull()?.let { it >= 0 } == true
    /** Empty means 1; otherwise a whole number, 1 or more. */
    val minBuyValid: Boolean get() = minBuyCount.isBlank() || minBuyCount.trim().toIntOrNull()?.let { it >= 1 } == true
    val valid: Boolean get() = priceValue != null && inventoryValid && minBuyValid
}

/** Product Edit page of one approved listing, loaded from and saved to shop-service. */
@HiltViewModel
class ProductEditViewModel @Inject constructor(
    private val products: ProductRepository,
    private val saved: SavedStateHandle,
) : ViewModel() {
    val productId: Long = checkNotNull(saved.get<Long>(ARG_PRODUCT))

    /** The listing (from the list it was opened from, then fresh from the server). */
    var listing: Listing? = products.currentListing(productId)
        private set

    private val _load = MutableStateFlow<ApiResult<Unit>?>(null)

    /** Null while loading; Success once the form can be shown; Failure when it could not be loaded. */
    val load: StateFlow<ApiResult<Unit>?> = _load.asStateFlow()

    /** The values as loaded, to tell whether anything changed. */
    private var original: ProductEditDraft = EMPTY

    private val _draft = MutableStateFlow(EMPTY)
    val draft: StateFlow<ProductEditDraft> = _draft.asStateFlow()

    init { reload() }

    /** Loads the listing and its details (the saved copy offline). Unsaved edits survive rotation and process death. */
    fun reload() {
        _load.value = null
        viewModelScope.launch {
            val l = products.listingDetail(productId)
            val data = l.data
            if (data == null) { _load.value = l.failure ?: ApiResult.Failure(ApiResult.Kind.UNKNOWN); return@launch }
            listing = data.first
            original = draftOf(data.first, data.second)
            _draft.value = restore() ?: original
            _load.value = ApiResult.Success(Unit)
        }
    }

    private fun draftOf(listing: Listing, d: ListingDetails) =
        ProductEditDraft(
            currency = d.currency,
            priceNumber = d.priceNumber,
            priceApprovalNumber = d.priceApprovalNumber,
            priceApprovalDate = d.priceApprovalDate,
            price = listing.price?.removePrefix("¥").orEmpty(),
            inventory = listing.stock?.toString().orEmpty(),
            additionalInfo = d.additionalInfo,
            recommended = d.recommended,
            noDuplication = d.noDuplication,
            collateralDate = d.collateralDate,
            minBuyCount = d.minBuyCount.toString(),
            searchQuery = d.searchQuery,
        )

    val changed: Boolean get() = _draft.value != original

    fun update(block: ProductEditDraft.() -> ProductEditDraft) {
        _draft.value = _draft.value.block()
        store(_draft.value)
    }

    private var saving = false

    /**
     * Returns false when a field is invalid; otherwise saves on the server and [done] gets null once saved, or the
     * failure (e.g. a price below the product's minimum).
     */
    fun save(done: (ApiResult.Failure?) -> Unit): Boolean {
        val d = _draft.value
        val price = d.priceValue ?: return false
        if (!d.valid || _load.value !is ApiResult.Success) return false
        if (saving) return true
        saving = true
        viewModelScope.launch {
            val r = products.saveListing(
            productId,
            ListingDetails(
                currency = d.currency,
                priceNumber = d.priceNumber.trim(),
                priceApprovalNumber = d.priceApprovalNumber.trim(),
                priceApprovalDate = d.priceApprovalDate,
                additionalInfo = d.additionalInfo.trim(),
                recommended = d.recommended,
                noDuplication = d.noDuplication,
                collateralDate = d.collateralDate,
                minBuyCount = d.minBuyCount.trim().toIntOrNull() ?: 1,
                searchQuery = d.searchQuery.trim(),
            ),
            price = Math.round(price * 100) / 100.0,
            stock = d.inventory.trim().toIntOrNull(),
            )
            saving = false
            if (r is ApiResult.Success) original = _draft.value
            done(r as? ApiResult.Failure)
        }
        return true
    }

    // The draft survives process death field by field (SavedStateHandle holds only simple values).
    private fun store(d: ProductEditDraft) {
        saved[K_CURRENCY] = d.currency.name
        saved[K_TEXTS] = arrayOf(d.priceNumber, d.priceApprovalNumber, d.priceApprovalDate, d.price, d.inventory,
            d.additionalInfo, d.collateralDate, d.minBuyCount, d.searchQuery)
        saved[K_FLAGS] = booleanArrayOf(d.recommended, d.noDuplication)
    }

    private fun restore(): ProductEditDraft? {
        val c = saved.get<String>(K_CURRENCY) ?: return null
        val t = saved.get<Array<String>>(K_TEXTS) ?: return null
        val f = saved.get<BooleanArray>(K_FLAGS) ?: return null
        return ProductEditDraft(Currency.valueOf(c), t[0], t[1], t[2], t[3], t[4], t[5], f[0], f[1], t[6], t[7], t[8])
    }

    companion object {
        private val EMPTY = ProductEditDraft(Currency.RMB, "", "", "", "", "", "", false, false, "", "", "")
        const val ARG_PRODUCT = "product_id"
        private const val K_CURRENCY = "currency"
        private const val K_TEXTS = "texts"
        private const val K_FLAGS = "flags"
    }
}

/** yyyy-MM-dd for a picked date. */
internal fun isoDate(year: Int, month0: Int, day: Int): String = String.format(Locale.US, "%04d-%02d-%02d", year, month0 + 1, day)
