package com.healthplus.app.ui.stats

import android.app.Dialog
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.healthplus.app.R
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.drop
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.data.delivery.DeliveryRepository
import com.healthplus.app.data.stats.StatsRepository
import com.healthplus.app.domain.CountUnit
import com.healthplus.app.domain.EarningDay
import com.healthplus.app.domain.EarningMetric
import com.healthplus.app.domain.EarningRound
import com.healthplus.app.domain.Earnings
import com.healthplus.app.domain.SaleCurrency
import com.healthplus.app.domain.StatsClient
import com.healthplus.app.domain.StatsOrder
import com.healthplus.app.domain.StatsOrderStatus
import com.healthplus.app.domain.SummaryRange
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.home.ChartLine
import com.healthplus.app.ui.home.LineChartView
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.tinted
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.StatsMenuItem
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.NumberFormat
import java.util.Locale
import javax.inject.Inject
import com.healthplus.app.ui.kit.tone

/**
 * Analytical statistics → Earning ("Analyze / Earning", tabs Analyze data / Earning list) and → Orders ("Analyze /
 * Orders", tabs Analyze data / Order list), which is the same page for now; [ARG_ITEM] says which.
 * Analyze data: period select (left) and By day / By week (right), both bottom sheets; the "Sale price and delivery
 * fee" card with the currency setting (RMB / USD, bottom sheet), the line chart, Previous round / This round checks
 * and each round's dates; then the Data analyze card: date count, order count, sale price, delivery fee.
 */
