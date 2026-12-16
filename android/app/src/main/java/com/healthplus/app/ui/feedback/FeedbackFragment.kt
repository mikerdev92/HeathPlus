package com.healthplus.app.ui.feedback

import android.app.DatePickerDialog
import android.app.Dialog
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.data.feedback.FeedbackRepository
import com.healthplus.app.domain.FeedbackFilter
import com.healthplus.app.domain.FeedbackPage
import com.healthplus.app.domain.FeedbackStatus
import com.healthplus.app.domain.FeedbackSource
import com.healthplus.app.domain.FeedbackSummary
import com.healthplus.app.domain.FeedbackTab
import com.healthplus.app.domain.ProductFeedback
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.common.endSheet
import com.healthplus.app.ui.common.pagination
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.circle
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.outlineButton
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.FeedbackMenuItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.MainTab
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.products.label
import com.healthplus.app.ui.kit.loadFailedBox
import com.healthplus.app.ui.messageRes
import kotlinx.coroutines.flow.map
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject
import com.healthplus.app.ui.kit.tone

/**
 * Feedback → Product feedback and Company feedback (the same page; [ARG_ITEM] picks which, each with its own reviews).
 * Company feedback differs: under the nav bar the Credit score and the Product explanation / Price / Delivery
 * scores; each card shows the avatar with the date and time, the name, Order No. and those three scores as stars.
 * customers' reviews, **view only** (no creating or replying).
 * White header: sidebar button, page name and reload at the top right. Below: the nav bar All / Approved / Under
 * review / Rejected (with counts); under it the average feedback score of the reviews shown and the **Filter** button
 * at the right. Then one card per review, 20 a page: avatar, user name and date, the score as stars; Product No.,
 * Product name, Paid price; the feedback text. Filter opens the right side panel: Search, Score (bottom sheet 1–5), Product type
 * (bottom sheet of all types), Reviewer, Start / End date, and Reset / Filter. Tapping a card shows the whole review.
 * From shop-service, saved for offline viewing.
 */
