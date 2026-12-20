package com.healthplus.app.ui.products

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.files.FileRepository
import com.healthplus.app.data.remote.shop.ListingVariantEditDto
import com.healthplus.app.data.remote.shop.ShopFileDto
import com.healthplus.app.data.shop.ProductRepository
import com.healthplus.app.data.shop.mediaKeyOf
import com.healthplus.app.domain.Currency
import com.healthplus.app.domain.Listing
import com.healthplus.app.domain.ListingDetails
import com.healthplus.app.ui.kit.isPendingChange
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlinx.coroutines.launch
import androidx.lifecycle.viewModelScope
import javax.inject.Inject

/** One SKU on Product Edit (the listing itself, or one option of it). */
data class ProductEditSku(
    val id: Long,
    val spec: String,
    val inventoryId: String,
    val price: String,
    val inventory: String,
    val imageKey: String? = null,
    val imageUrl: String? = null,
) {
    val priceValue: Double? get() = price.trim().toDoubleOrNull()?.takeIf { it > 0.0 }
    val inventoryValid: Boolean get() = inventory.isBlank() || inventory.trim().toIntOrNull()?.let { it >= 0 } == true
    val valid: Boolean get() = priceValue != null && inventoryValid
}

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
    val skus: List<ProductEditSku> = emptyList(),
    val pictures: List<ProductPic> = emptyList(),
) {
    /** Null when the price is empty or not a positive number. */
    val priceValue: Double? get() = skus.mapNotNull { it.priceValue }.minOrNull()
        ?: price.trim().toDoubleOrNull()?.takeIf { it > 0.0 }
    /** Empty inventory is allowed (saved as 1); otherwise a whole number, 0 or more. */
    val inventoryValid: Boolean get() = if (skus.isNotEmpty()) skus.all { it.inventoryValid }
        else inventory.isBlank() || inventory.trim().toIntOrNull()?.let { it >= 0 } == true
    /** Empty means 1; otherwise a whole number, 1 or more. */
    val minBuyValid: Boolean get() = minBuyCount.isBlank() || minBuyCount.trim().toIntOrNull()?.let { it >= 1 } == true
    val optionsValid: Boolean get() = skus.size <= 1 || skus.all { it.spec.isNotBlank() }
    val valid: Boolean get() = (if (skus.isNotEmpty()) skus.all { it.valid } else priceValue != null && inventoryValid) && minBuyValid && optionsValid
}

