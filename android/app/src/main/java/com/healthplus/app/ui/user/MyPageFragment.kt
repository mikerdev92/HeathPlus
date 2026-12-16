package com.healthplus.app.ui.user

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.fragment.app.viewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.data.remote.UserDto
import com.healthplus.app.data.remote.shop.StoreMeDto
import com.healthplus.app.data.remote.shop.StoreProductDto
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.data.repository.UserRepository
import com.healthplus.app.data.store.StoreRepository
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.chip
import com.healthplus.app.ui.kit.circle
import com.healthplus.app.ui.kit.clickableArea
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.elevate
import com.healthplus.app.ui.kit.gradient
import com.healthplus.app.ui.kit.iconBadge
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.ui.store.BuyerTab
import com.healthplus.app.ui.store.UserDrawerItem
import com.healthplus.app.ui.store.UserTab
import com.healthplus.app.ui.store.productGrid
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.healthplus.app.ui.kit.tone

@HiltViewModel
class MyPageViewModel @Inject constructor(private val users: UserRepository, private val store: StoreRepository) : ViewModel() {
    val profile: StateFlow<UserDto?> = users.profile
    val me: StateFlow<StoreMeDto?> = store.me
    val popular = MutableStateFlow<List<StoreProductDto>>(emptyList())

    init { refresh() }

    fun refresh() {
        viewModelScope.launch { users.refresh() }
        viewModelScope.launch { store.refreshMe() }
        viewModelScope.launch { store.products(null, null, "SALES", 1, 4).data?.let { popular.value = it.items.take(4) } }
    }
}

/**
 * My page (bottom tab on the store side): the user with the **Normal user** role — a shopper who joins the store,
 * orders and buys, but cannot change other users or add / edit products. Profile card, favourites / cart / addresses,
 * My orders by state, the store's services, an ad banner and popular products. Every figure is the user's own.
 */
