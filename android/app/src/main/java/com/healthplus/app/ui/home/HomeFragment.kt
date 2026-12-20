package com.healthplus.app.ui.home

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.widget.PopupMenu
import androidx.fragment.app.viewModels
import com.healthplus.app.R
import com.healthplus.app.domain.DateRange
import com.healthplus.app.domain.OrderSeries
import com.healthplus.app.domain.OrderStats
import com.healthplus.app.domain.ProductQuestion
import com.healthplus.app.core.ApiResult
import com.healthplus.app.ui.store.toastFailure
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.store.toast
import com.healthplus.app.ui.store.textDialog
import com.healthplus.app.domain.QuestionStatus
import com.healthplus.app.domain.SalesStats
import com.healthplus.app.domain.ShopInfo
import com.healthplus.app.domain.ShopOverview
import com.healthplus.app.ui.common.showTooltip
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
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.loadFailedBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.offlineStrip
import com.healthplus.app.ui.kit.showOffline
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.ShimmerKind
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.shimmer
import com.healthplus.app.ui.kit.shimmerChart
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.asCard
import com.healthplus.app.ui.kit.brandGradient
import com.healthplus.app.ui.kit.elevate
import com.healthplus.app.ui.kit.iconBadge
import com.healthplus.app.ui.kit.spring
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.tinted
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.MainTab
import com.healthplus.app.ui.main.PageFrame
import dagger.hilt.android.AndroidEntryPoint
import com.healthplus.app.ui.kit.tone

/**
 * Home: the white header shows the shop name and shop balance; the page shows order status,
 * sales status, shop info and product questions (from shops-service).
 */
@AndroidEntryPoint
class HomeFragment : MainPageFragment() {
    private val vm: HomeViewModel by viewModels()
    override val selectedTab get() = MainTab.HOME
    override val selectedItem get() = DrawerItem.HOME

    private lateinit var balance: android.widget.TextView
    private lateinit var heroBox: android.widget.FrameLayout
    private lateinit var title: android.widget.TextView
    private lateinit var orderBox: FrameLayout
    private lateinit var salesBox: FrameLayout
    private lateinit var shopBox: FrameLayout
    private lateinit var questionsBox: FrameLayout
    private lateinit var orderRange: android.widget.TextView
    private lateinit var salesRange: android.widget.TextView
    private var openMessageId: Long? = null
    private var messageOpen = false
    private var statsFailed = false
    private var salesFailed = false

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        openMessageId = savedInstanceState?.getLong(KEY_MESSAGE, -1L)?.takeIf { it >= 0 }
        balance = ctx.text(getString(R.string.balance_unknown), 15, UiColors.Blue, bold = true)
        val balanceBox = ctx.vertical {
            gravity = Gravity.END
            addView(ctx.text(getString(R.string.shop_balance), 11, UiColors.Grey), lp(WRAP, WRAP))
            addView(balance, lp(WRAP, WRAP))
        }
        // Staff whose role has no wallet access do not see the balance.
        val access = com.healthplus.app.data.store.RoleAccess
        val header = whiteHeader(getString(R.string.tab_home), actions = if (access.balance) listOf(balanceBox) else emptyList())
        title = header.title!!
        frame.setHeader(header.view)

