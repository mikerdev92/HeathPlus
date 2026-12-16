package com.healthplus.app.ui.products

import android.app.Dialog
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.annotation.StringRes
import androidx.fragment.app.viewModels
import com.healthplus.app.R
import com.healthplus.app.domain.HistoryPeriod
import com.healthplus.app.domain.HistoryReason
import com.healthplus.app.domain.InventoryChange
import com.healthplus.app.domain.PriceChange
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.chip
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onBack
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.MainTab
import com.healthplus.app.ui.main.PageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteHeader
import com.healthplus.app.ui.main.whiteSearchHeader
import com.healthplus.app.ui.navigation.HistoryKind
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.ui.kit.loadFailedBox
import com.healthplus.app.ui.kit.offlineStrip
import com.healthplus.app.ui.kit.showOffline
import com.healthplus.app.ui.messageRes
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.merge
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.healthplus.app.ui.kit.tone

/**
 * Inventory history or price change history of one listing (from its History button). No navigation bar.
 * Header: back, product number, search. Below: Period (left) and Reason (right) buttons, each opening a bottom
 * sheet; then the history list; at the bottom a footer with three figures (label above, count below):
 * Inbound/Return, Sale, Current inventory — or, for prices, Price rises, Price drops, Current price.
 *
 * From Lowest-price management ([HistoryKind.MIN_PRICE]) the page differs: reload instead of search, no
 * filters, the navigation bar instead of the footer, and the changes as a table: Product number, Reduction, Comment, Request
 * time.
 */
@AndroidEntryPoint
class HistoryFragment : PageFragment() {
    private val vm: HistoryViewModel by viewModels()
    override val withDrawer get() = false
    override val showBottomArea get() = isMinPrice
    override val selectedTab get() = if (isMinPrice) MainTab.PRODUCTS else null

    /** Opened from Lowest-price management (read from the arguments: needed before the view model exists). */
    private val isMinPrice get() = arguments?.getString(HistoryViewModel.ARG_KIND) == HistoryKind.MIN_PRICE.name

    private lateinit var filters: LinearLayout
    private lateinit var lazy: LazyList
    /** Min price table: its column titles, fixed above the rows. */
    private lateinit var tableHead: LinearLayout
    private lateinit var footer: LinearLayout
    private lateinit var offline: android.widget.TextView
    private var headerSearching: Boolean? = null
    private var lastKey: Any? = null
    private val time = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        filters = ctx.horizontal { padDp(12, 8) }
        lazy = LazyList(ctx).apply { view.padDp(16, 0) }
        tableHead = ctx.vertical { padDp(16, 0) }
        footer = ctx.horizontal { setBackgroundColor(UiColors.White) }
        offline = ctx.offlineStrip { vm.reload() }
        frame.setBody(ctx.vertical {
            addView(offline, lp(MATCH, WRAP))
            // The min price table has no period or reason filters.
            if (!isMinPrice) {
                addView(filters)
                addView(ctx.divider())
            }
            addView(tableHead)
            addView(lazy.view, lp(MATCH, 0, 1f))
            if (!isMinPrice) {
                addView(ctx.divider())
                addView(footer)
            }
        })
        onBack({ vm.searching.value }) { vm.setSearching(false) }
        collect(vm.searching) { renderHeader(it) }
        collect(merge(vm.period, vm.reason, vm.inventory, vm.prices, vm.failure)) { render() }
        collect(vm.offlineSince) { at -> if (at == null) offline.visibility = View.GONE else offline.showOffline(at) }
        // Lowest price opens it with only the product id: the header and rows show the number once it has loaded.
        collect(vm.listingFlow) { l ->
            if (l == null) return@collect
            headerSearching = null
            renderHeader(vm.searching.value)
            lastKey = null
            render()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        headerSearching = null
        lastKey = null
    }

