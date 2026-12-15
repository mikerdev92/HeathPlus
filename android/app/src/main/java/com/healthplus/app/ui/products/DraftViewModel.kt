package com.healthplus.app.ui.products

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.shop.ProductRepository
import com.healthplus.app.domain.Currency
import com.healthplus.app.domain.DraftInput
import com.healthplus.app.domain.ProductKind
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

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
) {
    val priceValue: Double? get() = price.trim().toDoubleOrNull()?.takeIf { it > 0.0 }
    val priceValid: Boolean get() = price.isBlank() || priceValue != null
    val inventoryValid: Boolean get() = inventory.isBlank() || inventory.trim().toIntOrNull() != null
    /** Name and type are required; price and inventory may be empty but must be valid when typed. */
    val valid: Boolean get() = name.isNotBlank() && kind.isNotEmpty() && priceValid && inventoryValid

    fun toInput() = DraftInput(
        name = name.trim(),
        kind = ProductKind.valueOf(kind),
        description = description.trim(),
        currency = currency,
        price = priceValue,
        stock = inventory.trim().toIntOrNull(),
        approvalNumber = approvalNumber.trim(),
    )
}

/** Create draft (new) or Edit draft ([ARG_DRAFT], a product under review), saved to shop-service. */
@HiltViewModel
class DraftViewModel @Inject constructor(
    private val products: ProductRepository,
    private val saved: SavedStateHandle,
) : ViewModel() {
    /** The draft being edited, or null when creating a new one. */
    val draftId: Long? = saved.get<Long>(ARG_DRAFT)?.takeIf { it > 0 }

    private fun formOf(d: DraftInput) =
        DraftForm(
            name = d.name,
            kind = d.kind.name,
            description = d.description,
            currency = d.currency,
            price = d.price?.let { String.format(java.util.Locale.US, "%.2f", it) }.orEmpty(),
            inventory = d.stock?.toString().orEmpty(),
            approvalNumber = d.approvalNumber,
        )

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
        )
    )
    val form: StateFlow<DraftForm> = _form.asStateFlow()

    private val _loadFailure = MutableStateFlow<ApiResult.Failure?>(null)

    /** Set when an edited draft could not be fetched. */
    val loadFailure: StateFlow<ApiResult.Failure?> = _loadFailure.asStateFlow()

    init { if (!_ready.value) fetch() }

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
    }
}
