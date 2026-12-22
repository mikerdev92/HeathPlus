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
import androidx.navigation.fragment.findNavController
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import kotlinx.coroutines.launch
import com.healthplus.app.core.ApiResult
import com.healthplus.app.ui.messageRes
import com.healthplus.app.ui.kit.toastResult
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.data.ad.NoticeNewsRepository
import com.healthplus.app.data.files.FileRepository
import com.healthplus.app.data.remote.shop.ShopFileDto
import com.healthplus.app.ui.kit.PhotoScale
import com.healthplus.app.ui.kit.PhotoSize
import com.healthplus.app.ui.kit.productPhoto
import com.healthplus.app.domain.NoticeNews
import com.healthplus.app.domain.NoticeNewsSort
import com.healthplus.app.domain.NoticeNewsStatus
import com.healthplus.app.domain.Page
import com.healthplus.app.domain.AdClassification
import com.healthplus.app.domain.AdKind
import com.healthplus.app.domain.CensorImagePosition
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
import com.healthplus.app.ui.kit.hScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.AdMenuItem
import com.healthplus.app.ui.main.CensorMenuItem
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteSearchHeader
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject
import com.healthplus.app.ui.kit.tone

/**
 * Ad manage → Notice news, and Image ad (the same page; [AdKind] from the route picks the list and wording). Header with search; Sort at the left and Filter at the right (status: All, Paid confirm
 * waiting, Waiting display, Displaying, Rejected); then the ads as cards: status badge at the top right, Request
 * date, Display date, Visitors (today / total), Title, Paid price and More. More shows the content summary and
 * Remove. Tapping a card opens its details in a modal. The blue + at the bottom right adds one. From shops-service.
 */
@AndroidEntryPoint
class NoticeNewsFragment : MainPageFragment() {

