package com.healthplus.app.ui.delivery

import androidx.lifecycle.viewModelScope
import com.healthplus.app.core.ApiResult
import kotlinx.coroutines.launch
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.healthplus.app.data.delivery.DeliveryRepository
import com.healthplus.app.domain.DeliveryOption
import com.healthplus.app.domain.DeliveryTime
import com.healthplus.app.domain.RegionService
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** Add / edit delivery region form. Everything typed lives in the saved state. */
@HiltViewModel
class RegionEditViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: DeliveryRepository,
) : ViewModel() {
    val id: Long = saved.get<Long>(RegionEditFragment.ARG_ID) ?: 0L
    val existing: RegionService? = repo.regionService(id)
    val isNew get() = id == 0L
    val currency get() = repo.settings.value.currency

    private fun <T> state(key: String, initial: () -> T) = saved.get<T>(key) ?: initial().also { saved[key] = it }
    private fun money(v: Double?) = v?.let(DeliveryMethodViewModel::format).orEmpty()

    var name: String = state(K_NAME) { existing?.name.orEmpty() }; set(v) { field = v; saved[K_NAME] = v }
    var places: Set<String> = state(K_PLACES) { ArrayList(existing?.places.orEmpty()) }.toSet()
        set(v) { field = v; saved[K_PLACES] = ArrayList(v) }
    var normalFee: String = state(K_NFEE) { existing?.normal?.fee?.takeIf { it >= 0.005 }.let(::money) }; set(v) { field = v; saved[K_NFEE] = v }
    var normalCompany: String = state(K_NCOMP) { money(existing?.normal?.companyFee) }; set(v) { field = v; saved[K_NCOMP] = v }
    var normalDays: DeliveryTime = DeliveryTime.valueOf(state(K_NDAYS) { (existing?.normal?.days ?: repo.settings.value.normal.days).name })
        set(v) { field = v; saved[K_NDAYS] = v.name }
    var normalBy: String = state(K_NBY) { existing?.normal?.by ?: "18:00" }; set(v) { field = v; saved[K_NBY] = v }
    var paidFee: String = state(K_PFEE) { money(existing?.paid?.fee) }; set(v) { field = v; saved[K_PFEE] = v }
    var paidCompany: String = state(K_PCOMP) { money(existing?.paid?.companyFee) }; set(v) { field = v; saved[K_PCOMP] = v }
    var paidDays: DeliveryTime = DeliveryTime.valueOf(state(K_PDAYS) { (existing?.paid?.days ?: DeliveryTime.SAME_DAY).name })
        set(v) { field = v; saved[K_PDAYS] = v.name }
    var paidBy: String = state(K_PBY) { existing?.paid?.by ?: "21:00" }; set(v) { field = v; saved[K_PBY] = v }
    var noDelivery: Boolean = state(K_NO) { existing?.noDelivery ?: false }; set(v) { field = v; saved[K_NO] = v }

    private val original: String = state(K_ORIGINAL) { snapshot() }
    private fun snapshot() = listOf(name.trim(), places.sorted(), normalFee, normalCompany, normalDays, normalBy,
        paidFee, paidCompany, paidDays, paidBy, noDelivery).joinToString("|")

    fun changed() = snapshot() != original

    /** Places that another setting already covers: place → that setting's name. */
    fun takenElsewhere(): Map<String, String> =
        repo.regionServices.value.filter { it.id != id }.flatMap { s -> s.places.map { it to s.name } }.toMap()

    fun nameTaken() = repo.regionServices.value.any { it.id != id && it.name.equals(name.trim(), ignoreCase = true) }

    private fun invalid(t: String) = DeliveryMethodViewModel.parse(t)?.isNaN() == true

    enum class Problem { NAME, NAME_TAKEN, PLACES, NORMAL_FEE, NORMAL_COMPANY, PAID_FEE, PAID_FEE_MISSING, PAID_COMPANY }

    /** Problems, top to bottom. Fees are not checked when the shop does not deliver here. */
    fun problems(): List<Problem> = buildList {
        if (name.isBlank()) add(Problem.NAME) else if (nameTaken()) add(Problem.NAME_TAKEN)
        if (places.isEmpty()) add(Problem.PLACES)
        if (noDelivery) return@buildList
        if (invalid(normalFee)) add(Problem.NORMAL_FEE)
        if (invalid(normalCompany)) add(Problem.NORMAL_COMPANY)
        val paid = DeliveryMethodViewModel.parse(paidFee)
        when {
            paid?.isNaN() == true || (paid != null && paid < 0.005) -> add(Problem.PAID_FEE)
            paid == null && paidCompany.isNotBlank() -> add(Problem.PAID_FEE_MISSING)
        }
        if (invalid(paidCompany)) add(Problem.PAID_COMPANY)
    }

    /** Saves: an empty normal fee is free; an empty paid fee means no paid delivery. */
    fun save(done: (ApiResult<*>) -> Unit) {
        val p = DeliveryMethodViewModel::parse
        val region = RegionService(
            id = id, name = name.trim(), places = places,
            normal = DeliveryOption(p(normalFee) ?: 0.0, p(normalCompany), normalDays, normalBy),
            paid = p(paidFee)?.let { DeliveryOption(it, p(paidCompany), paidDays, paidBy) },
            noDelivery = noDelivery,
        )
        viewModelScope.launch { done(repo.saveRegion(region)) }
    }

    fun delete(done: (ApiResult<*>) -> Unit) {
        viewModelScope.launch { done(repo.deleteRegion(id)) }
    }

    private companion object {
        const val K_NAME = "name"; const val K_PLACES = "places"; const val K_NFEE = "n_fee"; const val K_NCOMP = "n_comp"
        const val K_NDAYS = "n_days"; const val K_NBY = "n_by"; const val K_PFEE = "p_fee"; const val K_PCOMP = "p_comp"
        const val K_PDAYS = "p_days"; const val K_PBY = "p_by"; const val K_NO = "no_delivery"; const val K_ORIGINAL = "original"
    }
}
