package com.healthplus.app.ui.stats

import android.text.InputType
import android.view.View
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.SyncStatus
import com.healthplus.app.data.remote.shop.ShippingCostOrderDto
import com.healthplus.app.data.remote.shop.ShippingCostsDto
import com.healthplus.app.data.stats.AnalysisRepository
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DeliveryMenuItem
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.StatsMenuItem
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject

/** The periods the Total shipping cost page offers. */
enum class CostPeriod(val label: Int) { THIS_MONTH(R.string.dc_this_month), LAST_MONTH(R.string.dc_last_month), LAST_3_MONTHS(R.string.dc_last_3_months) }

@HiltViewModel
class ShippingCostsViewModel @Inject constructor(private val saved: SavedStateHandle, private val repo: AnalysisRepository) : ViewModel() {
    val period = MutableStateFlow(saved[KEY_PERIOD] ?: CostPeriod.THIS_MONTH)
    private val _data = MutableStateFlow<ShippingCostsDto?>(null)
    val data: StateFlow<ShippingCostsDto?> = _data.asStateFlow()
    private val _sync = MutableStateFlow(SyncStatus(loading = true))
    val sync: StateFlow<SyncStatus> = _sync.asStateFlow()
    private var busy = false

    init { load() }

    fun load() {
        val p = period.value
        val (from, to) = range(p)
        _sync.value = _sync.value.copy(loading = true)
        viewModelScope.launch {
            val l = repo.shippingCosts(from, to, SHOWN)
            if (p != period.value) return@launch
            if (l.data != null) _data.value = l.data
            _sync.value = SyncStatus(false, if (l.fromCache) l.savedAt else null, l.failure, l.data != null)
        }
    }

    fun setPeriod(p: CostPeriod) {
        if (p == period.value) return
        period.value = p
        saved[KEY_PERIOD] = p
        _data.value = null
        load()
    }

    fun setCost(id: Long, cost: Double, done: (ApiResult<*>) -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            val r = repo.setShippingCost(id, cost)
            busy = false
            if (r is ApiResult.Success) load()
            done(r)
        }
    }

    companion object {
        /** Orders listed (the totals cover them all). */
        const val SHOWN = 100
        private const val KEY_PERIOD = "period"

        fun range(p: CostPeriod): Pair<String, String> {
            val f = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val today = Calendar.getInstance()
            val start = (today.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
            return when (p) {
                CostPeriod.THIS_MONTH -> f.format(start.time) to f.format(today.time)
                CostPeriod.LAST_MONTH -> {
                    val end = (start.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, -1) }
                    val s = (start.clone() as Calendar).apply { add(Calendar.MONTH, -1) }
                    f.format(s.time) to f.format(end.time)
                }
                CostPeriod.LAST_3_MONTHS -> f.format((start.clone() as Calendar).apply { add(Calendar.MONTH, -2) }.time) to f.format(today.time)
            }
        }
    }
}

/**
 * Delivery → Total shipping cost: what delivering cost the shop against the delivery fees customers paid. Each
 * delivered order's cost comes from the delivery company fee in the settings (the region's own first) until someone
 * enters the real cost.
 */
@AndroidEntryPoint
class ShippingCostsFragment : AnalysisPageFragment() {
    private val vm: ShippingCostsViewModel by viewModels()
    override val item: StatsMenuItem? get() = null
    override val title: String get() = getString(DeliveryMenuItem.COSTS.label)
    override val selectedItem get() = DrawerItem.DELIVERY
    override val sync get() = vm.sync
    override fun reload() = vm.load()

    override fun observe() {
        collect(vm.period) { p ->
            topBar.removeAllViews()
            topBar.addView(chipRow(CostPeriod.entries.map { getString(it.label) }, p.ordinal) { vm.setPeriod(CostPeriod.entries[it]) })
        }
        collect(vm.data) { render(it) }
    }

    private fun render(d: ShippingCostsDto?) {
        if (d == null) { submit("none", emptyList(), emptyList(), null); return }
        val head = mutableListOf<() -> View>({ totals(d) })
        if (d.methods.size > 1) head += { methods(d) }
        val rows = d.page.items.map { o -> { orderCard(o) } }
        if (d.page.total > d.page.items.size) head += { requireContext().text(getString(R.string.dc_shown, d.page.items.size, d.page.total), 12, UiColors.Grey) { padDp(16, 8, 16, 0) } }
        submit(d, head, rows, getString(R.string.dc_empty))
    }

    private fun totals(d: ShippingCostsDto): View {
        val ctx = requireContext()
        return ctx.vertical {
            addView(figures(
                Triple(getString(R.string.dc_charged), money(d.charged), UiColors.Title),
                Triple(getString(R.string.dc_cost), money(d.cost), UiColors.Price),
                Triple(getString(R.string.dc_balance), money(d.balance), if (d.balance >= 0) UiColors.Green else UiColors.Price),
            ))
            addView(ctx.text(getString(R.string.dc_summary, count(d.orders), money(d.averageCost)), 12, UiColors.Grey, maxLines = 2) { padDp(16, 6, 16, 0) })
            addView(ctx.text(getString(R.string.dc_note), 12, UiColors.Grey, maxLines = 4) { padDp(16, 4, 16, 0) })
        }
    }

    private fun methods(d: ShippingCostsDto): View = card {
        addView(requireContext().text(getString(R.string.dc_by_method), 14, UiColors.Title, bold = true) { padDp(0, 0, 0, 4) })
        d.methods.forEach { m -> addView(line(getString(R.string.dc_method_line, methodLabel(m.method), m.orders), "${money(m.charged)} / ${money(m.cost)}")) }
    }

    private fun orderCard(o: ShippingCostOrderDto): View = card(onTap = { editCost(o) }) {
        addView(titleRow(o.orderNo, methodLabel(o.deliveryMethod), UiColors.Blue, UiColors.SoftBlue))
        addView(line(getString(R.string.dc_delivered), time(o.arrivedAt)))
        o.region?.let { addView(line(getString(R.string.dc_region), it)) }
        o.deliverer?.let { addView(line(getString(R.string.dc_deliverer), it)) }
        addView(line(getString(R.string.dc_charged), money(o.charged)))
        addView(line(getString(if (o.estimated) R.string.dc_cost_estimated else R.string.dc_cost), money(o.cost), UiColors.Price, bold = true))
    }

    private fun editCost(o: ShippingCostOrderDto) {
        val cost = input(getString(R.string.dc_cost_hint), if (o.estimated) "" else String.format(Locale.US, "%.2f", o.cost),
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL, maxLength = 7)
        formModal(getString(R.string.dc_edit), o.orderNo, getString(R.string.save), fields = {
            addView(field(R.string.dc_cost, box(cost)))
        }) { showError ->
            val v = cost.text.toString().trim().toDoubleOrNull()
            if (v == null || v < 0 || v > 9999.99) { showError(getString(R.string.dc_cost_invalid)); return@formModal }
            vm.setCost(o.id, v) { r -> done(r, showError, R.string.dc_saved) }
        }
    }

    private fun methodLabel(m: String) = getString(when (m) {
        "SAME_DAY" -> R.string.dc_same_day
        "PICKUP" -> R.string.dc_pickup
        else -> R.string.dc_express
    })
}
