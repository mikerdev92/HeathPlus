package com.healthplus.app.ui.ad

import android.app.DatePickerDialog
import android.app.Dialog
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.text.InputFilter
import android.text.InputType
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.core.view.ViewCompat
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.data.ad.NoticeNewsRepository
import com.healthplus.app.domain.NoticeNews
import com.healthplus.app.domain.NoticeNewsSort
import com.healthplus.app.domain.NoticeNewsStatus
import com.healthplus.app.domain.Page
import com.healthplus.app.domain.AdClassification
import com.healthplus.app.domain.AdKind
import com.healthplus.app.domain.ShopNotice
import com.healthplus.app.ui.common.bottomSheet
import com.healthplus.app.ui.common.confirmPopup
import com.healthplus.app.ui.common.pagination
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.blackButton
import com.healthplus.app.ui.kit.circle
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onBack
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.selectableBorderless
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.AdMenuItem
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteSearchHeader
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject

/**
 * Ad manage → Notice news, and Image ad (the same page; [AdKind] from the route picks the list and wording). Header with search; Sort at the left and Filter at the right (status: All, Paid confirm
 * waiting, Waiting display, Displaying, Rejected); then the ads as cards: status badge at the top right, Request
 * date, Display date, Visitors (today / total), Title, Paid price and More. More shows the content summary and
 * Remove. Tapping a card opens its details in a modal. The blue + at the bottom right adds one. Example data.
 */
