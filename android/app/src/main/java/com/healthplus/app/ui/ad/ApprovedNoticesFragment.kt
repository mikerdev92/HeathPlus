package com.healthplus.app.ui.ad

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.navigation.fragment.findNavController
import com.healthplus.app.R
import com.healthplus.app.data.ad.NoticeNewsRepository
import com.healthplus.app.domain.AdKind
import com.healthplus.app.domain.ShopNotice
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.PhotoScale
import com.healthplus.app.ui.kit.PhotoSize
import com.healthplus.app.ui.kit.productPhoto
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.footerButtons
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.CensorMenuItem
import com.healthplus.app.ui.main.PageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteHeader
import com.healthplus.app.ui.navigation.nav
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/**
 * Approved notices (from the News service request's Notice field) or, with [ARG_IMAGE], approved image ads (from the
 * Image ad request): the shop's Publication censorship → Notice news / Image ads requests the admin approved, newest
 * first. A card shows the submitted date, the title and a two-line summary (image ads: the picture beside them) with
 * Select; tapping it opens every detail in a modal with Select. Select hands the choice back to the request
 * ([RESULT]) and goes back, where the request reopens with it chosen. Requests are submitted for approval on the
 * Publication censorship page, linked from here.
 */
@AndroidEntryPoint
class ApprovedNoticesFragment : PageFragment() {
    private val vm: ApprovedNoticesViewModel by viewModels()
    override val withDrawer get() = false
    override val showBottomArea get() = false
    private lateinit var list: LinearLayout
    private val image get() = vm.image

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(ctx.whiteHeader(getString(if (image) R.string.ai_title else R.string.an_title), onMenu = {}, onBack = { nav.back() }).view)
        list = ctx.vertical { padDp(12, 12, 12, 24) }
        frame.setBody(ctx.frame {
            setBackgroundColor(UiColors.PageGrey)
            addView(ctx.vertical {
                addView(syncStatusView(vm.sync) { vm.reload() })
                addView(ctx.vScroll(list), lp(MATCH, 0, 1f))
            })
        })
        collect(vm.changes) { render() }
        vm.detail.takeIf { it != 0L }?.let { id -> vm.notices().firstOrNull { it.id == id } }?.let(::openDetail)
    }

    private fun render() {
        val ctx = requireContext()
        list.removeAllViews()
        val notices = vm.notices()
        if (notices.isEmpty()) {
            list.addView(ctx.vertical {
                gravity = Gravity.CENTER_HORIZONTAL
                padDp(16, 40)
                addView(ctx.icon(if (image) R.drawable.ic_tb_photo else R.drawable.ic_tb_news, UiColors.Grey, 40), lp(ctx.dp(40), ctx.dp(40)))
                addView(ctx.text(getString(if (image) R.string.ai_empty else R.string.an_empty), 14, UiColors.Grey) {
                    gravity = Gravity.CENTER
                    setLineSpacing(0f, 1.2f)
                }, lp().apply { topMargin = ctx.dp(12) })
                addView(censorLink(), lp(WRAP, WRAP).apply { topMargin = ctx.dp(16) })
            })
            return
        }
        list.addView(ctx.text(getString(if (image) R.string.ai_intro else R.string.an_intro), 13, UiColors.Grey) {
            setLineSpacing(0f, 1.2f)
            padDp(4, 0, 4, 12)
        })
        notices.forEach { list.addView(card(it), lp().apply { bottomMargin = ctx.dp(10) }) }
        list.addView(censorLink(), lp(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = ctx.dp(6) })
    }

    /** Publication censorship → Notice news / Image ads, where one is submitted for the admin's approval. */
    private fun censorLink(): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            background = ctx.roundedDp(UiColors.White, 18, UiColors.Blue)
            padDp(14, 8)
            isClickable = true
            onClick { nav.openCensorMenu(if (image) CensorMenuItem.IMAGE else CensorMenuItem.NOTICE_NEWS) }
            addView(ctx.icon(R.drawable.ic_tb_shield_check, UiColors.Blue, 16), lp(dp(16), dp(16)))
            addView(ctx.text(getString(if (image) R.string.ai_go_censor else R.string.an_go_censor), 13, UiColors.Blue, bold = true, maxLines = 1), lp(WRAP, WRAP).apply { leftMargin = dp(6) })
        }
    }

    /** Submitted date (and Selected), the title and a two-line summary beside Select. Tap: all the details. */
    private fun card(n: ShopNotice): View {
        val ctx = requireContext()
        val picked = n.id == vm.selected
        return ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 14, if (picked) UiColors.Blue else null, 1.5)
            padDp(16, 12, 12, 12)
            isClickable = true
            onClick { openDetail(n) }
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                addView(ctx.icon(R.drawable.ic_tb_calendar, UiColors.Grey, 14), lp(dp(14), dp(14)))
                addView(ctx.text(n.requestedAt, 12, UiColors.Grey, maxLines = 1), lp(0, WRAP, 1f).apply { leftMargin = dp(6) })
                if (picked) addView(ctx.text(getString(R.string.an_selected), 11, UiColors.Blue, bold = true, maxLines = 1) {
                    background = ctx.roundedDp(UiColors.SoftBlue, 10)
                    padDp(8, 2)
                })
            })
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                if (image) addView(ctx.productPhoto(n.imageUrl, radiusDp = 8, paddingDp = 0, scale = PhotoScale.CROP).apply {
                    background = ctx.roundedDp(UiColors.PageGrey, 8)
                }, lp(dp(72), dp(54)).apply { rightMargin = dp(12) })
                addView(ctx.vertical {
                    addView(ctx.text(n.title, 15, UiColors.Title, bold = true, maxLines = 1))
                    addView(ctx.text(n.content.replace('\n', ' '), 13, UiColors.Grey, maxLines = 2), lp().apply { topMargin = dp(2) })
                }, lp(0, WRAP, 1f))
                addView(ctx.text(getString(R.string.an_select), 13, UiColors.OnColor, bold = true, maxLines = 1) {
                    background = ctx.roundedDp(UiColors.Blue, 16)
                    padDp(14, 6)
                    isClickable = true
                    onClick { select(n) }
                }, lp(WRAP, WRAP).apply { leftMargin = dp(10) })
            }, lp().apply { topMargin = dp(8) })
        }
    }

    /**
     * Every detail; Close or Select. Notices: title, submitted date, contact / images options, description and the
     * full content. Image ads: the picture, title, submitted date, position, description, additional and contact info.
     */
    private fun openDetail(n: ShopNotice) {
        val ctx = requireContext()
        vm.detail = n.id
        val (footer, _) = ctx.footerButtons(getString(R.string.close), getString(R.string.an_select), onCancel = { closeModals() }) {
            closeModals(); select(n)
        }
        val content = ctx.vScroll(ctx.vertical {
            padDp(20, 20, 20, 8)
            addView(ctx.text(getString(if (image) R.string.ai_title else R.string.an_title), 13, UiColors.Grey, maxLines = 1))
            if (image) addView(ctx.productPhoto(n.imageUrl, radiusDp = 10, paddingDp = 0, size = PhotoSize.LARGE).apply {
                background = ctx.roundedDp(UiColors.PageGrey, 10)
                contentDescription = n.title
            }, lp(MATCH, (resources.displayMetrics.widthPixels - ctx.dp(80)) * 9 / 16).apply { topMargin = dp(10) })
            addView(ctx.text(n.title, 18, UiColors.Title, bold = true) { setLineSpacing(0f, 1.15f) }, lp().apply { topMargin = dp(8) })
            addView(fact(R.string.an_requested, n.requestedAt.ifEmpty { "—" }), lp().apply { topMargin = dp(12) })
            if (image) {
                n.position?.takeIf { it.isNotBlank() }?.let { addView(fact(R.string.img_position, it), lp().apply { topMargin = dp(4) }) }
                n.description?.takeIf { it.isNotBlank() }?.let { addView(fact(R.string.cn_description, it), lp().apply { topMargin = dp(4) }) }
                n.additionalInfo?.takeIf { it.isNotBlank() }?.let { addView(fact(R.string.ci_additional, it), lp().apply { topMargin = dp(4) }) }
                n.contactInfo?.takeIf { it.isNotBlank() }?.let { addView(fact(R.string.ci_contact, it), lp().apply { topMargin = dp(4) }) }
                addView(footer, lp().apply { topMargin = dp(18); leftMargin = -dp(12); rightMargin = -dp(12) })
                return@vertical
            }
            if (n.withContact) addView(fact(R.string.cn_contact_short, getString(R.string.cn_included)), lp().apply { topMargin = dp(4) })
            if (n.withImages) addView(fact(R.string.cn_images_short, getString(R.string.cn_included)), lp().apply { topMargin = dp(4) })
            n.description?.takeIf { it.isNotBlank() }?.let {
                addView(fact(R.string.cn_description, it), lp().apply { topMargin = dp(4) })
            }
            addView(ctx.text(getString(R.string.an_content), 13, UiColors.Grey), lp().apply { topMargin = dp(14) })
            addView(ctx.text(n.content, 15, UiColors.Body) { setLineSpacing(0f, 1.25f); setTextIsSelectable(true) }, lp().apply { topMargin = dp(6) })
            addView(footer, lp().apply { topMargin = dp(18); leftMargin = -dp(12); rightMargin = -dp(12) })
        })
        showModal(content) { vm.detail = 0L }
    }

    private fun fact(name: Int, value: String): View {
        val ctx = requireContext()
        return ctx.horizontal {
            addView(ctx.text(getString(name), 13, UiColors.Grey, maxLines = 2), lp(ctx.dp(112), WRAP).apply { rightMargin = ctx.dp(8) })
            addView(ctx.text(value, 13, UiColors.Title), lp(0, WRAP, 1f))
        }
    }

    /** Hands the notice to the request page, which reopens with it chosen, and goes back. */
    private fun select(n: ShopNotice) {
        findNavController().previousBackStackEntry?.savedStateHandle?.set(RESULT, n.id)
        nav.back()
    }

    companion object {
        /** Navigation argument: the notice chosen now (0 = none). */
        const val ARG_SELECTED = "selected"
        /** Navigation argument: true for approved image ads. */
        const val ARG_IMAGE = "image"
        /** Result for the previous page: the chosen notice's id. */
        const val RESULT = "approved_notice"
    }
}

@HiltViewModel
class ApprovedNoticesViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: NoticeNewsRepository,
) : ViewModel() {
    val selected: Long = saved.get<Long>(ApprovedNoticesFragment.ARG_SELECTED) ?: 0L
    /** Approved image ads instead of notices. */
    val image: Boolean = saved.get<Boolean>(ApprovedNoticesFragment.ARG_IMAGE) ?: false
    private val kind = if (image) AdKind.IMAGE else AdKind.NEWS
    val sync = repo.status(kind)
    val changes = repo.changes(kind)

    init { repo.ensure(kind) }

    fun reload() = repo.refresh(kind)

    /** Approved Publication censorship notices (or image ads), newest first. */
    fun notices(): List<ShopNotice> = repo.shopNotices(kind)

    /** The notice open in the details modal (0 = none). */
    var detail: Long
        get() = saved[KEY_DETAIL] ?: 0L
        set(v) { saved[KEY_DETAIL] = v }

    private companion object { const val KEY_DETAIL = "detail" }
}
