package com.healthplus.app.ui.products

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.healthplus.app.data.shop.ShopRepository
import com.healthplus.app.domain.Currency
import com.healthplus.app.domain.DraftInput
import com.healthplus.app.domain.ProductKind
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

/** Create draft (new) or Edit draft (a draft made on this page before, [ARG_DRAFT]). Example data. */
@HiltViewModel
class DraftViewModel @Inject constructor(
    private val shop: ShopRepository,
    private val saved: SavedStateHandle,
) : ViewModel() {
    /** The draft being edited, or null when creating a new one. */
    val draftId: Long? = saved.get<Long>(ARG_DRAFT)?.takeIf { it > 0 }

    private val original: DraftForm = draftId?.let(shop::draftInput)?.let { d ->
        DraftForm(
            name = d.name,
            kind = d.kind.name,
            description = d.description,
            currency = d.currency,
            price = d.price?.let { String.format(java.util.Locale.US, "%.2f", it) }.orEmpty(),
            inventory = d.stock?.toString().orEmpty(),
            approvalNumber = d.approvalNumber,
        )
    } ?: DraftForm()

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

    /** Save the draft (new or edited). Returns false when the form is not valid. */
    fun save(): Boolean {
        val f = _form.value
        if (!f.valid) return false
        val id = draftId
        if (id == null) shop.createDraft(f.toInput()) else shop.updateDraft(id, f.toInput())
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