@AndroidEntryPoint
class NoticeNewsFragment : MainPageFragment() {
    private val vm: NoticeNewsViewModel by viewModels()
    private val kind: AdKind get() = AdKind.valueOf(requireArguments().getString(ARG_KIND) ?: AdKind.NEWS.name)
    private val texts: AdTexts get() = AdTexts.of(kind)
    override val selectedItem get() = DrawerItem.AD
    private var searchShown = false
    private lateinit var bar: LinearLayout
    private lateinit var lazy: LazyList
    private var lastKey: Any? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        bar = ctx.vertical { setBackgroundColor(UiColors.White) }
        lazy = LazyList(ctx).apply { view.padDp(12, 0, 12, 88) }
        frame.hideNavWhileScrolling(lazy.view)
        frame.setBody(ctx.frame {
            setBackgroundColor(UiColors.PageGrey)
            addView(ctx.vertical {
                addView(bar)
                addView(lazy.view, lp(MATCH, 0, 1f))
            }, flp())
            addView(addButton(), flp(dp(56), dp(56), Gravity.BOTTOM or Gravity.END) { rightMargin = dp(16); bottomMargin = dp(16) })
        })
        onBack({ vm.headerSearch.value }) { vm.setHeaderSearch(false) }
        collect(vm.headerSearch) { renderHeader(it) }
        collect(combine(vm.sort, vm.status) { s, f -> s to f }) { renderBar() }
        collect(combine(vm.page, vm.expanded) { p, e -> p to e }) { (p, e) -> renderList(p, e) }
        vm.detail.takeIf { it != 0L }?.let(vm::item)?.let(::openItem)
        if (vm.requestOpen) openRequest()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        searchShown = false
        lastKey = null
    }

    private fun renderHeader(searching: Boolean) {
        if (searching && searchShown) return
        searchShown = searching
        val ctx = requireContext()
        if (searching) {
            frame.setHeader(ctx.whiteSearchHeader(vm.query.value, vm::setQuery, { vm.setHeaderSearch(false) },
                getString(R.string.news_search_hint)).view)
            return
        }
        val search = ctx.iconButton(R.drawable.ic_tb_search, UiColors.Title, getString(R.string.search)) { vm.setHeaderSearch(true) }
        frame.setHeader(whiteHeader(getString(if (kind == AdKind.IMAGE) AdMenuItem.IMAGE.label else AdMenuItem.NOTICE_NEWS.label), actions = listOf(search)).view)
    }

    /** Sort (left) and Filter (right); Filter is blue with a dot while a status is chosen. */
    private fun renderBar() {
        val ctx = requireContext()
        bar.removeAllViews()
        val status = vm.statusValue
        val on = status != null
        bar.addView(ctx.horizontal {
            padDp(4, 0)
            addView(ctx.horizontal {
                padDp(10, 10)
                gravity = Gravity.CENTER_VERTICAL
                background = selectable(ctx)
                onClick { showSortSheet() }
                addView(ctx.icon(R.drawable.ic_tb_arrows_sort, UiColors.Title, 18))
                addView(ctx.text(getString(vm.sortValue.label()), 14, maxLines = 1) { padDp(6, 0, 0, 0) })
                addView(ctx.icon(R.drawable.ic_tb_chevron_down, UiColors.Grey, 16), lp(dp(16), dp(16)).apply { leftMargin = dp(2) })
            })
            addView(View(ctx), lp(0, 1, 1f))
            val color = if (on) UiColors.Blue else UiColors.Title
            addView(ctx.horizontal {
                padDp(10, 10)
                gravity = Gravity.CENTER_VERTICAL
                background = selectable(ctx)
                onClick { showFilterSheet() }
                addView(ctx.text(status?.let { getString(it.label()) } ?: getString(R.string.filter), 14, color, bold = on, maxLines = 1))
                addView(ctx.frame {
                    addView(ctx.icon(R.drawable.ic_tb_filter, color, 18), flp(dp(18), dp(18)))
                    if (on) addView(View(ctx).apply { background = circle(UiColors.Price) }, flp(dp(6), dp(6), Gravity.TOP or Gravity.END))
                }, lp(dp(18), dp(18)).apply { leftMargin = dp(6) })
            })
        })
        bar.addView(ctx.divider())
    }

    private fun renderList(page: Page<NoticeNews>, expanded: Set<Long>) {
        val ctx = requireContext()
        val key = listOf(vm.query.value, vm.sort.value, vm.status.value, page.page, page.total)
        val same = key == lastKey
        lastKey = key
        val head = mutableListOf<() -> View>({
            ctx.text(resources.getQuantityString(R.plurals.news_found, page.total, page.total), 13, UiColors.Grey) { padDp(4, 12, 4, 0) }
        })
        if (page.items.isEmpty()) head += {
            ctx.text(getString(texts.empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) }
        }
        val tail = mutableListOf<() -> View>()
        if (page.totalPages > 1) tail += { ctx.pagination(page.page, page.totalPages, vm::setPage)!! }
        lazy.submit(head, page.items.map { n -> { card(n, n.id in expanded) } }, tail, same)
    }

    /** One ad: badge at the top right; tapping the card opens the details. */
    private fun card(n: NoticeNews, open: Boolean): View {
        val ctx = requireContext()
        return ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 10, UiColors.Border)
            padDp(14, 10, 14, 6)
            layoutParams = lp().apply { topMargin = dp(8) }
            isClickable = true
            onClick { vm.setDetail(n.id); openItem(n) }
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                addView(info(R.string.news_requested, n.requestedAt), lp(0, WRAP, 1f))
                addView(badge(n.status), lp(WRAP, WRAP).apply { leftMargin = dp(8) })
            })
            addView(info(R.string.news_display, "${n.displayFrom} ~ ${n.displayTo}"))
            // Image ad cards have no visitors or title line.
            if (kind != AdKind.IMAGE) {
                addView(info(R.string.news_visitors, getString(R.string.news_visitors_value, n.todayVisitors, n.totalVisitors)))
                addView(ctx.text(n.title, 15, UiColors.Title, bold = true, maxLines = 2), lp().apply { topMargin = dp(6) })
            }
            // Paid price, with More / Less at the right.
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                addView(info(R.string.news_paid, money(n.paid), UiColors.Price), lp(0, WRAP, 1f))
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectableBorderless(ctx)
                    padDp(6, 6, 0, 6)
                    onClick { vm.toggleExpanded(n.id) }
                    addView(ctx.text(getString(if (open) R.string.reduce_less else R.string.reduce_more), 13, UiColors.Blue, maxLines = 1))
                    addView(ctx.icon(if (open) R.drawable.ic_tb_chevron_up else R.drawable.ic_tb_chevron_down, UiColors.Blue, 14),
                        lp(dp(14), dp(14)).apply { leftMargin = dp(2) })
                })
            })
            if (open && kind == AdKind.IMAGE) {
                // Image ad: Ad position, the image, the bill, then Delete.
                addView(info(R.string.img_position, imagePosition(n)), lp().apply { topMargin = dp(4) })
                addView(ctx.text(getString(R.string.img_notice), 13, UiColors.Grey) { padDp(0, 8, 0, 4) })
                addView(bannerImage(n), lp(MATCH, dp(110)))
                addView(ctx.text(getString(R.string.img_bill), 13, UiColors.Grey) { padDp(0, 10, 0, 4) })
                addView(bill(n))
            } else if (open) {
                addView(ctx.text(n.content, 13, UiColors.Grey, maxLines = 3) {
                    background = ctx.roundedDp(UiColors.PageGrey, 6)
                    padDp(10, 8)
                }, lp().apply { topMargin = dp(4) })
            }
            if (open) {
                addView(ctx.horizontal {
                    gravity = Gravity.END
                    addView(ctx.horizontal {
                        gravity = Gravity.CENTER_VERTICAL
                        background = selectableBorderless(ctx)
                        padDp(6, 8, 0, 6)
                        val label = getString(if (kind == AdKind.IMAGE) R.string.delete else R.string.news_remove)
                        contentDescription = label
                        onClick { confirmRemove(n) }
                        addView(ctx.icon(R.drawable.ic_tb_trash, UiColors.Price, 16), lp(dp(16), dp(16)))
                        addView(ctx.text(label, 13, UiColors.Price, maxLines = 1), lp(WRAP, WRAP).apply { leftMargin = dp(4) })
                    })
                })
            }
        }
    }

    /** Tapping a card: Notice news opens its details; Image ad shows its image. */
    private fun openItem(n: NoticeNews) = if (kind == AdKind.IMAGE) showImage(n) else openDetail(n)

    /** The image ad's picture over a dark full-screen backdrop; tapping anywhere (or Back) closes it. */
    private fun showImage(n: NoticeNews) {
        val ctx = requireContext()
        val dialog = Dialog(ctx, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.setContentView(ctx.frame {
            setBackgroundColor(0xF0000000.toInt())
            onClick { dialog.dismiss() }
            addView(ctx.vertical {
                addView(ctx.text(imagePosition(n), 13, 0xCCFFFFFF.toInt(), maxLines = 1) { padDp(0, 0, 0, 8) })
                addView(bannerImage(n, large = true), lp(MATCH, (resources.displayMetrics.widthPixels - dp(32)) * 9 / 16))
            }, flp(MATCH, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER) { leftMargin = dp(16); rightMargin = dp(16) })
            addView(ctx.iconButton(R.drawable.ic_tb_x, UiColors.White, getString(R.string.close)) { dialog.dismiss() },
                flp(dp(48), dp(48), Gravity.TOP or Gravity.END) { topMargin = dp(8); rightMargin = dp(8) })
        })
        dialog.setOnDismissListener { vm.setDetail(0L) }
        track(dialog).show()
    }

    /** Where an image ad shows: the part of its name before ":" (e.g. "Home banner"). */
    private fun imagePosition(n: NoticeNews): String = n.title.substringBefore(":").trim()

    /**
     * The ad image. The example data has no picture files, so it is drawn: a tinted banner (colour by position)
     * with a picture icon and the ad's caption.
     */
    private fun bannerImage(n: NoticeNews, large: Boolean = false): View {
        val ctx = requireContext()
        val palette = listOf(0xFF1C6DD0, 0xFF1F9D6B, 0xFFF08C00, 0xFFD9433F, 0xFF7C4DFF).map { it.toInt() }
        val color = palette[Math.floorMod(imagePosition(n).hashCode(), palette.size)]
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            background = ctx.roundedDp(color, 8)
            padDp(16, 0)
            contentDescription = n.title
            val iconSize = if (large) 56 else 36
            addView(ctx.icon(R.drawable.ic_tb_photo, UiColors.White, iconSize), lp(dp(iconSize), dp(iconSize)))
            addView(ctx.vertical {
                addView(ctx.text(imagePosition(n), if (large) 13 else 11, 0xCCFFFFFF.toInt(), maxLines = 1))
                addView(ctx.text(n.title.substringAfter(":").trim(), if (large) 24 else 17, UiColors.White, bold = true, maxLines = 3))
            }, lp(0, WRAP, 1f).apply { leftMargin = dp(14) })
        }
    }

    /** The bill: classification chosen, display days, and the amount paid. */
    private fun bill(n: NoticeNews): View {
        val ctx = requireContext()
        val days = NoticeNewsRepository.days(n.displayFrom, n.displayTo)
        return ctx.vertical {
            background = ctx.roundedDp(UiColors.PageGrey, 6)
            padDp(10, 4, 10, 8)
            n.classification?.let { addView(info(R.string.news_classification, classText(it))) }
            addView(info(R.string.img_bill_days, getString(R.string.pref_period_days, days)))
            addView(info(R.string.img_bill_requested, n.requestedAt))
            if (n.byPoints) addView(info(R.string.img_bill_payment, getString(R.string.pref_type_points)))
            addView(info(R.string.img_bill_total, money(n.paid), UiColors.Price))
        }
    }

    private fun info(@StringRes label: Int, value: String, color: Int = UiColors.Title): View {
        val ctx = requireContext()
        return ctx.horizontal {
            addView(ctx.text(getString(label), 13, UiColors.Grey, maxLines = 1), lp(WRAP, WRAP).apply { rightMargin = dp(8) })
            addView(ctx.text(value, 13, color, maxLines = 1), lp(0, WRAP, 1f))
            layoutParams = lp().apply { topMargin = dp(3) }
        }
    }

    private fun badge(s: NoticeNewsStatus): View {
        val (fg, bg) = when (s) {
            NoticeNewsStatus.PAY_CONFIRM -> 0xFFB26A00.toInt() to 0xFFFFF4E0.toInt()
            NoticeNewsStatus.WAITING_DISPLAY -> UiColors.Blue to UiColors.SoftBlue
            NoticeNewsStatus.DISPLAYING -> 0xFF15803D.toInt() to 0xFFE7F6EC.toInt()
            NoticeNewsStatus.REJECTED -> UiColors.Price to 0xFFFDECEC.toInt()
        }
        val ctx = requireContext()
        return ctx.text(getString(s.label()), 11, fg, bold = true, maxLines = 1) {
            background = ctx.roundedDp(bg, 10)
            padDp(8, 2)
        }
    }

    private fun confirmRemove(n: NoticeNews) {
        val ctx = requireContext()
        track(ctx.confirmPopup(
            icon = R.drawable.ic_tb_trash,
            message = getString(texts.removeConfirm),
            detail = n.title,
            confirmLabel = getString(R.string.news_remove),
            cancelLabel = getString(R.string.cancel),
            onConfirm = {
                vm.remove(n.id)
                Toast.makeText(ctx, texts.removed, Toast.LENGTH_SHORT).show()
            },
        ))
    }

    /** The ad's details in a modal: badge, title, all the facts, the full content, the reason when rejected. */
    private fun openDetail(n: NoticeNews) {
        val ctx = requireContext()
        val content = ctx.vScroll(ctx.vertical {
                padDp(16, 18, 16, 12)
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ctx.text(getString(texts.detail), 13, UiColors.Grey), lp(0, WRAP, 1f))
                    addView(badge(n.status))
                })
                addView(ctx.text(n.title, 18, UiColors.Title, bold = true), lp().apply { topMargin = dp(8) })
                addView(info(R.string.news_requested, n.requestedAt), lp().apply { topMargin = dp(10) })
                addView(info(R.string.news_display, "${n.displayFrom} ~ ${n.displayTo}"))
                addView(info(R.string.news_visitors, getString(R.string.news_visitors_value, n.todayVisitors, n.totalVisitors)))
                addView(info(R.string.news_paid, money(n.paid), UiColors.Price))
                n.classification?.let { addView(info(R.string.news_classification, classText(it))) }
                n.rejectReason?.let {
                    addView(ctx.text(getString(R.string.pref_reason) + ": " + it, 13, UiColors.Price) {
                        background = ctx.roundedDp(0xFFFDECEC.toInt(), 6)
                        padDp(10, 8)
                    }, lp().apply { topMargin = dp(10) })
                }
                addView(ctx.text(getString(R.string.news_content), 13, UiColors.Grey) { padDp(0, 14, 0, 6) })
                addView(ctx.text(n.content, 14, UiColors.Title) { setLineSpacing(0f, 1.3f) })
                addView(ctx.blackButton(getString(R.string.close)) { closeModals() }, lp(MATCH, dp(44)).apply { topMargin = dp(16) })
            })
        showModal(content) { vm.setDetail(0L) }
    }

    // ---- News service request ----------------------------------------------------------------------------

    /**
     * "News service request": Notice (one of the shop's notices, from a bottom sheet), Display date (start and end,
     * date pickers from today), Ad classification (a priced choice, from a bottom sheet), the amount to pay, then
     * Cancel / Pay. Pay adds the ad as "Paid confirm waiting".
     */
    private fun openRequest() {
        val ctx = requireContext()
        val notice = ctx.text("", 15, UiColors.Title, maxLines = 2)
        val from = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val to = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val kind = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val image = this@NoticeNewsFragment.kind == AdKind.IMAGE
        val position = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val pointsBox = AppCompatCheckBox(ctx).apply { isClickable = false }
        val daysField = ctx.plainField("1", 15, InputType.TYPE_CLASS_NUMBER, onChange = { vm.rDays = it }).apply {
            filters = arrayOf(InputFilter.LengthFilter(3))
            setText(vm.rDays)
        }
        val amountDetail = ctx.text("", 13, UiColors.Grey)
        val total = ctx.text("", 18, UiColors.Price, bold = true, maxLines = 1)
        val error = ctx.text("", 13, UiColors.Price) { visibility = View.GONE; padDp(0, 10, 0, 0) }
        fun refresh() {
            val n = vm.rNotice.takeIf { it != 0L }?.let { id -> vm.shopNotices().firstOrNull { it.id == id } }
            notice.text = n?.title ?: getString(R.string.lowest_select)
            notice.setTextColor(if (n == null) UiColors.Placeholder else UiColors.Title)
            from.text = vm.rFrom
            to.text = vm.rTo
            position.text = vm.rPosition ?: getString(R.string.lowest_select)
            position.setTextColor(if (vm.rPosition == null) UiColors.Placeholder else UiColors.Title)
            pointsBox.isChecked = vm.rPoints
            val k = vm.rKind
            kind.text = k?.let(::classText) ?: getString(R.string.lowest_select)
            kind.setTextColor(if (k == null) UiColors.Placeholder else UiColors.Title)
            val days = vm.requestDays()
            amountDetail.text = if (k == null) getString(R.string.news_amount_hint)
                else getString(R.string.news_amount_detail, classText(k), days ?: 0) +
                    if (image && vm.rPoints) "\n" + getString(R.string.img_by_points) else ""
            total.text = money(k?.price ?: 0.0)
            error.visibility = View.GONE
        }
        refresh()
        daysField.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { refresh() }
        })
        val (buttons, _) = ctx.footerButtons(getString(R.string.cancel), getString(R.string.lowest_pay), onCancel = { closeModals() }) {
            val problem = vm.requestProblem()
            if (problem != null) {
                error.text = getString(problem)
                error.visibility = View.VISIBLE
                return@footerButtons
            }
            vm.submitRequest()
            closeModals()
            Toast.makeText(ctx, R.string.news_requested_ok, Toast.LENGTH_SHORT).show()
        }
        val content = ctx.vScroll(ctx.vertical {
            padDp(16, 18, 16, 8)
            addView(ctx.text(getString(texts.requestTitle), 18, UiColors.Title, bold = true) { gravity = Gravity.CENTER })
            addView(fieldLabel(texts.notice))
            addView(selectBox(notice, R.drawable.ic_tb_chevron_down) {
                val list = vm.shopNotices()
                choiceSheet(getString(texts.notice), list.map { it.title }, list.indexOfFirst { it.id == vm.rNotice }) {
                    vm.rNotice = list[it].id; refresh()
                }
            })
            if (image) {
                // Ad position, then "Request by preferential points".
                addView(fieldLabel(R.string.img_position))
                addView(selectBox(position, R.drawable.ic_tb_chevron_down) {
                    val list = NoticeNewsRepository.IMAGE_POSITIONS
                    choiceSheet(getString(R.string.img_position), list, list.indexOf(vm.rPosition)) { vm.rPosition = list[it]; refresh() }
                })
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectable(ctx)
                    padDp(0, 6)
                    onClick { vm.rPoints = !vm.rPoints; refresh() }
                    addView(pointsBox)
                    addView(ctx.text(getString(R.string.img_points_request), 14, UiColors.Title), lp(0, WRAP, 1f).apply { leftMargin = dp(2) })
                }, lp().apply { topMargin = dp(8) })
                // Start date and the number of display days.
                addView(fieldLabel(R.string.ra_start))
                addView(selectBox(from, R.drawable.ic_tb_calendar) { pickDate(vm.rFrom) { d -> vm.rFrom = d; refresh() } })
                addView(fieldLabel(R.string.img_days))
                addView(ctx.inputBox(daysField, 44) {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ctx.text(getString(R.string.lowest_days_unit), 14, UiColors.Grey), lp(WRAP, WRAP).apply { leftMargin = dp(6) })
                })
                addView(ctx.text(getString(R.string.img_days_hint), 12, UiColors.Grey) { padDp(0, 6, 0, 0) })
            } else {
                addView(fieldLabel(R.string.news_display))
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(selectBox(from, R.drawable.ic_tb_calendar) {
                        pickDate(vm.rFrom) { d -> vm.rFrom = d; if (vm.rTo < d) vm.rTo = d; refresh() }
                    }, lp(0, WRAP, 1f))
                    addView(ctx.text("~", 15, UiColors.Grey) { padDp(8, 0) })
                    addView(selectBox(to, R.drawable.ic_tb_calendar) { pickDate(vm.rTo) { d -> vm.rTo = d; refresh() } }, lp(0, WRAP, 1f))
                })
            }
            addView(fieldLabel(R.string.news_classification))
            addView(selectBox(kind, R.drawable.ic_tb_chevron_down) {
                val kinds = AdClassification.entries
                choiceSheet(getString(R.string.news_classification), kinds.map(::classText), kinds.indexOf(vm.rKind)) {
                    vm.rKind = kinds[it]; refresh()
                }
            })
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                background = ctx.roundedDp(UiColors.PageGrey, 8)
                padDp(12, 10)
                addView(ctx.vertical {
                    addView(ctx.text(getString(R.string.lowest_amount), 14, UiColors.Title, bold = true))
                    addView(amountDetail)
                }, lp(0, WRAP, 1f))
                addView(total)
            }, lp().apply { topMargin = dp(16) })
            addView(error)
            addView(buttons, lp().apply { topMargin = dp(12); leftMargin = -dp(12); rightMargin = -dp(12) })
        })
        showModal(content, dismissOnBackdrop = false) { vm.requestOpen = false }
    }

    /** "Choice 1 (¥30.00)". */
    private fun classText(c: AdClassification): String = getString(R.string.news_class_choice, c.choice, money(c.price))

    private fun fieldLabel(@StringRes res: Int): View = requireContext().text(getString(res), 13, UiColors.Grey) { padDp(0, 14, 0, 6) }

    /** Bordered box showing [value] and an icon; tapping it opens a choice. */
    private fun selectBox(value: TextView, @DrawableRes icon: Int, onClick: () -> Unit): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44)
            padDp(10, 0)
            background = ctx.roundedDp(UiColors.White, 6, UiColors.Border)
            onClick(onClick)
            addView(value, lp(0, WRAP, 1f))
            addView(ctx.icon(icon, UiColors.Grey, 18), lp(dp(18), dp(18)).apply { leftMargin = dp(4) })
        }
    }

    /** Date picker from today on, starting at [current]. */
    private fun pickDate(current: String, onPick: (String) -> Unit) {
        val c = Calendar.getInstance()
        current.split("-").mapNotNull { it.toIntOrNull() }.takeIf { it.size == 3 }?.let { (y, m, d) -> c.set(y, m - 1, d) }
        track(DatePickerDialog(requireContext(), { _, y, m, d -> onPick(String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d)) },
            c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).apply {
            datePicker.minDate = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            show()
        })
    }

    private fun showSortSheet() = choiceSheet(getString(R.string.order_sort_title),
        NoticeNewsSort.entries.map { getString(it.label()) }, NoticeNewsSort.entries.indexOf(vm.sortValue)) { vm.setSort(NoticeNewsSort.entries[it]) }

    private fun showFilterSheet() {
        val options = listOf<NoticeNewsStatus?>(null) + NoticeNewsStatus.entries
        choiceSheet(getString(R.string.filter), options.map { getString(it?.label() ?: R.string.pref_all) },
            options.indexOf(vm.statusValue)) { vm.setStatus(options[it]) }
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
        sheet = track(ctx.bottomSheet(content))
    }

    /** Round blue + at the bottom right: the News service request modal. */
    private fun addButton(): View {
        val ctx = requireContext()
        return ctx.frame {
            background = circle(UiColors.Blue)
            contentDescription = getString(texts.add)
            ViewCompat.setElevation(this, dp(6).toFloat())
            isClickable = true
            onClick { vm.startRequest(); openRequest() }
            addView(ctx.text("+", 30, UiColors.White) { gravity = Gravity.CENTER; includeFontPadding = false },
                FrameLayout.LayoutParams(MATCH, MATCH))
        }
    }

    companion object {
        /** Navigation argument: the [AdKind] name. */
        const val ARG_KIND = "kind"
    }
}