    private fun renderHeader(searching: Boolean) {
        if (headerSearching == searching) return
        headerSearching = searching
        val ctx = requireContext()
        val number = vm.listing?.product?.number.orEmpty()
        frame.setHeader(
            if (searching) ctx.whiteSearchHeader(vm.query.value, vm::setQuery, { vm.setSearching(false) }, getString(R.string.history_search_hint)).view
            else ctx.whiteHeader(number, onMenu = {}, onBack = { nav.back() },
                actions = listOf(
                    if (isMinPrice) ctx.iconButton(R.drawable.ic_tb_refresh, UiColors.Title, getString(R.string.reload)) { vm.reload() }
                    else ctx.iconButton(R.drawable.ic_tb_search, UiColors.Title, getString(R.string.search)) { vm.setSearching(true) },
                )).view
        )
    }

    private fun render() {
        val ctx = requireContext()
        val period = HistoryPeriod.valueOf(vm.period.value)
        val reason = vm.reason.value.takeIf { it.isNotEmpty() }?.let(HistoryReason::valueOf)

        filters.removeAllViews()
        filters.addView(filterButton(getString(period.label())) { showPeriodSheet(period) }, lp(0, ctx.dp(36), 1f))
        filters.addView(filterButton(getString(reason?.label() ?: R.string.reason_all)) { showReasonSheet(reason) },
            lp(0, ctx.dp(36), 1f).apply { leftMargin = ctx.dp(8) })

        footer.removeAllViews()
        // Only the rows on screen are built; more load as the list scrolls (see LazyList).
        val key = period to reason
        val same = key == lastKey
        lastKey = key
        val empty = listOf<() -> View>({
            ctx.text(getString(R.string.history_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 32) }
        })
        vm.failure.value?.let { f ->
            lazy.submit(listOf { ctx.loadFailedBox(getString(f.messageRes())) { vm.reload() } }, emptyList(), emptyList(), same)
            return
        }
        when (vm.kind) {
            HistoryKind.INVENTORY -> vm.inventory.value?.let { h ->
                footerFigure(R.string.history_inbound_return, "+${h.inboundReturn}", tone(0xFF2E9E5B.toInt()))
                footerFigure(R.string.history_sale, h.sale.toString(), PriceColor)
                footerFigure(R.string.history_current_inventory, h.current?.toString() ?: "—", UiColors.Title)
                lazy.submit(if (h.entries.isEmpty()) empty else emptyList(), h.entries.map { c -> { inventoryRow(c) } }, emptyList(), same)
            }
            HistoryKind.PRICE -> vm.prices.value?.let { h ->
                footerFigure(R.string.history_raised, h.raised.toString(), PriceColor)
                footerFigure(R.string.history_lowered, h.lowered.toString(), tone(0xFF2E9E5B.toInt()))
                footerFigure(R.string.history_current_price, h.current ?: "—", UiColors.Title)
                lazy.submit(if (h.entries.isEmpty()) empty else emptyList(), h.entries.map { c -> { priceRow(c) } }, emptyList(), same)
            }
            HistoryKind.MIN_PRICE -> vm.prices.value?.let { h ->
                // The table header stays above the rows.
                tableHead.removeAllViews()
                tableHead.addView(tableRow(header = true, getString(R.string.min_history_number), getString(R.string.min_history_reduction),
                    getString(R.string.min_history_comment), getString(R.string.min_history_time)))
                tableHead.addView(ctx.divider())
                lazy.submit(if (h.entries.isEmpty()) empty else emptyList(), h.entries.map { c -> { minPriceRow(c) } }, emptyList(), same)
            }
        }
    }

