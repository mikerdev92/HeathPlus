package com.healthplus.app.ui.orders.processing

import android.content.Intent
import android.os.Bundle
import android.print.PrintJob
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.webkit.WebView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.core.content.FileProvider
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.order.OrderProcessingRepository
import com.healthplus.app.data.remote.SyncStatus
import com.healthplus.app.data.remote.shop.OrderDto
import com.healthplus.app.data.remote.shop.ProcessingSummaryDto
import com.healthplus.app.data.remote.shop.RefundDto
import com.healthplus.app.data.remote.shop.ReturnBody
import com.healthplus.app.data.remote.shop.ReturnLineBody
import com.healthplus.app.data.remote.shop.ShipmentGroupDto
import com.healthplus.app.data.store.RoleAccess
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.ShimmerKind
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.shimmerRows
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.softButton
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.messageRes
import com.healthplus.app.ui.warehouse.OpsPageFragment
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject

/** Order processing tabs, each shown only to roles that may use it (RoleAccess). */
enum class ProcessingTab(@StringRes val label: Int) {
    PRINT(R.string.op_tab_print),
    PACK(R.string.op_tab_pack),
    SHIP(R.string.op_tab_ship),
    RETURNS(R.string.op_tab_returns),
    DOWNLOAD(R.string.op_tab_download),
}

/**
 * Sidebar → Order processing.
 * - **Print**: accepted and on-the-way orders not printed yet (or printed); tick orders, **Print** opens the phone's
 *   print dialog (one page per order: delivery note with a packing list) and marks them printed once sent. The mark
 *   can be set or cleared by hand (Change document print status).
 * - **Packing**: accepted orders to pack; the pick list ticks each product, then **Mark packed**. With "Packing
 *   required" on (Management information) an order goes out for delivery only once packed.
 * - **Ship together**: open orders to the same phone and address; chosen ones become one shipment, which goes out and
 *   arrives together.
 * - **Returns**: delivered orders; take products back with a refund (goods go back into stock, or to Warehouse →
 *   Returns when the shop manages returns). The returns made are listed below.
 * - **Download**: orders created in a date range as a CSV file (save or share).
 * Lists are saved for offline viewing; changes need the network.
 */
@AndroidEntryPoint
class OrderProcessingFragment : OpsPageFragment() {
    private val vm: OrderProcessingViewModel by viewModels()
    override val selectedItem get() = DrawerItem.ORDER_PROCESSING
    private lateinit var topBar: LinearLayout
    private lateinit var lazy: LazyList
    private lateinit var bottomBar: LinearLayout
    private var lastKey: Any? = null

    // Printing: the WebView must live until the job is spooled; the job is checked when the print dialog closes.
    private var printWeb: WebView? = null
    private var printJob: PrintJob? = null
    private var printIds: List<Long> = emptyList()