/** Product Edit page of one approved listing, loaded from and saved to shops-service. */
@HiltViewModel
class ProductEditViewModel @Inject constructor(
    private val products: ProductRepository,
    private val files: FileRepository,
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
            files.files.ensure()
            original = draftOf(data.first, data.second)
            _draft.value = restore() ?: original
            _load.value = ApiResult.Success(Unit)
        }
    }

    fun approvedImages(): List<ShopFileDto> = files.files.current.filter { it.kind == "IMAGE" && it.reviewStatus == "APPROVED" }

    fun setSkuImage(index: Int, file: ShopFileDto) = updateSku(index) { copy(imageKey = file.key, imageUrl = file.url) }

    fun setPictures(files: List<ShopFileDto>) = update {
        copy(pictures = files.take(MAX_PRODUCT_IMAGES).map { ProductPic(it.key, it.url) })
    }

    fun removePicture(key: String) = update { copy(pictures = pictures.filter { it.key != key }) }

    fun updateSku(index: Int, block: ProductEditSku.() -> ProductEditSku) = update {
        copy(skus = skus.mapIndexed { i, s -> if (i == index) s.block() else s })
    }

    fun addSku() = update {
        val first = skus.firstOrNull()
        val base = if (skus.size == 1 && first != null && first.spec.isBlank()) listOf(first.copy(id = 0L)) else skus
        copy(
            skus = base + ProductEditSku(
                id = 0L, spec = "", inventoryId = "",
                price = first?.price.orEmpty(), inventory = first?.inventory.orEmpty(),
                imageKey = first?.imageKey, imageUrl = first?.imageUrl,
            ),
        )
    }

    fun removeSku(index: Int) = update {
        val target = skus.getOrNull(index) ?: return@update this
        if (skus.size <= 1 || target.id > 0) this else copy(skus = skus.filterIndexed { i, _ -> i != index })
    }

    private fun draftOf(listing: Listing, d: ListingDetails): ProductEditDraft {
        val options = listing.product.variants
        val skus = if (options.isEmpty()) listOf(
            ProductEditSku(
                id = listing.product.id, spec = "", inventoryId = listing.inventoryId,
                price = listing.price?.removePrefix("¥")?.removePrefix("$").orEmpty(),
                inventory = listing.stock?.toString().orEmpty(),
                imageKey = mediaKeyOf(listing.product.imageUrl), imageUrl = listing.product.imageUrl,
            ),
        ) else options.map { v ->
            ProductEditSku(
                id = v.id, spec = v.spec, inventoryId = v.inventoryId,
                price = v.price.removePrefix("¥").removePrefix("$"),
                inventory = v.stock.toString(),
                imageKey = mediaKeyOf(v.imageUrl), imageUrl = v.imageUrl,
            )
        }
        return ProductEditDraft(
            currency = d.currency,
            priceNumber = d.priceNumber,
            priceApprovalNumber = d.priceApprovalNumber,
            priceApprovalDate = d.priceApprovalDate,
            price = skus.firstOrNull()?.price.orEmpty(),
            inventory = skus.firstOrNull()?.inventory.orEmpty(),
            additionalInfo = d.additionalInfo,
            recommended = d.recommended,
            noDuplication = d.noDuplication,
            collateralDate = d.collateralDate,
            minBuyCount = d.minBuyCount.toString(),
            searchQuery = d.searchQuery,
            skus = skus,
            pictures = picsOf(listing.images, listing.product.imageUrl),
        )
    }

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
        val hasOptions = d.skus.size > 1 || d.skus.any { it.spec.isNotBlank() }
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
            stock = d.skus.sumOf { it.inventory.trim().toIntOrNull() ?: 1 }.takeIf { hasOptions }
                ?: d.inventory.trim().toIntOrNull(),
            imageKey = d.pictures.firstOrNull()?.key,
            imageKeys = d.pictures.map { it.key },
            variants = if (hasOptions) d.skus.map {
                ListingVariantEditDto(
                    id = if (it.id == productId || it.id <= 0L) 0L else it.id,
                    price = it.priceValue,
                    stock = it.inventory.trim().toIntOrNull() ?: 1,
                    imageKey = it.imageKey,
                    spec = it.spec.trim().ifEmpty { null },
                )
            } else emptyList(),
            )
            saving = false
            if (r is ApiResult.Success) {
                original = _draft.value
                done(
                    if (r.data.isPendingChange()) ApiResult.Failure(ApiResult.Kind.UNKNOWN, "PENDING_CHANGE")
                    else null,
                )
            } else done(r as? ApiResult.Failure)
        }
        return true
    }

    // The draft survives process death field by field (SavedStateHandle holds only simple values).
    private fun store(d: ProductEditDraft) {
        saved[K_CURRENCY] = d.currency.name
        saved[K_TEXTS] = arrayOf(d.priceNumber, d.priceApprovalNumber, d.priceApprovalDate, d.price, d.inventory,
            d.additionalInfo, d.collateralDate, d.minBuyCount, d.searchQuery)
        saved[K_FLAGS] = booleanArrayOf(d.recommended, d.noDuplication)
        saved[K_SKUS] = d.skus.map { listOf(it.id.toString(), it.spec, it.inventoryId, it.price, it.inventory, it.imageKey.orEmpty(), it.imageUrl.orEmpty()).joinToString("\u001f") }.toTypedArray()
        saved[K_PICS] = d.pictures.map { "${it.key}\u001f${it.url}" }.toTypedArray()
    }

    private fun restore(): ProductEditDraft? {
        val c = saved.get<String>(K_CURRENCY) ?: return null
        val t = saved.get<Array<String>>(K_TEXTS) ?: return null
        val f = saved.get<BooleanArray>(K_FLAGS) ?: return null
        val packed = saved.get<Array<String>>(K_SKUS).orEmpty()
        val skus = packed.mapNotNull { row ->
            val p = row.split("\u001f")
            if (p.size < 5) null else ProductEditSku(
                p[0].toLongOrNull() ?: 0L, p[1], p[2], p[3], p[4],
                p.getOrNull(5)?.ifEmpty { null }, p.getOrNull(6)?.ifEmpty { null },
            )
        }
        val picsPacked = saved.get<Array<String>>(K_PICS)
        val pictures = if (picsPacked == null) original.pictures else picsPacked.mapNotNull { row ->
            val p = row.split("\u001f")
            if (p.size < 2 || p[0].isEmpty()) null else ProductPic(p[0], p[1])
        }
        return ProductEditDraft(Currency.valueOf(c), t[0], t[1], t[2], t[3], t[4], t[5], f[0], f[1], t[6], t[7], t[8], skus, pictures)
    }

    companion object {
        private val EMPTY = ProductEditDraft(Currency.RMB, "", "", "", "", "", "", false, false, "", "", "")
        const val ARG_PRODUCT = "product_id"
        private const val K_CURRENCY = "currency"
        private const val K_TEXTS = "texts"
        private const val K_FLAGS = "flags"
        private const val K_SKUS = "skus"
        private const val K_PICS = "pics"
    }
}

/** yyyy-MM-dd for a picked date. */
internal fun isoDate(year: Int, month0: Int, day: Int): String = String.format(Locale.US, "%04d-%02d-%02d", year, month0 + 1, day)