        orderBox = ctx.frame(); salesBox = ctx.frame(); shopBox = ctx.frame(); questionsBox = ctx.frame()
        orderRange = rangeSelector(vm::setRange)
        salesRange = rangeSelector(vm::setSalesRange)
        heroBox = ctx.frame()
        val page = ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            padDp(16, 14, 16, 16)
            addView(heroBox, lp())
            if (access.homeOrders) addView(section(R.string.order_status, orderRange, orderBox), lp().apply { topMargin = ctx.dp(16) })
            if (access.homeSales) addView(section(R.string.sales_status, salesRange, salesBox), lp().apply { topMargin = ctx.dp(14) })
            addView(section(R.string.shop_info, null, shopBox), lp().apply { topMargin = ctx.dp(14) })
            if (access.homeQuestions) addView(section(R.string.product_questions, null, questionsBox), lp().apply { topMargin = ctx.dp(14) })
        }
        val offline = ctx.offlineStrip(vm::retry)
        val scroll = ctx.vScroll(ctx.vertical {
            addView(offline, lp())
            addView(page, lp())
        }).apply { setBackgroundColor(UiColors.PageGrey) }
        frame.hideNavWhileScrolling(scroll)
        val failed = ctx.loadFailedBox(onRetry = vm::retry).apply { visibility = View.GONE }
        showDashboardSkeleton()
        frame.setBody(ctx.frame {
            addView(scroll, flp())
            addView(failed, flp(MATCH, WRAP, Gravity.CENTER))
        })

        collect(kotlinx.coroutines.flow.combine(vm.overview, vm.overviewFailure) { o, f -> o to f }) { (shop, failure) ->
            failed.visibility = if (shop == null && failure != null) View.VISIBLE else View.GONE
            scroll.visibility = if (shop == null && failure != null) View.INVISIBLE else View.VISIBLE
            if (shop != null) renderShop(shop)
        }
        collect(vm.offlineSince) { offline.showOffline(it) }
        collect(vm.range) { orderRange.text = getString(it.label) }
        collect(vm.salesRange) { salesRange.text = getString(it.label) }
        collect(kotlinx.coroutines.flow.combine(vm.stats, vm.range, vm.series, vm.statsFailed) { s, r, se, f -> Triple(s, r, se) to f }) { (t, f) ->
            statsFailed = f
            renderOrders(t.first, t.second, t.third)
        }
        collect(kotlinx.coroutines.flow.combine(vm.salesStats, vm.salesRange, vm.salesFailed) { s, r, f -> Triple(s, r, f) }) { (s, r, f) ->
            salesFailed = f
            renderSales(s, r)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(KEY_MESSAGE, openMessageId ?: -1L)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        messageOpen = false
    }

    private fun renderShop(shop: ShopOverview) {
        title.text = shop.info.name
        balance.text = shop.balance
        heroBox.removeAllViews()
        heroBox.addView(hero(shop), com.healthplus.app.ui.kit.flp(MATCH, WRAP))
        shopBox.removeAllViews()
        shopBox.addView(shopInfo(shop.info))
        questionsBox.removeAllViews()
        questionsBox.addView(questions(shop.questions))
        shop.questions.firstOrNull { it.id == openMessageId }?.let { openMessage(it) }
    }

    /** Gradient card at the top: shop name, balance, rating, products and today's visitors. */
    private fun hero(shop: ShopOverview): View {
        val ctx = requireContext()
        val info = shop.info
        return ctx.vertical {
            background = ctx.brandGradient(22)
            elevate(4)
            padDp(20, 18, 20, 18)
            addView(ctx.horizontal {
                addView(ctx.iconBadge(R.drawable.ic_tb_building_store, UiColors.OnColor, 0x33FFFFFF, 40, 22, radiusDp = 12))
                addView(ctx.text(info.name, 16, UiColors.OnColor, bold = true, maxLines = 2), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(12) })
            })
            if (com.healthplus.app.data.store.RoleAccess.balance) {
                addView(ctx.text(getString(R.string.shop_balance), 12, 0xCCFFFFFF.toInt()), lp().apply { topMargin = ctx.dp(16) })
                addView(ctx.text(shop.balance, 28, UiColors.OnColor, bold = true, maxLines = 1))
            }
            addView(ctx.horizontal {
                fun stat(label: Int, value: String) = ctx.vertical {
                    padDp(12, 8)
                    background = ctx.roundedDp(0x26FFFFFF, 14)
                    addView(ctx.text(value, 15, UiColors.OnColor, bold = true, maxLines = 1))
                    addView(ctx.text(getString(label), 11, 0xCCFFFFFF.toInt(), maxLines = 1))
                }
                addView(stat(R.string.shop_rating, "★ ${info.rating}"), lp(0, WRAP, 1f))
                addView(stat(R.string.shop_products, info.productsCurrent.toString()), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(8) })
                addView(stat(R.string.visitors_today, (info.visitorsWired + info.visitorsMobile).toString()), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(8) })
            }, lp().apply { topMargin = ctx.dp(14) })
        }
    }

    /** White rounded card: title on the left, an optional control (date range) at the right, then [content]. */
    private fun section(@StringRes title: Int, trailing: View?, content: View): View {
        val ctx = requireContext()
        return ctx.vertical {
            asCard(18, 1)
            padDp(18, 16, 18, 18)
            addView(ctx.horizontal {
                addView(View(ctx).apply { background = ctx.roundedDp(UiColors.Blue, 2) }, lp(ctx.dp(4), ctx.dp(18)).apply { rightMargin = ctx.dp(10) })
                addView(ctx.text(getString(title), 16, UiColors.Title, bold = true), lp(0, WRAP, 1f))
                trailing?.let { addView(it) }
            })
            addView(content, lp().apply { topMargin = ctx.dp(12) })
        }
    }

    /** Small "This week ▾" selector opening a menu of date ranges. */
    private fun rangeSelector(onSelect: (DateRange) -> Unit): android.widget.TextView {
        val ctx = requireContext()
        return ctx.text("", 12, UiColors.Title, maxLines = 1) {
            background = ctx.roundedDp(UiColors.SoftBlue, 20)
            setTextColor(UiColors.Blue)
            padDp(12, 5, 6, 5)
            setCompoundDrawables(null, null, ctx.tinted(R.drawable.ic_tb_chevron_down, UiColors.Blue, 16), null)
            onClick {
                PopupMenu(ctx, this).apply {
                    DateRange.entries.forEachIndexed { i, r -> menu.add(0, i, i, getString(r.label)) }
                    setOnMenuItemClickListener { onSelect(DateRange.entries[it.itemId]); true }
                }.show()
            }
        }
    }

    private fun renderOrders(stats: OrderStats?, range: DateRange, series: Set<OrderSeries>) {
        val ctx = requireContext()
        orderBox.removeAllViews()
        orderBox.addView(ctx.vertical {
            addView(ctx.horizontal {
                OrderSeries.entries.forEachIndexed { i, s ->
                    if (i > 0) addView(ctx.spring())
                    addView(ctx.horizontal {
                        gravity = Gravity.CENTER_VERTICAL
                        padDp(0, 8)
                        val on = s in series
                        // Square check (18 dp) in the series colour, right next to its label.
                        addView(ctx.frame {
                            background = ctx.roundedDp(if (on) s.color else UiColors.White, 4, s.color, 1.5f)
                            if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.OnColor, 14), flp(dp(14), dp(14), Gravity.CENTER))
                        }, lp(ctx.dp(18), ctx.dp(18)))
                        addView(ctx.text(getString(s.label), 14), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(6) })
                        contentDescription = getString(s.label)
                        onClick { vm.toggleSeries(s) }
                    })
                }
            })
            if (stats == null || stats.range != range) {
                addView(if (statsFailed) ctx.loadFailedBox(onRetry = vm::retry) else loadingBox(), lp(MATCH, ctx.dp(180)))
                return@vertical
            }
            val shown = OrderSeries.entries.filter { it in series }
            addView(LineChartView(ctx).apply {
                set(stats.points.map { it.label },
                    shown.map { s -> ChartLine(s.color, stats.points.map { it.counts.getValue(s).toDouble() }) },
                    shown.joinToString(prefix = "Order chart: ") { "${it.name.lowercase()} ${stats.totals.getValue(it).orders}" })
            }, lp(MATCH, ctx.dp(190)).apply { topMargin = ctx.dp(8) })
            OrderSeries.entries.forEach { s ->
                addView(ctx.divider(verticalMarginDp = 4))
                val t = stats.totals.getValue(s)
                // Total = orders + products.
                addView(totalRow(s.totalsTitle, s.tip, (t.orders + t.products).toString(), titleColor = s.color))
                addView(ctx.horizontal {
                    gravity = Gravity.END
                    padDp(0, 0, 12, 0)
                    addView(smallFigure(R.string.orders_count, t.orders))
                    addView(smallFigure(R.string.products_count, t.products), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(16) })
                })
            }
            addView(ctx.divider(verticalMarginDp = 4))
            addView(totalRow(R.string.delivery_fee, R.string.tip_delivery_fee, stats.deliveryFee))
            addView(totalRow(R.string.unpaid_delivery, R.string.tip_unpaid_delivery,
                resources.getQuantityString(R.plurals.orders_n, stats.unpaidDeliveryOrders, stats.unpaidDeliveryOrders)))
            addView(totalRow(R.string.free_delivery, R.string.tip_free_delivery,
                resources.getQuantityString(R.plurals.orders_n, stats.freeDeliveryOrders, stats.freeDeliveryOrders)))
        })
    }

    private fun renderSales(stats: SalesStats?, range: DateRange) {
        val ctx = requireContext()
        salesBox.removeAllViews()
        if (stats == null || stats.range != range) {
            salesBox.addView(if (salesFailed) ctx.loadFailedBox(onRetry = vm::retry) else loadingBox(), FrameLayout.LayoutParams(MATCH, ctx.dp(180)))
            return
        }
        salesBox.addView(ctx.vertical {
            addView(LineChartView(ctx).apply {
                set(stats.points.map { it.label }, listOf(ChartLine(UiColors.Blue, stats.points.map { it.amount })),
                    "Sales chart: ${stats.turnover}") { v ->
                    if (v >= 1000) {
                        val k = v / 1000
                        (if (k % 1.0 == 0.0) k.toLong().toString() else "%.1f".format(k)) + "k"
                    } else v.toLong().toString()
                }
            }, lp(MATCH, ctx.dp(190)))
            addView(ctx.divider(verticalMarginDp = 4))
            val period = if (stats.periodStart == stats.periodEnd) stats.periodStart else "${stats.periodStart} ~ ${stats.periodEnd}"
            addView(totalRow(R.string.date_period, R.string.tip_date_period, period, valueSp = 12, valueBold = false))
            addView(totalRow(R.string.turnover, R.string.tip_turnover, stats.turnover))
            addView(ctx.horizontal {
                gravity = Gravity.END
                padDp(0, 0, 12, 0)
                addView(smallFigure(R.string.orders_count, stats.orders))
            })
        })
    }

    private fun loadingBox(): View = requireContext().shimmerChart(180)

    private fun showDashboardSkeleton() {
        val ctx = requireContext()
        heroBox.removeAllViews()
        heroBox.addView(ctx.shimmer(ShimmerKind.PROFILE), flp(MATCH, WRAP))
        if (orderBox.childCount == 0) orderBox.addView(ctx.shimmerChart(180), flp(MATCH, WRAP))
        if (salesBox.childCount == 0) salesBox.addView(ctx.shimmerChart(180), flp(MATCH, WRAP))
        shopBox.removeAllViews()
        shopBox.addView(ctx.shimmer(ShimmerKind.PROFILE))
        questionsBox.removeAllViews()
        questionsBox.addView(ctx.shimmer(ShimmerKind.LIST, 3))
    }

    /** Title with a "!" info tip on the left, the total (bold) at the far right. */
    private fun totalRow(@StringRes title: Int, @StringRes tip: Int, value: String, titleColor: Int = UiColors.Title,
                         valueSp: Int = 16, valueBold: Boolean = true): View {
        val ctx = requireContext()
        return ctx.horizontal {
            addView(ctx.text(getString(title), 14, titleColor, bold = true))
            addView(infoTip(tip))
            addView(ctx.spring())
            addView(ctx.text(value, valueSp, UiColors.Title, bold = valueBold, maxLines = 1) { padDp(8, 0, 12, 0) })
        }
    }

    private fun smallFigure(@StringRes label: Int, value: Int): View {
        val ctx = requireContext()
        return ctx.horizontal {
            addView(ctx.text(getString(label), 12, UiColors.Grey))
            addView(ctx.text(value.toString(), 13, UiColors.Title, bold = true), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(6) })
        }
    }

    /** Small "!" in a circle; tapping it shows [text] in a tooltip. */
    private fun infoTip(@StringRes text: Int): View {
        val ctx = requireContext()
        val explanation = getString(text)
        return ctx.frame {
            padDp(4)
            contentDescription = explanation
            addView(ctx.icon(R.drawable.ic_tb_alert_circle, UiColors.Grey, 16), flp(dp(16), dp(16)))
            onClick { ctx.showTooltip(this@frame, explanation) }
        }
    }

    /** Shop info: contacts, products (permitted / current, in use), stock status and today's visitors. */
    private fun shopInfo(info: ShopInfo): View {
        val ctx = requireContext()
        val green = tone(0xFF2E9E5B.toInt())
        return ctx.vertical {
            listOf(
                R.string.shop_owner to info.owner, R.string.shop_phone to info.phone, R.string.shop_address to info.address,
                R.string.shop_hours to info.hours, R.string.shop_rating to "★ ${info.rating}",
            ).forEach { (label, value) ->
                addView(ctx.horizontal {
                    gravity = Gravity.TOP
                    addView(ctx.text(getString(label), 14, UiColors.Grey), lp(0, WRAP, 0.3f))
                    addView(ctx.text(value, 14, UiColors.Title), lp(0, WRAP, 0.7f))
                }, lp().apply { bottomMargin = ctx.dp(8) })
            }
            addView(subHeading(R.string.shop_products))
            addView(ctx.horizontal {
                addView(ctx.icon(R.drawable.ic_tb_package, UiColors.Blue, 20))
                addView(ctx.vertical {
                    addView(ctx.text(getString(R.string.products_permitted_current, info.productsCurrent, info.productsPermitted), 15, UiColors.Title, bold = true))
                    addView(ctx.text(getString(R.string.products_permitted_current_hint), 12, UiColors.Grey))
                }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(8) })
                val inUse = info.productsInUse
                addView(ctx.icon(if (inUse) R.drawable.ic_tb_circle_check else R.drawable.ic_tb_player_pause, if (inUse) green else UiColors.Grey, 20))
                addView(ctx.text(getString(if (inUse) R.string.in_use else R.string.not_in_use), 13, if (inUse) green else UiColors.Grey) {
                    padDp(4, 0, 12, 0)
                })
            })
            addView(subHeading(R.string.stock_status))
            addView(ctx.horizontal {
                addView(figure(R.drawable.ic_tb_trending_down, tone(0xFFE09A2B.toInt()), R.string.stock_low, info.lowStock), lp(0, WRAP, 1f))
                addView(figure(R.drawable.ic_tb_shopping_cart_off, UiColors.PanelRed, R.string.stock_out, info.outOfStock), lp(0, WRAP, 1f))
            })
            addView(subHeading(R.string.visitors_today, info.visitorsWired + info.visitorsMobile))
            addView(figure(R.drawable.ic_tb_plug, UiColors.Blue, R.string.visitors_wired, info.visitorsWired))
            addView(figure(R.drawable.ic_tb_antenna_bars_5, UiColors.Blue, R.string.visitors_mobile, info.visitorsMobile),
                lp().apply { topMargin = ctx.dp(8) })
        }
    }

    private fun subHeading(@StringRes title: Int, total: Int? = null): View {
        val ctx = requireContext()
        return ctx.vertical {
            addView(ctx.divider(verticalMarginDp = 4))
            addView(ctx.horizontal {
                addView(ctx.text(getString(title), 14, UiColors.Title, bold = true), lp(0, WRAP, 1f))
                if (total != null) addView(ctx.text(total.toString(), 14, UiColors.Title, bold = true) { padDp(0, 0, 12, 0) })
            })
            layoutParams = lp().apply { topMargin = ctx.dp(4); bottomMargin = ctx.dp(8) }
        }
    }

    private fun figure(@DrawableRes icon: Int, tint: Int, @StringRes label: Int, value: Int): View {
        val ctx = requireContext()
        return ctx.horizontal {
            val soft = android.graphics.Color.argb(28, android.graphics.Color.red(tint), android.graphics.Color.green(tint), android.graphics.Color.blue(tint))
            addView(ctx.iconBadge(icon, tint, soft, 34, 18, radiusDp = 10))
            addView(ctx.text(getString(label), 13, UiColors.Grey), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(10) })
            addView(ctx.text(value.toString(), 15, UiColors.Title, bold = true) { padDp(0, 0, 12, 0) })
        }
    }

    /** Users' product questions; tapping one opens it over the main area. */
    private fun questions(list: List<ProductQuestion>): View {
        val ctx = requireContext()
        if (list.isEmpty()) return ctx.text(getString(R.string.no_questions), 14, UiColors.Grey)
        return ctx.vertical {
            list.forEachIndexed { i, q ->
                if (i > 0) addView(ctx.divider())
                addView(ctx.vertical {
                    padDp(0, 10)
                    background = com.healthplus.app.ui.kit.selectable(ctx)
                    onClick { openMessage(q) }
                    addView(messageHeader(q))
                    addView(ctx.text(q.content, 14, UiColors.Title, maxLines = 2), lp().apply { topMargin = ctx.dp(4) })
                })
            }
        }
    }

    /** Status chip, user name, age and date/time on one line. */
    private fun messageHeader(q: ProductQuestion): View {
        val ctx = requireContext()
        val (fg, bg) = q.status.colors
        return ctx.horizontal {
            addView(ctx.text(getString(q.status.label), 11, fg, bold = true, maxLines = 1) {
                background = ctx.roundedDp(bg, 4)
                padDp(6, 2)
            })
            addView(ctx.text(q.userName, 13, UiColors.Title, bold = true), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(8) })
            q.userAge?.let { age ->
                addView(ctx.text(resources.getQuantityString(R.plurals.age_n, age, age), 12, UiColors.Grey), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(8) })
            }
            addView(ctx.text(q.askedAt, 12, UiColors.Grey, maxLines = 1), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(8) })
        }
    }

    /** The whole message as a modal over the main area (tap the backdrop or X to close). */
    private fun openMessage(q: ProductQuestion) {
        val ctx = requireContext()
        if (messageOpen) return
        messageOpen = true
        openMessageId = q.id
        val content = ctx.vertical {
            addView(ctx.horizontal {
                padDp(16, 4, 4, 0)
                addView(ctx.text(q.product, 18, UiColors.Title, bold = true), lp(0, WRAP, 1f))
                addView(ctx.iconButton(R.drawable.ic_tb_x, UiColors.Title, getString(R.string.close)) { closeModals() })
            })
            addView(ctx.vScroll(ctx.vertical {
                padDp(16, 8)
                addView(messageHeader(q))
                addView(ctx.divider(verticalMarginDp = 16))
                addView(ctx.text(q.content, 16, UiColors.Title) { setLineSpacing(0f, 1.3f) })
                // The shop's answer, shown to every shopper on the product page.
                q.answer?.let { a ->
                    addView(ctx.vertical {
                        padDp(12, 10)
                        background = ctx.roundedDp(UiColors.SoftTeal, 12)
                        addView(ctx.text(getString(R.string.qa_your_answer, q.answeredAt ?: ""), 12, UiColors.Teal, bold = true))
                        addView(ctx.text(a, 15, UiColors.Title) { setLineSpacing(0f, 1.2f) }, lp().apply { topMargin = ctx.dp(4) })
                    }, lp().apply { topMargin = ctx.dp(16) })
                }
            }), lp(MATCH, 0, 1f))
            addView(questionActions(q), lp().apply { setMargins(ctx.dp(16), ctx.dp(8), ctx.dp(16), ctx.dp(14)) })
        }
        showModal(content) {
            openMessageId = null
            messageOpen = false
        }
    }

    /** Answer (or edit the answer); before answering, mark it taken on or under discussion. */
    private fun questionActions(q: ProductQuestion): View {
        val ctx = requireContext()
        fun button(label: Int, primary: Boolean, action: () -> Unit) = ctx.text(getString(label), 13,
            if (primary) UiColors.OnColor else UiColors.Title, bold = primary, maxLines = 1) {
            gravity = Gravity.CENTER
            padDp(14, 0)
            background = if (primary) ctx.pressable(UiColors.Blue, 17) else ctx.pressable(UiColors.White, 17, UiColors.Border)
            onClick(action)
        }
        return ctx.horizontal {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            fun add(v: View) = addView(v, lp(WRAP, ctx.dp(34)).apply { leftMargin = ctx.dp(8) })
            if (q.answer == null) {
                if (q.status == QuestionStatus.PENDING) add(button(R.string.qa_accept, false) { changeStatus(q, QuestionStatus.ACCEPTED) })
                if (q.status != QuestionStatus.DISCUSSING) add(button(R.string.qa_discussing, false) { changeStatus(q, QuestionStatus.DISCUSSING) })
            }
            add(button(if (q.answer == null) R.string.qa_answer else R.string.qa_edit_answer, true) { answer(q) })
        }
    }

    private fun answer(q: ProductQuestion) {
        val ctx = requireContext()
        track(ctx.textDialog(
            getString(if (q.answer == null) R.string.qa_answer else R.string.qa_edit_answer), q.product, getString(R.string.qa_answer_hint),
            getString(R.string.qa_send), getString(R.string.qa_too_short), initial = q.answer.orEmpty(), maxLength = 2000,
        ) { text -> vm.answerQuestion(q.id, text) { r -> if (r is ApiResult.Success) { closeModals(); ctx.toast(R.string.qa_answered) } else ctx.toastFailure(r) } })
    }

    private fun changeStatus(q: ProductQuestion, status: QuestionStatus) {
        val ctx = requireContext()
        vm.setQuestionStatus(q.id, status) { r -> if (r is ApiResult.Success) { closeModals(); ctx.toast(R.string.bo_done) } else ctx.toastFailure(r) }
    }

    private companion object {
        const val KEY_MESSAGE = "open_message"
    }
}

