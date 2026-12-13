package com.healthplus.app.ui.products

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.healthplus.app.data.shop.ShopRepository
import com.healthplus.app.domain.Currency
import com.healthplus.app.domain.Listing
import com.healthplus.app.domain.ListingDetails
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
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

/** Product Edit page of one approved listing (example data, kept for the session). */
@HiltViewModel
class ProductEditViewModel @Inject constructor(
    private val shop: ShopRepository,
    private val saved: SavedStateHandle,
) : ViewModel() {
    val productId: Long = checkNotNull(saved.get<Long>(ARG_PRODUCT))
    val listing: Listing? = shop.currentListing(productId)

    /** The values as loaded, to tell whether anything changed. */
    private val original: ProductEditDraft = shop.listingDetails(productId).let { d ->
        ProductEditDraft(
            currency = d.currency,
            priceNumber = d.priceNumber,
            priceApprovalNumber = d.priceApprovalNumber,
            priceApprovalDate = d.priceApprovalDate,
            price = listing?.price?.removePrefix("¥").orEmpty(),
            inventory = listing?.stock?.toString().orEmpty(),
            additionalInfo = d.additionalInfo,
            recommended = d.recommended,
            noDuplication = d.noDuplication,
            collateralDate = d.collateralDate,
            minBuyCount = d.minBuyCount.toString(),
            searchQuery = d.searchQuery,
        )
    }

    private val _draft = MutableStateFlow(restore() ?: original)
    val draft: StateFlow<ProductEditDraft> = _draft.asStateFlow()

    val changed: Boolean get() = _draft.value != original

    fun update(block: ProductEditDraft.() -> ProductEditDraft) {
        _draft.value = _draft.value.block()
        store(_draft.value)
    }

    /** Saves and returns true, or returns false when a field is invalid. */
    fun save(): Boolean {
        val d = _draft.value
        val price = d.priceValue ?: return false
        if (!d.valid) return false
        shop.saveListing(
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
        const val ARG_PRODUCT = "product_id"
        private const val K_CURRENCY = "currency"
        private const val K_TEXTS = "texts"
        private const val K_FLAGS = "flags"
    }
}

/** yyyy-MM-dd for a picked date. */
internal fun isoDate(year: Int, month0: Int, day: Int): String = String.format(Locale.US, "%04d-%02d-%02d", year, month0 + 1, day)
