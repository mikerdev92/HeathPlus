package com.healthplus.app.ui.store

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.healthplus.app.ui.kit.shimmerProductDetail
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.remote.shop.LineDto
import com.healthplus.app.data.remote.shop.StoreProductDetailDto
import com.healthplus.app.data.store.StoreRepository
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.elevate
import com.healthplus.app.ui.kit.iconBadge
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.primaryButton
import com.healthplus.app.ui.kit.softButton
import com.healthplus.app.ui.kit.tag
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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class StoreProductViewModel @Inject constructor(
    private val store: StoreRepository,
    private val products: com.healthplus.app.data.shop.ProductRepository,
    handle: SavedStateHandle,
) : ViewModel() {
    val id: Long = handle.get<Long>("id") ?: 0L
    /** Preview: the shop's own listing as customers see it (from the shop API, whatever its state; not buyable). */
    val preview: Boolean = handle.get<Boolean>("preview") ?: false
    val loaded = MutableStateFlow<Loaded<StoreProductDetailDto>?>(null)
    val variantId = MutableStateFlow<Long?>(null)
    val quantity = MutableStateFlow(1)
    val busy = MutableStateFlow(false)
    val cartCount: StateFlow<com.healthplus.app.data.remote.shop.StoreMeDto?> = store.me
    /** Questions & answers (not in preview: the shop's own view of its listing). */
    val questions = MutableStateFlow<Loaded<com.healthplus.app.data.remote.shop.PageDto<com.healthplus.app.data.remote.shop.StoreQuestionDto>>?>(null)

    init { load() }

    fun loadQuestions() {
        if (preview) return
        viewModelScope.launch { questions.value = store.questions(id) }
    }

    fun ask(text: String, done: (ApiResult<*>) -> Unit) {
        viewModelScope.launch {
            val r = store.ask(id, text)
            if (r is ApiResult.Success) loadQuestions()
            done(r)
        }
    }

    fun load() {
        loadQuestions()
        viewModelScope.launch {
            val l = if (preview) when (val r = products.preview(id)) {
                is ApiResult.Success -> Loaded<StoreProductDetailDto>(r.data, false, System.currentTimeMillis(), null)
                is ApiResult.Failure -> Loaded<StoreProductDetailDto>(null, false, 0L, r)
            } else store.product(id)
            loaded.value = l
            l.data?.let { d ->
                if (variantId.value == null) variantId.value = d.variants.firstOrNull { it.stock > 0 }?.id ?: d.variants.firstOrNull()?.id
                quantity.value = quantity.value.coerceAtLeast(d.minBuyCount)
            }
        }
    }

    fun addToCart(done: (ApiResult<*>) -> Unit) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            val r = store.addToCart(id, variantId.value, quantity.value)
            busy.value = false
            done(r)
        }
    }

    fun toggleFavorite(done: (ApiResult<*>) -> Unit) {
        val d = loaded.value?.data ?: return
        val on = !d.product.favorite
        viewModelScope.launch {
            val r = store.setFavorite(id, on)
            if (r is ApiResult.Success) loaded.value = loaded.value?.copy(data = d.copy(product = d.product.copy(favorite = on)))
            done(r)
        }
    }
}

/**
 * A product in the store: picture, price, sales and rating, shop, options with their own price and stock, quantity,
 * description and the latest reviews. Footer: favourite, cart, Add to cart and Buy now.
 */
@AndroidEntryPoint
class StoreProductFragment : MainPageFragment() {
    private val vm: StoreProductViewModel by viewModels()
    override val showBottomArea get() = false