    /** Bordered button showing the current choice, with a ▾. */
    private fun filterButton(label: String, onClick: () -> Unit): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(12, 0)
            background = ctx.pressable(UiColors.White, 12, UiColors.Border)
            onClick(onClick)
            addView(ctx.text(label, 14, UiColors.Title, maxLines = 1), lp(0, WRAP, 1f))
            addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 16))
        }
    }

    /** One footer figure: label, with its count below. */
    private fun footerFigure(@StringRes label: Int, value: String, color: Int) {
        val ctx = requireContext()
        if (footer.childCount > 0) footer.addView(View(ctx).apply { setBackgroundColor(UiColors.Divider) }, lp(ctx.dp(1), ctx.dp(32)))
        footer.addView(ctx.vertical {
            gravity = Gravity.CENTER_HORIZONTAL
            padDp(4, 10)
            addView(ctx.text(getString(label), 12, UiColors.Grey, maxLines = 1), lp(WRAP, WRAP))
            addView(ctx.text(value, 17, color, bold = true, maxLines = 1), lp(WRAP, WRAP).apply { topMargin = ctx.dp(2) })
        }, lp(0, WRAP, 1f))
        footer.gravity = Gravity.CENTER_VERTICAL
    }

    /** Reason chip and time on top; the note; the change (+/-) and "before → after" at the right. */
    private fun inventoryRow(c: InventoryChange): View {
        val ctx = requireContext()
        val up = c.delta >= 0
        return historyRow(c.reason, c.at, c.note,
            change = (if (up) "+" else "") + c.delta,
            changeColor = if (up) tone(0xFF2E9E5B.toInt()) else PriceColor,
            detail = "${c.before ?: "—"} → ${c.after}")
            .also { it.contentDescription = ctx.getString(c.reason.label()) + " " + c.delta }
    }

    private fun priceRow(c: PriceChange): View {
        val up = c.before == null || c.after >= c.before
        return historyRow(c.reason, c.at, c.note,
            change = formatYuan(c.after),
            changeColor = if (c.before == null) UiColors.Title else if (up) PriceColor else tone(0xFF2E9E5B.toInt()),
            detail = (c.before?.let(::formatYuan) ?: "—") + " → " + formatYuan(c.after))
    }

    /**
     * One table row: product number, reduction (how much the price went down; a rise shows as "+"), comment (the
     * note, else the reason) and request time (date over time).
     */
    private fun minPriceRow(c: PriceChange): View {
        val number = vm.listing?.product?.number.orEmpty()
        val (reduction, color) = when {
            c.before == null -> "—" to UiColors.Grey
            c.after <= c.before -> ("−" + formatYuan(c.before - c.after)) to tone(0xFF2E9E5B.toInt())
            else -> ("+" + formatYuan(c.after - c.before)) to PriceColor
        }
        val comment = c.note?.takeIf { it.isNotBlank() } ?: getString(c.reason.label())
        val at = time.format(Date(c.at)).replace(' ', '\n')
        return tableRow(header = false, number, reduction, comment, at, reductionColor = color)
    }

    private fun tableRow(header: Boolean, number: String, reduction: String, comment: String, at: String,
                         reductionColor: Int = UiColors.Title): View {
        val ctx = requireContext()
        val size = 12
        fun cell(text: String, weight: Float, color: Int, gravity: Int = Gravity.START) =
            ctx.text(text, size, if (header) UiColors.Grey else color, bold = header) { this.gravity = gravity }.also {
                it.layoutParams = lp(0, WRAP, weight).apply { rightMargin = ctx.dp(6) }
            }
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(0, if (header) 10 else 12)
            if (header) setBackgroundColor(UiColors.White)
            addView(cell(number, 1.15f, UiColors.Title))
            addView(cell(reduction, 0.95f, reductionColor))
            addView(cell(comment, 1.4f, UiColors.Title))
            addView(cell(at, 1f, UiColors.Grey, Gravity.END).apply { layoutParams = lp(0, WRAP, 1f) })
        }
    }

    private fun historyRow(reason: HistoryReason, at: Long, note: String?, change: String, changeColor: Int, detail: String): View {
        val ctx = requireContext()
        val (fg, bg) = reason.colors()
        return ctx.horizontal {
            padDp(0, 12)
            addView(ctx.vertical {
                addView(ctx.horizontal {
                    addView(ctx.chip(getString(reason.label()), fg, bg, sizeSp = 11))
                    addView(ctx.text(time.format(Date(at)), 12, UiColors.Grey, maxLines = 1), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(8) })
                })
                if (!note.isNullOrBlank()) {
                    addView(ctx.text(note, 14, UiColors.Title, maxLines = 2), lp().apply { topMargin = ctx.dp(6) })
                }
            }, lp(0, WRAP, 1f))
            addView(ctx.vertical {
                gravity = Gravity.END
                addView(ctx.text(change, 16, changeColor, bold = true, maxLines = 1), lp(WRAP, WRAP))
                addView(ctx.text(detail, 12, UiColors.Grey, maxLines = 1), lp(WRAP, WRAP).apply { topMargin = ctx.dp(4) })
            }, lp(WRAP, WRAP).apply { leftMargin = ctx.dp(12) })
        }
    }

    private fun showPeriodSheet(current: HistoryPeriod) {
        choiceSheet(getString(R.string.history_period_title), HistoryPeriod.entries.map { it to getString(it.label()) }, current) {
            vm.setPeriod(it)
        }
    }

    private fun showReasonSheet(current: HistoryReason?) {
        choiceSheet(getString(R.string.history_reason_title),
            listOf<Pair<HistoryReason?, String>>(null to getString(R.string.reason_all)) + HistoryReason.entries.map { it to getString(it.label()) },
            current) { vm.setReason(it) }
    }

    /** Bottom sheet: a title, then one row per choice with a check on the current one. */
    private fun <T> choiceSheet(title: String, choices: List<Pair<T, String>>, current: T, onPick: (T) -> Unit) {
        val ctx = requireContext()
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            addView(ctx.text(title, 16, UiColors.Title, bold = true) { padDp(16, 20, 16, 12) })
            addView(ctx.divider())
            choices.forEachIndexed { i, (value, label) ->
                if (i > 0) addView(ctx.divider())
                val on = value == current
                addView(ctx.horizontal {
                    padDp(16, 14)
                    background = selectable(ctx)
                    onClick {
                        onPick(value)
                        sheet.dismiss()
                    }
                    addView(ctx.text(label, 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                })
            }
            addView(View(ctx), lp(MATCH, ctx.dp(12)))
        }
        sheet = track(ctx.bottomSheet(content))
    }
}