@AndroidEntryPoint
class FeedbackFragment : MainPageFragment() {
    private val vm: FeedbackViewModel by viewModels()
    override val selectedItem get() = DrawerItem.FEEDBACK
    /** Product feedback is the bottom navigation's Feedback tab. */
    override val selectedTab: MainTab?
        get() = if (arguments?.getString(ARG_ITEM) == FeedbackMenuItem.COMPANY.name) null else MainTab.FEEDBACK
    private lateinit var tabsBox: LinearLayout
    /** Under the nav bar: the average feedback score, and the Filter button at the right. */
    private lateinit var toolBox: LinearLayout
    private lateinit var lazy: LazyList
    private var lastKey: Any? = null
    private var modalOpen = false

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        tabsBox = ctx.horizontal { setBackgroundColor(UiColors.White) }
        toolBox = ctx.horizontal {
            setBackgroundColor(UiColors.White)
            gravity = Gravity.CENTER_VERTICAL
            padDp(16, 8, 12, 8)
        }
        lazy = LazyList(ctx, dividers = false)
        lazy.view.clipToPadding = false
        lazy.view.setPadding(ctx.dp(12), 0, ctx.dp(12), ctx.dp(24))
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(tabsBox, lp(MATCH, WRAP))
            addView(ctx.divider())
            addView(toolBox, lp(MATCH, WRAP))
            addView(ctx.divider())
            addView(lazy.view, lp(MATCH, 0, 1f))
        })
        frame.hideNavWhileScrolling(lazy.view)
        collect(vm.refreshing) { renderHeader(it) }
        collect(vm.failure) { f ->
            if (f != null && vm.state.value == null) {
                lazy.submit(listOf({ requireContext().loadFailedBox(getString(f.messageRes())) { vm.reload() } }), emptyList(), emptyList(), false)
            }
        }
        collect(vm.state) { s ->
            if (s == null) return@collect
            render(s)
            // Re-open what was open before a rotation.
            if (!modalOpen) vm.openId?.let { openFeedback(it) }
        }
        if (vm.panelOpen) showFilterPanel()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        lastKey = null
        modalOpen = false
    }

    /** Page name, then reload at the far right (a spinner while reloading). */
    private fun renderHeader(refreshing: Boolean) {
        val ctx = requireContext()
        val reload: View = if (refreshing) {
            ctx.frame {
                contentDescription = getString(R.string.reload)
                addView(ProgressBar(ctx), flp(dp(18), dp(18), Gravity.CENTER))
                layoutParams = lp(dp(48), dp(48))
            }
        } else {
            ctx.iconButton(R.drawable.ic_tb_refresh, UiColors.Title, getString(R.string.reload)) { vm.reload() }
        }
        frame.setHeader(whiteHeader(getString(vm.item.label), actions = listOf(reload)).view)
    }

    private fun render(s: FeedbackPage) {
        val ctx = requireContext()
        val tab = vm.tab
        tabsBox.removeAllViews()
        // Four equal tabs: the name, and its count below it, so all four fit on a phone.
        FeedbackTab.entries.forEach { t ->
            val on = t == tab
            tabsBox.addView(ctx.vertical {
                background = selectable(ctx)
                onClick { vm.setTab(t) }
                addView(ctx.text(getString(t.label()), 13, if (on) UiColors.Blue else UiColors.Title, bold = on, maxLines = 1) {
                    gravity = Gravity.CENTER
                    padDp(2, 10, 2, 0)
                }, lp(MATCH, WRAP))
                addView(ctx.text("${s.counts[t] ?: 0}", 12, if (on) UiColors.Blue else UiColors.Grey, bold = on, maxLines = 1) {
                    gravity = Gravity.CENTER
                    padDp(2, 0, 2, 8)
                }, lp(MATCH, WRAP))
                addView(View(ctx).apply { setBackgroundColor(if (on) UiColors.Blue else 0) }, lp(MATCH, ctx.dp(2)))
            }, lp(0, WRAP, 1f))
        }
        renderTools(s.summary)
        // Keep the scroll position only when the same list is shown again (e.g. a reload with nothing new).
        val key = listOf(tab, vm.filter.value, s.page)
        val same = key == lastKey
        lastKey = key
        val head = mutableListOf<() -> View>()
        if (vm.filter.value.active) head += { filterLine() }
        val tail = mutableListOf<() -> View>()
        if (s.page.items.isEmpty()) tail += {
            ctx.text(getString(R.string.fb_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) }
        }
        if (s.page.totalPages > 1) tail += { ctx.pagination(s.page.page, s.page.totalPages, vm::setPage)!! }
        lazy.submit(head, s.page.items.map { f -> { card(f) } }, tail, same)
    }

    /**
     * The strip under the nav bar: "Average feedback score", the score, stars and how many reviews (of the tab and
     * filter shown); the Filter button at the right (blue, with a dot, while a filter is in use).
     */
    private fun renderTools(sum: FeedbackSummary) {
        val ctx = requireContext()
        val filtered = vm.filter.value.active
        toolBox.removeAllViews()
        if (vm.isCompany) toolBox.addView(companyScores(sum), lp(0, WRAP, 1f))
        else toolBox.addView(ctx.vertical {
            addView(ctx.text(getString(R.string.fb_average), 12, UiColors.Grey, maxLines = 1))
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                addView(ctx.text(String.format(Locale.US, "%.1f", sum.average), 20, UiColors.Title, bold = true))
                addView(stars(Math.round(sum.average).toInt(), 14), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(6) })
                addView(ctx.text(resources.getQuantityString(R.plurals.fb_reviews, sum.total, sum.total), 12, UiColors.Grey,
                    maxLines = 1), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(6) })
            })
        }, lp(0, WRAP, 1f))
        val fg = if (filtered) UiColors.Blue else UiColors.Title
        toolBox.addView(ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(12, 0)
            contentDescription = getString(R.string.filter)
            background = ctx.pressable(if (filtered) UiColors.SoftBlue else UiColors.White, 8, if (filtered) UiColors.Blue else UiColors.Border)
            onClick { showFilterPanel() }
            addView(ctx.icon(R.drawable.ic_tb_filter, fg, 18), lp(ctx.dp(18), ctx.dp(18)))
            addView(ctx.text(getString(R.string.filter), 14, fg, bold = true, maxLines = 1), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(4) })
            if (filtered) addView(View(ctx).apply { background = circle(UiColors.Price) },
                lp(ctx.dp(7), ctx.dp(7)).apply { leftMargin = ctx.dp(4) })
        }, lp(WRAP, ctx.dp(36)).apply { leftMargin = ctx.dp(8) })
    }

    /**
     * Company feedback, under the nav bar, on one line: the shop's Credit score (mean of the three scores, out of 5) and
     * the Product explanation, Price and Delivery scores; numbers only, with short labels.
     */
    private fun companyScores(sum: FeedbackSummary): View {
        val ctx = requireContext()
        fun score(@StringRes label: Int, value: Double, color: Int) = ctx.vertical {
            gravity = Gravity.CENTER_HORIZONTAL
            addView(ctx.text(String.format(Locale.US, "%.1f", value), 18, color, bold = true, maxLines = 1))
            addView(ctx.text(getString(label), 12, UiColors.Grey, maxLines = 1))
        }
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            addView(score(R.string.fb_short_credit, sum.credit, UiColors.Blue), lp(0, WRAP, 1f))
            addView(score(R.string.fb_short_explain, sum.explain, UiColors.Title), lp(0, WRAP, 1f))
            addView(score(R.string.fb_score_price, sum.price, UiColors.Title), lp(0, WRAP, 1f))
            addView(score(R.string.fb_score_delivery, sum.delivery, UiColors.Title), lp(0, WRAP, 1f))
        }
    }

    /** The filters in use, with a Clear link. */
    private fun filterLine(): View {
        val ctx = requireContext()
        val f = vm.filter.value
        val parts = listOfNotNull(
            f.query.trim().takeIf { it.isNotEmpty() }?.let { "\"$it\"" },
            f.stars?.let { getString(R.string.fb_star, it) },
            f.kind?.let { getString(it.label()) },
            f.reviewer.trim().takeIf { it.isNotEmpty() }?.let { getString(R.string.fb_reviewer_is, it) },
            if (f.from != null || f.to != null) (f.from ?: "…") + " ~ " + (f.to ?: "…") else null,
        )
        return ctx.horizontal {
            padDp(4, 10, 4, 0)
            addView(ctx.text(parts.joinToString(" · "), 12, UiColors.Blue, maxLines = 2), lp(0, WRAP, 1f))
            addView(ctx.text(getString(R.string.fb_clear), 12, UiColors.Price, bold = true, maxLines = 1) {
                padDp(8, 2, 0, 2)
                onClick { vm.applyFilter(FeedbackFilter()) }
            })
        }
    }

    /** Five stars, the first [rating] filled. */
    private fun stars(rating: Int, sizeDp: Int): LinearLayout {
        val ctx = requireContext()
        return ctx.horizontal {
            contentDescription = getString(R.string.fb_rating_desc, rating)
            (1..5).forEach { i ->
                addView(ctx.icon(if (i <= rating) R.drawable.ic_tb_star_filled else R.drawable.ic_tb_star,
                    if (i <= rating) UiColors.Amber else UiColors.Disabled, sizeDp),
                    lp(ctx.dp(sizeDp), ctx.dp(sizeDp)).apply { if (i > 1) leftMargin = ctx.dp(1) })
            }
        }
    }

    /** Top of a review: avatar (top left), user name and date; at the right the score as stars and the status. */
    private fun reviewerRow(f: ProductFeedback): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.TOP
            addView(ctx.text(f.userName.firstOrNull()?.uppercase() ?: "?", 17, UiColors.OnColor, bold = true) {
                gravity = Gravity.CENTER
                background = circle(AVATAR_COLORS[(f.userName.hashCode() and 0x7fffffff) % AVATAR_COLORS.size])
            }, lp(ctx.dp(42), ctx.dp(42)))
            addView(ctx.vertical {
                addView(ctx.text(f.userName, 15, UiColors.Title, bold = true, maxLines = 1))
                addView(ctx.text(f.createdAt, 12, UiColors.Grey, maxLines = 1), lp().apply { topMargin = ctx.dp(2) })
            }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(10); rightMargin = ctx.dp(8) })
            addView(ctx.vertical {
                gravity = Gravity.END
                addView(stars(f.rating, 15))
                addView(statusBadge(f), lp(WRAP, WRAP).apply { topMargin = ctx.dp(6) })
            })
        }
    }

    private fun statusBadge(f: ProductFeedback): View {
        val ctx = requireContext()
        val (fg, bg) = when (f.status) {
            FeedbackStatus.APPROVED -> tone(0xFF1E8E3E.toInt()) to tone(0xFFE6F4EA.toInt())
            FeedbackStatus.UNDER_REVIEW -> UiColors.Amber to tone(0xFFFFF4E0.toInt())
            FeedbackStatus.REJECTED -> UiColors.Price to tone(0xFFFDECEC.toInt())
        }
        return ctx.text(getString(f.status.label()), 11, fg, bold = true, maxLines = 1) {
            background = ctx.roundedDp(bg, 4)
            padDp(6, 2)
        }
    }

    /**
     * Company review, top to bottom: avatar (top left) with the date and time at the right (status below it); the
     * name; Order No.; Product explanation, Price and Delivery scores as stars.
     */
    private fun companyTop(f: ProductFeedback): View {
        val ctx = requireContext()
        fun score(@StringRes label: Int, value: Int) = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(0, 3)
            addView(ctx.text(getString(label), 13, UiColors.Grey, maxLines = 1), lp(0, WRAP, 1f))
            addView(stars(value, 15))
        }
        return ctx.vertical {
            addView(ctx.horizontal {
                gravity = Gravity.TOP
                addView(ctx.text(f.userName.firstOrNull()?.uppercase() ?: "?", 17, UiColors.OnColor, bold = true) {
                    gravity = Gravity.CENTER
                    background = circle(AVATAR_COLORS[(f.userName.hashCode() and 0x7fffffff) % AVATAR_COLORS.size])
                }, lp(ctx.dp(42), ctx.dp(42)))
                addView(ctx.vertical {
                    gravity = Gravity.END
                    addView(ctx.text(f.createdAt, 13, UiColors.Grey, maxLines = 1) { gravity = Gravity.END }, lp(MATCH, WRAP))
                    addView(statusBadge(f), lp(WRAP, WRAP).apply { topMargin = ctx.dp(6) })
                }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(10) })
            })
            addView(ctx.text(f.userName, 15, UiColors.Title, bold = true, maxLines = 1), lp().apply { topMargin = ctx.dp(8) })
            addView(ctx.horizontal {
                padDp(0, 4, 0, 3)
                addView(ctx.text(getString(R.string.fb_order_no), 13, UiColors.Grey, maxLines = 1), lp(0, WRAP, 1f))
                addView(ctx.text(f.orderNumber, 13, UiColors.Title, maxLines = 1))
            })
            addView(ctx.divider(verticalMarginDp = 6))
            addView(score(R.string.fb_score_explain, f.explainScore))
            addView(score(R.string.fb_score_price, f.priceScore))
            addView(score(R.string.fb_score_delivery, f.deliveryScore))
        }
    }

    /** The top of a review: Company or Product layout. */
    private fun reviewTop(f: ProductFeedback): View {
        if (vm.isCompany) return companyTop(f)
        val ctx = requireContext()
        return ctx.vertical {
            addView(reviewerRow(f))
            addView(ctx.divider(verticalMarginDp = 10))
            addView(orderLines(f))
        }
    }

    /** Product No., Product name and Paid price, one per line. */
    private fun orderLines(f: ProductFeedback): View {
        val ctx = requireContext()
        fun line(@StringRes label: Int, value: String, color: Int = UiColors.Title, bold: Boolean = false) = ctx.horizontal {
            gravity = Gravity.TOP
            padDp(0, 3)
            addView(ctx.text(getString(label), 13, UiColors.Grey, maxLines = 1), lp(ctx.dp(96), WRAP))
            addView(ctx.text(value, 13, color, bold = bold, maxLines = 2) { gravity = Gravity.END }, lp(0, WRAP, 1f))
        }
        return ctx.vertical {
            addView(line(R.string.fb_product_no, f.product.number))
            addView(line(R.string.fb_product_name, f.product.name))
            addView(line(R.string.fb_paid_price, "¥" + String.format(Locale.US, "%,.2f", f.paidPrice), UiColors.Price, bold = true))
        }
    }

    private fun photosRow(f: ProductFeedback): View {
        val ctx = requireContext()
        return ctx.horizontal {
            padDp(0, 6, 0, 0)
            addView(ctx.icon(R.drawable.ic_tb_photo, UiColors.Grey, 14), lp(ctx.dp(14), ctx.dp(14)))
            addView(ctx.text(resources.getQuantityString(R.plurals.fb_photos, f.photos, f.photos), 12, UiColors.Grey,
                maxLines = 1), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(4) })
        }
    }

    private fun rejectBox(f: ProductFeedback, maxLines: Int = Int.MAX_VALUE): View {
        val ctx = requireContext()
        return ctx.text(getString(R.string.fb_reject_reason, f.rejectReason.orEmpty()), 12, UiColors.Price, maxLines = maxLines) {
            background = ctx.roundedDp(tone(0xFFFDECEC.toInt()), 6)
            padDp(10, 6)
        }
    }

    private fun card(f: ProductFeedback): View {
        val ctx = requireContext()
        return ctx.frame { padDp(0, 10, 0, 0) }.apply {
            addView(ctx.vertical {
                background = ctx.pressable(UiColors.White, 14)
                padDp(14, 12)
                onClick { openFeedback(f.id) }
                addView(reviewTop(f))
                // Long messages are cut to three lines; Read more (or the card) opens the whole message.
                addView(ctx.text(f.content, 14, UiColors.Title, maxLines = 3), lp().apply { topMargin = ctx.dp(6) })
                if (f.content.length > READ_MORE_AT) {
                    addView(ctx.text(getString(R.string.fb_read_more), 13, UiColors.Blue, maxLines = 1) { padDp(0, 4, 0, 0) })
                }
                if (f.photos > 0) addView(photosRow(f))
                if (f.rejectReason != null) addView(rejectBox(f, maxLines = 2), lp().apply { topMargin = ctx.dp(8) })
            }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    /** The whole review over the main area (view only), with Close. */
    private fun openFeedback(id: Long) {
        val ctx = requireContext()
        val f = vm.feedback(id) ?: run { vm.openId = null; return }
        vm.openId = id
        modalOpen = true
        val content = ctx.vScroll(ctx.vertical {
            padDp(16, 18, 16, 8)
            addView(ctx.text(getString(R.string.fb_detail_title), 18, UiColors.Title, bold = true) { gravity = Gravity.CENTER })
            addView(reviewTop(f), lp().apply { topMargin = ctx.dp(14) })
            addView(ctx.text(f.content, 14, UiColors.Title), lp().apply { topMargin = ctx.dp(8) })
            if (f.photos > 0) addView(photosRow(f))
            if (f.rejectReason != null) addView(rejectBox(f), lp().apply { topMargin = ctx.dp(10) })
            addView(ctx.horizontal {
                padDp(0, 8)
                addView(ctx.outlineButton(getString(R.string.close), onClick = { closeModals() }), lp(0, ctx.dp(40), 1f))
            }, lp().apply { topMargin = ctx.dp(12) })
        })
        showModal(content) {
            modalOpen = false
            vm.openId = null
        }
    }

    /**
     * Right side panel: Search box, Score select (bottom sheet 1–5), Product type select (bottom sheet of every type),
     * Reviewer search box, Start and End date. Reset clears the panel; Filter applies it and closes the panel.
     */
    private fun showFilterPanel() {
        val ctx = requireContext()
        vm.panelOpen = true
        val start = vm.filter.value
        var stars = start.stars
        var kind = start.kind
        var from = start.from
        var to = start.to
        val scoreValue = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val kindValue = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val fromValue = ctx.text("", 14, UiColors.Title, maxLines = 1)
        val toValue = ctx.text("", 14, UiColors.Title, maxLines = 1)
        val queryField = ctx.plainField(getString(if (vm.isCompany) R.string.fb_search_hint_company else R.string.fb_search_hint), 14).apply { setText(start.query) }
        val reviewerField = ctx.plainField(getString(R.string.fb_reviewer_hint), 14).apply { setText(start.reviewer) }
        fun refresh() {
            scoreValue.text = stars?.let { getString(R.string.fb_star, it) } ?: getString(R.string.fb_all_scores)
            kindValue.text = kind?.let { getString(it.label()) } ?: getString(R.string.sr_all_types)
            fromValue.text = from ?: getString(R.string.fb_start_date)
            fromValue.setTextColor(if (from == null) UiColors.Placeholder else UiColors.Title)
            toValue.text = to ?: getString(R.string.fb_end_date)
            toValue.setTextColor(if (to == null) UiColors.Placeholder else UiColors.Title)
        }
        fun section(@StringRes title: Int, body: View) = ctx.vertical {
            padDp(16, 10)
            addView(ctx.text(getString(title), 14, UiColors.Title, bold = true))
            addView(body, lp().apply { topMargin = ctx.dp(6) })
        }
        fun searchBox(field: EditText, @DrawableRes icon: Int) = ctx.inputBox(field, 44) {
            gravity = Gravity.CENTER_VERTICAL
            addView(ctx.icon(icon, UiColors.Grey, 18), 0, lp(ctx.dp(18), ctx.dp(18)).apply { rightMargin = ctx.dp(8) })
        }
        fun select(value: TextView, @DrawableRes icon: Int, onTap: () -> Unit) = ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ctx.dp(44)
            padDp(12, 0)
            background = ctx.pressable(UiColors.White, 12, UiColors.Border)
            onClick(onTap)
            addView(value, lp(0, WRAP, 1f))
            addView(ctx.icon(icon, UiColors.Grey, 18), lp(ctx.dp(18), ctx.dp(18)).apply { leftMargin = ctx.dp(4) })
        }
        lateinit var dialog: Dialog
        val (footer, _) = ctx.footerButtons(getString(R.string.reset), getString(R.string.filter),
            onCancel = {
                stars = null; kind = null; from = null; to = null
                queryField.setText(""); reviewerField.setText("")
                refresh()
            },
            onOk = {
                vm.applyFilter(FeedbackFilter(queryField.text.toString().trim(),
                    stars.takeUnless { vm.isCompany }, kind.takeUnless { vm.isCompany },
                    reviewerField.text.toString().trim(), from, to))
                dialog.dismiss()
            })
        val content = ctx.vertical {
            addView(ctx.horizontal {
                padDp(16, 4, 4, 4)
                addView(ctx.text(getString(R.string.filter), 18, UiColors.Title, bold = true), lp(0, WRAP, 1f))
                addView(ctx.iconButton(R.drawable.ic_tb_x, UiColors.Grey, getString(R.string.close)) { dialog.dismiss() })
            })
            addView(ctx.divider())
            addView(ctx.vScroll(ctx.vertical {
                padDp(0, 6)
                addView(section(R.string.search, searchBox(queryField, R.drawable.ic_tb_search)))
                // Company feedback has no Score or Product type filter.
                if (!vm.isCompany) {
                    addView(section(R.string.fb_score, select(scoreValue, R.drawable.ic_tb_chevron_down) {
                        val options = listOf<Int?>(null, 5, 4, 3, 2, 1)
                        choiceSheet(getString(R.string.fb_score),
                            options.map { it?.let { s -> getString(R.string.fb_star, s) } ?: getString(R.string.fb_all_scores) },
                            options.indexOf(stars)) { stars = options[it]; refresh() }
                    }))
                    addView(section(R.string.sr_type, select(kindValue, R.drawable.ic_tb_chevron_down) {
                        val kinds = listOf<ProductKind?>(null) + ProductKind.entries
                        choiceSheet(getString(R.string.sr_type),
                            kinds.map { it?.let { k -> getString(k.label()) } ?: getString(R.string.sr_all_types) },
                            kinds.indexOf(kind)) { kind = kinds[it]; refresh() }
                    }))
                }
                addView(section(R.string.fb_reviewer, searchBox(reviewerField, R.drawable.ic_tb_users)))
                addView(section(R.string.fb_date, ctx.horizontal {
                    addView(select(fromValue, R.drawable.ic_tb_calendar) {
                        pickDate(from ?: to) { d -> from = d; if (to != null && to!! < d) to = d; refresh() }
                    }, lp(0, WRAP, 1f))
                    addView(ctx.text("~", 14, UiColors.Grey) { padDp(6, 0) })
                    addView(select(toValue, R.drawable.ic_tb_calendar) {
                        pickDate(to ?: from) { d -> to = d; if (from != null && from!! > d) from = d; refresh() }
                    }, lp(0, WRAP, 1f))
                }))
            }), lp(MATCH, 0, 1f))
            addView(ctx.divider())
            addView(footer)
        }
        refresh()
        dialog = track(ctx.endSheet(content, widthFraction = 0.85f) { vm.panelOpen = false })
    }

    /** Bottom sheet with a title and one choice per row; the current one is blue with a check. */
    private fun choiceSheet(title: String, labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val ctx = requireContext()
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            padDp(0, 8, 0, 16)
            addView(ctx.text(title, 17, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            labels.forEachIndexed { i, label ->
                addView(ctx.divider())
                val on = i == selected
                addView(ctx.horizontal {
                    padDp(16, 14)
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectable(ctx)
                    onClick { onPick(i); sheet.dismiss() }
                    addView(ctx.text(label, 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                })
            }
        }
        sheet = track(ctx.bottomSheet(ctx.vScroll(content)))
    }

    /** Date picker up to today, starting at [current] (today when null). */
    private fun pickDate(current: String?, onPick: (String) -> Unit) {
        val c = Calendar.getInstance()
        current?.split("-")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 3 }?.let { (y, m, d) -> c.set(y, m - 1, d) }
        track(DatePickerDialog(requireContext(), { _, y, m, d -> onPick(String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d)) },
            c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).apply {
            datePicker.maxDate = System.currentTimeMillis()
            show()
        })
    }

    private fun FeedbackTab.label(): Int = when (this) {
        FeedbackTab.ALL -> R.string.fb_tab_all
        FeedbackTab.APPROVED -> R.string.fb_tab_approved
        FeedbackTab.UNDER_REVIEW -> R.string.fb_tab_under_review
        FeedbackTab.REJECTED -> R.string.fb_tab_rejected
    }

    private fun FeedbackStatus.label(): Int = when (this) {
        FeedbackStatus.APPROVED -> R.string.fb_tab_approved
        FeedbackStatus.UNDER_REVIEW -> R.string.fb_tab_under_review
        FeedbackStatus.REJECTED -> R.string.fb_tab_rejected
    }

    companion object {
        /** Navigation argument: the [FeedbackMenuItem] name (PRODUCT or COMPANY). */
        const val ARG_ITEM = "item"

        /** Messages longer than this get a Read more link (three lines hold about this much). */
        private const val READ_MORE_AT = 110
        /** Avatar backgrounds, picked from the user name. */
        private val AVATAR_COLORS get() = intArrayOf(tone(0xFF2563EB.toInt()), tone(0xFF1F9D6B.toInt()), tone(0xFFF08C00.toInt()), tone(0xFF7B4FD6.toInt()),
            tone(0xFFD9433F.toInt()), tone(0xFF1A8FBF.toInt()))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class FeedbackViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: FeedbackRepository,
) : ViewModel() {
    /** Which Feedback page this is (from the navigation argument). */
    val item: FeedbackMenuItem = runCatching { FeedbackMenuItem.valueOf(saved.get<String>(FeedbackFragment.ARG_ITEM)!!) }
        .getOrDefault(FeedbackMenuItem.PRODUCT)
    val isCompany: Boolean get() = item == FeedbackMenuItem.COMPANY
    private val source: FeedbackSource = if (item == FeedbackMenuItem.COMPANY) FeedbackSource.COMPANY else FeedbackSource.PRODUCT
    private val tabName: StateFlow<String> = saved.getStateFlow(KEY_TAB, FeedbackTab.ALL.name)
    private val pageNo: StateFlow<Int> = saved.getStateFlow(KEY_PAGE, 1)
    private val tick = MutableStateFlow(0)
    private val _refreshing = MutableStateFlow(false)
    /** True while a reload runs: the header shows a spinner instead of the reload button. */
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _filter = MutableStateFlow(FeedbackFilter(
        query = saved[KEY_QUERY] ?: "",
        stars = saved.get<Int>(KEY_STARS)?.takeIf { it in 1..5 },
        kind = saved.get<String>(KEY_KIND)?.let { runCatching { ProductKind.valueOf(it) }.getOrNull() },
        reviewer = saved[KEY_REVIEWER] ?: "",
        from = saved[KEY_FROM],
        to = saved[KEY_TO],
    ))
    /** The filter panel's applied values. */
    val filter: StateFlow<FeedbackFilter> = _filter.asStateFlow()

    val tab: FeedbackTab get() = runCatching { FeedbackTab.valueOf(tabName.value) }.getOrDefault(FeedbackTab.ALL)

    private val loaded: StateFlow<com.healthplus.app.data.remote.Loaded<FeedbackPage>?> =
        combine(tabName, pageNo, _filter, tick) { t, p, f, _ -> Triple(t, p, f) }
            .mapLatest { (t, p, f) ->
                try {
                    repo.page(source, runCatching { FeedbackTab.valueOf(t) }.getOrDefault(FeedbackTab.ALL), f, p, PAGE_SIZE)
                } finally { _refreshing.value = false }
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The current page from the server (or saved copy); null until the first load ends or when it failed. */
    val state: StateFlow<FeedbackPage?> = loaded.map { it?.data }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Set when the page could not be loaded and nothing was saved. */
    val failure: StateFlow<com.healthplus.app.core.ApiResult.Failure?> =
        loaded.map { l -> l?.failure?.takeIf { l.data == null } }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setTab(t: FeedbackTab) { if (t != tab) { saved[KEY_TAB] = t.name; saved[KEY_PAGE] = 1 } }
    fun setPage(p: Int) { saved[KEY_PAGE] = p }

    fun applyFilter(f: FeedbackFilter) {
        saved[KEY_QUERY] = f.query
        saved[KEY_STARS] = f.stars ?: 0
        saved[KEY_KIND] = f.kind?.name
        saved[KEY_REVIEWER] = f.reviewer
        saved[KEY_FROM] = f.from
        saved[KEY_TO] = f.to
        saved[KEY_PAGE] = 1
        _filter.value = f
    }

    /** Loads the list again; ignored while a reload is still running. */
    fun reload() {
        if (_refreshing.value) return
        _refreshing.value = true
        tick.value++
    }

    fun feedback(id: Long): ProductFeedback? = repo.feedback(source, id)

    // Open review and filter panel (kept in the saved state so they survive a rotation).
    var openId: Long?
        get() = saved[KEY_OPEN]
        set(v) { saved[KEY_OPEN] = v }
    var panelOpen: Boolean
        get() = saved[KEY_PANEL] ?: false
        set(v) { saved[KEY_PANEL] = v }

    private companion object {
        const val PAGE_SIZE = 20
        const val KEY_TAB = "tab"
        const val KEY_PAGE = "page"
        const val KEY_QUERY = "query"
        const val KEY_STARS = "stars"
        const val KEY_KIND = "kind"
        const val KEY_REVIEWER = "reviewer"
        const val KEY_FROM = "from"
        const val KEY_TO = "to"
        const val KEY_OPEN = "open_feedback"
        const val KEY_PANEL = "filter_panel"
    }
}
