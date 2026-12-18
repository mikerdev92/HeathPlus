package com.healthplus.app.ui.store

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.data.remote.SyncStatus
import com.healthplus.app.data.remote.shop.StoreProductDto
import com.healthplus.app.data.store.StoreRepository
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.brandGradient
import com.healthplus.app.ui.kit.elevate
import com.healthplus.app.ui.kit.emptyState
import com.healthplus.app.ui.kit.gradient
import com.healthplus.app.ui.kit.iconBadge
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.sectionTitle
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.hScroll
import com.healthplus.app.ui.kit.hideKeyboard
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.loadFailedBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.offlineStrip
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.ShimmerKind
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.shimmer
import com.healthplus.app.ui.kit.shimmerFooter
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.healthplus.app.ui.kit.tone

enum class StoreSort(val label: Int) {
    LATEST(R.string.sp_sort_latest), SALES(R.string.sp_sort_sales), PRICE_ASC(R.string.sp_sort_price_asc), PRICE_DESC(R.string.sp_sort_price_desc)
}

data class ProductListState(
    val q: String = "",
    val kind: String? = null,
    val sort: StoreSort = StoreSort.LATEST,
    val items: List<StoreProductDto> = emptyList(),
    val total: Long = 0,
    val page: Int = 0,
    val loading: Boolean = false,
    val status: SyncStatus = SyncStatus(),
)

@HiltViewModel
class StoreProductsViewModel @Inject constructor(private val store: StoreRepository, handle: SavedStateHandle) : ViewModel() {
    private val _state = MutableStateFlow(ProductListState(kind = handle.get<String>("kind")))
    val state: StateFlow<ProductListState> = _state.asStateFlow()
    private var job: Job? = null
    private var searchJob: Job? = null

    init { reload() }

    fun setQuery(q: String) {
        if (q == _state.value.q) return
        _state.value = _state.value.copy(q = q)
        searchJob?.cancel()
        searchJob = viewModelScope.launch { delay(400); reload() }
    }

    fun search() { searchJob?.cancel(); reload() }
    fun setKind(kind: String?) { _state.value = _state.value.copy(kind = kind); reload() }
    fun setSort(sort: StoreSort) { _state.value = _state.value.copy(sort = sort); reload() }

    fun reload() {
        job?.cancel()
        _state.value = _state.value.copy(items = emptyList(), page = 0, total = 0)
        loadMore()
    }

    /** The next page, when there is one and nothing is loading. */
    fun loadMore() {
        val s = _state.value
        if (job?.isActive == true || (s.page > 0 && s.items.size >= s.total)) return
        _state.value = s.copy(loading = true)
        job = viewModelScope.launch {
            val l = store.products(s.q, s.kind, s.sort.name, s.page + 1)
            val cur = _state.value
            val data = l.data
            _state.value = if (data != null) {
                cur.copy(items = cur.items + data.items, total = data.total, page = s.page + 1, loading = false,
                    status = SyncStatus(savedAt = if (l.fromCache) l.savedAt else null, failure = l.failure, hasData = true))
            } else {
                cur.copy(loading = false, status = SyncStatus(failure = l.failure, hasData = cur.items.isNotEmpty()))
            }
        }
    }
}

/**
 * Store Home (bottom tab, [Routes.STORE_HOME]) and a category's product list ([Routes.STORE_PRODUCTS]): search,
 * category chips, sort, and the products on sale in every open shop, two per row, more as the list scrolls.
 */
@AndroidEntryPoint
class StoreProductsFragment : MainPageFragment() {
    private val vm: StoreProductsViewModel by viewModels()
    private val isHome get() = requireArguments().getBoolean("home", false)
    override val selectedUserTab get() = if (isHome) UserTab.HOME else UserTab.CATEGORIES
    override val selectedUserItem get() = if (isHome) UserDrawerItem.HOME else UserDrawerItem.CATEGORIES

    private lateinit var grid: LinearLayout
    private lateinit var chips: LinearLayout
    private lateinit var sorts: LinearLayout
    private lateinit var footer: LinearLayout
    private lateinit var countText: TextView

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        val title = if (isHome) getString(R.string.store_title) else getString(vm.state.value.kind?.let { kindLabel(it) } ?: R.string.sp_all_products)
        val cart = ctx.iconButton(R.drawable.ic_tb_shopping_cart, UiColors.Title, getString(R.string.mp_cart)) { nav.openUserTab(UserTab.CART) }
        frame.setHeader(whiteHeader(title, actions = listOf(cart), onBack = if (isHome) null else ({ nav.back() })).view)

