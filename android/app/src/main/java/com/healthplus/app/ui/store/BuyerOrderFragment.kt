package com.healthplus.app.ui.store

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.healthplus.app.ui.kit.ShimmerKind
import com.healthplus.app.ui.kit.shimmer
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.remote.shop.BuyerOrderDto
import com.healthplus.app.data.store.StoreRepository
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.circle
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.loadFailedBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.offlineStrip
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.roundedDp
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
class BuyerOrderViewModel @Inject constructor(val store: StoreRepository, handle: SavedStateHandle) : ViewModel() {
    private val id: Long = handle.get<Long>("id") ?: 0L
    val order = MutableStateFlow<Loaded<BuyerOrderDto>?>(null)

    init { load() }

    fun load() { viewModelScope.launch { order.value = store.order(id) } }

    fun set(o: BuyerOrderDto) { order.value = Loaded(o, false, System.currentTimeMillis(), null) }
}

/** One of the buyer's orders: state, address, products, amounts, details and history; the actions its state allows. */
@AndroidEntryPoint
class BuyerOrderFragment : MainPageFragment() {
    private val vm: BuyerOrderViewModel by viewModels()
    override val showBottomArea get() = false

    private lateinit var body: LinearLayout
    private lateinit var bar: LinearLayout
    private lateinit var actions: BuyerOrderActions

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        actions = BuyerOrderActions(ctx, vm.store, vm.viewModelScope, { track(it) }) { o -> if (o != null) vm.set(o) else vm.load() }
        frame.setHeader(whiteHeader(getString(R.string.bo_detail_title), onBack = { nav.back() }).view)
        body = ctx.vertical { setBackgroundColor(UiColors.PageGrey); padDp(12) }
        bar = ctx.horizontal { setBackgroundColor(UiColors.White); padDp(12, 8) }
        frame.setBody(ctx.vertical {
            addView(ctx.vScroll(body).apply { setBackgroundColor(UiColors.PageGrey) }, lp(MATCH, 0, 1f))
            addView(ctx.divider())
            addView(bar, lp(MATCH, WRAP))
        })
        collect(vm.order) { render(it) }
    }

    private fun render(l: Loaded<BuyerOrderDto>?) {
        val ctx = requireContext()
        body.removeAllViews()
        bar.removeAllViews()
        bar.visibility = View.GONE
        if (l == null) {
            body.addView(ctx.shimmer(ShimmerKind.ORDER, 3))
            return
        }
        val o = l.data
        if (o == null) {
            body.addView(ctx.loadFailedBox(getString(l.failure?.messageRes() ?: R.string.load_failed), vm::load), lp(MATCH, WRAP).apply { topMargin = ctx.dp(60) })
            return
        }
        if (l.fromCache) body.addView(ctx.offlineStrip(vm::load).apply { showOffline(l.savedAt) })

        // State
        body.addView(ctx.vertical {
            background = ctx.roundedDp(o.tabColor(), 8)
            padDp(16, 14)
            addView(ctx.text(getString(o.tabLabel()), 18, UiColors.OnColor, bold = true))
            addView(ctx.text(getString(stateHint(o)), 13, 0xE6FFFFFF.toInt()), lp().apply { topMargin = ctx.dp(4) })
        })

        // Address
        body.addView(ctx.card {
            addView(ctx.horizontal {
                gravity = Gravity.TOP
                addView(ctx.icon(R.drawable.ic_tb_map_pin, UiColors.Blue, 20))
                addView(ctx.vertical {
                    addView(ctx.text("${o.contactName}  ${o.contactPhone}", 14, UiColors.Title, bold = true, maxLines = 1))
                    addView(ctx.text(listOfNotNull(listOfNotNull(o.province, o.city, o.district).joinToString(" / ").ifEmpty { null }, o.address, o.building).joinToString(", "), 13, UiColors.Grey))
                }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(10) })
            })
        }, lp().apply { topMargin = ctx.dp(10) })

        // Products and amounts
        body.addView(ctx.card {
            addView(ctx.horizontal {
                addView(ctx.icon(R.drawable.ic_tb_building_store, UiColors.Title, 16))
                addView(ctx.text(o.shopName, 14, UiColors.Title, bold = true, maxLines = 1), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(6) })
            })
            o.items.forEach { item ->
                addView(ctx.horizontal {
                    addView(ctx.storeImage(item.kind, null, 20).apply { item.productId?.let { id -> onClick { nav.openStoreProduct(id) } } }, lp(ctx.dp(52), ctx.dp(52)))
                    addView(ctx.text(item.name, 13, UiColors.Title, maxLines = 2), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(10) })
                    addView(ctx.vertical {
                        gravity = Gravity.END
                        addView(ctx.text(money(item.unitPrice), 13, UiColors.Title, maxLines = 1), lp(WRAP, WRAP))
                        addView(ctx.text("×${item.quantity}", 12, UiColors.Grey), lp(WRAP, WRAP))
                    })
                }, lp().apply { topMargin = ctx.dp(10) })
            }
            addView(ctx.divider(verticalMarginDp = 10))
            addView(row(R.string.co_subtotal, money(o.salesPrice)))
            addView(row(R.string.co_delivery_fee, if (o.deliveryFee == 0.0) getString(R.string.co_free) else money(o.deliveryFee)))
            addView(ctx.horizontal {
                padDp(0, 4)
                addView(ctx.text(getString(if (o.paid) R.string.bo_paid_total else R.string.bo_to_pay_total), 14, UiColors.Title, bold = true), lp(0, WRAP, 1f))
                addView(ctx.text(money(o.total), 16, UiColors.Price, bold = true, maxLines = 1))
            })
        }, lp().apply { topMargin = ctx.dp(10) })

        // Details
        body.addView(ctx.card {
            addView(row(R.string.bo_number, o.number))
            addView(row(R.string.bo_created, shortTime(o.createdAt)))
            addView(row(R.string.co_payment, getString(paymentLabel(o.paymentMethod)) + if (o.paid) " · " + getString(R.string.bo_paid) else ""))
            addView(row(R.string.co_delivery, getString(deliveryLabel(o.deliveryMethod))))
            if (o.tab != "CANCELED" && o.arrivedAt == null) addView(row(R.string.bo_expected, shortTime(o.deliveryRequestAt)))
            o.arrivedAt?.let { addView(row(R.string.bo_received, shortTime(it))) }
            o.canceledAt?.let { addView(row(R.string.bo_canceled_at, shortTime(it))) }
            o.note?.let { addView(row(R.string.co_note, it)) }
        }, lp().apply { topMargin = ctx.dp(10) })

        // Return request: what was asked and what the shop decided.
        o.returnRequest?.let { r ->
            val (label, color, bg) = when (r.status) {
                "PENDING" -> Triple(R.string.rr_status_pending, UiColors.Amber, UiColors.SoftAmber)
                "APPROVED" -> Triple(R.string.rr_status_approved, UiColors.Teal, UiColors.SoftTeal)
                "REJECTED" -> Triple(R.string.rr_status_rejected, UiColors.Price, UiColors.SoftRed)
                else -> Triple(R.string.rr_status_withdrawn, UiColors.Grey, UiColors.PageGrey)
            }
            body.addView(ctx.card {
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ctx.text(getString(R.string.rr_title), 14, UiColors.Title, bold = true), lp(0, WRAP, 1f))
                    addView(ctx.text(getString(label), 12, color, bold = true, maxLines = 1) { padDp(10, 4); background = ctx.roundedDp(bg, 12) })
                })
                addView(row(R.string.rr_items, r.items))
                addView(row(R.string.rr_amount, money(r.amount)))
                addView(row(R.string.rr_reason, r.reason))
                addView(row(R.string.rr_asked, shortTime(r.createdAt)))
                r.shopNote?.let { addView(row(R.string.rr_shop_note, it)) }
                if (o.refundedAmount > 0) addView(row(R.string.rr_refunded, money(o.refundedAmount)))
            }, lp().apply { topMargin = ctx.dp(10) })
        }

        // History
        o.history?.takeIf { it.isNotEmpty() }?.let { history ->
            body.addView(ctx.card {
                addView(ctx.text(getString(R.string.bo_history), 14, UiColors.Title, bold = true))
                history.asReversed().forEachIndexed { i, e ->
                    addView(ctx.horizontal {
                        gravity = Gravity.TOP
                        addView(View(ctx).apply { background = circle(if (i == 0) UiColors.Blue else UiColors.Disabled) },
                            lp(ctx.dp(10), ctx.dp(10)).apply { topMargin = ctx.dp(5) })
                        addView(ctx.vertical {
                            addView(ctx.text(getString(eventLabel(e.type)), 13, if (i == 0) UiColors.Title else UiColors.Grey, bold = i == 0))
                            e.note?.takeIf { e.type != "DELIVERY_CHANGED" }?.let { addView(ctx.text(it, 12, UiColors.Grey)) }
                            addView(ctx.text(shortTime(e.at), 11, UiColors.Grey))
                        }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(10) })
                    }, lp().apply { topMargin = ctx.dp(10) })
                }
            }, lp().apply { topMargin = ctx.dp(10); bottomMargin = ctx.dp(16) })
        }

        val buttons = actions.buttons(o)
        if (buttons.childCount > 0) {
            bar.visibility = View.VISIBLE
            bar.addView(buttons, lp(MATCH, WRAP))
        }
    }

    private fun row(label: Int, value: String): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.TOP
            padDp(0, 4)
            addView(ctx.text(getString(label), 13, UiColors.Grey), lp(ctx.dp(110), WRAP))
            addView(ctx.text(value, 13, UiColors.Title) { gravity = Gravity.END }, lp(0, WRAP, 1f))
        }
    }

    private fun stateHint(o: BuyerOrderDto): Int = when (o.tab) {
        "TO_PAY" -> R.string.bo_hint_to_pay
        "TO_SHIP" -> if (o.acceptedAt != null) R.string.bo_hint_accepted else R.string.bo_hint_to_ship
        "TO_RECEIVE" -> R.string.bo_hint_to_receive
        "TO_REVIEW" -> R.string.bo_hint_to_review
        "COMPLETED" -> R.string.bo_hint_completed
        else -> R.string.bo_hint_canceled
    }

    private fun eventLabel(type: String): Int = when (type) {
        "CREATED" -> R.string.ev_created
        "PAID" -> R.string.ev_paid
        "ACCEPTED" -> R.string.ev_accepted
        "AWAITING_SERVICE" -> R.string.ev_shipping
        "ARRIVED" -> R.string.ev_arrived
        "CANCELED" -> R.string.ev_canceled
        "MESSAGE" -> R.string.ev_message
        "RETURN_REQUESTED" -> R.string.ev_return_requested
        "RETURN_REJECTED" -> R.string.ev_return_rejected
        "RETURN_WITHDRAWN" -> R.string.ev_return_withdrawn
        "RETURNED" -> R.string.ev_returned
        else -> R.string.ev_updated
    }
}
