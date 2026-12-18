package com.healthplus.app.ui.store

import com.healthplus.app.ui.kit.mobileInput
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import com.healthplus.app.ui.kit.ShimmerKind
import com.healthplus.app.ui.kit.shimmer
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.fragment.app.viewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.remote.shop.AddressBodyDto
import com.healthplus.app.data.remote.shop.AddressDto
import com.healthplus.app.data.store.StoreRepository
import com.healthplus.app.data.shop.ShootRegions
import com.healthplus.app.ui.common.confirmPopup
import com.healthplus.app.ui.common.locationLabel
import com.healthplus.app.ui.common.locationPicker
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.chip
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.loadFailedBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.offlineStrip
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.setError
import com.healthplus.app.ui.kit.showOffline
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.messageRes
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AddressesViewModel @Inject constructor(val store: StoreRepository) : ViewModel() {
    val loaded = MutableStateFlow<Loaded<List<AddressDto>>?>(null)

    init { load() }

    fun load() { viewModelScope.launch { loaded.value = store.addresses() } }

    fun save(id: Long?, body: AddressBodyDto, done: (ApiResult<AddressDto>) -> Unit) {
        viewModelScope.launch {
            val r = store.saveAddress(id, body)
            if (r is ApiResult.Success) loaded.value = store.addresses()
            done(r)
        }
    }

    fun delete(id: Long, done: (ApiResult<*>) -> Unit) {
        viewModelScope.launch {
            val r = store.deleteAddress(id)
            if (r is ApiResult.Success) loaded.value = store.addresses()
            done(r)
        }
    }
}

/**
 * Delivery addresses: name, mobile (11 digits starting with 199 or 197), address, building; one is the default.
 * Opened from checkout ([pick]) a tap chooses the address for the order and goes back.
 */
@AndroidEntryPoint
class AddressesFragment : MainPageFragment() {
    private val vm: AddressesViewModel by viewModels()
    private val pick get() = requireArguments().getBoolean("pick", false)
    override val selectedUserItem get() = if (pick) null else UserDrawerItem.ADDRESSES
    override val showBottomArea get() = !pick

