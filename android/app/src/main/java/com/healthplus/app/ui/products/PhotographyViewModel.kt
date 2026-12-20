package com.healthplus.app.ui.products

import kotlinx.coroutines.launch
import com.healthplus.app.core.ApiResult
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.data.shop.ShootRegions
import com.healthplus.app.data.shop.ShopRepository
import com.healthplus.app.domain.PhotoRequest
import com.healthplus.app.domain.PhotoStatus
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.Region
import com.healthplus.app.domain.Validation
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * The "Request for a Shoot" form as typed. [kind] is a [ProductKind] name or ""; [address] is
 * [province, city, district] (complete when it has all three).
 */
data class ShootForm(
    val productCount: String = "",
    val kind: String = "",
    val contact: String = "",
    val address: List<Region> = emptyList(),
    val building: String = "",
    val way: String = "",
    val description: String = "",
) {
    val productCountValue: Int? get() = productCount.trim().toIntOrNull()?.takeIf { it >= 1 }
    val contactValid: Boolean get() = Validation.MOBILE.matches(contact.trim())
    /** Product count, type, contact phone and a full address are required. */
    val valid: Boolean get() = productCountValue != null && kind.isNotEmpty() && contactValid && address.size == 3
}

/** Photography requests from shops-service: the status tab, the list and the "Request for a Shoot" form. */
@HiltViewModel
class PhotographyViewModel @Inject constructor(
    private val shop: ShopRepository,
    private val saved: SavedStateHandle,
) : ViewModel() {
    /** Status tab: "" = All, else the [PhotoStatus] name. */
    val status: StateFlow<String> = saved.getStateFlow(KEY_STATUS, "")
    val sync = shop.photoSync.status

    init { shop.photoSync.ensure() }

    fun retry() { shop.photoSync.refresh() }

    val requests: StateFlow<Pair<List<PhotoRequest>, Map<PhotoStatus?, Int>>> = combine(status, shop.photoSync.version) { st, _ ->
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
                contact = req.contact,
                address = regionPath(req.address),
                building = req.building,
                way = req.way,
                description = req.note,
            )
        } ?: ShootForm()
        _shoot.value = shootOriginal
    }

    /** "Guangdong / Shenzhen / Nanshan" (or a leading China) back to [province, city, district]. */
    private fun regionPath(address: String): List<Region> {
        val names = address.split(" / ").map { it.trim() }.filter { it.isNotEmpty() }
        val rest = if (names.firstOrNull() == ShootRegions.CHINA.en) names.drop(1) else names
        if (rest.size < 3) return emptyList()
        return ShootRegions.find(rest[0], rest[1], rest[2]).takeIf { it.size == 3 }.orEmpty()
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
     * Sends a new shoot request (it shows under Submitted) or saves the edited one; the form clears once the server
     * accepts it. False (nothing sent) when the form is not valid.
     */
    fun submitShoot(done: (ApiResult<*>) -> Unit): Boolean {
        val f = _shoot.value
        if (!f.valid) return false
        val kind = ProductKind.valueOf(f.kind)
        val count = f.productCountValue ?: return false
        val contact = f.contact.trim()
        val address = f.address.joinToString(" / ") { it.en }
        val id = editingId
        viewModelScope.launch {
            val r = if (id == null) shop.createPhotoRequest(kind, count, address, f.building.trim(), f.way.trim(), f.description.trim(), contact)
            else shop.updatePhotoRequest(id, kind, count, address, f.building.trim(), f.way.trim(), f.description.trim(), contact)
            if (r is ApiResult.Success) clearShoot()
            done(r)
        }
        return true
    }

    fun cancel(id: Long, done: (ApiResult<*>) -> Unit) {
        viewModelScope.launch { done(shop.cancelPhotoRequest(id)) }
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