        val field = ctx.plainField(getString(R.string.store_search_hint), onChange = vm::setQuery).apply {
            setText(vm.state.value.q)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { v, _, _ -> v.hideKeyboard(); vm.search(); true }
        }
        val search = ctx.inputBox(field, 48) {
            background = ctx.roundedDp(UiColors.White, 14, if (isHome) null else UiColors.Border)
            padDp(14, 6)
            addView(ctx.icon(R.drawable.ic_tb_search, UiColors.Blue, 20), lp(ctx.dp(20), ctx.dp(20)).apply { rightMargin = ctx.dp(10) })
        }
        chips = ctx.horizontal { padDp(16, 0) }
        sorts = ctx.horizontal { padDp(16, 0) }
        countText = ctx.text("", 12, UiColors.Grey, maxLines = 1)
        grid = ctx.vertical()
        footer = ctx.vertical { gravity = Gravity.CENTER_HORIZONTAL; padDp(0, 16) }
        val offline = ctx.offlineStrip(vm::reload)

        val page = ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(offline, lp())
            if (isHome) {
                addView(hero(search), lp().apply { leftMargin = ctx.dp(16); rightMargin = ctx.dp(16); topMargin = ctx.dp(14) })
                addView(banner(), lp().apply { leftMargin = ctx.dp(16); rightMargin = ctx.dp(16); topMargin = ctx.dp(16) })
                addView(ctx.sectionTitle(getString(R.string.store_categories)), lp().apply { leftMargin = ctx.dp(16); rightMargin = ctx.dp(16); topMargin = ctx.dp(22) })
                addView(ctx.hScroll(categoryTiles()), lp().apply { topMargin = ctx.dp(12) })
                addView(ctx.sectionTitle(getString(R.string.sp_all_products), action = getString(R.string.store_see_all)) {
                    nav.openStoreProducts(null)
                }, lp().apply { leftMargin = ctx.dp(16); rightMargin = ctx.dp(16); topMargin = ctx.dp(22) })
            } else {
                addView(ctx.vertical {
                    setBackgroundColor(UiColors.White)
                    padDp(0, 12, 0, 14)
                    addView(search, lp(MATCH, ctx.dp(48)).apply { leftMargin = ctx.dp(16); rightMargin = ctx.dp(16) })
                    addView(ctx.hScroll(chips), lp().apply { topMargin = ctx.dp(12) })
                })
            }
            addView(ctx.hScroll(sorts), lp().apply { topMargin = ctx.dp(12) })
            addView(countText, lp().apply { leftMargin = ctx.dp(16); topMargin = ctx.dp(10) })
            addView(grid, lp().apply { leftMargin = ctx.dp(16); rightMargin = ctx.dp(16); topMargin = ctx.dp(8) })
            addView(footer, lp())
        }
        val scroll = ctx.vScroll(page).apply { setBackgroundColor(UiColors.PageGrey) }
        frame.hideNavWhileScrolling(scroll)
        // More products as the end of the list comes into view.
        scroll.viewTreeObserver.addOnScrollChangedListener {
            if (view != null && !scroll.canScrollVertically(1)) vm.loadMore()
        }
        frame.setBody(scroll)

        var shown: List<StoreProductDto>? = null
        collect(vm.state) { s ->
            renderChips(s)
            offline.showOffline(s.status.savedAt)
            countText.text = if (s.page > 0) getString(R.string.sp_count, s.total) else ""
            if (s.loading && s.items.isEmpty()) {
                if (shown !== null) shown = null
                if (grid.childCount == 0 || grid.tag != "skel") {
                    grid.removeAllViews()
                    grid.tag = "skel"
                    grid.addView(ctx.shimmer(ShimmerKind.PRODUCT_GRID, 6))
                }
            } else if (shown !== s.items) {
                shown = s.items
                grid.tag = null
                grid.removeAllViews()
                grid.addView(ctx.productGrid(s.items) { nav.openStoreProduct(it.id) })
            }
            renderFooter(s, scroll)
        }
    }

    private fun renderChips(s: ProductListState) {
        val ctx = requireContext()
        chips.removeAllViews()
        (listOf<String?>(null) + ProductKind.entries.map { it.name }).forEachIndexed { i, kind ->
            val label = if (kind == null) getString(R.string.sp_all) else getString(kindLabel(kind))
            chips.addView(ctx.choiceChip(label, s.kind == kind) { vm.setKind(kind) }, lp(WRAP, WRAP).apply { if (i > 0) leftMargin = ctx.dp(8) })
        }
        sorts.removeAllViews()
        StoreSort.entries.forEachIndexed { i, sort ->
            val on = s.sort == sort
            sorts.addView(ctx.text(getString(sort.label), 12, if (on) UiColors.Blue else UiColors.Grey, bold = on, maxLines = 1) {
                gravity = Gravity.CENTER
                padDp(12, 6)
                background = ctx.roundedDp(if (on) UiColors.SoftBlue else UiColors.White, 20, if (on) UiColors.SoftBlue else UiColors.Border)
                setOnClickListener { vm.setSort(sort) }
            }, lp(WRAP, WRAP).apply { if (i > 0) leftMargin = ctx.dp(8) })
        }
    }

    /** Home: blue gradient hero card with the greeting and the search box. */
    private fun hero(search: View): View {
        val ctx = requireContext()
        return ctx.vertical {
            background = ctx.brandGradient(24)
            elevate(4)
            padDp(20, 20, 20, 20)
            addView(ctx.text(getString(R.string.store_hero_title), 22, UiColors.OnColor, bold = true, maxLines = 2))
            addView(ctx.text(getString(R.string.store_hero_subtitle), 13, 0xD9FFFFFF.toInt(), maxLines = 2), lp().apply { topMargin = ctx.dp(2) })
            search.elevate(4)
            addView(search, lp(MATCH, ctx.dp(48)).apply { topMargin = ctx.dp(16) })
        }
    }

    /** Home: teal promise card with a shortcut to vitamins. */
    private fun banner(): View {
        val ctx = requireContext()
        return ctx.horizontal {
            background = ctx.gradient(intArrayOf(tone(0xFF14B8A6.toInt()), tone(0xFF0F766E.toInt())), 20)
            elevate(3)
            padDp(18, 16, 14, 16)
            addView(ctx.vertical {
                addView(ctx.text(getString(R.string.store_banner_title), 17, UiColors.OnColor, bold = true, maxLines = 1))
                addView(ctx.text(getString(R.string.store_banner_text), 12, 0xE6FFFFFF.toInt(), maxLines = 3), lp().apply { topMargin = ctx.dp(2) })
                addView(ctx.text(getString(R.string.store_banner_action), 12, tone(0xFF0F766E.toInt()), bold = true, maxLines = 1) {
                    padDp(12, 6)
                    background = ctx.pressable(UiColors.White, 20)
                    onClick { nav.openStoreProducts(ProductKind.VITAMIN.name) }
                }, lp(WRAP, WRAP).apply { topMargin = ctx.dp(10) })
            }, lp(0, WRAP, 1f))
            addView(ctx.iconBadge(R.drawable.ic_tb_shield_check, UiColors.OnColor, 0x33FFFFFF, 64, 34), lp(ctx.dp(64), ctx.dp(64)).apply { leftMargin = ctx.dp(10) })
        }
    }

    /** Home: one round tile per product kind, and All. */
    private fun categoryTiles(): View {
        val ctx = requireContext()
        return ctx.horizontal {
            padDp(10, 0)
            (ProductKind.entries.map { it.name } + listOf<String?>(null)).forEach { kind ->
                val (bg, fg, icon) = if (kind == null) Triple(UiColors.SoftBlue, UiColors.Blue, R.drawable.ic_tb_category) else kindStyle(kind)
                addView(ctx.vertical {
                    gravity = Gravity.CENTER_HORIZONTAL
                    padDp(6, 4)
                    background = ctx.pressable(0, 14)
                    onClick { nav.openStoreProducts(kind) }
                    addView(ctx.iconBadge(icon, fg, bg, 58, 28, radiusDp = 18))
                    addView(ctx.text(getString(if (kind == null) R.string.sp_all else kindLabel(kind)), 12, UiColors.Body, maxLines = 1) {
                        gravity = Gravity.CENTER
                    }, lp(ctx.dp(70), WRAP).apply { topMargin = ctx.dp(6) })
                })
            }
        }
    }

    private fun renderFooter(s: ProductListState, scroll: ScrollView) {
        val ctx = requireContext()
        footer.removeAllViews()
        val failure = s.status.failure
        when {
            s.loading && s.items.isNotEmpty() -> footer.addView(ctx.shimmerFooter(), lp(MATCH, WRAP))
            s.loading -> {}
            failure != null && s.items.isEmpty() -> footer.addView(ctx.loadFailedBox(getString(failure.messageRes()), vm::reload), lp(MATCH, WRAP))
            s.page > 0 && s.items.isEmpty() -> footer.addView(ctx.emptyState(R.drawable.ic_tb_search, getString(R.string.store_empty)))
            s.page > 0 && s.items.size >= s.total -> footer.addView(ctx.text(getString(R.string.sp_end), 12, UiColors.Grey), lp(WRAP, WRAP))
            // A short page that does not fill the screen: load on until it scrolls.
            else -> scroll.post { if (view != null && !scroll.canScrollVertically(1)) vm.loadMore() }
        }
    }
}