private fun money(v: Double) = String.format(Locale.US, "¥%.2f", v)

/** Wording that differs between Notice news and Image ad. */
private class AdTexts(
    @StringRes val empty: Int, @StringRes val removeConfirm: Int, @StringRes val removed: Int, @StringRes val detail: Int,
    @StringRes val requestTitle: Int, @StringRes val notice: Int, @StringRes val add: Int,
) {
    companion object {
        fun of(kind: AdKind) = if (kind == AdKind.IMAGE) AdTexts(R.string.img_empty, R.string.img_remove_confirm,
            R.string.img_removed, R.string.img_detail, R.string.img_request_title, R.string.img_notice, R.string.img_add)
        else AdTexts(R.string.news_empty, R.string.news_remove_confirm, R.string.news_removed, R.string.news_detail,
            R.string.news_request_title, R.string.news_notice, R.string.news_add)
    }
}

@StringRes
private fun NoticeNewsStatus.label(): Int = when (this) {
    NoticeNewsStatus.PAY_CONFIRM -> R.string.news_status_pay
    NoticeNewsStatus.WAITING_DISPLAY -> R.string.news_status_waiting
    NoticeNewsStatus.DISPLAYING -> R.string.news_status_displaying
    NoticeNewsStatus.REJECTED -> R.string.news_status_rejected
}