@AndroidEntryPoint
class EarningStatsFragment : MainPageFragment() {
    private val vm: EarningStatsViewModel by viewModels()
    override val selectedItem get() = DrawerItem.STATS
    private val item get() = StatsMenuItem.valueOf(requireArguments().getString(ARG_ITEM) ?: StatsMenuItem.EARNING.name)
    /** Orders and Clients share the order figures, the Data analyze card and the order list. */
    private val orderLike get() = item == StatsMenuItem.ORDERS || item == StatsMenuItem.CLIENTS
    private lateinit var tabsBox: LinearLayout
    private lateinit var body: FrameLayout
    private var sheetOpen = SHEET_NONE
    private var listLazy: LazyList? = null
    // Orders → Order list, built once so the search field keeps focus while typing.
    private var ordersBox: View? = null
    private lateinit var ordersRange: TextView
    private lateinit var ordersStatus: TextView
    private lateinit var ordersLazy: LazyList
    private var lastOrdersKey: Any? = null
    // Clients → Client list, built once for the same reason.
    private var clientsBox: View? = null
    private lateinit var clientsRange: TextView
    private lateinit var clientsRegion: TextView
    private lateinit var clientsLazy: LazyList
    private var lastClientsKey: Any? = null
    private var lastListKey: Any? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(R.string.pst_title, getString(item.label))).view)
        tabsBox = ctx.horizontal { setBackgroundColor(UiColors.White) }
        body = ctx.frame { setBackgroundColor(UiColors.PageGrey) }
        frame.setBody(ctx.vertical {
            addView(syncStatusView(vm.sync) { vm.retry() })
            addView(tabsBox)
            addView(ctx.divider())
            addView(body, lp(MATCH, 0, 1f))
        })
        collect(vm.state) { render(it) }
        when (savedInstanceState?.getInt(KEY_SHEET)) {
            SHEET_RANGE -> showRangeSheet()
            SHEET_UNIT -> showUnitSheet()
            SHEET_CURRENCY -> showCurrencySheet()
            SHEET_STATUS -> showStatusSheet()
            SHEET_REGION -> showRegionSheet()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        listLazy = null
        lastListKey = null
        ordersBox = null
        lastOrdersKey = null
        clientsBox = null
        lastClientsKey = null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_SHEET, sheetOpen)
    }

    private fun render(s: EarningStatsViewModel.State) {
        val ctx = requireContext()
        tabsBox.removeAllViews()
        listOf(R.string.ern_tab_analyze, when {
            item == StatsMenuItem.CLIENTS -> R.string.cli_tab_list
            orderLike -> R.string.ord_tab_list
            else -> R.string.ern_tab_list
        }).forEachIndexed { i, label ->
            val on = i == s.tab
            tabsBox.addView(ctx.vertical {
                background = selectable(ctx)
                onClick { vm.setTab(i) }
                addView(ctx.text(getString(label), 14, if (on) UiColors.Blue else UiColors.Title, bold = on, maxLines = 1) {
                    gravity = Gravity.CENTER
                    padDp(8, 12)
                }, lp(MATCH, WRAP))
                addView(View(ctx).apply { setBackgroundColor(if (on) UiColors.Blue else 0) }, lp(MATCH, ctx.dp(2)))
            }, lp(0, WRAP, 1f))
        }
        if (s.tab == 1 && item == StatsMenuItem.CLIENTS) {
            val box = clientsBox ?: buildClientsBox().also { clientsBox = it }
            if (box.parent !== body) {
                body.removeAllViews()
                (box.parent as? android.view.ViewGroup)?.removeView(box)
                body.addView(box, flp(MATCH, MATCH))
            }
            renderClients(s)
            return
        }
        if (s.tab == 1 && orderLike) {
            val box = ordersBox ?: buildOrdersBox().also { ordersBox = it }
            if (box.parent !== body) {
                body.removeAllViews()
                (box.parent as? android.view.ViewGroup)?.removeView(box)
                body.addView(box, flp(MATCH, MATCH))
            }
            renderOrders(s)
            return
        }
        body.removeAllViews()
        if (s.tab == 1) {
            renderList(s)
            return
        }
        lastListKey = null
        body.addView(ctx.vScroll(ctx.vertical {
            padDp(12, 12, 12, 24)
            addView(ctx.horizontal {
                addView(select(getString(s.range.label())) { showRangeSheet() }, lp(0, WRAP, 1f))
                // Clients has no chart (By day / By week only shapes it) and no currency: just the period.
                if (item != StatsMenuItem.CLIENTS) {
                    addView(select(getString(s.unit.label())) { showUnitSheet() }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(10) })
                }
            })
            if (item != StatsMenuItem.CLIENTS) addView(earningCard(s), lp().apply { topMargin = ctx.dp(12) })
            addView(if (item == StatsMenuItem.CLIENTS) clientsCard(s.allCurrencies) else if (orderLike) ordersCard(s.data) else analyzeCard(s.data), lp().apply { topMargin = ctx.dp(12) })
        }), flp(MATCH, MATCH))
    }

    /**
     * Earning list: the same period select, a summary line (days, completed orders, totals in the chosen
     * currency), then one card per day with earnings, newest first: date, sale price, completed orders, delivery fee.
     */
    private fun renderList(s: EarningStatsViewModel.State) {
        val ctx = requireContext()
        val list = s.list
        val lazy = listLazy ?: LazyList(ctx, dividers = false).apply { view.padDp(12, 0, 12, 20) }.also { listLazy = it }
        (lazy.view.parent as? android.view.ViewGroup)?.removeView(lazy.view)
        body.addView(lazy.view, flp(MATCH, MATCH))
        val key = s.range to s.currency
        val same = key == lastListKey
        lastListKey = key
        val head = listOf<() -> View>(
            { ctx.frame { padDp(0, 12, 0, 0) }.apply {
                addView(select(getString(s.range.label())) { showRangeSheet() }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT))
            } },
            { ctx.text(listSummary(list, s.currency), 13, UiColors.Grey) { padDp(4, 10, 4, 0) } },
        )
        // Cards only for days that earned something; the summary above still covers the whole period.
        val earned = list.filter { it.completedOrders > 0 || it.salePrice != 0.0 || it.deliveryFee != 0.0 }
        val tail = if (earned.isEmpty()) listOf<() -> View>({
            ctx.text(getString(R.string.ern_list_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) }
        }) else emptyList()
        lazy.submit(head, earned.map { d -> { dayRow(d) } }, tail, same)
    }

    /** "7 days · 86 completed orders · ¥12,340.00 · RMB" */
    private fun listSummary(list: List<EarningDay>, c: SaleCurrency): String = listOf(
        getString(R.string.ern_days_n, list.size),
        getString(R.string.ern_completed_n, list.sumOf { it.completedOrders }),
        money(c, list.sumOf { it.salePrice + it.deliveryFee }),
        c.name,
    ).joinToString("  ·  ")

    /** Date, then sale price, completed orders and delivery fee. */
    private fun dayRow(d: EarningDay): View {
        val ctx = requireContext()
        fun line(@StringRes label: Int, value: String, color: Int = UiColors.Title, bold: Boolean = false) = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(0, 4)
            addView(ctx.text(getString(label), 14, UiColors.Grey), lp(0, WRAP, 1f))
            addView(ctx.text(value, 15, color, bold = bold, maxLines = 1))
        }
        return ctx.frame { padDp(0, 10, 0, 0) }.apply {
            addView(ctx.vertical {
                background = ctx.roundedDp(UiColors.White, 14)
                padDp(14, 12)
                addView(ctx.text(getString(R.string.ern_date), 12, UiColors.Grey))
                addView(ctx.text(d.date, 16, UiColors.Title, bold = true, maxLines = 1))
                addView(ctx.divider(verticalMarginDp = 8))
                addView(line(R.string.ern_sale_price, money(d.currency, d.salePrice), UiColors.Price, bold = true))
                addView(line(R.string.ern_completed_orders, d.completedOrders.toString(), bold = true))
                addView(line(R.string.ern_delivery_fee, money(d.currency, d.deliveryFee), bold = true))
            }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    /** Period select (left), status select (right), search box, then the order list. */
    private fun buildOrdersBox(): View {
        val ctx = requireContext()
        ordersRange = select("") { showRangeSheet() }
        ordersStatus = select("") { showStatusSheet() }
        val field = ctx.plainField(getString(R.string.ord_search_hint), 14, onChange = { vm.setOrderQuery(it) }).apply {
            setText(vm.state.value.orderQuery)
        }
        ordersLazy = LazyList(ctx, dividers = false).apply { view.padDp(12, 0, 12, 20) }
        return ctx.vertical {
            addView(ctx.vertical {
                padDp(12, 12, 12, 4)
                addView(ctx.horizontal {
                    addView(ordersRange, lp(0, WRAP, 1f))
                    addView(ordersStatus, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(10) })
                })
                addView(ctx.inputBox(field, 40) {
                    gravity = Gravity.CENTER_VERTICAL
                    background = ctx.roundedDp(UiColors.White, 20, UiColors.Border)
                    padDp(14, 6)
                    addView(ctx.icon(R.drawable.ic_tb_search, UiColors.Grey, 18), 0, lp(ctx.dp(18), ctx.dp(18)).apply { rightMargin = ctx.dp(8) })
                }, lp(MATCH, WRAP).apply { topMargin = ctx.dp(10) })
            })
            addView(ordersLazy.view, lp(MATCH, 0, 1f))
        }
    }

    private fun renderOrders(s: EarningStatsViewModel.State) {
        val ctx = requireContext()
        ordersRange.text = getString(s.range.label())
        ordersStatus.text = s.orderStatus?.let { getString(it.label()) } ?: getString(R.string.ord_status_total)
        val q = s.orderQuery.trim()
        val list = s.orders.filter { o ->
            (s.orderStatus == null || o.status == s.orderStatus) && (q.isEmpty() || o.number.contains(q, true) ||
                o.client.contains(q, true) || o.items.any { it.name.contains(q, true) })
        }
        val key = listOf(s.range, s.currency, s.orderStatus, q)
        val same = key == lastOrdersKey
        lastOrdersKey = key
        val head = listOf<() -> View>({
            ctx.text(resources.getQuantityString(R.plurals.orders_n, list.size, list.size) +
                (if (item == StatsMenuItem.CLIENTS) "" else "  ·  " + s.currency.name), 13, UiColors.Grey) {
                padDp(4, 6, 4, 0)
            }
        })
        val tail = if (list.isEmpty()) listOf<() -> View>({
            ctx.text(getString(R.string.ord_list_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) }
        }) else emptyList()
        ordersLazy.submit(head, list.map { o -> { orderRow(o) } }, tail, same)
    }

    /** Order date, order No., client, product, order content; the status badge at the top right. */
    private fun orderRow(o: StatsOrder): View {
        val ctx = requireContext()
        fun line(@StringRes label: Int, value: String, lines: Int = 1) = ctx.horizontal {
            padDp(0, 3)
            addView(ctx.text(getString(label), 13, UiColors.Grey), lp(ctx.dp(96), WRAP))
            addView(ctx.text(value, 13, UiColors.Title, maxLines = lines), lp(0, WRAP, 1f))
        }
        val (fg, bg) = o.status.colors()
        val products = o.items.sumOf { it.quantity }
        val first = o.items.first()
        val productText = if (o.items.size == 1) first.name else getString(R.string.ord_product_more, first.name, o.items.size - 1)
        val content = o.items.joinToString("\n") { "${it.name} × ${it.quantity}" } + "\n" +
            getString(R.string.ord_content_total, products, money(o.currency, o.salePrice),
                if (o.deliveryFee == 0.0) getString(R.string.ern_free_delivery) else money(o.currency, o.deliveryFee))
        return ctx.frame { padDp(0, 10, 0, 0) }.apply {
            addView(ctx.vertical {
                background = ctx.roundedDp(UiColors.White, 14)
                padDp(14, 12)
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ctx.vertical {
                        addView(ctx.text(getString(R.string.ord_date), 12, UiColors.Grey))
                        addView(ctx.text(o.time, 15, UiColors.Title, bold = true, maxLines = 1))
                    }, lp(0, WRAP, 1f))
                    addView(ctx.text(getString(o.status.label()), 12, fg, bold = true, maxLines = 1) {
                        background = ctx.roundedDp(bg, 4)
                        padDp(8, 3)
                    })
                })
                addView(ctx.divider(verticalMarginDp = 8))
                addView(line(R.string.ord_number, o.number))
                addView(line(R.string.ord_client, "${o.client}  ${o.phone}"))
                addView(line(R.string.ord_product, productText, 2))
                addView(line(R.string.ord_content, content, 8))
            }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    /** Period select, search box, region select, then the client list. */
    private fun buildClientsBox(): View {
        val ctx = requireContext()
        clientsRange = select("") { showRangeSheet() }
        clientsRegion = select("") { showRegionSheet() }
        val field = ctx.plainField(getString(R.string.cli_search_hint), 14, onChange = { vm.setClientQuery(it) }).apply {
            setText(vm.state.value.clientQuery)
        }
        clientsLazy = LazyList(ctx, dividers = false).apply { view.padDp(12, 0, 12, 20) }
        return ctx.vertical {
            addView(ctx.vertical {
                padDp(12, 12, 12, 4)
                addView(clientsRange, lp(MATCH, WRAP))
                addView(ctx.inputBox(field, 40) {
                    gravity = Gravity.CENTER_VERTICAL
                    background = ctx.roundedDp(UiColors.White, 20, UiColors.Border)
                    padDp(14, 6)
                    addView(ctx.icon(R.drawable.ic_tb_search, UiColors.Grey, 18), 0, lp(ctx.dp(18), ctx.dp(18)).apply { rightMargin = ctx.dp(8) })
                }, lp(MATCH, WRAP).apply { topMargin = ctx.dp(10) })
                addView(clientsRegion, lp(MATCH, WRAP).apply { topMargin = ctx.dp(10) })
            })
            addView(clientsLazy.view, lp(MATCH, 0, 1f))
        }
    }

    private fun renderClients(s: EarningStatsViewModel.State) {
        val ctx = requireContext()
        clientsRange.text = getString(s.range.label())
        clientsRegion.text = getString(R.string.cli_region_value, s.clientRegion ?: getString(R.string.cli_all_regions))
        val q = s.clientQuery.trim()
        val list = s.clients.filter { c ->
            (s.clientRegion == null || c.region == s.clientRegion) && (q.isEmpty() || c.name.contains(q, true) ||
                c.username.contains(q, true) || c.address.contains(q, true))
        }
        val key = listOf(s.range, s.clientRegion, q)
        val same = key == lastClientsKey
        lastClientsKey = key
        val head = listOf<() -> View>({
            ctx.text(resources.getQuantityString(R.plurals.cli_found, list.size, list.size), 13, UiColors.Grey) { padDp(4, 6, 4, 0) }
        })
        val tail = if (list.isEmpty()) listOf<() -> View>({
            ctx.text(getString(R.string.cli_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) }
        }) else emptyList()
        clientsLazy.submit(head, list.map { c -> { clientRow(c) } }, tail, same)
    }

    /** Client (name and username), order count, sale price, recent visit, last order date, delivery address. */
    private fun clientRow(c: StatsClient): View {
        val ctx = requireContext()
        fun line(@StringRes label: Int, value: String, color: Int = UiColors.Title, lines: Int = 1) = ctx.horizontal {
            padDp(0, 3)
            addView(ctx.text(getString(label), 13, UiColors.Grey), lp(ctx.dp(110), WRAP))
            addView(ctx.text(value, 13, color, maxLines = lines), lp(0, WRAP, 1f))
        }
        return ctx.frame { padDp(0, 10, 0, 0) }.apply {
            addView(ctx.vertical {
                background = ctx.roundedDp(UiColors.White, 14)
                padDp(14, 12)
                addView(ctx.text(getString(R.string.ord_client), 12, UiColors.Grey))
                addView(ctx.horizontal {
                    gravity = Gravity.BOTTOM
                    addView(ctx.text(c.name, 16, UiColors.Title, bold = true, maxLines = 1))
                    addView(ctx.text("@" + c.username, 13, UiColors.Grey, maxLines = 1), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(8) })
                })
                addView(ctx.divider(verticalMarginDp = 8))
                addView(line(R.string.ern_orders, c.orders.toString()))
                addView(line(R.string.ern_sale_price, money(c.currency, c.salePrice), UiColors.Price))
                addView(line(R.string.cli_last_visit, c.lastVisit))
                addView(line(R.string.cli_last_order, c.lastOrder))
                addView(line(R.string.cli_address, c.address, lines = 3))
            }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun showRegionSheet() {
        val options = listOf<String?>(null) + DeliveryRepository.REGIONS
        optionSheet(SHEET_REGION, R.string.cli_region, options.map { it ?: getString(R.string.cli_all_regions) },
            options.indexOf(vm.state.value.clientRegion)) { vm.setClientRegion(options[it]) }
    }

    private fun showStatusSheet() {
        val options = listOf<StatsOrderStatus?>(null) + StatsOrderStatus.entries
        optionSheet(SHEET_STATUS, R.string.ord_status, options.map { it?.let { s -> getString(s.label()) } ?: getString(R.string.ord_status_total) },
            options.indexOf(vm.state.value.orderStatus)) { vm.setOrderStatus(options[it]) }
    }

    private fun select(label: String, onTap: () -> Unit): TextView {
        val ctx = requireContext()
        return ctx.text(label, 14, UiColors.Title, maxLines = 1) {
            background = ctx.roundedDp(UiColors.White, 8, UiColors.Border)
            gravity = Gravity.CENTER_VERTICAL
            minHeight = ctx.dp(42)
            padDp(12, 0, 8, 0)
            setCompoundDrawables(null, null, ctx.tinted(R.drawable.ic_tb_chevron_down, UiColors.Grey, 18), null)
            onClick { onTap() }
        }
    }

    private fun earningCard(s: EarningStatsViewModel.State): View {
        // Earning: Sale price / Delivery fee. Orders: Order / Circulating fluid.
        val metrics = if (item == StatsMenuItem.ORDERS) listOf(EarningMetric.ORDERS, EarningMetric.TURNOVER)
            else listOf(EarningMetric.SALE_PRICE, EarningMetric.DELIVERY_FEE)
        val metric = s.metric.takeIf { it in metrics } ?: metrics.first()
        val ctx = requireContext()
        val e: Earnings = s.data
        return ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 16)
            padDp(16)
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                // Sale price / Delivery fee buttons: the chart draws the selected one.
                addView(ctx.horizontal {
                    metrics.forEachIndexed { i, m ->
                        val on = m == metric
                        addView(ctx.text(getString(m.label()), 13, if (on) UiColors.OnColor else UiColors.Title, bold = on, maxLines = 1) {
                            gravity = Gravity.CENTER
                            background = ctx.roundedDp(if (on) UiColors.Blue else UiColors.White, 16, if (on) UiColors.Blue else UiColors.Border)
                            padDp(12, 6)
                            contentDescription = getString(m.label())
                            onClick { vm.setMetric(m) }
                        }, lp(WRAP, WRAP).apply { if (i > 0) leftMargin = ctx.dp(8) })
                    }
                }, lp(0, WRAP, 1f))
                // Currency setting.
                addView(ctx.text(e.currency.name, 13, UiColors.Title, maxLines = 1) {
                    background = ctx.roundedDp(UiColors.White, 6, tone(0xFFD5D9E0.toInt()))
                    padDp(10, 5, 4, 5)
                    gravity = Gravity.CENTER_VERTICAL
                    setCompoundDrawables(null, null, ctx.tinted(R.drawable.ic_tb_chevron_down, UiColors.Grey, 18), null)
                    contentDescription = getString(R.string.ern_currency) + " " + e.currency.name
                    onClick { showCurrencySheet() }
                }, lp(WRAP, WRAP).apply { leftMargin = ctx.dp(8) })
            })
            val lines = buildList {
                if (s.showPrevious) add(ChartLine(PREVIOUS_COLOR, metric.values(e.previous)))
                if (s.showCurrent) add(ChartLine(UiColors.Blue, metric.values(e.current)))
            }
            addView(LineChartView(ctx).apply {
                fun total(r: EarningRound) = metric.total(r).let { if (metric.money) money(e.currency, it) else it.toLong().toString() }
                set(e.labels, lines, getString(metric.label()) + ": this round ${total(e.current)}, previous ${total(e.previous)}") { v ->
                    if (v >= 1000) {
                        val k = v / 1000
                        (if (k % 1.0 == 0.0) k.toLong().toString() else "%.1f".format(Locale.US, k)) + "k"
                    } else v.toLong().toString()
                }
            }, lp(MATCH, ctx.dp(190)).apply { topMargin = ctx.dp(12) })
            addView(ctx.horizontal {
                addView(check(R.string.pst_previous, PREVIOUS_COLOR, s.showPrevious) { vm.togglePrevious() })
                addView(check(R.string.ern_this_round, UiColors.Blue, s.showCurrent) { vm.toggleCurrent() },
                    lp(WRAP, WRAP).apply { leftMargin = ctx.dp(20) })
            }, lp().apply { topMargin = ctx.dp(4) })
            addView(ctx.divider(verticalMarginDp = 6))
            addView(roundRow(R.string.pst_current_date, UiColors.Blue, e.current))
            addView(roundRow(R.string.pst_previous_date, PREVIOUS_COLOR, e.previous))
        }
    }

    private fun check(@StringRes label: Int, color: Int, on: Boolean, onTap: () -> Unit): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(0, 8)
            addView(ctx.frame {
                background = ctx.roundedDp(if (on) color else UiColors.White, 4, color, 1.5f)
                if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.OnColor, 14), flp(ctx.dp(14), ctx.dp(14), Gravity.CENTER))
            }, lp(ctx.dp(18), ctx.dp(18)))
            addView(ctx.text(getString(label), 14, UiColors.Title), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(6) })
            contentDescription = getString(label)
            onClick { onTap() }
        }
    }

    private fun roundRow(@StringRes label: Int, color: Int, r: EarningRound): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(0, 6)
            addView(View(ctx).apply { background = ctx.roundedDp(color, 4) }, lp(ctx.dp(8), ctx.dp(8)))
            addView(ctx.text(getString(label), 14, UiColors.Title, bold = true), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(8) })
            addView(ctx.text(if (r.start == r.end) r.start else "${r.start} ~ ${r.end}", 13, UiColors.Title, maxLines = 1))
        }
    }

    /** Data analyze: date count, order count, sale price, delivery fee (this round), each with the previous round's. */
    private fun analyzeCard(e: Earnings): View {
        val ctx = requireContext()
        fun row(@StringRes label: Int, value: String, previous: String, change: String?) = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(0, 10)
            addView(ctx.text(getString(label), 14, UiColors.Title), lp(0, WRAP, 1f))
            addView(ctx.vertical {
                gravity = Gravity.END
                addView(ctx.text(value, 16, UiColors.Title, bold = true, maxLines = 1))
                addView(ctx.text(getString(R.string.ern_previous_value, previous) + (change?.let { "  $it" } ?: ""), 12, UiColors.Grey, maxLines = 1))
            })
        }
        val c = e.current
        val p = e.previous
        return ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 16)
            padDp(16, 14, 16, 6)
            addView(ctx.text(getString(R.string.ern_data_analyze), 16, UiColors.Title, bold = true))
            addView(row(R.string.ern_days, getString(R.string.ern_days_n, c.days), getString(R.string.ern_days_n, p.days), null))
            addView(ctx.divider())
            addView(row(R.string.ern_orders, c.orders.toString(), p.orders.toString(), change(c.orders.toDouble(), p.orders.toDouble())))
            addView(ctx.divider())
            addView(row(R.string.ern_sale_price, money(e.currency, c.salePrice), money(e.currency, p.salePrice), change(c.salePrice, p.salePrice)))
            addView(ctx.divider())
            addView(row(R.string.ern_delivery_fee, money(e.currency, c.deliveryFee), money(e.currency, p.deliveryFee),
                change(c.deliveryFee, p.deliveryFee)))
        }
    }

    /**
     * Orders page: order count (total / complete / cancel), clients, sale count, circulating fluid, sale price —
     * this round, with the previous round's under each.
     */
    private fun ordersCard(e: Earnings): View {
        val ctx = requireContext()
        val c = e.current
        val p = e.previous
        fun row(@StringRes label: Int, value: String, previous: String, change: String?, sub: String? = null) = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(0, 10)
            addView(ctx.vertical {
                addView(ctx.text(getString(label), 14, UiColors.Title))
                sub?.let { addView(ctx.text(it, 11, UiColors.Grey)) }
            }, lp(0, WRAP, 1f))
            addView(ctx.vertical {
                gravity = Gravity.END
                addView(ctx.text(value, 16, UiColors.Title, bold = true, maxLines = 1))
                addView(ctx.text(getString(R.string.ern_previous_value, previous) + (change?.let { "  $it" } ?: ""), 12, UiColors.Grey, maxLines = 1))
            })
        }
        fun triple(r: EarningRound) = "${r.orders} / ${r.completed} / ${r.cancelled}"
        fun ch(a: Int, b: Int) = change(a.toDouble(), b.toDouble())
        return ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 16)
            padDp(16, 14, 16, 6)
            addView(ctx.text(getString(R.string.ern_data_analyze), 16, UiColors.Title, bold = true))
            addView(row(R.string.ord_count, triple(c), triple(p), ch(c.orders, p.orders), getString(R.string.ord_count_parts)))
            addView(ctx.divider())
            addView(row(R.string.ord_clients, c.clients.toString(), p.clients.toString(), ch(c.clients, p.clients)))
            addView(ctx.divider())
            addView(row(R.string.ord_sale_count, c.saleCount.toString(), p.saleCount.toString(), ch(c.saleCount, p.saleCount)))
            addView(ctx.divider())
            addView(row(R.string.ord_metric_turnover, money(e.currency, c.turnover), money(e.currency, p.turnover), change(c.turnover, p.turnover)))
            addView(ctx.divider())
            addView(row(R.string.ern_sale_price, money(e.currency, c.salePrice), money(e.currency, p.salePrice), change(c.salePrice, p.salePrice)))
        }
    }

    /**
     * Clients page: order count (total / complete / cancel), clients and average order count (orders per client),
     * over both currencies; this round, with the previous round's under each.
     */
    private fun clientsCard(all: List<Earnings>): View {
        val ctx = requireContext()
        class Figures(val orders: Int, val completed: Int, val cancelled: Int, val clients: Int) {
            val average: Double get() = if (clients == 0) 0.0 else orders.toDouble() / clients
        }
        fun of(round: (Earnings) -> EarningRound) = all.map(round).let { r ->
            Figures(r.sumOf { it.orders }, r.sumOf { it.completed }, r.sumOf { it.cancelled }, r.sumOf { it.clients })
        }
        val c = of { it.current }
        val p = of { it.previous }
        fun row(@StringRes label: Int, value: String, previous: String, change: String?, sub: String? = null) = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(0, 10)
            addView(ctx.vertical {
                addView(ctx.text(getString(label), 14, UiColors.Title))
                sub?.let { addView(ctx.text(it, 11, UiColors.Grey)) }
            }, lp(0, WRAP, 1f))
            addView(ctx.vertical {
                gravity = Gravity.END
                addView(ctx.text(value, 16, UiColors.Title, bold = true, maxLines = 1))
                addView(ctx.text(getString(R.string.ern_previous_value, previous) + (change?.let { "  $it" } ?: ""), 12, UiColors.Grey, maxLines = 1))
            })
        }
        fun triple(f: Figures) = "${f.orders} / ${f.completed} / ${f.cancelled}"
        fun avg(v: Double) = "%.2f".format(Locale.US, v)
        return ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 16)
            padDp(16, 14, 16, 6)
            addView(ctx.text(getString(R.string.ern_data_analyze), 16, UiColors.Title, bold = true))
            addView(row(R.string.ord_count, triple(c), triple(p), change(c.orders.toDouble(), p.orders.toDouble()), getString(R.string.ord_count_parts)))
            addView(ctx.divider())
            addView(row(R.string.ord_clients, c.clients.toString(), p.clients.toString(), change(c.clients.toDouble(), p.clients.toDouble())))
            addView(ctx.divider())
            addView(row(R.string.cli_average, avg(c.average), avg(p.average), change(c.average, p.average), getString(R.string.cli_average_sub)))
        }
    }

    /** "+12.5%" / "-3.0%" against the previous round, or null when it had nothing. */
    private fun change(now: Double, before: Double): String? =
        if (before <= 0.0) null else "%+.1f%%".format(Locale.US, (now - before) / before * 100)

    private fun money(c: SaleCurrency, v: Double) =
        c.symbol + NumberFormat.getNumberInstance(Locale.US).apply { minimumFractionDigits = 2; maximumFractionDigits = 2 }.format(v)

    private fun showRangeSheet() = optionSheet(SHEET_RANGE, R.string.sum_period, SummaryRange.entries.map { getString(it.label()) },
        SummaryRange.entries.indexOf(vm.state.value.range)) { vm.setRange(SummaryRange.entries[it]) }

    private fun showUnitSheet() = optionSheet(SHEET_UNIT, R.string.pst_unit, CountUnit.entries.map { getString(it.label()) },
        CountUnit.entries.indexOf(vm.state.value.unit)) { vm.setUnit(CountUnit.entries[it]) }

    private fun showCurrencySheet() = optionSheet(SHEET_CURRENCY, R.string.ern_currency, CURRENCIES.map { it.name },
        CURRENCIES.indexOf(vm.state.value.currency)) { vm.setCurrency(CURRENCIES[it]) }

    private fun optionSheet(kind: Int, @StringRes title: Int, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val ctx = requireContext()
        sheetOpen = kind
        lateinit var sheet: Dialog
        val content = ctx.vScroll(ctx.vertical {
            padDp(0, 8, 0, 16)
            addView(ctx.text(getString(title), 16, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            options.forEachIndexed { i, label ->
                val on = i == selected
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    padDp(16, 14)
                    background = selectable(ctx)
                    addView(ctx.text(label, 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 20), lp(ctx.dp(20), ctx.dp(20)))
                    onClick { onPick(i); sheet.dismiss() }
                })
            }
        })
        sheet = track(ctx.bottomSheet(content) { sheetOpen = SHEET_NONE })
    }

    companion object {
        /** Navigation argument: the [StatsMenuItem] name (EARNING or ORDERS). */
        const val ARG_ITEM = "item"
        private const val KEY_SHEET = "ern_sheet"
        private const val SHEET_NONE = 0
        private const val SHEET_RANGE = 1
        private const val SHEET_UNIT = 2
        private const val SHEET_CURRENCY = 3
        private const val SHEET_STATUS = 4
        private const val SHEET_REGION = 5
        private val PREVIOUS_COLOR get() = tone(0xFFA0A7B1.toInt())
        /** In the order asked for: RMB, USD. */
        private val CURRENCIES = listOf(SaleCurrency.RMB, SaleCurrency.USD)
    }
}