    /** CSV waiting for the "Save as" picker. */
    private var pendingCsv: ByteArray? = null
    private val saveCsv = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val bytes = pendingCsv
        pendingCsv = null
        if (uri == null || bytes == null || context == null) return@registerForActivityResult
        val ok = runCatching { requireContext().contentResolver.openOutputStream(uri)?.use { it.write(bytes) } != null }.getOrDefault(false)
        Toast.makeText(requireContext(), if (ok) R.string.op_dl_saved else R.string.op_dl_failed, Toast.LENGTH_SHORT).show()
    }

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        lastKey = null
        frame.setHeader(whiteHeader(getString(R.string.menu_order_processing)).view)
        topBar = ctx.vertical()
        lazy = LazyList(ctx, dividers = false)
        lazy.view.clipToPadding = false
        lazy.view.setPadding(0, 0, 0, ctx.dp(24))
        bottomBar = ctx.horizontal {
            setBackgroundColor(UiColors.White)
            padDp(12, 8)
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(syncStatusView(vm.sync) { vm.retry() })
            addView(topBar, lp(MATCH, WRAP))
            addView(lazy.view, lp(MATCH, 0, 1f))
            addView(ctx.divider())
            addView(bottomBar, lp(MATCH, WRAP))
        })
        frame.hideNavWhileScrolling(lazy.view)
        collect(vm.state) { render(it) }
    }

    override fun onResume() {
        super.onResume()
        checkPrintJob()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        printWeb?.destroy()
        printWeb = null
    }

    private fun render(s: OrderProcessingViewModel.State) {
        val ctx = requireContext()
        val tabs = vm.tabs
        if (tabs.isEmpty()) return
        val topKey = listOf(s.tab, s.sub, s.summary, s.from, s.to, s.exportStatus)
        if (topKey != topBar.tag) {
            topBar.tag = topKey
            topBar.removeAllViews()
            topBar.addView(tabsBar(tabs.map { t ->
                val n = when (t) {
                    ProcessingTab.PRINT -> s.summary.toPrint
                    ProcessingTab.PACK -> s.summary.toPack
                    ProcessingTab.SHIP -> s.summary.toShipTogether
                    ProcessingTab.RETURNS -> s.summary.returnRequests
                    else -> 0
                }
                getString(t.label) + if (n > 0) " ($n)" else ""
            }, tabs.indexOf(s.tab)) { vm.setTab(tabs[it]) })
            topBar.addView(ctx.divider())
            when (s.tab) {
                ProcessingTab.PRINT -> topBar.addView(chipRow(listOf(getString(R.string.op_not_printed), getString(R.string.op_printed)), s.sub) { vm.setSub(it) })
                ProcessingTab.PACK -> {
                    topBar.addView(chipRow(listOf(getString(R.string.op_to_pack), getString(R.string.op_packed)), s.sub) { vm.setSub(it) })
                    topBar.addView(if (s.summary.packingRequired) note(getString(R.string.op_packing_required), UiColors.Blue, UiColors.SoftBlue)
                    else note(getString(R.string.op_packing_optional), UiColors.Grey, UiColors.White))
                }
                ProcessingTab.SHIP -> topBar.addView(note(getString(R.string.op_ship_hint), UiColors.Blue, UiColors.SoftBlue))
                ProcessingTab.RETURNS -> topBar.addView(chipRow(listOf(
                    getString(R.string.op_return_requests) + if (s.summary.returnRequests > 0) " (${s.summary.returnRequests})" else "",
                    getString(R.string.op_delivered), getString(R.string.op_returns_made),
                ), s.sub) { vm.setSub(it) })
                ProcessingTab.DOWNLOAD -> Unit
            }
            if (s.tab in setOf(ProcessingTab.PRINT, ProcessingTab.PACK, ProcessingTab.RETURNS)) {
                topBar.addView(searchBox(getString(R.string.op_search), vm.query.value) { vm.setQuery(it) })
            }
        }
        val rows: List<() -> View> = when (s.tab) {
            ProcessingTab.PRINT -> s.orders.map { o -> { printRow(o, o.id in s.selected) } }
            ProcessingTab.PACK -> s.orders.map { o -> { packRow(o) } }
            ProcessingTab.SHIP -> s.groups.map { g -> { groupCard(g) } }
            ProcessingTab.RETURNS -> when (s.sub) {
                RETURN_REQUESTS -> s.orders.filter { it.returnRequest != null }.map { o -> { requestRow(o) } }
                DELIVERED -> s.orders.map { o -> { returnRow(o) } }
                else -> s.refunds.map { r -> { refundRow(r) } }
            }
            ProcessingTab.DOWNLOAD -> listOf({ downloadForm(s) })
        }
        val key = listOf(s.tab, s.sub, s.query, s.selected, s.from, s.to, s.exportStatus)
        val same = key == lastKey
        lastKey = key
        val shown = if (s.loading && rows.isEmpty()) requireContext().shimmerRows(ShimmerKind.ORDER, 6) else rows
        val tail = if (rows.isEmpty() && !s.loading) listOf<() -> View>({ emptyRow(getString(R.string.wh_empty)) }) else emptyList()
        lazy.submit(emptyList(), shown, tail, same)
        renderBottom(s)
    }

    // ---- Print ----

    private fun printRow(o: OrderDto, picked: Boolean): View {
        val ctx = requireContext()
        return card(onTap = { vm.toggle(o.id) }) {
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                addView(ctx.icon(if (picked) R.drawable.ic_tb_square_check else R.drawable.ic_tb_square, if (picked) UiColors.Blue else UiColors.Grey, 22),
                    lp(ctx.dp(22), ctx.dp(22)).apply { rightMargin = ctx.dp(10) })
                addView(ctx.vertical {
                    val badge = o.printedAt?.let { if (o.printCount > 1) getString(R.string.op_printed_n, o.printCount) else getString(R.string.op_printed) }
                    val (fg, bg) = if (badge != null) doneColors() else pendingColors()
                    addView(titleRow(o.number, badge ?: getString(R.string.op_not_printed), fg, bg))
                    orderLines(o)
                }, lp(0, WRAP, 1f))
            })
        }
    }

    private fun LinearLayout.orderLines(o: OrderDto) {
        addView(line(getString(R.string.op_contact), "${o.contactName} · ${o.contactPhone}"))
        addView(line(getString(R.string.order_address), listOfNotNull(o.address, o.building).joinToString(" ")))
        addView(line(getString(R.string.order_delivery_request), time(o.deliveryRequestAt)))
        addView(line(getString(R.string.op_items), getString(R.string.op_items_value, o.items.sumOf { it.quantity }, money(o.price)), bold = true))
        o.shipmentNo?.let { addView(line(getString(R.string.op_shipment_line), it, UiColors.Blue)) }
    }

    private fun renderBottom(s: OrderProcessingViewModel.State) {
        val ctx = requireContext()
        bottomBar.removeAllViews()
        if (s.tab != ProcessingTab.PRINT || s.orders.isEmpty()) { bottomBar.visibility = View.GONE; return }
        bottomBar.visibility = View.VISIBLE
        val all = s.orders.all { it.id in s.selected }
        bottomBar.addView(ctx.text(getString(if (all) R.string.op_clear_all else R.string.op_select_all), 14, UiColors.Blue, bold = true, maxLines = 1) {
            gravity = Gravity.CENTER
            padDp(8, 0)
            background = selectable(ctx)
            onClick { vm.selectAll(!all) }
        }, lp(WRAP, ctx.dp(40)))
        bottomBar.addView(View(ctx), lp(0, 1, 1f))
        val picked = s.orders.filter { it.id in s.selected }
        if (RoleAccess.setPrintStatus) {
            val mark = s.sub == 0
            bottomBar.addView(ctx.text(getString(if (mark) R.string.op_mark_printed else R.string.op_mark_not_printed), 13, UiColors.Blue, bold = true, maxLines = 1) {
                gravity = Gravity.CENTER
                padDp(12, 0)
                background = ctx.pressable(UiColors.White, 10, UiColors.Blue)
                alpha = if (picked.isEmpty()) 0.4f else 1f
                onClick { if (picked.isNotEmpty()) vm.setPrinted(picked.map { it.id }, mark) { done(it, null, R.string.op_saved) } }
            }, lp(WRAP, ctx.dp(40)).apply { rightMargin = ctx.dp(8) })
        }
        if (RoleAccess.printOrders) {
            bottomBar.addView(ctx.softButton(getString(R.string.op_print_n, picked.size), heightDp = 40, sizeSp = 14) {
                if (picked.isEmpty()) Toast.makeText(ctx, R.string.op_pick_first, Toast.LENGTH_SHORT).show() else startPrint(picked)
            }, lp(WRAP, ctx.dp(40)))
        }
    }

    private fun startPrint(orders: List<OrderDto>) {
        val activity = requireActivity()
        val name = getString(R.string.op_doc_job, orders.first().number) + if (orders.size > 1) " +${orders.size - 1}" else ""
        printWeb?.destroy()
        OrderPrint.print(activity, name, OrderPrint.html(activity, vm.state.value.summary, orders), { printWeb = it }) { job ->
            if (job == null) {
                Toast.makeText(activity, R.string.op_no_print_service, Toast.LENGTH_LONG).show()
                return@print
            }
            printJob = job
            printIds = orders.map { it.id }
            view?.postDelayed({ checkPrintJob() }, 1500)
        }
    }

    /** After the print dialog: a job that was sent marks the orders printed; a canceled one changes nothing. */
    private fun checkPrintJob() {
        val job = printJob ?: return
        when {
            job.isCancelled || job.isFailed -> printJob = null
            job.isQueued || job.isStarted || job.isBlocked || job.isCompleted -> {
                printJob = null
                val ids = printIds
                vm.markPrinted(ids) { r ->
                    if (view == null) return@markPrinted
                    if (r is ApiResult.Failure) Toast.makeText(requireContext(), getString(R.string.op_print_mark_failed, getString(r.messageRes())), Toast.LENGTH_LONG).show()
                    else Toast.makeText(requireContext(), R.string.op_print_sent, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // ---- Packing ----

    private fun packRow(o: OrderDto): View = card(onTap = if (o.packedAt == null) ({ openPickList(o) }) else null) {
        val (fg, bg) = if (o.packedAt != null) doneColors() else pendingColors()
        addView(titleRow(o.number, getString(if (o.packedAt != null) R.string.op_packed else R.string.op_to_pack), fg, bg))
        orderLines(o)
        o.packedAt?.let { addView(line(getString(R.string.op_packed_line), time(it) + (o.packedBy?.let { by -> " · $by" } ?: ""))) }
        if (o.packedAt == null) addView(actions(getString(R.string.op_pick_list) to { openPickList(o) }))
        else addView(actions(getString(R.string.op_unpack) to {
            formModal(getString(R.string.op_unpack), getString(R.string.op_unpack_detail, o.number), getString(R.string.op_unpack), fields = {}) { showError ->
                vm.unpack(o.id) { done(it, showError, R.string.op_saved) }
            }
        }, danger = 0))
    }

    /** Pick list: tick each product as it goes in the box; Mark packed when all are ticked. */
    private fun openPickList(o: OrderDto) {
        val ctx = requireContext()
        val ticked = mutableSetOf<Long>()
        formModal(getString(R.string.op_pick_list), getString(R.string.op_pick_detail, o.number, o.contactName), getString(R.string.op_mark_packed), fields = {
            o.items.forEach { i ->
                val left = i.quantity - i.returnedQuantity
                lateinit var box: android.widget.ImageView
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    padDp(0, 10)
                    background = selectable(ctx)
                    box = ctx.icon(R.drawable.ic_tb_square, UiColors.Grey, 24)
                    addView(box, lp(ctx.dp(24), ctx.dp(24)).apply { rightMargin = ctx.dp(10) })
                    addView(ctx.vertical {
                        addView(ctx.text(i.name, 15, UiColors.Title, bold = true, maxLines = 3))
                        addView(ctx.text("${i.productNo} · ${i.inventoryId}", 12, UiColors.Grey, maxLines = 1))
                    }, lp(0, WRAP, 1f))
                    addView(ctx.text("×$left", 18, UiColors.Blue, bold = true), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(8) })
                    onClick {
                        val on = ticked.add(i.id) || run { ticked.remove(i.id); false }
                        box.setImageResource(if (on) R.drawable.ic_tb_square_check else R.drawable.ic_tb_square)
                        box.setColorFilter(if (on) UiColors.Blue else UiColors.Grey)
                    }
                })
                addView(ctx.divider())
            }
        }) { showError ->
            if (ticked.size < o.items.size) { showError(getString(R.string.op_tick_all)); return@formModal }
            vm.pack(o.id) { done(it, showError, R.string.op_packed_done) }
        }
    }

    // ---- Ship together ----

    private fun groupCard(g: ShipmentGroupDto): View {
        val ctx = requireContext()
        val first = g.orders.firstOrNull()
        val chosen = g.orders.map { it.id }.toMutableSet()
        return card {
            val made = g.shipmentNo != null
            val (fg, bg) = if (made) doneColors() else pendingColors()
            addView(titleRow(first?.let { "${it.contactName} · ${it.contactPhone}" } ?: "-",
                if (made) getString(R.string.op_shipment_badge, g.shipmentNo) else getString(R.string.op_n_orders, g.orders.size), fg, bg))
            first?.let { addView(ctx.text(listOfNotNull(it.address, it.building).joinToString(" "), 13, UiColors.Grey, maxLines = 3) { padDp(0, 2, 0, 6) }) }
            g.orders.forEach { o ->
                addView(ctx.divider())
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    padDp(0, 8)
                    if (!made) {
                        val box = ctx.icon(R.drawable.ic_tb_square_check, UiColors.Blue, 22)
                        addView(box, lp(ctx.dp(22), ctx.dp(22)).apply { rightMargin = ctx.dp(10) })
                        background = selectable(ctx)
                        onClick {
                            val on = if (o.id in chosen) { chosen.remove(o.id); false } else { chosen.add(o.id); true }
                            box.setImageResource(if (on) R.drawable.ic_tb_square_check else R.drawable.ic_tb_square)
                            box.setColorFilter(if (on) UiColors.Blue else UiColors.Grey)
                        }
                    }
                    addView(ctx.vertical {
                        addView(ctx.text(o.number, 14, UiColors.Title, bold = true, maxLines = 1))
                        addView(ctx.text(getString(R.string.op_items_value, o.items.sumOf { it.quantity }, money(o.price)) + " · " + time(o.deliveryRequestAt),
                            12, UiColors.Grey, maxLines = 2))
                    }, lp(0, WRAP, 1f))
                    if (made) addView(ctx.text(getString(R.string.op_remove), 13, UiColors.Price, bold = true) {
                        padDp(8, 6)
                        background = selectable(ctx)
                        onClick {
                            formModal(getString(R.string.op_remove_title), getString(R.string.op_remove_detail, o.number, g.shipmentNo), getString(R.string.op_remove), fields = {}) { showError ->
                                vm.leaveShipment(o.id) { done(it, showError, R.string.op_saved) }
                            }
                        }
                    })
                })
            }
            if (!made) addView(actions(getString(R.string.op_ship_together) to {
                if (chosen.size < 2) Toast.makeText(ctx, R.string.op_pick_two, Toast.LENGTH_SHORT).show()
                else vm.shipTogether(chosen.toList()) { done(it, null, R.string.op_shipped_together) }
            }))
        }
    }

    // ---- Returns ----

    private fun returnRow(o: OrderDto): View = card(onTap = { openReturn(o) }) {
        val (fg, bg) = if (o.refundedAmount > 0) refusedColors() else doneColors()
        addView(titleRow(o.number, if (o.refundedAmount > 0) getString(R.string.op_refunded_badge, money(o.refundedAmount)) else getString(R.string.op_delivered_badge), fg, bg))
        addView(line(getString(R.string.op_contact), "${o.contactName} · ${o.contactPhone}"))
        addView(line(getString(R.string.order_arrived), time(o.arrivedAt)))
        o.items.forEach { i ->
            addView(line(i.name, if (i.returnedQuantity > 0) getString(R.string.op_item_returned, i.quantity, i.returnedQuantity) else "×${i.quantity}"))
        }
        if (o.returnRequest != null) addView(line(getString(R.string.op_return_requested), o.returnRequest.items, UiColors.Amber, bold = true))
        addView(actions(getString(R.string.op_take_back) to { openReturn(o) }))
    }

    /** A shopper's waiting request: Approve opens Take back filled in with it; Reject asks for a note the shopper sees. */
    private fun requestRow(o: OrderDto): View {
        val r = o.returnRequest!!
        val (fg, bg) = pendingColors()
        return card(onTap = { openReturn(o, r) }) {
            addView(titleRow(o.number, getString(R.string.op_return_requested), fg, bg))
            addView(line(getString(R.string.op_contact), "${o.contactName} · ${o.contactPhone}"))
            addView(line(getString(R.string.op_items), r.items))
            addView(line(getString(R.string.op_refund), money(r.amount), UiColors.Price, bold = true))
            addView(line(getString(R.string.wh_reason), r.reason))
            addView(line(getString(R.string.cp_at), time(r.createdAt)))
            addView(actions(
                getString(R.string.op_approve_return) to { openReturn(o, r) },
                getString(R.string.op_reject_return) to {
                    reasonModal(getString(R.string.op_reject_return), getString(R.string.op_return_detail, o.number), getString(R.string.op_reject_return), required = true) { note, showError ->
                        vm.rejectReturn(o.id, note!!) { done(it, showError, R.string.op_return_rejected) }
                    }
                },
                danger = 1,
            ))
        }
    }

    /** Take back: how many of each product (at most what is left), the refund (at most their price) and why. */
    private fun openReturn(o: OrderDto, request: com.healthplus.app.data.remote.shop.ReturnRequestDto? = null) {
        val ctx = requireContext()
        val counts = mutableMapOf<Long, Int>()
        // From a shopper's request: what they asked to send back and why.
        request?.lines?.forEach { counts[it.itemId] = it.quantity }
        val refund = input(getString(R.string.op_refund_hint), "0.00", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL, 12)
        val reason = input(getString(R.string.wh_reason_hint), request?.reason.orEmpty(), maxLength = 500, singleLine = false)
        val worthView = ctx.text("", 12, UiColors.Grey) { padDp(0, 4, 0, 0) }
        fun worth() = o.items.sumOf { (counts[it.id] ?: 0) * it.unitPrice }
        fun update() {
            worthView.text = getString(R.string.op_refund_max, money(worth()))
            refund.setText(String.format(Locale.US, "%.2f", worth()))
        }
        formModal(getString(R.string.op_take_back), getString(R.string.op_return_detail, o.number), getString(R.string.op_take_back), fields = {
            o.items.forEach { i ->
                val left = i.quantity - i.returnedQuantity
                if (left <= 0) return@forEach
                lateinit var value: TextView
                counts[i.id]?.let { counts[i.id] = it.coerceIn(0, left) }
                fun step(d: Int) {
                    val n = ((counts[i.id] ?: 0) + d).coerceIn(0, left)
                    counts[i.id] = n
                    value.text = n.toString()
                    update()
                }
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    padDp(0, 8)
                    addView(ctx.vertical {
                        addView(ctx.text(i.name, 14, UiColors.Title, bold = true, maxLines = 2))
                        addView(ctx.text(getString(R.string.op_left_of, left, money(i.unitPrice)), 12, UiColors.Grey, maxLines = 1))
                    }, lp(0, WRAP, 1f))
                    addView(ctx.icon(R.drawable.ic_tb_minus, UiColors.Blue, 20).apply {
                        background = ctx.pressable(UiColors.White, 8, UiColors.Border); padDp(6); onClick { step(-1) }
                    }, lp(ctx.dp(34), ctx.dp(34)))
                    value = ctx.text((counts[i.id] ?: 0).toString(), 16, UiColors.Title, bold = true) { gravity = Gravity.CENTER }
                    addView(value, lp(ctx.dp(40), WRAP))
                    addView(ctx.icon(R.drawable.ic_tb_plus, UiColors.Blue, 20).apply {
                        background = ctx.pressable(UiColors.White, 8, UiColors.Border); padDp(6); onClick { step(1) }
                    }, lp(ctx.dp(34), ctx.dp(34)))
                })
                addView(ctx.divider())
            }
            addView(field(R.string.op_refund, box(refund)))
            addView(worthView)
            addView(field(R.string.wh_reason, box(reason)))
            update()
        }) { showError ->
            val lines = counts.filterValues { it > 0 }.map { (id, q) -> ReturnLineBody(id, q) }
            val amount = refund.text.toString().toDoubleOrNull()
            val why = reason.text.toString().trim()
            when {
                lines.isEmpty() -> showError(getString(R.string.op_pick_items))
                amount == null || amount < 0 -> showError(getString(R.string.op_refund_invalid))
                amount > worth() + 0.001 -> showError(getString(R.string.op_refund_max, money(worth())))
                why.isEmpty() -> showError(getString(R.string.wh_reason_empty))
                else -> vm.returnItems(o.id, ReturnBody(lines, amount, why)) { done(it, showError, R.string.op_returned) }
            }
        }
    }

    private fun refundRow(r: RefundDto): View = card {
        addView(titleRow(r.orderNo, money(r.amount), UiColors.Price, UiColors.SoftRed))
        addView(line(getString(R.string.op_items), r.items))
        addView(line(getString(R.string.wh_reason), r.reason))
        addView(line(getString(R.string.op_goods), getString(if (r.held) R.string.op_goods_held else R.string.op_goods_restocked)))
        r.createdBy?.let { addView(line(getString(R.string.op_by), it)) }
        addView(line(getString(R.string.cp_at), time(r.createdAt)))
    }

    // ---- Download ----

    private fun downloadForm(s: OrderProcessingViewModel.State): View {
        val ctx = requireContext()
        return card {
            addView(ctx.text(getString(R.string.op_dl_title), 16, UiColors.Title, bold = true))
            addView(ctx.text(getString(R.string.op_dl_hint), 13, UiColors.Grey) { padDp(0, 4, 0, 8) })
            val fromView = ctx.text(s.from, 15, UiColors.Title, maxLines = 1)
            val toView = ctx.text(s.to, 15, UiColors.Title, maxLines = 1)
            addView(field(R.string.op_dl_from, selectBox(fromView) { pickDate(s.from, future = false) { vm.setRange(it, null) } }))
            addView(field(R.string.op_dl_to, selectBox(toView) { pickDate(s.to, future = false) { vm.setRange(null, it) } }))
            addView(ctx.text(getString(R.string.op_dl_status), 13, UiColors.Grey) { padDp(0, 6, 0, 0) })
            val statuses = EXPORT_STATUSES
            addView(chipRow(statuses.map { getString(it.second) }, statuses.indexOfFirst { it.first == s.exportStatus }.coerceAtLeast(0)) {
                vm.setExportStatus(statuses[it].first)
            })
            addView(ctx.horizontal {
                padDp(0, 8, 0, 0)
                addView(ctx.text(getString(R.string.op_dl_share), 14, UiColors.Blue, bold = true, maxLines = 1) {
                    gravity = Gravity.CENTER
                    background = ctx.pressable(UiColors.White, 10, UiColors.Blue)
                    onClick { export(share = true) }
                }, lp(0, ctx.dp(44), 1f).apply { rightMargin = ctx.dp(8) })
                addView(ctx.softButton(getString(R.string.op_dl_save), heightDp = 44, sizeSp = 14) { export(share = false) }, lp(0, ctx.dp(44), 1f))
            })
        }
    }

    private fun export(share: Boolean) {
        val s = vm.state.value
        val name = "orders-${s.from}-${s.to}.csv"
        Toast.makeText(requireContext(), R.string.op_dl_working, Toast.LENGTH_SHORT).show()
        viewLifecycleOwner.lifecycleScope.launch {
            val r = vm.export()
            if (view == null) return@launch
            when (r) {
                is ApiResult.Failure -> Toast.makeText(requireContext(), r.messageRes(), Toast.LENGTH_LONG).show()
                is ApiResult.Success -> if (share) shareCsv(name, r.data) else { pendingCsv = r.data; saveCsv.launch(name) }
            }
        }
    }

    private fun shareCsv(name: String, bytes: ByteArray) {
        val ctx = requireContext()
        val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, name).apply { writeBytes(bytes) }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(send, getString(R.string.op_dl_share)))
        } catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(ctx, R.string.op_dl_no_app, Toast.LENGTH_SHORT).show()
        }
    }

    private companion object {
        /** Download: which orders (null = all). */
        val EXPORT_STATUSES = listOf<Pair<String?, Int>>(
            null to R.string.wh_filter_all,
            "NOT_PROCESSED" to R.string.op_st_new,
            "ACCEPTED" to R.string.op_st_accepted,
            "PROGRESSING" to R.string.op_st_progressing,
            "CANCELED" to R.string.op_st_canceled,
        )
    }
}

