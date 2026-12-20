package com.healthplus.app.ui.products

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.files.FileRepository
import com.healthplus.app.data.remote.shop.ShopFileDto
import com.healthplus.app.data.shop.ProductRepository
import com.healthplus.app.domain.Currency
import com.healthplus.app.domain.DraftInput
import com.healthplus.app.domain.DraftVariantInput
import com.healthplus.app.domain.ProductKind
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DraftSku(
    val spec: String = "",
    val price: String = "",
    val inventory: String = "",
    val imageKey: String? = null,
    val imageUrl: String? = null,
) {
    val priceValue: Double? get() = price.trim().toDoubleOrNull()?.takeIf { it > 0.0 }
    val priceValid: Boolean get() = price.isBlank() || priceValue != null
    val inventoryValid: Boolean get() = inventory.isBlank() || inventory.trim().toIntOrNull() != null
}

/** The Create draft form as typed (all text, so half-typed values survive rotation). */
data class DraftForm(
    val name: String = "",
    /** [ProductKind] name, "" = not chosen. */
    val kind: String = "",
    val description: String = "",
    val currency: Currency = Currency.RMB,
    val price: String = "",
    val inventory: String = "",
    val approvalNumber: String = "",
    val priceNumber: String = "",
    val priceApprovalDate: String = "",
    val skus: List<DraftSku> = listOf(DraftSku()),
    val pictures: List<ProductPic> = emptyList(),
) {
    val priceValue: Double? get() = skus.mapNotNull { it.priceValue }.minOrNull()
        ?: price.trim().toDoubleOrNull()?.takeIf { it > 0.0 }
    val priceValid: Boolean get() = skus.all { it.priceValid }
    val inventoryValid: Boolean get() = skus.all { it.inventoryValid }
    val optionsValid: Boolean get() = skus.size == 1 || skus.all { it.spec.isNotBlank() }
    /** Name and type are required; price and inventory may be empty but must be valid when typed. */
    val valid: Boolean get() = name.isNotBlank() && kind.isNotEmpty() && priceValid && inventoryValid && optionsValid

    fun toInput(): DraftInput {
        val multi = skus.size > 1
        return DraftInput(
            name = name.trim(),
            kind = ProductKind.valueOf(kind),
            description = description.trim(),
            currency = currency,
            price = priceValue,
            stock = skus.mapNotNull { it.inventory.trim().toIntOrNull() }.sum().takeIf { skus.any { s -> s.inventory.isNotBlank() } },
            approvalNumber = approvalNumber.trim(),
            priceNumber = priceNumber.trim(),
            priceApprovalDate = priceApprovalDate.trim(),
            imageKey = pictures.firstOrNull()?.key ?: skus.firstOrNull()?.imageKey,
            imageUrl = pictures.firstOrNull()?.url ?: skus.firstOrNull()?.imageUrl,
            imageKeys = pictures.map { it.key },
            imageUrls = pictures.map { it.url },
            variants = if (multi) skus.map {
                DraftVariantInput(it.spec.trim(), it.priceValue, it.inventory.trim().toIntOrNull(), it.imageKey, it.imageUrl)
            } else emptyList(),
        )
    }
}