@StringRes
private fun StatsOrderStatus.label(): Int = when (this) {
    StatsOrderStatus.SUBMITTED -> R.string.ord_status_submitted
    StatsOrderStatus.ACCEPTED -> R.string.ord_status_accepted
    StatsOrderStatus.WAITING -> R.string.ord_status_waiting
    StatsOrderStatus.DELIVERING -> R.string.ord_status_delivering
    StatsOrderStatus.COMPLETED -> R.string.ord_status_completed
    StatsOrderStatus.CANCELED -> R.string.ord_status_canceled
}

/** Badge (text, background) colours. */
private fun StatsOrderStatus.colors(): Pair<Int, Int> = when (this) {
    StatsOrderStatus.SUBMITTED -> UiColors.Blue to UiColors.SoftBlue
    StatsOrderStatus.ACCEPTED -> tone(0xFF6D28D9.toInt()) to tone(0xFFF1EAFE.toInt())
    StatsOrderStatus.WAITING -> tone(0xFFB26A00.toInt()) to tone(0xFFFFF4E0.toInt())
    StatsOrderStatus.DELIVERING -> tone(0xFF0E7490.toInt()) to tone(0xFFE0F5F9.toInt())
    StatsOrderStatus.COMPLETED -> tone(0xFF15803D.toInt()) to tone(0xFFE7F6EC.toInt())
    StatsOrderStatus.CANCELED -> UiColors.Grey to UiColors.PageGrey
}