    private lateinit var list: LinearLayout

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(if (pick) R.string.ad_pick_title else R.string.mp_addresses), onBack = if (pick) ({ nav.back() }) else null).view)
        list = ctx.vertical { padDp(12) }
        val offline = ctx.offlineStrip(vm::load)
        val add = ctx.text("+ " + getString(R.string.ad_add), 15, UiColors.OnColor, bold = true, maxLines = 1) {
            gravity = Gravity.CENTER
            background = ctx.pressable(UiColors.Blue, 20)
            onClick { edit(null) }
        }
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(ctx.vScroll(ctx.vertical {
                addView(offline, lp())
                addView(list, lp())
            }).apply { setBackgroundColor(UiColors.PageGrey) }, lp(MATCH, 0, 1f))
            addView(ctx.divider())
            addView(ctx.vertical { setBackgroundColor(UiColors.White); padDp(16, 8); addView(add, lp(MATCH, ctx.dp(42))) }, lp(MATCH, WRAP))
        })
        collect(vm.loaded) { l ->
            list.removeAllViews()
            if (l == null) {
                list.addView(ctx.shimmer(ShimmerKind.LIST, 4))
                return@collect
            }
            offline.showOffline(if (l.fromCache) l.savedAt else null)
            val items = l.data
            if (items == null) {
                list.addView(ctx.loadFailedBox(getString(l.failure?.messageRes() ?: R.string.load_failed), vm::load), lp(MATCH, WRAP).apply { topMargin = ctx.dp(60) })
                return@collect
            }
            if (items.isEmpty()) {
                list.addView(ctx.vertical {
                    gravity = Gravity.CENTER_HORIZONTAL
                    padDp(0, 60)
                    addView(ctx.icon(R.drawable.ic_tb_map_pin, UiColors.Disabled, 48))
                    addView(ctx.text(getString(R.string.ad_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER }, lp(WRAP, WRAP).apply { topMargin = ctx.dp(10) })
                })
            }
            val chosen = vm.store.checkoutAddressId.value
            items.forEachIndexed { i, a -> list.addView(card(a, pick && (a.id == chosen || (chosen == null && a.isDefault))), lp().apply { if (i > 0) topMargin = ctx.dp(10) }) }
        }
    }

    private fun card(a: AddressDto, chosen: Boolean): View {
        val ctx = requireContext()
        return ctx.vertical {
            background = ctx.pressable(UiColors.White, 8, if (chosen) UiColors.Blue else null, 2)
            padDp(14, 12)
            if (pick) onClick {
                vm.store.checkoutAddressId.value = a.id
                nav.back()
            }
            addView(ctx.horizontal {
                addView(ctx.text(a.name, 15, UiColors.Title, bold = true, maxLines = 1), lp(WRAP, WRAP))
                addView(ctx.text(a.phone, 14, UiColors.Grey, maxLines = 1), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(10) })
                if (a.isDefault) addView(ctx.chip(getString(R.string.ad_default), UiColors.Blue, UiColors.SoftBlue, sizeSp = 11))
            })
            addView(ctx.text(listOfNotNull(listOfNotNull(a.province, a.city, a.district).joinToString(" / ").ifEmpty { null }, a.address, a.building).joinToString(", "), 13, UiColors.Title), lp().apply { topMargin = ctx.dp(4) })
            addView(ctx.horizontal {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                if (!a.isDefault) addView(link(R.string.ad_set_default) {
                    vm.save(a.id, AddressBodyDto(a.name, a.phone, a.address, a.country, a.province, a.city, a.district, a.building, true)) { ctx.toastFailure(it) }
                })
                addView(link(R.string.edit) { edit(a) })
                addView(link(R.string.delete) {
                    track(ctx.confirmPopup(R.drawable.ic_tb_trash, getString(R.string.ad_delete_q), getString(R.string.delete), getString(R.string.cancel), onConfirm = {
                        vm.delete(a.id) { ctx.toastFailure(it) }
                    }))
                })
            }, lp().apply { topMargin = ctx.dp(8) })
        }
    }

    private fun link(label: Int, action: () -> Unit) = requireContext().text(getString(label), 13, UiColors.Blue, maxLines = 1) {
        padDp(10, 4)
        onClick(action)
    }

    /** Add ([a] null) or edit an address. */
    private fun edit(a: AddressDto?) {
        val ctx = requireContext()
        fun field(hint: Int, value: String?, type: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS, max: Int): EditText =
            ctx.plainField(getString(hint), inputType = type).apply {
                setText(value.orEmpty())
                filters = arrayOf(android.text.InputFilter.LengthFilter(max))
            }
        val name = field(R.string.ad_name, a?.name, max = 100)
        val phone = field(R.string.ad_phone, a?.phone, InputType.TYPE_CLASS_PHONE, 11).mobileInput()
        val address = field(R.string.ad_address, a?.address, max = 300)
        val building = field(R.string.ad_building, a?.building, max = 200)
        var location = ShootRegions.find(a?.province, a?.city, a?.district)
        val locationValue = ctx.text(if (location.size == 3) location.locationLabel(ctx) else getString(R.string.address_select), 14, if (location.size == 3) UiColors.Title else UiColors.Grey)
        val locationBox = ctx.inputBox(locationValue).apply {
            onClick {
                track(ctx.locationPicker(location) { picked ->
                    location = picked
                    locationValue.text = picked.locationLabel(ctx)
                    locationValue.setTextColor(UiColors.Title)
                })
            }
        }
        val boxes = listOf(name, phone, address, building).map { ctx.inputBox(it) }
        val default = AppCompatCheckBox(ctx).apply { isChecked = a?.isDefault ?: false; text = getString(R.string.ad_make_default); typeface = com.healthplus.app.ui.kit.AppFonts.of(ctx, false) }
        val error = ctx.text("", 12, UiColors.Price).apply { visibility = View.GONE }
        val form = ctx.vertical {
            addView(ctx.text(getString(R.string.ad_name), 13, UiColors.Title, bold = true))
            addView(boxes[0], lp().apply { topMargin = ctx.dp(4) })
            addView(ctx.text(getString(R.string.ad_phone), 13, UiColors.Title, bold = true), lp().apply { topMargin = ctx.dp(10) })
            addView(boxes[1], lp().apply { topMargin = ctx.dp(4) })
            addView(ctx.text(getString(R.string.address_select), 13, UiColors.Title, bold = true), lp().apply { topMargin = ctx.dp(10) })
            addView(locationBox, lp().apply { topMargin = ctx.dp(4) })
            addView(ctx.text(getString(R.string.ad_address), 13, UiColors.Title, bold = true), lp().apply { topMargin = ctx.dp(10) })
            addView(boxes[2], lp().apply { topMargin = ctx.dp(4) })
            addView(ctx.text(getString(R.string.ad_building), 13, UiColors.Title, bold = true), lp().apply { topMargin = ctx.dp(10) })
            addView(boxes[3], lp().apply { topMargin = ctx.dp(4) })
            addView(default, lp().apply { topMargin = ctx.dp(8) })
            addView(error)
        }
        track(ctx.formDialog(getString(if (a == null) R.string.ad_add else R.string.ad_edit), form, getString(R.string.save)) { dialog ->
            val n = name.text.toString().trim()
            val p = phone.text.toString().trim()
            val ad = address.text.toString().trim()
            val locBad = location.size != 3
            val problems = listOf(n.isEmpty(), !com.healthplus.app.domain.Validation.MOBILE.matches(p), ad.isEmpty(), false)
            problems.forEachIndexed { i, bad -> boxes[i].setError(bad) }
            locationBox.setError(locBad)
            if (problems.any { it } || locBad) {
                error.text = getString(if (locBad) R.string.addr_required else if (problems[1] && !problems[0] && !problems[2]) R.string.ad_phone_invalid else R.string.ad_required)
                error.visibility = View.VISIBLE
                return@formDialog
            }
            vm.save(a?.id, AddressBodyDto(n, p, ad, country = "China", province = location[0].en, city = location[1].en, district = location[2].en, building = building.text.toString().trim().ifEmpty { null }, isDefault = default.isChecked)) { r ->
                if (r is ApiResult.Success) {
                    dialog.dismiss()
                    // Added from checkout: use it for the order.
                    if (pick && a == null) vm.store.checkoutAddressId.value = r.data.id
                    ctx.toast(R.string.ad_saved)
                } else {
                    ctx.toastFailure(r)
                }
            }
        })
    }
}