/** Create draft (new) or Edit draft ([ARG_DRAFT], a product under review), saved to shops-service. */
@HiltViewModel
class DraftViewModel @Inject constructor(
    private val products: ProductRepository,
    private val files: FileRepository,
    private val saved: SavedStateHandle,
) : ViewModel() {
    /** The draft being edited, or null when creating a new one. */
    val draftId: Long? = saved.get<Long>(ARG_DRAFT)?.takeIf { it > 0 }

    private fun formOf(d: DraftInput): DraftForm {
        val skus = if (d.variants.isEmpty()) listOf(
            DraftSku(
                price = d.price?.let { String.format(java.util.Locale.US, "%.2f", it) }.orEmpty(),
                inventory = d.stock?.toString().orEmpty(),
                imageKey = d.imageKey, imageUrl = d.imageUrl,
            ),
        ) else d.variants.map {
            DraftSku(
                spec = it.spec,
                price = it.price?.let { p -> String.format(java.util.Locale.US, "%.2f", p) }.orEmpty(),
                inventory = it.stock?.toString().orEmpty(),
                imageKey = it.imageKey, imageUrl = it.imageUrl,
            )
        }
        return DraftForm(
            name = d.name,
            kind = d.kind.name,
            description = d.description,
            currency = d.currency,
            price = skus.firstOrNull()?.price.orEmpty(),
            inventory = skus.firstOrNull()?.inventory.orEmpty(),
            approvalNumber = d.approvalNumber,
            priceNumber = d.priceNumber,
            priceApprovalDate = d.priceApprovalDate,
            skus = skus,
            pictures = picsOf(d.imageUrls, d.imageUrl),
        )
    }

    /** The values as loaded (the draft from the list it was opened from, else from the server). */
    private var original: DraftForm = draftId?.let(products::draftInput)?.let(::formOf) ?: DraftForm()

    private val _ready = MutableStateFlow(draftId == null || products.draftInput(draftId) != null)

    /** False while an edited draft is still being fetched (the form shows once it has, so nothing is blanked). */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _form = MutableStateFlow(
        DraftForm(
            name = saved[K_NAME] ?: original.name,
            kind = saved[K_KIND] ?: original.kind,
            description = saved[K_DESC] ?: original.description,
            currency = saved.get<String>(K_CURRENCY)?.let(Currency::valueOf) ?: original.currency,
            price = saved[K_PRICE] ?: original.price,
            inventory = saved[K_INVENTORY] ?: original.inventory,
            approvalNumber = saved[K_APPROVAL] ?: original.approvalNumber,
            priceNumber = saved[K_PRICE_NO] ?: original.priceNumber,
            priceApprovalDate = saved[K_APPROVAL_DATE] ?: original.priceApprovalDate,
            skus = unpackSkus(saved.get<Array<String>>(K_SKUS)) ?: original.skus,
            pictures = unpackPics(saved.get<Array<String>>(K_PICS)) ?: original.pictures,
        )
    )
    val form: StateFlow<DraftForm> = _form.asStateFlow()

    private val _loadFailure = MutableStateFlow<ApiResult.Failure?>(null)

    /** Set when an edited draft could not be fetched. */
    val loadFailure: StateFlow<ApiResult.Failure?> = _loadFailure.asStateFlow()

    init {
        files.files.ensure()
        if (!_ready.value) fetch()
    }

    fun approvedImages(): List<ShopFileDto> = files.files.current.filter { it.kind == "IMAGE" && it.reviewStatus == "APPROVED" }

    fun updateSku(index: Int, block: DraftSku.() -> DraftSku) = update {
        copy(skus = skus.mapIndexed { i, s -> if (i == index) s.block() else s })
    }

    fun setSkuImage(index: Int, file: ShopFileDto) = updateSku(index) { copy(imageKey = file.key, imageUrl = file.url) }

    fun setPictures(files: List<ShopFileDto>) = update {
        copy(pictures = files.take(MAX_PRODUCT_IMAGES).map { ProductPic(it.key, it.url) })
    }

    fun removePicture(key: String) = update { copy(pictures = pictures.filter { it.key != key }) }

    fun addSku() = update { copy(skus = skus + DraftSku()) }

    fun removeSku(index: Int) = update { if (skus.size <= 1) this else copy(skus = skus.filterIndexed { i, _ -> i != index }) }

    /** Fetches the edited draft (e.g. after the app was restarted on this page); fields typed meanwhile are kept. */
    fun fetch() {
        val id = draftId ?: return
        _loadFailure.value = null
        viewModelScope.launch {
            when (val r = products.loadDraft(id)) {
                is ApiResult.Success -> {
                    val loaded = formOf(r.data)
                    val typed = _form.value
                    val blank = DraftForm()
                    original = loaded
                    _form.value = DraftForm(
                        name = if (typed.name != blank.name) typed.name else loaded.name,
                        kind = if (typed.kind != blank.kind) typed.kind else loaded.kind,
                        description = if (typed.description != blank.description) typed.description else loaded.description,
                        currency = if (saved.contains(K_CURRENCY)) typed.currency else loaded.currency,
                        price = if (typed.price != blank.price) typed.price else loaded.price,
                        inventory = if (typed.inventory != blank.inventory) typed.inventory else loaded.inventory,
                        approvalNumber = if (typed.approvalNumber != blank.approvalNumber) typed.approvalNumber else loaded.approvalNumber,
                        priceNumber = if (typed.priceNumber != blank.priceNumber) typed.priceNumber else loaded.priceNumber,
                        priceApprovalDate = if (typed.priceApprovalDate != blank.priceApprovalDate) typed.priceApprovalDate else loaded.priceApprovalDate,
                        skus = if (typed.skus != blank.skus) typed.skus else loaded.skus,
                        pictures = if (typed.pictures != blank.pictures) typed.pictures else loaded.pictures,
                    )
                    _ready.value = true
                }
                is ApiResult.Failure -> _loadFailure.value = r
            }
        }
    }

    val changed: Boolean get() = _form.value != original

    fun update(change: DraftForm.() -> DraftForm) {
        val f = _form.value.change()
        _form.value = f
        saved[K_NAME] = f.name
        saved[K_KIND] = f.kind
        saved[K_DESC] = f.description
        saved[K_CURRENCY] = f.currency.name
        saved[K_PRICE] = f.price
        saved[K_INVENTORY] = f.inventory
        saved[K_APPROVAL] = f.approvalNumber
        saved[K_PRICE_NO] = f.priceNumber
        saved[K_APPROVAL_DATE] = f.priceApprovalDate
        saved[K_SKUS] = f.skus.map { listOf(it.spec, it.price, it.inventory, it.imageKey.orEmpty(), it.imageUrl.orEmpty()).joinToString("\u001f") }.toTypedArray()
        saved[K_PICS] = f.pictures.map { "${it.key}\u001f${it.url}" }.toTypedArray()
    }

    private fun unpackSkus(rows: Array<String>?): List<DraftSku>? {
        if (rows.isNullOrEmpty()) return null
        return rows.map { row ->
            val p = row.split("\u001f")
            DraftSku(p.getOrElse(0) { "" }, p.getOrElse(1) { "" }, p.getOrElse(2) { "" }, p.getOrNull(3)?.ifEmpty { null }, p.getOrNull(4)?.ifEmpty { null })
        }
    }

    private fun unpackPics(rows: Array<String>?): List<ProductPic>? {
        if (rows == null) return null
        return rows.mapNotNull { row ->
            val p = row.split("\u001f")
            if (p.size < 2 || p[0].isEmpty()) null else ProductPic(p[0], p[1])
        }
    }

    private var saving = false

    /**
     * Saves the draft (new or edited) on the server. Returns false when the form is not valid or the draft has not
     * loaded yet; otherwise [done] gets null once saved, or the failure.
     */
    fun save(done: (ApiResult.Failure?) -> Unit): Boolean {
        val f = _form.value
        if (!f.valid || !_ready.value) return false
        if (saving) return true
        saving = true
        viewModelScope.launch {
            val id = draftId
            val r = if (id == null) products.createDraft(f.toInput()) else products.updateDraft(id, f.toInput())
            saving = false
            if (r !is ApiResult.Failure) original = f
            done(r as? ApiResult.Failure)
        }
        return true
    }

    companion object {
        const val ARG_DRAFT = "draft_id"
        private const val K_NAME = "name"
        private const val K_KIND = "kind"
        private const val K_DESC = "description"
        private const val K_CURRENCY = "currency"
        private const val K_PRICE = "price"
        private const val K_INVENTORY = "inventory"
        private const val K_APPROVAL = "approval"
        private const val K_PRICE_NO = "price_no"
        private const val K_APPROVAL_DATE = "approval_date"
        private const val K_SKUS = "skus"
        private const val K_PICS = "pics"
    }
}