@StringRes
private fun NoticeNewsSort.label(): Int = when (this) {
    NoticeNewsSort.REQUEST -> R.string.news_sort_request
    NoticeNewsSort.DISPLAY -> R.string.news_sort_display
    NoticeNewsSort.VISITORS -> R.string.news_sort_visitors
    NoticeNewsSort.PAID -> R.string.news_sort_paid
}

@HiltViewModel
class NoticeNewsViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: NoticeNewsRepository,
) : ViewModel() {
    private val kind: AdKind = AdKind.valueOf(saved.get<String>(NoticeNewsFragment.ARG_KIND) ?: AdKind.NEWS.name)
    val query: StateFlow<String> = saved.getStateFlow(KEY_QUERY, "")
    val headerSearch: StateFlow<Boolean> = saved.getStateFlow(KEY_HEADER_SEARCH, false)
    val sort: StateFlow<String> = saved.getStateFlow(KEY_SORT, NoticeNewsSort.REQUEST.name)
    val status: StateFlow<String> = saved.getStateFlow(KEY_STATUS, "")
    private val pageNo: StateFlow<Int> = saved.getStateFlow(KEY_PAGE, 1)
    private val expandedArr: StateFlow<LongArray> = saved.getStateFlow(KEY_EXPANDED, LongArray(0))
    val expanded: StateFlow<Set<Long>> = combine(expandedArr, pageNo) { a, _ -> a.toSet() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, expandedArr.value.toSet())

    val sortValue: NoticeNewsSort get() = NoticeNewsSort.valueOf(sort.value)
    val statusValue: NoticeNewsStatus? get() = status.value.takeIf { it.isNotEmpty() }?.let(NoticeNewsStatus::valueOf)

    val page: StateFlow<Page<NoticeNews>> = combine(query, sort, status, pageNo, repo.changes) { _, _, _, p, _ -> pageOf(p) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, pageOf(pageNo.value))

    private fun pageOf(page: Int): Page<NoticeNews> {
        val all = repo.list(kind, query.value, statusValue, sortValue)
        val totalPages = maxOf(1, (all.size + PAGE_SIZE - 1) / PAGE_SIZE)
        val p = page.coerceIn(1, totalPages)
        return Page(all.drop((p - 1) * PAGE_SIZE).take(PAGE_SIZE), p, totalPages, all.size)
    }

    fun setQuery(q: String) { if (q != query.value) { saved[KEY_QUERY] = q; saved[KEY_PAGE] = 1 } }
    fun setSort(s: NoticeNewsSort) { saved[KEY_SORT] = s.name; saved[KEY_PAGE] = 1 }
    fun setStatus(s: NoticeNewsStatus?) { saved[KEY_STATUS] = s?.name ?: ""; saved[KEY_PAGE] = 1 }
    fun setPage(p: Int) { saved[KEY_PAGE] = p }
    fun setHeaderSearch(open: Boolean) {
        saved[KEY_HEADER_SEARCH] = open
        if (!open) setQuery("")
    }

    fun toggleExpanded(id: Long) {
        val now = expandedArr.value.toSet()
        saved[KEY_EXPANDED] = (if (id in now) now - id else now + id).toLongArray()
    }

    fun item(id: Long): NoticeNews? = repo.item(kind, id)
    fun remove(id: Long) = repo.remove(kind, id)

    // News service request (kept in the saved state so the modal survives a rotation).
    var requestOpen: Boolean
        get() = saved[KEY_R_OPEN] ?: false
        set(v) { saved[KEY_R_OPEN] = v }
    var rNotice: Long
        get() = saved[KEY_R_NOTICE] ?: 0L
        set(v) { saved[KEY_R_NOTICE] = v }
    var rFrom: String
        get() = saved[KEY_R_FROM] ?: NoticeNewsRepository.today()
        set(v) { saved[KEY_R_FROM] = v }
    var rTo: String
        get() = saved[KEY_R_TO] ?: NoticeNewsRepository.today()
        set(v) { saved[KEY_R_TO] = v }
    var rKind: AdClassification?
        get() = saved.get<String>(KEY_R_KIND)?.let { runCatching { AdClassification.valueOf(it) }.getOrNull() }
        set(v) { saved[KEY_R_KIND] = v?.name }

    /** Image ad: ad position, "request by preferential points", and the number of display days (typed). */
    var rPosition: String?
        get() = saved[KEY_R_POSITION]
        set(v) { saved[KEY_R_POSITION] = v }
    var rPoints: Boolean
        get() = saved[KEY_R_POINTS] ?: false
        set(v) { saved[KEY_R_POINTS] = v }
    var rDays: String
        get() = saved[KEY_R_DAYS] ?: ""
        set(v) { saved[KEY_R_DAYS] = v }

    fun shopNotices(): List<ShopNotice> = repo.shopNotices(kind)

    /** Empty request: no notice or classification; shown from tomorrow for 7 days. */
    fun startRequest() {
        requestOpen = true
        rNotice = 0L
        rFrom = NoticeNewsRepository.shift(NoticeNewsRepository.today(), 1)
        rTo = NoticeNewsRepository.shift(rFrom, 6)
        rKind = null
        rPosition = null
        rPoints = false
        rDays = "7"
    }

    fun requestDays(): Int? = if (kind == AdKind.IMAGE) rDays.toIntOrNull()?.takeIf { it >= 1 }
        else if (rTo >= rFrom) NoticeNewsRepository.days(rFrom, rTo) else null

    @StringRes
    fun requestProblem(): Int? = when {
        rNotice == 0L -> if (kind == AdKind.IMAGE) R.string.img_err_notice else R.string.news_err_notice
        kind == AdKind.IMAGE && rPosition == null -> R.string.img_err_position
        rFrom < NoticeNewsRepository.today() -> R.string.pref_err_past
        kind == AdKind.IMAGE && requestDays() == null -> R.string.img_days_hint
        kind != AdKind.IMAGE && rTo < rFrom -> R.string.pref_err_order
        rKind == null -> R.string.news_err_classification
        else -> null
    }

    fun submitRequest() {
        if (kind == AdKind.IMAGE) {
            val to = NoticeNewsRepository.shift(rFrom, requestDays()!! - 1)
            repo.request(kind, rNotice, rFrom, to, rKind!!, rPosition, rPoints)
        } else repo.request(kind, rNotice, rFrom, rTo, rKind!!)
        requestOpen = false
        // Show the new one: newest request first, all statuses, page 1.
        setSort(NoticeNewsSort.REQUEST)
        setStatus(null)
    }

    /** The ad shown in the detail modal (0 = none); kept so the modal reopens after a rotation. */
    val detail: Long get() = saved[KEY_DETAIL] ?: 0L
    fun setDetail(id: Long) { saved[KEY_DETAIL] = id }

    private companion object {
        const val PAGE_SIZE = 20
        const val KEY_QUERY = "query"
        const val KEY_HEADER_SEARCH = "header_search"
        const val KEY_SORT = "sort"
        const val KEY_STATUS = "status"
        const val KEY_PAGE = "page"
        const val KEY_EXPANDED = "expanded"
        const val KEY_DETAIL = "detail"
        const val KEY_R_OPEN = "r_open"
        const val KEY_R_NOTICE = "r_notice"
        const val KEY_R_FROM = "r_from"
        const val KEY_R_TO = "r_to"
        const val KEY_R_KIND = "r_kind"
        const val KEY_R_POSITION = "r_position"
        const val KEY_R_POINTS = "r_points"
        const val KEY_R_DAYS = "r_days"
    }
}