@get:StringRes
val DateRange.label: Int
    get() = when (this) {
        DateRange.TODAY -> R.string.range_today
        DateRange.LAST_7_DAYS -> R.string.range_last_7_days
        DateRange.THIS_WEEK -> R.string.range_this_week
        DateRange.THIS_MONTH -> R.string.range_this_month
        DateRange.LAST_30_DAYS -> R.string.range_last_30_days
    }

@get:StringRes
private val OrderSeries.label: Int
    get() = when (this) {
        OrderSeries.SUBMITTED -> R.string.series_submit
        OrderSeries.COMPLETED -> R.string.series_complete
        OrderSeries.CANCELED -> R.string.series_cancel
    }

@get:StringRes
private val OrderSeries.totalsTitle: Int
    get() = when (this) {
        OrderSeries.SUBMITTED -> R.string.submitted_orders
        OrderSeries.COMPLETED -> R.string.completed_orders
        OrderSeries.CANCELED -> R.string.canceled_orders
    }

@get:StringRes
private val OrderSeries.tip: Int
    get() = when (this) {
        OrderSeries.SUBMITTED -> R.string.tip_submitted
        OrderSeries.COMPLETED -> R.string.tip_completed
        OrderSeries.CANCELED -> R.string.tip_canceled
    }

private val OrderSeries.color: Int
    get() = when (this) {
        OrderSeries.SUBMITTED -> tone(0xFF2563EB.toInt())
        OrderSeries.COMPLETED -> tone(0xFF2E9E5B.toInt())
        OrderSeries.CANCELED -> tone(0xFFE57373.toInt())
    }

@get:StringRes
private val QuestionStatus.label: Int
    get() = when (this) {
        QuestionStatus.PENDING -> R.string.question_pending
        QuestionStatus.ACCEPTED -> R.string.question_accepted
        QuestionStatus.DISCUSSING -> R.string.question_discussing
        QuestionStatus.RESOLVED -> R.string.question_resolved
    }

/** Chip colours: text and background. */
private val QuestionStatus.colors: Pair<Int, Int>
    get() = when (this) {
        QuestionStatus.PENDING -> tone(0xFFB26A00.toInt()) to tone(0xFFFFF3E0.toInt())
        QuestionStatus.ACCEPTED -> tone(0xFF2563EB.toInt()) to tone(0xFFE8F0FE.toInt())
        QuestionStatus.DISCUSSING -> tone(0xFF7B3FC4.toInt()) to tone(0xFFF3EAFD.toInt())
        QuestionStatus.RESOLVED -> tone(0xFF2E7D4F.toInt()) to tone(0xFFE6F4EC.toInt())
    }

