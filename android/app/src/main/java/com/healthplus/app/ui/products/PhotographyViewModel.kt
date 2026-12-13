package com.healthplus.app.ui.products

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.data.shop.ShopRepository
import com.healthplus.app.domain.PhotoRequest
import com.healthplus.app.domain.PhotoStatus
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.Region
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * The "Request for a Shoot" form as typed. [kind] is a [ProductKind] name or ""; [address] is the chosen
 * province, city and district (complete when it has all three).
 */
data class ShootForm(
    val productCount: String = "",
    val kind: String = "",
    val quantity: String = "",
    val address: List<Region> = emptyList(),
    val building: String = "",
    val way: String = "",
    val description: String = "",
) {
    val productCountValue: Int? get() = productCount.trim().toIntOrNull()?.takeIf { it >= 1 }
    val quantityValue: Int? get() = quantity.trim().toIntOrNull()?.takeIf { it >= 1 }
    /** Product count, type, quantity and a full address are required. */
    val valid: Boolean get() = productCountValue != null && kind.isNotEmpty() && quantityValue != null && address.size == 3
}

/** Photography requests: the status tab, the list and the "Request for a Shoot" form (example data for now). */
@HiltViewModel
class PhotographyViewModel @Inject constructor(
    private val shop: ShopRepository,
    private val saved: SavedStateHandle,
) : ViewModel() {
    /** Status tab: "" = All, else the [PhotoStatus] name. */
    val status: StateFlow<String> = saved.getStateFlow(KEY_STATUS, "")
    private val reload = MutableStateFlow(0)

    val requests: StateFlow<Pair<List<PhotoRequest>, Map<PhotoStatus?, Int>>> = combine(status, reload) { st, _ ->
        shop.photoRequests(st.takeIf { it.isNotEmpty() }?.let(PhotoStatus::valueOf))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList<PhotoRequest>() to emptyMap())

    /** Whether the Request for a Shoot modal is open (reopened after rotation, with the values kept here). */
    var shootOpen: Boolean
        get() = saved[KEY_SHOOT_OPEN] ?: false
        set(value) { saved[KEY_SHOOT_OPEN] = value }

    /** The request being edited in the modal, or null for a new one. */
    var editingId: Long?
        get() = saved.get<Long>(KEY_EDITING)?.takeIf { it > 0 }
        private set(value) { saved[KEY_EDITING] = value ?: -1L }

    private var shootOriginal = ShootForm()
    private val _shoot = MutableStateFlow(ShootForm())
    val shoot: StateFlow<ShootForm> = _shoot.asStateFlow()
    val shootChanged: Boolean get() = _shoot.value != shootOriginal

    /** Start a new request ([r] null) or edit [r] with its current values. */
    fun startShoot(r: PhotoRequest?) {
        editingId = r?.id
        shootOriginal = r?.let { req ->
            ShootForm(
                productCount = req.productCount.toString(),
                kind = req.kind.name,
                quantity = req.quantity.toString(),
                address = regionPath(req.address),
                building = req.building,
                way = req.way,
                description = req.note,
            )
        } ?: ShootForm()
        _shoot.value = shootOriginal
    }

    /** "Guangdong / Shenzhen / Nanshan" back to its province, city and district (empty when not found). */
    private fun regionPath(address: String): List<Region> {
        val names = address.split(" / ")
        if (names.size != 3) return emptyList()
        val p = shop.regions().firstOrNull { it.en == names[0] } ?: return emptyList()
        val c = p.children.firstOrNull { it.en == names[1] } ?: return emptyList()
        val d = c.children.firstOrNull { it.en == names[2] } ?: return emptyList()
        return listOf(p, c, d)
    }

    fun regions(): List<Region> = shop.regions()

    fun setStatus(s: PhotoStatus?) {
        saved[KEY_STATUS] = s?.name ?: ""
    }

    fun updateShoot(change: ShootForm.() -> ShootForm) {
        _shoot.value = _shoot.value.change()
    }

    fun clearShoot() {
        editingId = null
        shootOriginal = ShootForm()
        _shoot.value = ShootForm()
    }

    /**
     * Send a new shoot request (it shows under Submitted) or save the edited one, then clear the form.
     * False when the form is not valid.
     */
    fun submitShoot(): Boolean {
        val f = _shoot.value
        if (!f.valid) return false
        val kind = ProductKind.valueOf(f.kind)
        val count = f.productCountValue ?: return false
        val quantity = f.quantityValue ?: return false
        val address = f.address.joinToString(" / ") { it.en }
        val id = editingId
        if (id == null) {
            shop.createPhotoRequest(kind, count, quantity, address, f.building.trim(), f.way.trim(), f.description.trim())
        } else {
            shop.updatePhotoRequest(id, kind, count, quantity, address, f.building.trim(), f.way.trim(), f.description.trim())
        }
        clearShoot()
        reload.value++
        return true
    }

    fun cancel(id: Long) {
        shop.cancelPhotoRequest(id)
        reload.value++
    }

    private companion object {
        const val KEY_STATUS = "status"
        const val KEY_SHOOT_OPEN = "shoot_open"
        const val KEY_EDITING = "editing_id"
    }
}

@StringRes
internal fun PhotoStatus?.label(): Int = when (this) {
    null -> R.string.status_all
    PhotoStatus.SUBMITTED -> R.string.photo_submitted
    PhotoStatus.ACCEPTED -> R.string.photo_accepted
    PhotoStatus.PROGRESSING -> R.string.photo_progressing
}