@AndroidEntryPoint
class MyPageFragment : MainPageFragment() {
    private val vm: MyPageViewModel by viewModels()
    override val selectedUserTab get() = UserTab.MY
    override val selectedUserItem get() = UserDrawerItem.MY
    private lateinit var profileBox: LinearLayout
    private lateinit var ordersBox: LinearLayout
    private lateinit var popularBox: LinearLayout

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(R.string.user_page)).view)
        profileBox = ctx.vertical()
        ordersBox = ctx.vertical()
        popularBox = ctx.vertical()
        val page = ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            padDp(12)
            addView(profileBox, lp())
            addView(ordersBox, lp().apply { topMargin = ctx.dp(12) })
            addView(servicesCard(), lp().apply { topMargin = ctx.dp(12) })
            addView(adBanner(), lp().apply { topMargin = ctx.dp(12) })
            addView(popularBox, lp().apply { topMargin = ctx.dp(16) })
        }
        val scroll = ctx.vScroll(page).apply { setBackgroundColor(UiColors.PageGrey) }
        frame.hideNavWhileScrolling(scroll)
        frame.setBody(scroll)
        collect(kotlinx.coroutines.flow.combine(vm.profile, vm.me) { p, m -> p to m }) { (p, m) ->
            renderProfile(p, m)
            renderOrders(m)
        }
        collect(vm.popular) { renderPopular(it) }
    }

    override fun onResume() {
        super.onResume()
        vm.refresh()
    }

    /** Blue card: avatar, name, CID · Net ID and the role (tap → My profile), then favourites, cart and addresses. */
    private fun renderProfile(p: UserDto?, m: StoreMeDto?) {
        val ctx = requireContext()
        val name = p?.displayName?.takeIf { it.isNotBlank() } ?: p?.netId
        profileBox.removeAllViews()
        profileBox.addView(ctx.vertical {
            background = ctx.roundedDp(UiColors.Blue, 10)
            addView(ctx.horizontal {
                padDp(16, 16, 8, 12)
                clickableArea { nav.openUserItem(UserDrawerItem.PROFILE) }
                addView(ctx.text((name?.firstOrNull() ?: '?').uppercase(), 22, UiColors.Blue, bold = true) {
                    gravity = Gravity.CENTER
                    background = circle(UiColors.White)
                }, lp(ctx.dp(52), ctx.dp(52)))
                addView(ctx.vertical {
                    addView(ctx.text(name ?: "-", 17, UiColors.OnColor, bold = true, maxLines = 1))
                    if (p != null) {
                        addView(ctx.text(listOfNotNull(p.cid, p.netId).joinToString(" · "), 12, 0xDDFFFFFF.toInt(), maxLines = 1),
                            lp(WRAP, WRAP).apply { topMargin = ctx.dp(2) })
                    }
                    addView(ctx.chip(getString(R.string.mp_role_normal), UiColors.Blue, UiColors.White, sizeSp = 11),
                        lp(WRAP, WRAP).apply { topMargin = ctx.dp(6) })
                }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(12) })
                addView(ctx.text(getString(R.string.mp_profile), 12, UiColors.OnColor, maxLines = 1))
                addView(ctx.icon(R.drawable.ic_tb_chevron_right, UiColors.OnColor, 18))
            })
            addView(View(ctx).apply { setBackgroundColor(0x33FFFFFF) }, lp(MATCH, maxOf(1, ctx.dp(1))).apply {
                leftMargin = ctx.dp(16); rightMargin = ctx.dp(16)
            })
            addView(ctx.horizontal {
                padDp(4, 10)
                listOf<Triple<Int, Long?, () -> Unit>>(
                    Triple(R.string.mp_favorites, m?.favoriteCount) { nav.openUserItem(UserDrawerItem.FAVORITES) },
                    Triple(R.string.mp_cart, m?.cartCount) { nav.openUserTab(UserTab.CART) },
                    Triple(R.string.mp_addresses, m?.addressCount) { nav.openUserItem(UserDrawerItem.ADDRESSES) },
                ).forEach { (label, value, open) ->
                    addView(ctx.vertical {
                        gravity = Gravity.CENTER_HORIZONTAL
                        padDp(2, 4)
                        clickableArea(open)
                        addView(ctx.text(value?.toString() ?: "-", 17, UiColors.OnColor, bold = true, maxLines = 1), lp(WRAP, WRAP))
                        addView(ctx.text(getString(label), 11, 0xDDFFFFFF.toInt(), maxLines = 1), lp(WRAP, WRAP))
                    }, lp(0, WRAP, 1f))
                }
            })
        })
    }

    /** My orders: the states that wait for something, with their counts, and View all. */
    private fun renderOrders(m: StoreMeDto?) {
        val ctx = requireContext()
        val counts = m?.orderCounts.orEmpty()
        ordersBox.removeAllViews()
        ordersBox.addView(card(R.string.mp_my_orders, onMore = { nav.openBuyerOrders(BuyerTab.ALL) }) {
            addView(ctx.horizontal {
                gravity = Gravity.TOP
                listOf(
                    Triple(R.drawable.ic_tb_wallet, BuyerTab.TO_PAY, R.string.mp_to_pay),
                    Triple(R.drawable.ic_tb_package, BuyerTab.TO_SHIP, R.string.mp_to_ship),
                    Triple(R.drawable.ic_tb_truck_delivery, BuyerTab.TO_RECEIVE, R.string.mp_to_receive),
                    Triple(R.drawable.ic_tb_star, BuyerTab.TO_REVIEW, R.string.mp_to_review),
                    Triple(R.drawable.ic_tb_circle_check, BuyerTab.COMPLETED, R.string.mp_done),
                ).forEach { (icon, tab, label) ->
                    val count = if (tab == BuyerTab.COMPLETED) 0 else (counts[tab.name] ?: 0L).toInt()
                    addView(tile(icon, label, count) { nav.openBuyerOrders(tab) }, lp(0, WRAP, 1f))
                }
            })
        })
    }

    /** The store's services in a 4-column grid. */
    private fun servicesCard(): View {
        val ctx = requireContext()
        val items = listOf<Triple<Int, Int, () -> Unit>>(
            Triple(R.drawable.ic_tb_shopping_cart, R.string.mp_cart) { nav.openUserTab(UserTab.CART) },
            Triple(R.drawable.ic_tb_heart, R.string.mp_favorites) { nav.openUserItem(UserDrawerItem.FAVORITES) },
            Triple(R.drawable.ic_tb_map_pin, R.string.mp_addresses) { nav.openUserItem(UserDrawerItem.ADDRESSES) },
            Triple(R.drawable.ic_tb_category, R.string.ut_categories) { nav.openUserTab(UserTab.CATEGORIES) },
            Triple(R.drawable.ic_tb_bell, R.string.menu_notices_user) { nav.openUserItem(UserDrawerItem.NOTICES) },
            Triple(R.drawable.ic_tb_x, R.string.bo_canceled) { nav.openBuyerOrders(BuyerTab.CANCELED) },
            Triple(R.drawable.ic_tb_user, R.string.mp_profile) { nav.openUserItem(UserDrawerItem.PROFILE) },
            Triple(R.drawable.ic_tb_settings, R.string.settings_title) { nav.openUserItem(UserDrawerItem.SETTINGS) },
        )
        return card(R.string.mp_my_services) {
            items.chunked(4).forEachIndexed { i, row ->
                addView(ctx.horizontal {
                    gravity = Gravity.TOP
                    row.forEach { (icon, label, open) -> addView(tile(icon, label, 0, onClick = open), lp(0, WRAP, 1f)) }
                    repeat(4 - row.size) { addView(View(ctx), lp(0, 1, 1f)) }
                }, lp().apply { if (i > 0) topMargin = ctx.dp(4) })
            }
        }
    }

    /** Ad banner: home health devices (opens the Devices category). */
    private fun adBanner(): View {
        val ctx = requireContext()
        return ctx.horizontal {
            background = ctx.gradient(intArrayOf(tone(0xFF6366F1.toInt()), tone(0xFF4338CA.toInt())), 18)
            elevate(3)
            padDp(18, 16, 14, 16)
            onClick { nav.openStoreProducts(ProductKind.DEVICE.name) }
            addView(ctx.vertical {
                addView(ctx.text(getString(R.string.mp_ad_title), 17, UiColors.OnColor, bold = true, maxLines = 1))
                addView(ctx.text(getString(R.string.mp_ad_text), 12, 0xE6FFFFFF.toInt(), maxLines = 3), lp().apply { topMargin = ctx.dp(2) })
                addView(ctx.text(getString(R.string.mp_ad_action), 12, tone(0xFF4338CA.toInt()), bold = true, maxLines = 1) {
                    padDp(12, 6)
                    background = ctx.pressable(UiColors.White, 20)
                    onClick { nav.openStoreProducts(ProductKind.DEVICE.name) }
                }, lp(WRAP, WRAP).apply { topMargin = ctx.dp(10) })
            }, lp(0, WRAP, 1f))
            addView(ctx.iconBadge(R.drawable.ic_tb_device_mobile, UiColors.OnColor, 0x33FFFFFF, 64, 34), lp(ctx.dp(64), ctx.dp(64)).apply { leftMargin = ctx.dp(10) })
        }
    }

    /** Popular products: the store's best sellers (hidden while there are none, e.g. offline with no cache). */
    private fun renderPopular(items: List<StoreProductDto>) {
        val ctx = requireContext()
        popularBox.removeAllViews()
        if (items.isEmpty()) return
        popularBox.addView(ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(4, 0, 0, 0)
            addView(ctx.text(getString(R.string.mp_popular), 16, UiColors.Title, bold = true, maxLines = 1), lp(0, WRAP, 1f))
            addView(ctx.horizontal {
                padDp(6, 4, 0, 4)
                clickableArea { nav.openStoreProducts(null) }
                addView(ctx.text(getString(R.string.mp_view_all), 12, UiColors.Grey, maxLines = 1))
                addView(ctx.icon(R.drawable.ic_tb_chevron_right, UiColors.Grey, 16))
            })
        }, lp().apply { bottomMargin = ctx.dp(10) })
        popularBox.addView(ctx.productGrid(items) { nav.openStoreProduct(it.id) }, lp())
    }

    /** White section card with a title and an optional "View all >" on the right. */
    private fun card(@StringRes title: Int, onMore: (() -> Unit)? = null, content: LinearLayout.() -> Unit): View {
        val ctx = requireContext()
        return ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 14)
            padDp(14, 12)
            addView(ctx.horizontal {
                addView(ctx.text(getString(title), 15, UiColors.Title, bold = true, maxLines = 1), lp(0, WRAP, 1f))
                if (onMore != null) addView(ctx.horizontal {
                    padDp(6, 4, 0, 4)
                    clickableArea(onMore)
                    addView(ctx.text(getString(R.string.mp_view_all), 12, UiColors.Grey, maxLines = 1))
                    addView(ctx.icon(R.drawable.ic_tb_chevron_right, UiColors.Grey, 16))
                })
            }, lp().apply { bottomMargin = ctx.dp(10) })
            content()
        }
    }

    /** Icon over a label (up to two lines); a red count badge on the icon when [count] > 0. */
    private fun tile(@DrawableRes icon: Int, @StringRes label: Int, count: Int, onClick: () -> Unit): View {
        val ctx = requireContext()
        return ctx.vertical {
            gravity = Gravity.CENTER_HORIZONTAL
            padDp(2, 6)
            background = ctx.pressable(UiColors.White, 6)
            onClick(onClick)
            addView(ctx.frame {
                addView(ctx.icon(icon, UiColors.Title, 26), flp(ctx.dp(26), ctx.dp(26), Gravity.CENTER))
                if (count > 0) addView(ctx.text(if (count > 99) "99+" else count.toString(), 9, UiColors.OnColor, bold = true, maxLines = 1) {
                    gravity = Gravity.CENTER
                    minWidth = ctx.dp(16)
                    padDp(4, 0)
                    background = ctx.roundedDp(UiColors.Price, 8)
                }, flp(WRAP, ctx.dp(16), Gravity.TOP or Gravity.END))
            }, lp(ctx.dp(40), ctx.dp(34)))
            addView(ctx.text(getString(label), 11, UiColors.Title, maxLines = 2) { gravity = Gravity.CENTER },
                lp(MATCH, WRAP).apply { topMargin = ctx.dp(4) })
        }
    }
}