@HiltViewModel
class OrderProcessingViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: OrderProcessingRepository,
) : ViewModel() {
    data class State(
        val tab: ProcessingTab,
        val sub: Int,
        val query: String,
        val selected: Set<Long>,
        val summary: ProcessingSummaryDto,
        val orders: List<OrderDto>,
        val groups: List<ShipmentGroupDto>,
        val refunds: List<RefundDto>,
        val from: String,
        val to: String,
        val exportStatus: String?,
        val loading: Boolean,
    )

    val tabs: List<ProcessingTab> = ProcessingTab.entries.filter(RoleAccess::allowed)

    private val tab = MutableStateFlow(saved.get<String>(KEY_TAB)?.let { n -> tabs.firstOrNull { it.name == n } } ?: tabs.firstOrNull() ?: ProcessingTab.PRINT)
    private val sub = MutableStateFlow(saved.get<Int>(KEY_SUB) ?: 0)
    val query: StateFlow<String> = saved.getStateFlow(KEY_QUERY, "")
    private val selected = MutableStateFlow<Set<Long>>(emptySet())
    private val from = saved.getStateFlow(KEY_FROM, monthStart())
    private val to = saved.getStateFlow(KEY_TO, today())
    private val exportStatus = saved.getStateFlow<String?>(KEY_STATUS, null)

    /** The list the tab shows. */
    private fun orderList(t: ProcessingTab, s: Int) = when (t) {
        ProcessingTab.PRINT -> if (s == 0) repo.toPrint else repo.printed
        ProcessingTab.PACK -> if (s == 0) repo.toPack else repo.packed
        else -> repo.returnable
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val sync: StateFlow<SyncStatus> = combine(tab, sub) { t, s -> t to s }.flatMapLatest { (t, s) ->
        when (t) {
            ProcessingTab.SHIP -> repo.shipments.status
            ProcessingTab.RETURNS -> if (s == RETURNS_MADE) repo.refunds.status else repo.returnable.status
            ProcessingTab.DOWNLOAD -> repo.summary.status
            else -> orderList(t, s).status
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SyncStatus(loading = true))

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val shownOrders = combine(tab, sub) { t, s -> t to s }.flatMapLatest { (t, s) -> orderList(t, s).value }

    private val filters = combine(combine(tab, sub) { a, b -> a to b }, query, selected, combine(from, to) { a, b -> a to b }, exportStatus) { a, b, c, d, e ->
        Filters(a.first, a.second, b, c, d.first, d.second, e)
    }

    private data class Filters(val tab: ProcessingTab, val sub: Int, val query: String, val selected: Set<Long>, val from: String, val to: String, val status: String?)

    val state: StateFlow<State> = combine(filters, repo.summary.value, shownOrders, combine(repo.shipments.value, repo.refunds.value) { a, b -> a to b }, sync) { f, summary, list, (groups, refunds), st ->
        val q = f.query.trim()
        fun OrderDto.matches() = q.isEmpty() || number.contains(q, true) || contactName.contains(q, true) || contactPhone.contains(q) || clientName.contains(q, true)
        State(
            f.tab, f.sub, f.query, f.selected, summary, list.filter { it.matches() }, groups,
            refunds.filter { q.isEmpty() || it.orderNo.contains(q, true) || it.items.contains(q, true) },
            f.from, f.to, f.status, st.loading,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, State(
        tabs.firstOrNull() ?: ProcessingTab.PRINT, 0, "", emptySet(), ProcessingSummaryDto(), emptyList(), emptyList(), emptyList(),
        monthStart(), today(), null, true,
    ))

    init {
        repo.summary.ensure()
        if (ProcessingTab.PRINT in tabs) { repo.toPrint.ensure(); repo.printed.ensure() }
        if (ProcessingTab.PACK in tabs) { repo.toPack.ensure(); repo.packed.ensure() }
        if (ProcessingTab.SHIP in tabs) repo.shipments.ensure()
        if (ProcessingTab.RETURNS in tabs) { repo.returnable.ensure(); repo.refunds.ensure() }
    }

    fun retry() {
        repo.summary.refresh()
        when (tab.value) {
            ProcessingTab.SHIP -> repo.shipments.refresh()
            ProcessingTab.RETURNS -> if (sub.value == RETURNS_MADE) repo.refunds.refresh() else repo.returnable.refresh()
            ProcessingTab.DOWNLOAD -> Unit
            else -> orderList(tab.value, sub.value).refresh()
        }
    }

    fun setTab(t: ProcessingTab) {
        tab.value = t; saved[KEY_TAB] = t.name
        setSub(0)
        saved[KEY_QUERY] = ""
    }

    fun setSub(s: Int) { sub.value = s; saved[KEY_SUB] = s; selected.value = emptySet() }
    fun setQuery(q: String) { saved[KEY_QUERY] = q }
    fun toggle(id: Long) { selected.value = if (id in selected.value) selected.value - id else selected.value + id }
    fun selectAll(on: Boolean) { selected.value = if (on) state.value.orders.map { it.id }.toSet() else emptySet() }
    fun setExportStatus(s: String?) { saved[KEY_STATUS] = s }

    /** A start after the end moves the end too (and the other way round). */
    fun setRange(f: String?, t: String?) {
        f?.let { saved[KEY_FROM] = it; if (to.value < it) saved[KEY_TO] = it }
        t?.let { saved[KEY_TO] = it; if (from.value > it) saved[KEY_FROM] = it }
    }

    private fun run(call: suspend () -> ApiResult<*>, done: (ApiResult<*>) -> Unit) {
        viewModelScope.launch {
            val r = call()
            if (r is ApiResult.Success<*>) selected.value = emptySet()
            done(r)
        }
    }

    fun markPrinted(ids: List<Long>, done: (ApiResult<*>) -> Unit) = run({ repo.markPrinted(ids) }, done)
    fun setPrinted(ids: List<Long>, printed: Boolean, done: (ApiResult<*>) -> Unit) = run({ repo.setPrinted(ids, printed) }, done)
    fun pack(id: Long, done: (ApiResult<*>) -> Unit) = run({ repo.pack(id) }, done)
    fun unpack(id: Long, done: (ApiResult<*>) -> Unit) = run({ repo.unpack(id) }, done)
    fun shipTogether(ids: List<Long>, done: (ApiResult<*>) -> Unit) = run({ repo.shipTogether(ids) }, done)
    fun leaveShipment(id: Long, done: (ApiResult<*>) -> Unit) = run({ repo.leaveShipment(id) }, done)
    fun returnItems(id: Long, body: ReturnBody, done: (ApiResult<*>) -> Unit) = run({ repo.returnItems(id, body) }, done)
    fun rejectReturn(id: Long, note: String, done: (ApiResult<*>) -> Unit) = run({ repo.rejectReturn(id, note) }, done)

    suspend fun export(): ApiResult<ByteArray> = repo.export(from.value, to.value, exportStatus.value)

    private companion object {
        const val KEY_TAB = "tab"
        const val KEY_SUB = "sub"
        const val KEY_QUERY = "query"
        const val KEY_FROM = "from"
        const val KEY_TO = "to"
        const val KEY_STATUS = "export_status"

        fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)
        fun monthStart(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1) }.time)
    }
}

/** Returns tab lists. */
private const val RETURN_REQUESTS = 0
private const val DELIVERED = 1
private const val RETURNS_MADE = 2
