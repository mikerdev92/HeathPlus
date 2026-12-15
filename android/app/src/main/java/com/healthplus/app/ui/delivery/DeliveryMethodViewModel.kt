package com.healthplus.app.ui.delivery

import androidx.lifecycle.viewModelScope
import com.healthplus.app.core.ApiResult
import kotlinx.coroutines.launch
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.healthplus.app.data.delivery.DeliveryRepository
import com.healthplus.app.domain.DeliveryCurrency
import com.healthplus.app.domain.DeliveryOption
import com.healthplus.app.domain.DeliveryTime
import com.healthplus.app.domain.FreeShipping
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** The Delivery Method form; everything typed is kept in the saved state. */
@HiltViewModel
class DeliveryMethodViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: DeliveryRepository,
) : ViewModel() {
    private val stored get() = repo.settings.value

    private fun <T> state(key: String, initial: () -> T) = saved.get<T>(key) ?: initial().also { saved[key] = it }
    private fun money(v: Double?) = v?.let(::format).orEmpty()

    var currency = DeliveryCurrency.valueOf(state(K_CURRENCY) { stored.currency.name }); set(v) { field = v; saved[K_CURRENCY] = v.name }
    var regions: Set<String> = state(K_REGIONS) { ArrayList(stored.regions) }.toSet(); set(v) { field = v; saved[K_REGIONS] = ArrayList(v) }
    var fee: String = state(K_FEE) { stored.normal.fee.takeIf { it >= 0.005 }.let(::money) }; set(v) { field = v; saved[K_FEE] = v }
    var company: String = state(K_COMPANY) { money(stored.normal.companyFee) }; set(v) { field = v; saved[K_COMPANY] = v }
    var outFee: String = state(K_OUT) { money(stored.outFee) }; set(v) { field = v; saved[K_OUT] = v }
    var normalDays = DeliveryTime.valueOf(state(K_NDAYS) { stored.normal.days.name }); set(v) { field = v; saved[K_NDAYS] = v.name }
    var normalBy: String = state(K_NBY) { stored.normal.by }; set(v) { field = v; saved[K_NBY] = v }
    var usePaid: Boolean = state(K_USE_PAID) { stored.usePaid }; set(v) { field = v; saved[K_USE_PAID] = v }
    var paidFee: String = state(K_PFEE) { if (stored.usePaid) money(stored.paid.fee) else "" }; set(v) { field = v; saved[K_PFEE] = v }
    var paidCompany: String = state(K_PCOMP) { money(stored.paid.companyFee) }; set(v) { field = v; saved[K_PCOMP] = v }
    var paidDays = DeliveryTime.valueOf(state(K_PDAYS) { stored.paid.days.name }); set(v) { field = v; saved[K_PDAYS] = v.name }
    var paidBy: String = state(K_PBY) { stored.paid.by }; set(v) { field = v; saved[K_PBY] = v }
    var freeShipping = FreeShipping.valueOf(state(K_FREE) { stored.freeShipping.name }); set(v) { field = v; saved[K_FREE] = v.name }
    var freeFrom: String = state(K_FREE_FROM) { money(stored.freeFrom) }; set(v) { field = v; saved[K_FREE_FROM] = v }

    private var original: String = state(K_ORIGINAL) { snapshot() }
    private fun snapshot() = listOf(currency, regions.sorted(), fee, company, outFee, normalDays, normalBy, usePaid,
        paidFee, paidCompany, paidDays, paidBy, freeShipping, freeFrom).joinToString("|")

    fun changed() = snapshot() != original

    enum class Problem { REGIONS, FEE, COMPANY, OUT_FEE, PAID_FEE, PAID_COMPANY, FREE_FROM }

    private fun invalid(t: String) = parse(t)?.isNaN() == true
    private fun positive(t: String) = parse(t)?.let { !it.isNaN() && it >= 0.005 } == true

    /** Problems, top to bottom. Paid delivery is checked only when on; the amount only for conditional free shipping. */
    fun problems(): List<Problem> = buildList {
        if (regions.isEmpty()) add(Problem.REGIONS)
        if (invalid(fee)) add(Problem.FEE)
        if (invalid(company)) add(Problem.COMPANY)
        if (invalid(outFee)) add(Problem.OUT_FEE)
        if (usePaid) {
            if (!positive(paidFee)) add(Problem.PAID_FEE)
            if (invalid(paidCompany)) add(Problem.PAID_COMPANY)
        }
        if (freeShipping == FreeShipping.CONDITIONAL && !positive(freeFrom)) add(Problem.FREE_FROM)
    }

    /** Saves on the server; an empty delivery fee is saved as free (0). [done] gets the result and whether the fee was empty. */
    fun save(done: (ApiResult<*>, Boolean) -> Unit) {
        val emptyFee = fee.isBlank()
        val settings = stored.copy(
            currency = currency,
            regions = regions,
            normal = DeliveryOption(parse(fee) ?: 0.0, parse(company), normalDays, normalBy),
            outFee = parse(outFee),
            usePaid = usePaid,
            paid = DeliveryOption(parse(paidFee) ?: 0.0, parse(paidCompany), paidDays, paidBy),
            freeShipping = freeShipping,
            freeFrom = parse(freeFrom) ?: stored.freeFrom,
        )
        viewModelScope.launch {
            val r = repo.save(settings)
            if (r is ApiResult.Success) {
                if (emptyFee) fee = format(0.0)
                original = snapshot()
                saved[K_ORIGINAL] = original
            }
            done(r, emptyFee)
        }
    }

    fun discard() { saved.keys().toList().forEach { saved.remove<Any>(it) } }

    companion object {
        /** Empty → null; not a number, below 0, above the maximum or more than 2 decimals → NaN. */
        fun parse(text: String): Double? {
            val t = text.trim()
            if (t.isEmpty()) return null
            if (!Regex("^\\d{1,4}(\\.\\d{0,2})?$").matches(t)) return Double.NaN
            val v = t.toDouble()
            return if (v > DeliveryRepository.FEE_MAX) Double.NaN else v
        }

        fun format(v: Double): String = String.format(java.util.Locale.US, "%.2f", v)

        private const val K_CURRENCY = "currency"; private const val K_REGIONS = "regions"; private const val K_FEE = "fee"
        private const val K_COMPANY = "company_fee"; private const val K_OUT = "out_fee"; private const val K_NDAYS = "n_days"
        private const val K_NBY = "n_by"; private const val K_USE_PAID = "use_paid"; private const val K_PFEE = "p_fee"
        private const val K_PCOMP = "p_comp"; private const val K_PDAYS = "p_days"; private const val K_PBY = "p_by"
        private const val K_FREE = "free"; private const val K_FREE_FROM = "free_from"; private const val K_ORIGINAL = "original"
    }
}