@StringRes
private fun HistoryPeriod.label(): Int = when (this) {
    HistoryPeriod.ALL -> R.string.history_all_time
    HistoryPeriod.TODAY -> R.string.range_today
    HistoryPeriod.THIS_WEEK -> R.string.range_this_week
    HistoryPeriod.THIS_MONTH -> R.string.range_this_month
    HistoryPeriod.LAST_30_DAYS -> R.string.range_last_30_days
}

@StringRes
private fun HistoryReason.label(): Int = when (this) {
    HistoryReason.REQUEST -> R.string.reason_request
    HistoryReason.PRODUCT_ADD -> R.string.reason_product_add
    HistoryReason.CANCEL -> R.string.reason_cancel
    HistoryReason.INVENTORY_UPGRADE -> R.string.reason_inventory_upgrade
    HistoryReason.SUMMATION -> R.string.reason_summation
    HistoryReason.ERROR -> R.string.reason_error
}

/** Chip text and background colours. */
private fun HistoryReason.colors(): Pair<Int, Int> = when (this) {
    HistoryReason.REQUEST -> tone(0xFF2563EB.toInt()) to tone(0xFFE8F0FE.toInt())
    HistoryReason.PRODUCT_ADD -> tone(0xFF2E7D4F.toInt()) to tone(0xFFE6F4EC.toInt())
    HistoryReason.CANCEL -> tone(0xFFB26A00.toInt()) to tone(0xFFFFF3E0.toInt())
    HistoryReason.INVENTORY_UPGRADE -> tone(0xFF7B3FC4.toInt()) to tone(0xFFF3EAFD.toInt())
    HistoryReason.SUMMATION -> tone(0xFF1A8FBF.toInt()) to tone(0xFFEAF6FB.toInt())
    HistoryReason.ERROR -> tone(0xFFD9433F.toInt()) to tone(0xFFFDECEC.toInt())
}