    private lateinit var body: LinearLayout
    private lateinit var footer: LinearLayout
    /** Rebuilt with the page; filled from [StoreProductViewModel.questions]. */
    private var qaBox: LinearLayout? = null
    private var qaExpanded = false

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(if (vm.preview) R.string.listing_preview else R.string.sp_detail_title), onBack = { nav.back() }).view)
        body = ctx.vertical { setBackgroundColor(UiColors.PageGrey) }
        footer = ctx.horizontal { setBackgroundColor(UiColors.White); padDp(14, 10, 14, 10) }
        val skeleton = ctx.shimmerProductDetail()
        val content = ctx.frame {
            addView(ctx.vScroll(body).apply { setBackgroundColor(UiColors.PageGrey) }, flp())
            addView(skeleton, flp())
        }
        frame.setBody(ctx.vertical {
            addView(content, lp(MATCH, 0, 1f))
            addView(ctx.divider())
            addView(footer, lp(MATCH, WRAP))
        })
        collect(kotlinx.coroutines.flow.combine(vm.loaded, vm.variantId, vm.quantity, vm.busy) { l, v, q, b -> listOf(l, v, q, b) }) {
            val l = vm.loaded.value
            skeleton.visibility = if (l == null) View.VISIBLE else View.GONE
            render(l)
        }
        collect(vm.cartCount) { renderFooter(vm.loaded.value?.data) }
        collect(vm.questions) { fillQuestions() }
    }

    private fun render(l: Loaded<StoreProductDetailDto>?) {
        val ctx = requireContext()
        body.removeAllViews()
        footer.visibility = View.GONE
        if (l == null) return
        val d = l.data
        if (d == null) {
            val f = l.failure
            body.addView(ctx.loadFailedBox(getString(f?.let { if (it.code == "NOT_FOUND") R.string.se_not_available else it.messageRes() } ?: R.string.load_failed), vm::load),
                lp(MATCH, WRAP).apply { topMargin = ctx.dp(80) })
            return
        }
        if (l.fromCache) body.addView(ctx.offlineStrip(vm::load).apply { showOffline(l.savedAt) })
        // Preview: a note that this is the customers' view.
        if (vm.preview) body.addView(ctx.text(getString(R.string.listing_preview_note), 13, UiColors.Blue, maxLines = 3) {
            setBackgroundColor(UiColors.SoftBlue)
            padDp(16, 10)
        })
        val p = d.product
        val variant = d.variants.firstOrNull { it.id == vm.variantId.value }
        val price = variant?.price ?: p.price
        val stock = variant?.stock ?: p.stock

        val gallery = d.images.ifEmpty { listOfNotNull(p.imageUrl) }
        body.addView(ctx.productImageSlide(p.kind, gallery), lp(MATCH, WRAP))
        val (kindBg, kindFg, _) = kindStyle(p.kind)
        body.addView(ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 24).apply {
                val r = ctx.dp(24).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            elevate(6)
            padDp(20, 20, 20, 18)
            addView(ctx.horizontal {
                gravity = Gravity.BOTTOM
                addView(ctx.priceText(price, 28), lp(0, WRAP, 1f))
                addView(ctx.tag(getString(kindLabel(p.kind)), kindFg, kindBg), lp(WRAP, WRAP).apply { bottomMargin = ctx.dp(6) })
            })
            addView(ctx.text(p.name, 19, UiColors.Title, bold = true), lp().apply { topMargin = ctx.dp(6) })
            addView(ctx.horizontal {
                fun stat(icon: Int, value: String, fg: Int, bg: Int) = ctx.horizontal {
                    padDp(10, 5)
                    background = ctx.roundedDp(bg, 20)
                    addView(ctx.icon(icon, fg, 14))
                    addView(ctx.text(value, 12, fg, bold = true, maxLines = 1), lp(WRAP, WRAP).apply { leftMargin = ctx.dp(4) })
                }
                p.rating?.let { addView(stat(R.drawable.ic_tb_star_filled, String.format(Locale.ROOT, "%.1f (%d)", it, p.reviews), UiColors.Amber, UiColors.SoftAmber), lp(WRAP, WRAP).apply { rightMargin = ctx.dp(8) }) }
                addView(stat(R.drawable.ic_tb_shopping_cart, getString(R.string.sp_sold, p.sales), UiColors.Blue, UiColors.SoftBlue))
            }, lp().apply { topMargin = ctx.dp(12) })
            addView(ctx.horizontal {
                padDp(12, 10)
                background = ctx.roundedDp(UiColors.PageGrey, 14)
                addView(ctx.iconBadge(R.drawable.ic_tb_building_store, UiColors.Blue, UiColors.White, 34, 18))
                addView(ctx.text(p.shopName, 14, UiColors.Title, bold = true, maxLines = 1), lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(10) })
                addView(ctx.icon(R.drawable.ic_tb_shield_check, UiColors.Teal, 18))
            }, lp().apply { topMargin = ctx.dp(14) })
        }, lp().apply { topMargin = -ctx.dp(24) })

        body.addView(ctx.card {
            if (d.variants.isNotEmpty()) {
                addView(ctx.text(getString(R.string.sp_options), 15, UiColors.Title, bold = true))
                addView(ctx.flowRows(d.variants.map { v ->
                    ctx.choiceChip("${v.spec}  ${money(v.price)}", v.id == vm.variantId.value, enabled = v.stock > 0) {
                        vm.variantId.value = v.id
                        vm.quantity.value = vm.quantity.value.coerceIn(d.minBuyCount, v.stock.coerceAtLeast(d.minBuyCount))
                    }
                }, perRow = 2), lp().apply { topMargin = ctx.dp(8); bottomMargin = ctx.dp(12) })
            }
            addView(ctx.horizontal {
                addView(ctx.vertical {
                    addView(ctx.text(getString(R.string.sp_quantity), 15, UiColors.Title, bold = true))
                    addView(ctx.text(
                        if (stock > 0) getString(R.string.sp_in_stock, stock) else getString(R.string.sp_out_of_stock),
                        12, if (stock > 0) UiColors.Grey else UiColors.Price,
                    ))
                    if (d.minBuyCount > 1) addView(ctx.text(getString(R.string.sp_min_buy, d.minBuyCount), 12, UiColors.Amber))
                }, lp(0, WRAP, 1f))
                addView(ctx.stepper(vm.quantity.value, d.minBuyCount, stock.coerceAtLeast(d.minBuyCount), enabled = stock > 0 && !d.ownShop) { vm.quantity.value = it })
            })
        }, lp().apply { topMargin = ctx.dp(12); leftMargin = ctx.dp(16); rightMargin = ctx.dp(16) })

        if (!d.description.isNullOrBlank() || !d.additionalInfo.isNullOrBlank()) {
            body.addView(ctx.card {
                addView(ctx.text(getString(R.string.sp_description), 15, UiColors.Title, bold = true))
                d.description?.takeIf { it.isNotBlank() }?.let { addView(ctx.text(it, 14, UiColors.Body) { setLineSpacing(0f, 1.15f) }, lp().apply { topMargin = ctx.dp(6) }) }
                d.additionalInfo?.takeIf { it.isNotBlank() }?.let { addView(ctx.text(it, 13, UiColors.Grey), lp().apply { topMargin = ctx.dp(6) }) }
            }, lp().apply { topMargin = ctx.dp(12); leftMargin = ctx.dp(16); rightMargin = ctx.dp(16) })
        }

        // The shop's hints for the product (how to take it, storage …).
        if (d.hints.isNotEmpty()) body.addView(ctx.card {
            addView(ctx.text(getString(R.string.sp_hints), 15, UiColors.Title, bold = true))
            d.hints.forEach { h ->
                addView(ctx.horizontal {
                    gravity = Gravity.TOP
                    addView(ctx.icon(R.drawable.ic_tb_bulb, UiColors.Amber, 16), lp(ctx.dp(16), ctx.dp(16)).apply { topMargin = ctx.dp(2); rightMargin = ctx.dp(8) })
                    addView(ctx.text(h, 14, UiColors.Body), lp(0, WRAP, 1f))
                }, lp().apply { topMargin = ctx.dp(8) })
            }
        }, lp().apply { topMargin = ctx.dp(12); leftMargin = ctx.dp(16); rightMargin = ctx.dp(16) })

        if (!vm.preview) {
            val box = ctx.vertical()
            qaBox = box
            body.addView(ctx.card { addView(box) }, lp().apply { topMargin = ctx.dp(12); leftMargin = ctx.dp(16); rightMargin = ctx.dp(16) })
            fillQuestions()
        }

        body.addView(ctx.card {
            addView(ctx.text(getString(R.string.sp_reviews_count, p.reviews), 15, UiColors.Title, bold = true))
            if (d.latestReviews.isEmpty()) addView(ctx.text(getString(R.string.sp_no_reviews), 13, UiColors.Grey), lp().apply { topMargin = ctx.dp(6) })
            d.latestReviews.forEachIndexed { i, r ->
                if (i > 0) addView(ctx.divider(verticalMarginDp = 8)) else addView(ctx.vertical(), lp(MATCH, ctx.dp(8)))
                addView(ctx.horizontal {
                    addView(ctx.text(r.userName.take(1).uppercase(), 13, UiColors.Blue, bold = true) {
                        gravity = Gravity.CENTER; background = com.healthplus.app.ui.kit.circle(UiColors.SoftBlue)
                    }, lp(ctx.dp(28), ctx.dp(28)).apply { rightMargin = ctx.dp(8) })
                    addView(ctx.text(r.userName, 13, UiColors.Title, bold = true, maxLines = 1), lp(0, WRAP, 1f))
                    addView(ctx.text("★".repeat(r.rating) + "☆".repeat(5 - r.rating), 12, UiColors.Amber))
                })
                addView(ctx.text(r.content, 13, UiColors.Title, maxLines = 4), lp().apply { topMargin = ctx.dp(2) })
                addView(ctx.text(shortTime(r.createdAt), 11, UiColors.Grey))
            }
        }, lp().apply { topMargin = ctx.dp(12); leftMargin = ctx.dp(16); rightMargin = ctx.dp(16); bottomMargin = ctx.dp(20) })

        renderFooter(d)
    }

    /** Questions & answers: answered ones and the shopper's own still waiting; Ask opens a pop-up. */
    private fun fillQuestions() {
        val box = qaBox ?: return
        val ctx = context ?: return
        val d = vm.loaded.value?.data ?: return
        box.removeAllViews()
        val l = vm.questions.value
        val items = l?.data?.items.orEmpty()
        box.addView(ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            addView(ctx.text(getString(R.string.qa_title, (l?.data?.total ?: 0L).toInt()), 15, UiColors.Title, bold = true), lp(0, WRAP, 1f))
            if (!d.ownShop) addView(ctx.text(getString(R.string.qa_ask), 13, UiColors.Blue, bold = true) {
                padDp(12, 5)
                background = ctx.pressable(UiColors.SoftBlue, 16)
                onClick { askQuestion(d) }
            })
        })
        when {
            l == null -> addHint(box, getString(R.string.qa_loading))
            l.data == null -> addHint(box, getString(R.string.qa_load_failed))
            items.isEmpty() -> addHint(box, getString(if (d.ownShop) R.string.qa_none else R.string.qa_none_ask))
        }
        val shown = if (qaExpanded) items else items.take(QA_COLLAPSED)
        shown.forEachIndexed { i, q ->
            if (i > 0) box.addView(ctx.divider(verticalMarginDp = 8)) else box.addView(ctx.vertical(), lp(MATCH, ctx.dp(8)))
            box.addView(ctx.horizontal {
                gravity = Gravity.TOP
                addView(ctx.text("Q", 12, UiColors.Blue, bold = true) { gravity = Gravity.CENTER; background = com.healthplus.app.ui.kit.circle(UiColors.SoftBlue) },
                    lp(ctx.dp(22), ctx.dp(22)).apply { rightMargin = ctx.dp(8) })
                addView(ctx.vertical {
                    addView(ctx.text(q.content, 14, UiColors.Title))
                    addView(ctx.text("${q.userName} · ${shortTime(q.askedAt)}", 11, UiColors.Grey, maxLines = 1))
                }, lp(0, WRAP, 1f))
            })
            box.addView(ctx.horizontal {
                gravity = Gravity.TOP
                addView(ctx.text("A", 12, UiColors.Teal, bold = true) { gravity = Gravity.CENTER; background = com.healthplus.app.ui.kit.circle(UiColors.SoftTeal) },
                    lp(ctx.dp(22), ctx.dp(22)).apply { rightMargin = ctx.dp(8) })
                if (q.answer != null) addView(ctx.text(q.answer, 14, UiColors.Body), lp(0, WRAP, 1f))
                else addView(ctx.text(waitingLabel(q), 13, if (q.review == "REJECTED") UiColors.Price else UiColors.Amber), lp(0, WRAP, 1f))
            }, lp().apply { topMargin = ctx.dp(6) })
        }
        if (items.size > QA_COLLAPSED) box.addView(ctx.text(getString(if (qaExpanded) R.string.qa_show_less else R.string.qa_show_all, items.size), 13, UiColors.Blue, bold = true) {
            padDp(0, 10, 0, 0)
            onClick { qaExpanded = !qaExpanded; fillQuestions() }
        })
    }

    private fun waitingLabel(q: com.healthplus.app.data.remote.shop.StoreQuestionDto): String = when (q.review) {
        "PENDING" -> getString(R.string.qa_waiting_review)
        "REJECTED" -> q.rejectReason?.takeIf { it.isNotBlank() } ?: getString(R.string.qa_rejected)
        else -> getString(R.string.qa_waiting)
    }

    private fun addHint(box: LinearLayout, text: String) =
        box.addView(requireContext().text(text, 13, UiColors.Grey), lp().apply { topMargin = requireContext().dp(6) })

    private fun askQuestion(d: StoreProductDetailDto) {
        val ctx = requireContext()
        track(ctx.textDialog(
            getString(R.string.qa_ask_title), d.product.name, getString(R.string.qa_ask_hint), getString(R.string.qa_send),
            getString(R.string.qa_too_short), maxLength = 500,
        ) { text ->
            vm.ask(text) { r ->
                if (r is ApiResult.Success) ctx.toast(R.string.qa_sent) else ctx.toastFailure(r)
            }
        })
    }

    private fun renderFooter(d: StoreProductDetailDto?) {
        val ctx = requireContext()
        footer.removeAllViews()
        // Preview has no buying footer.
        if (d == null || vm.preview) { footer.visibility = View.GONE; return }
        footer.visibility = View.VISIBLE
        val p = d.product
        fun roundAction(icon: Int, tint: Int, description: String, onClick: () -> Unit) = ctx.frame {
            contentDescription = description
            background = ctx.pressable(UiColors.PageGrey, 14)
            onClick(onClick)
            addView(ctx.icon(icon, tint, 22), flp(ctx.dp(22), ctx.dp(22), Gravity.CENTER))
        }
        footer.addView(roundAction(if (p.favorite) R.drawable.ic_tb_heart_filled else R.drawable.ic_tb_heart, if (p.favorite) UiColors.Price else UiColors.Title,
            getString(R.string.mp_favorites)) { vm.toggleFavorite { r -> if (r is ApiResult.Success) ctx.toast(if (d.product.favorite) R.string.sp_unfavorited else R.string.sp_favorited) else ctx.toastFailure(r) } },
            lp(ctx.dp(46), ctx.dp(46)))
        footer.addView(ctx.frame {
            addView(roundAction(R.drawable.ic_tb_shopping_cart, UiColors.Title, getString(R.string.mp_cart)) { nav.openUserTab(UserTab.CART) }, flp(ctx.dp(46), ctx.dp(46), Gravity.BOTTOM or Gravity.START))
            val count = vm.cartCount.value?.cartCount ?: 0
            if (count > 0) addView(ctx.text(count.toString(), 9, UiColors.OnColor, bold = true, maxLines = 1) {
                gravity = Gravity.CENTER; minWidth = ctx.dp(17); padDp(4, 0)
                background = ctx.roundedDp(UiColors.Price, 9, UiColors.White, 1.5f)
            }, FrameLayout.LayoutParams(WRAP, ctx.dp(17), Gravity.TOP or Gravity.END))
        }, lp(ctx.dp(52), ctx.dp(52)).apply { leftMargin = ctx.dp(6) })
        val variant = d.variants.firstOrNull { it.id == vm.variantId.value }
        val stock = variant?.stock ?: p.stock
        if (d.ownShop || stock <= 0) {
            footer.addView(ctx.text(getString(if (d.ownShop) R.string.se_own_shop else R.string.sp_out_of_stock), 14, UiColors.Grey, maxLines = 2) {
                gravity = Gravity.CENTER
            }, lp(0, WRAP, 1f))
            return
        }
        val busy = vm.busy.value
        footer.addView(ctx.softButton(getString(R.string.sp_add_to_cart), if (busy) UiColors.Disabled else UiColors.Blue, sizeSp = 14) {
            if (!vm.busy.value) vm.addToCart { r -> if (r is ApiResult.Success) ctx.toast(R.string.sp_added) else ctx.toastFailure(r) }
        }, lp(0, ctx.dp(46), 1f).apply { leftMargin = ctx.dp(6) })
        footer.addView(ctx.primaryButton(getString(R.string.sp_buy_now)) {
            nav.openCheckout(LineDto(p.id, vm.variantId.value, vm.quantity.value))
        }.apply { setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f) }, lp(0, ctx.dp(46), 1f).apply { leftMargin = ctx.dp(8) })
    }
}

private const val QA_COLLAPSED = 3