    private val vm: NoticeNewsViewModel by viewModels()
    private val kind: AdKind get() = AdKind.valueOf(requireArguments().getString(ARG_KIND) ?: AdKind.NEWS.name)
    private val texts: AdTexts get() = AdTexts.of(kind)
    override val selectedItem get() = if (kind.censorship) DrawerItem.CENSOR else DrawerItem.AD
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
                addView(syncStatusView(vm.sync) { vm.reload() })
                addView(bar)
                addView(lazy.view, lp(MATCH, 0, 1f))
            }, flp())
            // Placing or removing an ad is Priority product management (censorship requests go by their own pages).
            if (mayPlace) addView(addButton(), flp(dp(56), dp(56), Gravity.BOTTOM or Gravity.END) { rightMargin = dp(16); bottomMargin = dp(16) })
        })
        onBack({ vm.headerSearch.value }) { vm.setHeaderSearch(false) }
        collect(vm.headerSearch) { renderHeader(it) }
        collect(combine(vm.sort, vm.status) { s, f -> s to f }) { renderBar() }
        collect(combine(vm.page, vm.expanded) { p, e -> p to e }) { (p, e) -> renderList(p, e) }
        vm.detail.takeIf { it != 0L }?.let(vm::item)?.let(::openItem)
        // Back from Approved notices / image ads: the one selected there (an image ad also sets the position).
        findNavController().currentBackStackEntry?.savedStateHandle?.let { result ->
            result.remove<Long>(ApprovedNoticesFragment.RESULT)?.let { id ->
                vm.rNotice = id
                if (kind.isImage) vm.shopNotices().firstOrNull { it.id == id }?.let { vm.rPosition = it.position ?: it.title }
            }
        }
        if (vm.requestOpen) openAnyRequest()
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
        frame.setHeader(whiteHeader(getString(when (kind) {
            AdKind.NEWS -> AdMenuItem.NOTICE_NEWS.label
            AdKind.IMAGE -> AdMenuItem.IMAGE.label
            AdKind.CENSOR_NEWS -> CensorMenuItem.NOTICE_NEWS.label
            AdKind.CENSOR_IMAGE -> CensorMenuItem.IMAGE.label
        }), actions = listOf(search)).view)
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
            // Publication censorship requests are not shown or paid for: no display date or paid price.
            if (!kind.censorship) addView(info(R.string.news_display, "${n.displayFrom} ~ ${n.displayTo}"))
            // Image ad cards have no visitors or title line.
            if (!kind.isImage) {
                addView(info(R.string.news_visitors, getString(R.string.news_visitors_value, n.todayVisitors, n.totalVisitors)))
                addView(ctx.text(n.title, 15, UiColors.Title, bold = true, maxLines = 2), lp().apply { topMargin = dp(6) })
            }
            // Paid price (not for censorship requests), with More / Less at the right.
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                if (kind.censorship) addView(View(ctx), lp(0, 0, 1f))
                else addView(info(R.string.news_paid, money(n.paid), UiColors.Price), lp(0, WRAP, 1f))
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
            if (open && kind.isImage) {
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
                    // Shop Wallet management: pay the waiting bill from the shop wallet.
                    if (n.status == NoticeNewsStatus.PAY_CONFIRM && !n.byPoints && com.healthplus.app.data.store.AppMode.can("AD_WALLET")) addView(ctx.horizontal {
                        gravity = Gravity.CENTER_VERTICAL
                        background = selectableBorderless(ctx)
                        padDp(6, 8, 6, 6)
                        contentDescription = getString(R.string.ad_pay_wallet)
                        onClick { confirmPayFromWallet(n) }
                        addView(ctx.icon(R.drawable.ic_tb_wallet, UiColors.Blue, 16), lp(dp(16), dp(16)))
                        addView(ctx.text(getString(R.string.ad_pay_wallet), 13, UiColors.Blue, maxLines = 1), lp(WRAP, WRAP).apply { leftMargin = dp(4) })
                    }, lp(WRAP, WRAP).apply { rightMargin = dp(8) })
                    if (mayPlace) addView(ctx.horizontal {
                        gravity = Gravity.CENTER_VERTICAL
                        background = selectableBorderless(ctx)
                        padDp(6, 8, 0, 6)
                        val label = getString(if (kind.isImage) R.string.delete else R.string.news_remove)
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
    private fun openItem(n: NoticeNews) = if (kind.isImage) showImage(n) else openDetail(n)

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
            addView(ctx.iconButton(R.drawable.ic_tb_x, UiColors.OnColor, getString(R.string.close)) { dialog.dismiss() },
                flp(dp(48), dp(48), Gravity.TOP or Gravity.END) { topMargin = dp(8); rightMargin = dp(8) })
        })
        dialog.setOnDismissListener { vm.setDetail(0L) }
        track(dialog).show()
    }

    /** Where an image ad shows: the part of its name before ":" (e.g. "Home banner"). */
    private fun imagePosition(n: NoticeNews): String = n.title.substringBefore(":").trim()

    /**
     * The ad image: the picture of the approved image ad it was requested with. Older ads carry no picture, so theirs is
     * drawn: a tinted banner (colour by position) with a picture icon and the ad's caption.
     */
    private fun bannerImage(n: NoticeNews, large: Boolean = false): View {
        val ctx = requireContext()
        n.imageUrl?.let { url ->
            return ctx.productPhoto(url, radiusDp = 8, paddingDp = 0, size = if (large) PhotoSize.LARGE else PhotoSize.MEDIUM).apply {
                background = ctx.roundedDp(UiColors.PageGrey, 8)
                contentDescription = n.title
            }
        }
        val palette = listOf(0xFF1C6DD0, 0xFF1F9D6B, 0xFFF08C00, 0xFFD9433F, 0xFF7C4DFF).map { it.toInt() }
        val color = palette[Math.floorMod(imagePosition(n).hashCode(), palette.size)]
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            background = ctx.roundedDp(color, 8)
            padDp(16, 0)
            contentDescription = n.title
            val iconSize = if (large) 56 else 36
            addView(ctx.icon(R.drawable.ic_tb_photo, UiColors.OnColor, iconSize), lp(dp(iconSize), dp(iconSize)))
            addView(ctx.vertical {
                addView(ctx.text(imagePosition(n), if (large) 13 else 11, 0xCCFFFFFF.toInt(), maxLines = 1))
                addView(ctx.text(n.title.substringAfter(":").trim(), if (large) 24 else 17, UiColors.OnColor, bold = true, maxLines = 3))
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
            NoticeNewsStatus.PAY_CONFIRM -> tone(0xFFB26A00.toInt()) to tone(0xFFFFF4E0.toInt())
            NoticeNewsStatus.WAITING_DISPLAY -> UiColors.Blue to UiColors.SoftBlue
            NoticeNewsStatus.DISPLAYING -> tone(0xFF15803D.toInt()) to tone(0xFFE7F6EC.toInt())
            NoticeNewsStatus.REJECTED -> UiColors.Price to tone(0xFFFDECEC.toInt())
            NoticeNewsStatus.SUBMITTED -> UiColors.Blue to UiColors.SoftBlue
            NoticeNewsStatus.UNDER_REVIEW -> tone(0xFFB26A00.toInt()) to tone(0xFFFFF4E0.toInt())
            NoticeNewsStatus.APPROVED -> tone(0xFF15803D.toInt()) to tone(0xFFE7F6EC.toInt())
        }
        val ctx = requireContext()
        return ctx.text(getString(s.label()), 11, fg, bold = true, maxLines = 1) {
            background = ctx.roundedDp(bg, 10)
            padDp(8, 2)
        }
    }

    /** Shows the amount and the wallet balance, then pays (refused by the server when the balance is short). */
    private fun confirmPayFromWallet(n: NoticeNews) {
        vm.walletBalance { balance ->
            val ctx = context ?: return@walletBalance
            val money = { v: Double -> "¥" + String.format(java.util.Locale.US, "%,.2f", v) }
            track(ctx.confirmPopup(
                icon = R.drawable.ic_tb_wallet,
                message = getString(R.string.ad_pay_wallet_confirm, money(n.paid)),
                detail = getString(R.string.ad_pay_wallet_balance, money(balance)) + "\n" + n.title,
                confirmLabel = getString(R.string.ad_pay_wallet),
                cancelLabel = getString(R.string.cancel),
                onConfirm = { vm.payFromWallet(n.id) { r -> context?.toastResult(r, R.string.ad_paid_wallet) } },
            ))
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
                vm.remove(n.id) { r -> context?.toastResult(r, texts.removed) }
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
                if (!kind.censorship) addView(info(R.string.news_display, "${n.displayFrom} ~ ${n.displayTo}"))
                addView(info(R.string.news_visitors, getString(R.string.news_visitors_value, n.todayVisitors, n.totalVisitors)))
                if (!kind.censorship) addView(info(R.string.news_paid, money(n.paid), UiColors.Price))
                n.classification?.let { addView(info(R.string.news_classification, classText(it))) }
                n.description?.let { addView(info(R.string.cn_description, it)) }
                if (n.withContact) addView(info(R.string.cn_contact_short, getString(R.string.cn_included)))
                if (n.withImages) addView(info(R.string.cn_images_short, getString(R.string.cn_included)))
                n.rejectReason?.let {
                    addView(ctx.text(getString(R.string.pref_reason) + ": " + it, 13, UiColors.Price) {
                        background = ctx.roundedDp(tone(0xFFFDECEC.toInt()), 6)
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
    /** Publication censorship → Notice news has its own request modal; the other lists share [openRequest]. */
    private fun openAnyRequest() = when (kind) {
        AdKind.CENSOR_NEWS -> openNewsRequest()
        AdKind.CENSOR_IMAGE -> openImageRequest()
        else -> openRequest()
    }

    /**
     * Publication censorship image ad creating request: title with "? Image size based on position" (a tooltip),
     * Ad position (bottom sheet), "I've got the approval from admin", the send-to-admin note, the admin username
     * (tap to copy), Additional info, Contact info, Description, Cancel / OK.
     */
    private fun openImageRequest() {
        val ctx = requireContext()
        val error = ctx.text("", 13, UiColors.Price) { visibility = View.GONE; padDp(0, 10, 0, 0) }
        val position = ctx.text("", 15, UiColors.Title, maxLines = 1)
        fun refresh() {
            val p = vm.ciPosition
            position.text = p?.let { getString(it.label()) } ?: getString(R.string.lowest_select)
            position.setTextColor(if (p == null) UiColors.Placeholder else UiColors.Title)
            error.visibility = View.GONE
        }
        fun field(hint: String, value: String, max: Int, lines: Int, onChange: (String) -> Unit) =
            ctx.plainField(hint, 15, onChange = { onChange(it); error.visibility = View.GONE }).apply {
                filters = arrayOf(InputFilter.LengthFilter(max))
                if (lines > 1) {
                    isSingleLine = false
                    minLines = lines
                    maxLines = lines + 4
                    gravity = Gravity.TOP or Gravity.START
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                }
                setText(value)
            }
        refresh()
        val (buttons, _) = ctx.footerButtons(getString(R.string.cancel), getString(R.string.ok), onCancel = { closeModals() }) {
            val problem = vm.imageProblem()
            if (problem != null) {
                error.text = getString(problem)
                error.visibility = View.VISIBLE
                return@footerButtons
            }
            vm.submitImage(getString(vm.ciPosition!!.label())) { r -> submitted(r, error, R.string.cn_sent) }
        }
        val content = ctx.vScroll(ctx.vertical {
            padDp(16, 18, 16, 8)
            // Title, with "? Image size based on position" at the right.
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                addView(ctx.text(getString(R.string.ci_title), 18, UiColors.Title, bold = true, maxLines = 2), lp(0, WRAP, 1f))
                lateinit var help: View
                help = ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectableBorderless(ctx)
                    padDp(6, 6, 0, 6)
                    contentDescription = getString(R.string.ci_size_help)
                    onClick { showSizeTooltip(help) }
                    addView(ctx.icon(R.drawable.ic_tb_help_circle, UiColors.Blue, 16), lp(dp(16), dp(16)))
                    addView(ctx.text(getString(R.string.ci_size_help), 12, UiColors.Blue, maxLines = 2) { maxWidth = dp(110) },
                        lp(WRAP, WRAP).apply { leftMargin = dp(4) })
                }
                addView(help, lp(WRAP, WRAP).apply { leftMargin = dp(8) })
            })
            addView(fieldLabel(R.string.img_position))
            addView(selectBox(position, R.drawable.ic_tb_chevron_down) {
                val list = CensorImagePosition.entries
                choiceSheet(getString(R.string.img_position), list.map { getString(it.label()) }, list.indexOf(vm.ciPosition)) {
                    vm.ciPosition = list[it]; refresh()
                }
            })
            val picture = ctx.text(pictureName(vm.ciImageKey), 15, if (vm.ciImageKey == null) UiColors.Placeholder else UiColors.Title, maxLines = 1)
            addView(fieldLabel(R.string.img_picture))
            addView(selectBox(picture, R.drawable.ic_tb_photo) {
                pickApproved(vm.ciImageKey) { vm.ciImageKey = it; picture.text = pictureName(it); picture.setTextColor(UiColors.Title); error.visibility = View.GONE }
            })
            addView(ctx.text(getString(R.string.ci_note), 13, tone(0xFF9A6100.toInt())) {
                background = ctx.roundedDp(tone(0xFFFFF7E6.toInt()), 8, tone(0xFFF5C26B.toInt()))
                padDp(12, 10)
            }, lp().apply { topMargin = dp(8) })
            // Admin username: tap to copy.
            addView(fieldLabel(R.string.ci_admin))
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(44)
                padDp(12, 0, 4, 0)
                background = ctx.roundedDp(UiColors.PageGrey, 6)
                isClickable = true
                onClick { copyAdmin() }
                addView(ctx.text(NoticeNewsRepository.ADMIN_USERNAME, 15, UiColors.Title, bold = true, maxLines = 1), lp(0, WRAP, 1f))
                addView(ctx.iconButton(R.drawable.ic_tb_copy, UiColors.Blue, getString(R.string.ci_copy)) { copyAdmin() })
            })
            addView(fieldLabel(R.string.ci_additional))
            addView(ctx.inputBox(field(getString(R.string.ci_additional_hint), vm.ciAdditional, 500, 3) { vm.ciAdditional = it }, 80))
            addView(fieldLabel(R.string.ci_contact))
            addView(ctx.inputBox(field(getString(R.string.ci_contact_hint), vm.ciContact, 100, 1) { vm.ciContact = it }, 44))
            addView(fieldLabel(R.string.cn_description))
            addView(ctx.inputBox(field(getString(R.string.cn_description_hint), vm.ciDescription, 300, 2) { vm.ciDescription = it }, 64))
            addView(error)
            addView(buttons, lp().apply { topMargin = dp(12); leftMargin = -dp(12); rightMargin = -dp(12) })
        })
        showModal(content, dismissOnBackdrop = false) { vm.requestOpen = false }
    }

    private fun copyAdmin() {
        val ctx = requireContext()
        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText(getString(R.string.ci_admin), NoticeNewsRepository.ADMIN_USERNAME))
        Toast.makeText(ctx, getString(R.string.ci_copied, NoticeNewsRepository.ADMIN_USERNAME), Toast.LENGTH_SHORT).show()
    }

    /** Dark tooltip under [anchor]: the image size each position needs. Tapping outside closes it. */
    private fun showSizeTooltip(anchor: View) {
        val ctx = requireContext()
        val body = ctx.vertical {
            background = ctx.roundedDp(0xF0222A35.toInt(), 8)
            padDp(12, 10)
            addView(ctx.text(getString(R.string.ci_size_title), 13, UiColors.OnColor, bold = true))
            CensorImagePosition.entries.forEach { p ->
                addView(ctx.text(getString(p.label()) + "  ·  " + getString(R.string.ci_size_value, p.width, p.height), 12,
                    0xE6FFFFFF.toInt()) { padDp(0, 4, 0, 0) })
            }
            addView(ctx.text(getString(R.string.ci_size_note), 11, 0xB3FFFFFF.toInt()) { padDp(0, 6, 0, 0) })
        }
        val popup = android.widget.PopupWindow(body, ctx.dp(260), android.view.ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0))
            isOutsideTouchable = true
            androidx.core.widget.PopupWindowCompat.setOverlapAnchor(this, false)
        }
        popup.showAsDropDown(anchor, anchor.width - ctx.dp(260), ctx.dp(4))
        body.onClick { popup.dismiss() }
    }

    @StringRes
    private fun CensorImagePosition.label(): Int = when (this) {
        CensorImagePosition.TOP -> R.string.ci_pos_top
        CensorImagePosition.FULL_SCREEN -> R.string.ci_pos_full
        CensorImagePosition.NEWS_LIST -> R.string.ci_pos_news
        CensorImagePosition.RECOMMENDED_PRODUCT -> R.string.ci_pos_recommended
        CensorImagePosition.COMPANY_INTRO -> R.string.ci_pos_company
    }

    /**
     * Publication censorship news request: Title, "Include the contact info (region, phone number) in the
     * content", Content, Description, "Include the images in the news content", the approval note, Cancel / OK.
     */
    private fun openNewsRequest() {
        val ctx = requireContext()
        val error = ctx.text("", 13, UiColors.Price) { visibility = View.GONE; padDp(0, 10, 0, 0) }
        fun field(hint: String, value: String, max: Int, lines: Int, onChange: (String) -> Unit) =
            ctx.plainField(hint, 15, onChange = { onChange(it); error.visibility = View.GONE }).apply {
                filters = arrayOf(InputFilter.LengthFilter(max))
                if (lines > 1) {
                    isSingleLine = false
                    minLines = lines
                    maxLines = lines + 4
                    gravity = Gravity.TOP or Gravity.START
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                }
                setText(value)
            }
        fun check(@StringRes label: Int, get: () -> Boolean, set: (Boolean) -> Unit): View {
            val box = AppCompatCheckBox(ctx).apply { isChecked = get(); isClickable = false }
            return ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                background = selectable(ctx)
                padDp(0, 4)
                onClick { set(!get()); box.isChecked = get() }
                addView(box)
                addView(ctx.text(getString(label), 14, UiColors.Title), lp(0, WRAP, 1f).apply { leftMargin = dp(2) })
            }
        }
        val (buttons, _) = ctx.footerButtons(getString(R.string.cancel), getString(R.string.ok), onCancel = { closeModals() }) {
            val problem = vm.newsProblem()
            if (problem != null) {
                error.text = getString(problem)
                error.visibility = View.VISIBLE
                return@footerButtons
            }
            vm.submitNews { r -> submitted(r, error, R.string.cn_sent) }
        }
        val content = ctx.vScroll(ctx.vertical {
            padDp(16, 18, 16, 8)
            addView(ctx.text(getString(R.string.news_request_title), 18, UiColors.Title, bold = true) { gravity = Gravity.CENTER })
            addView(fieldLabel(R.string.cn_title))
            addView(ctx.inputBox(field(getString(R.string.cn_title_hint), vm.cTitle, 60, 1) { vm.cTitle = it }, 44))
            addView(check(R.string.cn_with_contact, { vm.cContact }, { vm.cContact = it }), lp().apply { topMargin = dp(8) })
            addView(fieldLabel(R.string.news_content))
            addView(ctx.inputBox(field(getString(R.string.cn_content_hint), vm.cContent, 2000, 4) { vm.cContent = it }, 100))
            addView(fieldLabel(R.string.cn_description))
            addView(ctx.inputBox(field(getString(R.string.cn_description_hint), vm.cDescription, 300, 2) { vm.cDescription = it }, 64))
            addView(check(R.string.cn_with_images, { vm.cImages }, { vm.cImages = it }), lp().apply { topMargin = dp(8) })
            addView(ctx.text(getString(R.string.cn_note), 13, tone(0xFF9A6100.toInt())) {
                background = ctx.roundedDp(tone(0xFFFFF7E6.toInt()), 8, tone(0xFFF5C26B.toInt()))
                padDp(12, 10)
                setLineSpacing(0f, 1.2f)
            }, lp().apply { topMargin = dp(12) })
            addView(error)
            addView(buttons, lp().apply { topMargin = dp(12); leftMargin = -dp(12); rightMargin = -dp(12) })
        })
        showModal(content, dismissOnBackdrop = false) { vm.requestOpen = false }
    }

    private fun openRequest() {
        val ctx = requireContext()
        val notice = ctx.text("", 15, UiColors.Title, maxLines = 2)
        val from = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val to = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val kind = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val image = this@NoticeNewsFragment.kind.isImage
        val position = ctx.text("", 15, UiColors.Title, maxLines = 1)
        val pointsBox = AppCompatCheckBox(ctx).apply { isClickable = false }
        val daysField = ctx.plainField("1", 15, InputType.TYPE_CLASS_NUMBER, onChange = { vm.rDays = it }).apply {
            filters = arrayOf(InputFilter.LengthFilter(3))
            setText(vm.rDays)
        }
        val amountDetail = ctx.text("", 13, UiColors.Grey)
        val total = ctx.text("", 18, UiColors.Price, bold = true, maxLines = 1)
        val error = ctx.text("", 13, UiColors.Price) { visibility = View.GONE; padDp(0, 10, 0, 0) }
        // Image ad: the chosen image ad's picture and text under its field.
        val chosen = ctx.vertical { visibility = View.GONE }
        fun refresh() {
            val n = vm.rNotice.takeIf { it != 0L }?.let { id -> vm.shopNotices().firstOrNull { it.id == id } }
            // An image ad's own name is its picture's (its title is the position, shown below).
            notice.text = (if (image) n?.content else n?.title) ?: getString(R.string.lowest_select)
            notice.setTextColor(if (n == null) UiColors.Placeholder else UiColors.Title)
            if (image) {
                chosen.removeAllViews()
                chosen.visibility = if (n?.imageUrl == null) View.GONE else View.VISIBLE
                n?.imageUrl?.let { url ->
                    chosen.addView(ctx.productPhoto(url, radiusDp = 10, paddingDp = 0, size = PhotoSize.MEDIUM).apply {
                        background = ctx.roundedDp(UiColors.PageGrey, 10)
                        contentDescription = n.title
                    }, lp(MATCH, (resources.displayMetrics.widthPixels - ctx.dp(64)) * 9 / 16))
                }
            }
            from.text = vm.rFrom
            to.text = vm.rTo
            position.text = vm.rPosition ?: getString(R.string.img_position_auto)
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
            vm.submitRequest { r -> submitted(r, error, R.string.news_requested_ok) }
        }
        val content = ctx.vScroll(ctx.vertical {
            padDp(16, 18, 16, 8)
            addView(ctx.text(getString(texts.requestTitle), 18, UiColors.Title, bold = true) { gravity = Gravity.CENTER })
            addView(fieldLabel(texts.notice))
            addView(selectBox(notice, R.drawable.ic_tb_chevron_down) {
                // The Approved notices / image ads page; the request reopens with the one selected there.
                if (image) nav.openApprovedImageAds(vm.rNotice) else nav.openApprovedNotices(vm.rNotice)
            })
            if (image) addView(chosen, lp().apply { topMargin = dp(8) })
            if (image) {
                // Ad position: set by the image ad chosen (read only), then "Request by preferential points".
                addView(fieldLabel(R.string.img_position))
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(44)
                    padDp(10, 0)
                    background = ctx.roundedDp(UiColors.PageGrey, 12, UiColors.Border)
                    addView(position, lp(0, WRAP, 1f))
                    addView(ctx.icon(R.drawable.ic_tb_lock, UiColors.Grey, 16), lp(dp(16), dp(16)).apply { leftMargin = dp(4) })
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
                // The unit goes after the number ("7 days").
                addView(ctx.inputBox(daysField, 44) { gravity = Gravity.CENTER_VERTICAL }.apply {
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
            background = ctx.roundedDp(UiColors.White, 12, UiColors.Border)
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

    /** Censorship requests have no display date or paid price, so they sort only by request date and visitors. */
    private fun showSortSheet() {
        val sorts = if (kind.censorship) NoticeNewsSort.entries - setOf(NoticeNewsSort.DISPLAY, NoticeNewsSort.PAID) else NoticeNewsSort.entries
        choiceSheet(getString(R.string.order_sort_title), sorts.map { getString(it.label()) }, sorts.indexOf(vm.sortValue)) { vm.setSort(sorts[it]) }
    }

    private fun showFilterSheet() {
        val options = listOf<NoticeNewsStatus?>(null) + NoticeNewsStatus.of(kind)
        choiceSheet(getString(R.string.filter), options.map { getString(it?.label() ?: R.string.pref_all) },
            options.indexOf(vm.statusValue)) { vm.setStatus(options[it]) }
    }

    /** Bottom sheet with a title and one choice per row; the current one is blue with a check. */
    private fun pictureName(key: String?): String =
        key?.let { k -> vm.approvedImages().firstOrNull { it.key == k }?.name } ?: getString(R.string.lowest_select)

    private fun pickApproved(current: String?, onPick: (String) -> Unit) {
        val list = vm.approvedImages()
        if (list.isEmpty()) {
            Toast.makeText(requireContext(), R.string.img_no_approved, Toast.LENGTH_LONG).show()
            return
        }
        choiceSheet(getString(R.string.img_picture), list.map { it.name }, list.indexOfFirst { it.key == current }) { onPick(list[it].key) }
    }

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

    private val mayPlace get() = kind.censorship || com.healthplus.app.data.store.AppMode.can("AD_PRIORITY")

    /** Round blue + at the bottom right: the News service request modal. */
    private fun addButton(): View {
        val ctx = requireContext()
        return ctx.frame {
            background = circle(UiColors.Blue)
            contentDescription = getString(texts.add)
            ViewCompat.setElevation(this, dp(6).toFloat())
            isClickable = true
            onClick { vm.startRequest(); openAnyRequest() }
            addView(ctx.text("+", 30, UiColors.OnColor) { gravity = Gravity.CENTER; includeFontPadding = false },
                FrameLayout.LayoutParams(MATCH, MATCH))
        }
    }

    /** A request's answer: closes the modal on success; otherwise shows the server's reason in the modal. */
    private fun submitted(r: ApiResult<*>, error: TextView, @StringRes okRes: Int) {
        val ctx = context ?: return
        if (r is ApiResult.Failure) {
            error.text = getString(r.messageRes())
            error.visibility = View.VISIBLE
            return
        }
        closeModals()
        Toast.makeText(ctx, okRes, Toast.LENGTH_SHORT).show()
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
        fun of(kind: AdKind) = if (kind.isImage) AdTexts(R.string.img_empty, R.string.img_remove_confirm,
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
    NoticeNewsStatus.SUBMITTED -> R.string.news_status_submitted
    NoticeNewsStatus.UNDER_REVIEW -> R.string.news_status_under_review
    NoticeNewsStatus.APPROVED -> R.string.news_status_approved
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
    private val finance: com.healthplus.app.data.finance.FinanceRepository,
    private val files: FileRepository,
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

    val sync = repo.status(kind)

    init {
        repo.ensure(kind)
        files.files.ensure()
    }

    fun approvedImages(): List<ShopFileDto> = files.files.current.filter { it.kind == "IMAGE" && it.reviewStatus == "APPROVED" }

    fun reload() { repo.refresh(kind) }

    val page: StateFlow<Page<NoticeNews>> = combine(query, sort, status, pageNo, repo.changes(kind)) { _, _, _, p, _ -> pageOf(p) }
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
    fun remove(id: Long, done: (ApiResult<*>) -> Unit) { viewModelScope.launch { done(repo.remove(kind, id)) } }

    /** The shop wallet's RMB balance, fresh from the server when online. */
    fun walletBalance(done: (Double) -> Unit) {
        viewModelScope.launch { finance.walletSync.reload(); done(finance.wallet().rmb) }
    }

    fun payFromWallet(id: Long, done: (ApiResult<*>) -> Unit) {
        viewModelScope.launch {
            val r = repo.payFromWallet(kind, id)
            if (r is ApiResult.Success) { finance.walletSync.refresh(quiet = true); finance.billSync.refresh(quiet = true) }
            done(r)
        }
    }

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
        cTitle = ""
        cContact = false
        cContent = ""
        cDescription = ""
        cImages = false
        ciPosition = null
        ciImageKey = null
        ciApproved = false
        ciAdditional = ""
        ciContact = ""
        ciDescription = ""
    }

    fun requestDays(): Int? = if (kind.isImage) rDays.toIntOrNull()?.takeIf { it >= 1 }
        else if (rTo >= rFrom) NoticeNewsRepository.days(rFrom, rTo) else null

    @StringRes
    fun requestProblem(): Int? = when {
        rNotice == 0L -> if (kind.isImage) R.string.img_err_notice else R.string.news_err_notice
        kind.isImage && rPosition == null -> R.string.img_err_position
        rFrom < NoticeNewsRepository.today() -> R.string.pref_err_past
        kind.isImage && requestDays() == null -> R.string.img_days_hint
        !kind.isImage && rTo < rFrom -> R.string.pref_err_order
        rKind == null -> R.string.news_err_classification
        else -> null
    }

    // Publication censorship news request.
    var cTitle: String
        get() = saved[KEY_C_TITLE] ?: ""
        set(v) { saved[KEY_C_TITLE] = v }
    var cContact: Boolean
        get() = saved[KEY_C_CONTACT] ?: false
        set(v) { saved[KEY_C_CONTACT] = v }
    var cContent: String
        get() = saved[KEY_C_CONTENT] ?: ""
        set(v) { saved[KEY_C_CONTENT] = v }
    var cDescription: String
        get() = saved[KEY_C_DESC] ?: ""
        set(v) { saved[KEY_C_DESC] = v }
    var cImages: Boolean
        get() = saved[KEY_C_IMAGES] ?: false
        set(v) { saved[KEY_C_IMAGES] = v }

    // Publication censorship image ad creating request.
    var ciPosition: CensorImagePosition?
        get() = saved.get<String>(KEY_CI_POSITION)?.let { runCatching { CensorImagePosition.valueOf(it) }.getOrNull() }
        set(v) { saved[KEY_CI_POSITION] = v?.name }
    var ciImageKey: String?
        get() = saved[KEY_CI_IMAGE]
        set(v) { saved[KEY_CI_IMAGE] = v }
    var ciApproved: Boolean
        get() = saved[KEY_CI_APPROVED] ?: false
        set(v) { saved[KEY_CI_APPROVED] = v }
    var ciAdditional: String
        get() = saved[KEY_CI_ADDITIONAL] ?: ""
        set(v) { saved[KEY_CI_ADDITIONAL] = v }
    var ciContact: String
        get() = saved[KEY_CI_CONTACT] ?: ""
        set(v) { saved[KEY_CI_CONTACT] = v }
    var ciDescription: String
        get() = saved[KEY_CI_DESC] ?: ""
        set(v) { saved[KEY_CI_DESC] = v }

    @StringRes
    fun imageProblem(): Int? = when {
        ciPosition == null -> R.string.img_err_position
        ciImageKey.isNullOrBlank() -> R.string.img_err_picture
        ciContact.isBlank() -> R.string.ci_err_contact
        else -> null
    }

    fun submitImage(positionName: String, done: (ApiResult<*>) -> Unit) {
        val additional = ciAdditional
        val contact = ciContact
        val description = ciDescription
        val imageKey = ciImageKey ?: return
        submit(done) { repo.requestImage(kind, positionName, additional, contact, description, imageKey) }
    }

    /** Sends a request; on success the modal closes and the list shows the newest request first. */
    private fun submit(done: (ApiResult<*>) -> Unit, call: suspend () -> ApiResult<*>) {
        viewModelScope.launch {
            val r = call()
            if (r is ApiResult.Success) {
                requestOpen = false
                setSort(NoticeNewsSort.REQUEST)
                setStatus(null)
            }
            done(r)
        }
    }

    @StringRes
    fun newsProblem(): Int? = when {
        cTitle.isBlank() -> R.string.cn_err_title
        cContent.isBlank() -> R.string.cn_err_content
        else -> null
    }

    fun submitNews(done: (ApiResult<*>) -> Unit) {
        val title = cTitle
        val content = cContent
        val description = cDescription
        val contact = cContact
        val images = cImages
        submit(done) { repo.requestNews(kind, title, content, description, contact, images) }
    }

    fun submitRequest(done: (ApiResult<*>) -> Unit) {
        val notice = rNotice
        val from = rFrom
        val to = if (kind.isImage) NoticeNewsRepository.shift(rFrom, requestDays()!! - 1) else rTo
        val classification = rKind!!
        val position = if (kind.isImage) rPosition else null
        val points = kind.isImage && rPoints
        // Charged once by the server; on success the new one shows first.
        submit(done) { repo.request(kind, notice, from, to, classification, position, points) }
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
        const val KEY_C_TITLE = "c_title"
        const val KEY_C_CONTACT = "c_contact"
        const val KEY_C_CONTENT = "c_content"
        const val KEY_C_DESC = "c_desc"
        const val KEY_C_IMAGES = "c_images"
        const val KEY_CI_POSITION = "ci_position"
        const val KEY_CI_IMAGE = "ci_image"
        const val KEY_CI_APPROVED = "ci_approved"
        const val KEY_CI_ADDITIONAL = "ci_additional"
        const val KEY_CI_CONTACT = "ci_contact"
        const val KEY_CI_DESC = "ci_desc"
    }
}

