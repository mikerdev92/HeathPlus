package com.healthplus.app.ui.delivery

import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.fragment.app.viewModels
import com.healthplus.app.R
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.data.delivery.DeliveryRepository
import com.healthplus.app.domain.DeliverySettings
import com.healthplus.app.domain.DeliveryOption
import com.healthplus.app.domain.RegionService
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.common.confirmPopup
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.chip
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.hideKeyboard
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.setError
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject
import com.healthplus.app.ui.kit.tone

@HiltViewModel
class RegionServiceViewModel @Inject constructor(private val saved: SavedStateHandle) : ViewModel() {
    val query: StateFlow<String> = saved.getStateFlow("query", "")
    fun setQuery(q: String) { saved["query"] = q }
}

/**
 * Delivery → Service of Region: a search box, then the delivery region settings (tap one to edit it). The blue +
 * at the bottom right opens Add delivery region. Places not in any setting use the fee and time from Method.
 */
@AndroidEntryPoint
class RegionServiceFragment : MainPageFragment() {
    @Inject lateinit var repo: DeliveryRepository
    private val vm: RegionServiceViewModel by viewModels()
    override val selectedItem get() = DrawerItem.DELIVERY

    private lateinit var list: LinearLayout

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(R.string.delivery_region)).view)
        list = ctx.vertical { padDp(16, 0, 16, 96) }
        frame.setBody(ctx.frame {
            setBackgroundColor(UiColors.White)
            addView(ctx.vertical {
                addView(syncStatusView(repo.regionSync.status) { repo.regionSync.refresh(); repo.settingsSync.refresh() })
                addView(searchBox(), lp().apply { setMargins(dp(16), dp(12), dp(16), dp(4)) })
                addView(ctx.vScroll(list), lp(MATCH, 0, 1f))
            }, flp(MATCH, MATCH))
            // Blue round + button, bottom right (adding a region is Shipping region settings).
            if (com.healthplus.app.data.store.AppMode.can("DELIVERY_REGION")) addView(ctx.frame {
                // Round blue, darker while pressed; a shadow from API 21.
                background = ctx.pressable(UiColors.Blue, 28)
                androidx.core.view.ViewCompat.setElevation(this, dp(6).toFloat())
                isClickable = true
                isFocusable = true
                contentDescription = getString(R.string.rs_add)
                setOnClickListener { nav.openRegionEdit(null) }
                addView(ctx.icon(R.drawable.ic_tb_plus, UiColors.OnColor, 28), flp(dp(28), dp(28), Gravity.CENTER))
            }, flp(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(20), dp(20)) })
        })
        repo.regionSync.ensure()
        repo.settingsSync.ensure()
        collect(combine(vm.query, repo.regionServices, repo.settings) { q, r, s -> Triple(q, r, s) }) { (q, r, s) -> renderList(q, r, s) }
    }

    private fun searchBox(): View {
        val ctx = requireContext()
        val field = ctx.plainField(getString(R.string.rs_search_hint), 15) { vm.setQuery(it) }.apply {
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            filters = arrayOf(InputFilter.LengthFilter(20))
            setText(vm.query.value)
            setOnEditorActionListener { v, action, _ -> if (action == EditorInfo.IME_ACTION_SEARCH) { v.hideKeyboard(); true } else false }
        }
        val clear = ctx.icon(R.drawable.ic_tb_x, UiColors.Grey, 18).apply {
            contentDescription = getString(R.string.order_filter_clear)
            setOnClickListener { field.setText("") }
        }
        collect(vm.query) { clear.visibility = if (it.isEmpty()) View.GONE else View.VISIBLE }
        return ctx.inputBox(field, 44) {
            gravity = Gravity.CENTER_VERTICAL
            addView(ctx.icon(R.drawable.ic_tb_search, UiColors.Grey, 20), 0, lp(dp(20), dp(20)).apply { rightMargin = dp(8) })
            addView(clear, lp(dp(18), dp(18)).apply { leftMargin = dp(6) })
        }
    }

    private fun renderList(query: String, all: List<RegionService>, settings: DeliverySettings) {
        val ctx = requireContext()
        val q = query.trim()
        // Matches the setting's name or any of its places.
        val shown = all.filter { s -> q.isEmpty() || s.name.contains(q, ignoreCase = true) || s.places.any { it.contains(q, ignoreCase = true) } }
        list.removeAllViews()
        list.addView(ctx.text(resources.getQuantityString(R.plurals.dm_regions_count, shown.size, shown.size), 13, UiColors.Grey) { padDp(0, 10, 0, 4) })
        if (shown.isEmpty()) {
            list.addView(ctx.text(getString(if (all.isEmpty()) R.string.rs_empty else R.string.rs_no_match), 14, UiColors.Grey) {
                gravity = Gravity.CENTER; padDp(0, 48)
            })
            return
        }
        shown.forEachIndexed { i, s ->
            if (i > 0) list.addView(ctx.divider(), lp(MATCH, 1))
            list.addView(row(s, settings))
        }
    }

    /**
     * Name (with "No delivery" when the shop does not deliver there), the places, then the normal and paid
     * delivery: fee, day and time.
     */
    private fun row(s: RegionService, settings: DeliverySettings): View {
        val ctx = requireContext()
        val sym = settings.currency.symbol
        fun option(@StringRes label: Int, o: DeliveryOption?): View = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            addView(ctx.text(getString(label), 13, UiColors.Grey), lp(dp(64), WRAP))
            if (o == null) {
                addView(ctx.text(getString(R.string.rs_no_paid), 13, UiColors.Grey))
            } else {
                addView(ctx.text(fee(o.fee, sym), 13, if (o.fee < 0.005) tone(0xFF2E9E5B.toInt()) else UiColors.Price, bold = true))
                addView(ctx.text("  " + getString(o.days.label()) + " · " + getString(R.string.re_by, o.by), 13, UiColors.Title, maxLines = 1), lp(0, WRAP, 1f))
            }
            layoutParams = lp().apply { topMargin = dp(4) }
        }
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(0, 12)
            background = selectable(ctx)
            setOnClickListener { nav.openRegionEdit(s.id) }
            addView(ctx.vertical {
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ctx.text(s.name, 16, UiColors.Title, bold = true, maxLines = 1), lp(0, WRAP, 1f).apply { weight = 0f; width = WRAP })
                    if (s.noDelivery) addView(ctx.chip(getString(R.string.rs_no_delivery), UiColors.Price, tone(0xFFFDECEC.toInt()), 11),
                        lp(WRAP, WRAP).apply { leftMargin = dp(8) })
                })
                addView(ctx.text(DeliveryRepository.REGIONS.filter { it in s.places }.joinToString(", "), 13, UiColors.Grey, maxLines = 2) {
                    padDp(0, 2, 0, 0)
                })
                if (!s.noDelivery) {
                    addView(option(R.string.rs_normal, s.normal))
                    addView(option(R.string.rs_paid, s.paid))
                }
            }, lp(0, WRAP, 1f))
            addView(ctx.icon(R.drawable.ic_tb_chevron_right, UiColors.Grey, 18), lp(dp(18), dp(18)).apply { leftMargin = dp(8) })
        }
    }

    private fun fee(v: Double, sym: String) = if (v < 0.005) getString(R.string.order_fee_free) else sym + DeliveryMethodViewModel.format(v)
}