@StringRes
private fun EarningMetric.label(): Int = when (this) {
    EarningMetric.SALE_PRICE -> R.string.ern_sale_price
    EarningMetric.DELIVERY_FEE -> R.string.ern_delivery_fee
    EarningMetric.ORDERS -> R.string.ord_metric_orders
    EarningMetric.TURNOVER -> R.string.ord_metric_turnover
}

@HiltViewModel
class EarningStatsViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    stats: StatsRepository,
) : ViewModel() {
    private val repo = stats.session()
    /** Offline strip / failure box for the figures this page shows. */
    val sync = repo.status

    /** Fetches this page's figures again (Retry). */
    fun retry() = repo.refresh()

    /** Only the Orders page needs its order list. */
    private val isOrders = saved.get<String>(EarningStatsFragment.ARG_ITEM).let {
        it == StatsMenuItem.ORDERS.name || it == StatsMenuItem.CLIENTS.name
    }
    /** Clients has no currency setting: its figures and order list cover both currencies. */
    private val isClients = saved.get<String>(EarningStatsFragment.ARG_ITEM) == StatsMenuItem.CLIENTS.name

    data class State(val tab: Int, val range: SummaryRange, val unit: CountUnit, val currency: SaleCurrency,
                     val showPrevious: Boolean, val showCurrent: Boolean, val data: Earnings,
                     val metric: EarningMetric, val list: List<EarningDay>,
                     val orderStatus: StatsOrderStatus?, val orderQuery: String, val orders: List<StatsOrder>,
                     /** Clients: the figures in every currency. */
                     val allCurrencies: List<Earnings>,
                     val clientRegion: String?, val clientQuery: String, val clients: List<StatsClient>)

    private val _state = MutableStateFlow(load(
        saved[KEY_TAB] ?: 0,
        saved.get<String>(KEY_RANGE)?.let { runCatching { SummaryRange.valueOf(it) }.getOrNull() } ?: SummaryRange.LAST_7_DAYS,
        saved.get<String>(KEY_UNIT)?.let { runCatching { CountUnit.valueOf(it) }.getOrNull() } ?: CountUnit.BY_DAY,
        saved.get<String>(KEY_CURRENCY)?.let { runCatching { SaleCurrency.valueOf(it) }.getOrNull() } ?: SaleCurrency.RMB,
        saved[KEY_PREV] ?: true, saved[KEY_CUR] ?: true,
    ))
    val state: StateFlow<State> = _state.asStateFlow()

    private fun load(tab: Int, range: SummaryRange, unit: CountUnit, currency: SaleCurrency, prev: Boolean, cur: Boolean) =
        State(tab, range, unit, currency, prev, cur, repo.earnings(range, unit, currency),
            saved.get<String>(KEY_METRIC)?.let { runCatching { EarningMetric.valueOf(it) }.getOrNull() } ?: EarningMetric.SALE_PRICE,
            repo.earningDays(range, currency),
            saved.get<String>(KEY_O_STATUS)?.let { runCatching { StatsOrderStatus.valueOf(it) }.getOrNull() },
            saved[KEY_O_QUERY] ?: "",
            when {
                isClients -> SaleCurrency.entries.flatMap { repo.orderList(range, it) }.sortedByDescending { it.time }
                isOrders -> repo.orderList(range, currency)
                else -> emptyList()
            },
            if (isClients) SaleCurrency.entries.map { repo.earnings(range, unit, it) } else emptyList(),
            saved[KEY_C_REGION], saved[KEY_C_QUERY] ?: "",
            if (isClients) repo.clientList(range) else emptyList())

    private fun reload(s: State) = load(s.tab, s.range, s.unit, s.currency, s.showPrevious, s.showCurrent)

    init {
        // Figures arrive (or are fetched again): show them.
        viewModelScope.launch { repo.changes.drop(1).collect { _state.value = reload(_state.value) } }
    }

    private fun update(s: State) {
        saved[KEY_TAB] = s.tab
        saved[KEY_RANGE] = s.range.name
        saved[KEY_UNIT] = s.unit.name
        saved[KEY_CURRENCY] = s.currency.name
        saved[KEY_PREV] = s.showPrevious
        saved[KEY_CUR] = s.showCurrent
        saved[KEY_METRIC] = s.metric.name
        _state.value = s
    }

    fun setClientRegion(r: String?) {
        saved[KEY_C_REGION] = r
        _state.value = _state.value.copy(clientRegion = r)
    }

    fun setClientQuery(q: String) {
        if (q == _state.value.clientQuery) return
        saved[KEY_C_QUERY] = q
        _state.value = _state.value.copy(clientQuery = q)
    }

    fun setOrderStatus(st: StatsOrderStatus?) {
        saved[KEY_O_STATUS] = st?.name
        _state.value = _state.value.copy(orderStatus = st)
    }

    fun setOrderQuery(q: String) {
        if (q == _state.value.orderQuery) return
        saved[KEY_O_QUERY] = q
        _state.value = _state.value.copy(orderQuery = q)
    }

    fun setMetric(m: EarningMetric) = update(_state.value.copy(metric = m))
    fun setTab(t: Int) = update(_state.value.copy(tab = t))
    fun setRange(r: SummaryRange) = update(reload(_state.value.copy(range = r)))
    fun setUnit(u: CountUnit) = update(reload(_state.value.copy(unit = u)))
    fun setCurrency(c: SaleCurrency) = update(reload(_state.value.copy(currency = c)))

    /** At least one round stays shown. */
    fun togglePrevious() = _state.value.let { if (it.showCurrent || !it.showPrevious) update(it.copy(showPrevious = !it.showPrevious)) }
    fun toggleCurrent() = _state.value.let { if (it.showPrevious || !it.showCurrent) update(it.copy(showCurrent = !it.showCurrent)) }

    private companion object {
        const val KEY_TAB = "tab"
        const val KEY_RANGE = "range"
        const val KEY_UNIT = "unit"
        const val KEY_CURRENCY = "currency"
        const val KEY_PREV = "show_prev"
        const val KEY_CUR = "show_cur"
        const val KEY_METRIC = "metric"
        const val KEY_O_STATUS = "o_status"
        const val KEY_O_QUERY = "o_query"
        const val KEY_C_REGION = "c_region"
        const val KEY_C_QUERY = "c_query"
    }
}
