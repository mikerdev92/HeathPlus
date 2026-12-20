package com.healthplus.app.ui.reduce

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.annotation.StringRes
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.ViewCompat
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import kotlinx.coroutines.launch
import com.healthplus.app.core.ApiResult
import com.healthplus.app.ui.kit.toastResult
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.data.bundle.BundleRepository
import com.healthplus.app.domain.BundleItem
import com.healthplus.app.domain.Page
import com.healthplus.app.domain.ProductBundle
import com.healthplus.app.ui.common.confirmPopup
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
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.hScroll
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectableBorderless
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.ReduceMenuItem
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.ui.products.productImage
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * Reduce service → Bundle: a search box at the top of the page, then the bundle projects. Each card shows the
 * bundle number (Delete at its top right), name, update date, the in-use switch, how many products it has, and
 * the product pictures (badges: how many of it, and its % off). The blue + at the bottom right adds a bundle.
 * From shops-service, saved for offline viewing.
 */
@AndroidEntryPoint
class BundleFragment : MainPageFragment() {
    private val vm: BundleViewModel by viewModels()
    override val selectedItem get() = DrawerItem.REDUCE
    private lateinit var lazy: LazyList
    private var lastKey: Any? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        val reload = ctx.iconButton(R.drawable.ic_tb_refresh, UiColors.Title, getString(R.string.reload)) { vm.reload() }
        frame.setHeader(whiteHeader(getString(ReduceMenuItem.BUNDLE.label), actions = listOf(reload)).view)
        lazy = LazyList(ctx).apply { view.padDp(12, 0, 12, 88) }
        frame.hideNavWhileScrolling(lazy.view)
        frame.setBody(ctx.frame {
            addView(ctx.vertical {
                addView(syncStatusView(vm.sync) { vm.reload() })
                addView(searchBar())
                addView(lazy.view, lp(MATCH, 0, 1f))
            }, flp())
            addView(addButton(), flp(dp(56), dp(56), Gravity.BOTTOM or Gravity.END) { rightMargin = dp(16); bottomMargin = dp(16) })
        })
        collect(vm.page) { renderList(it) }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        lastKey = null
    }

    /** White strip with the search box: filters by bundle number or name as you type. */
    private fun searchBar(): View {
        val ctx = requireContext()
        val field = ctx.plainField(getString(R.string.bundle_search_hint), 14, onChange = vm::setQuery).apply { setText(vm.query.value) }
        return ctx.vertical {
            setBackgroundColor(UiColors.White)
            addView(ctx.inputBox(field, 40) {
                gravity = Gravity.CENTER_VERTICAL
                background = ctx.roundedDp(UiColors.PageGrey, 20)
                padDp(14, 6)
                addView(ctx.icon(R.drawable.ic_tb_search, UiColors.Grey, 18), 0, lp(dp(18), dp(18)).apply { rightMargin = dp(8) })
            }, lp(MATCH, WRAP).apply { leftMargin = dp(12); rightMargin = dp(12); topMargin = dp(10); bottomMargin = dp(10) })
            addView(ctx.divider())
        }
    }

    private fun renderList(page: Page<ProductBundle>) {
        val ctx = requireContext()
        val key = listOf(vm.query.value, page.page, page.total)
        val same = key == lastKey
        lastKey = key
        val head = mutableListOf<() -> View>({
            ctx.text(resources.getQuantityString(R.plurals.bundles_found, page.total, page.total), 13, UiColors.Grey) { padDp(4, 12, 4, 4) }
        })
        if (page.items.isEmpty()) head += {
            ctx.text(getString(R.string.bundle_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) }
        }
        val items: List<() -> View> = page.items.map { b -> { card(b) } }
        val tail = mutableListOf<() -> View>()
        if (page.totalPages > 1) tail += { ctx.pagination(page.page, page.totalPages, vm::setPage)!! }
        lazy.submit(head, items, tail, same)
    }

    /** One bundle as a white card. */
    private fun card(b: ProductBundle): View {
        val ctx = requireContext()
        return ctx.vertical {
            background = ctx.roundedDp(UiColors.White, 10, UiColors.Border)
            padDp(14, 10, 14, 12)
            layoutParams = lp().apply { topMargin = dp(8) }
            // Tapping the card opens its edit page.
            isClickable = true
            onClick { nav.openBundleEdit(b.id) }
            // Number, with Delete at the top right.
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                addView(ctx.text(getString(R.string.bundle_number, b.number), 13, UiColors.Grey, maxLines = 1), lp(0, WRAP, 1f))
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectableBorderless(ctx)
                    contentDescription = getString(R.string.bundle_delete)
                    padDp(4, 4, 0, 4)
                    onClick { confirmDelete(b) }
                    addView(ctx.icon(R.drawable.ic_tb_trash, UiColors.Price, 16), lp(dp(16), dp(16)))
                    addView(ctx.text(getString(R.string.bundle_delete), 13, UiColors.Price, maxLines = 1), lp(WRAP, WRAP).apply { leftMargin = dp(4) })
                })
            })
            addView(ctx.text(b.name, 16, UiColors.Title, bold = true, maxLines = 2), lp().apply { topMargin = dp(2) })
            addView(line(R.string.bundle_updated, ctx.text(b.updatedAt, 13, UiColors.Title, maxLines = 1)))
            // The in-use switch: the whole line toggles it.
            val sw = SwitchCompat(ctx).apply { isChecked = b.inUse; isClickable = false }
            addView(line(R.string.bundle_in_use, sw).apply {
                background = selectableBorderless(ctx)
                onClick { vm.setInUse(b.id, !b.inUse) { r -> context?.toastResult(r) } }
            })
            addView(line(R.string.bundle_products, ctx.text(b.items.sumOf { it.count }.toString() +
                " (" + b.items.size + ")", 13, UiColors.Title, maxLines = 1)))
            addView(ctx.hScroll(ctx.horizontal {
                b.items.forEachIndexed { i, item ->
                    addView(picture(item), lp(dp(64), dp(64)).apply { if (i > 0) leftMargin = dp(8) })
                }
            }), lp().apply { topMargin = dp(8) })
        }
    }

    private fun line(@StringRes label: Int, value: View): LinearLayout {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(28)
            addView(ctx.text(getString(label), 13, UiColors.Grey, maxLines = 1), lp(0, WRAP, 1f))
            addView(value)
            layoutParams = lp().apply { topMargin = dp(2) }
        }
    }

    /** Product picture: how many (×N) at the top right, the reduction (-N%) at the bottom left. */
    private fun picture(item: BundleItem): View {
        val ctx = requireContext()
        return ctx.frame {
            contentDescription = item.product.name
            addView(ctx.productImage(item.product, 64), flp(dp(64), dp(64)))
            if (item.count > 1) addView(ctx.text(getString(R.string.bundle_count_badge, item.count), 10, UiColors.OnColor, bold = true) {
                background = ctx.roundedDp(0xCC1F2937.toInt(), 8)
                padDp(5, 1)
            }, flp(WRAP, WRAP, Gravity.TOP or Gravity.END) { topMargin = dp(2); rightMargin = dp(2) })
            if (item.reduction > 0) addView(ctx.text(getString(R.string.bundle_rate_badge, item.reduction), 10, UiColors.OnColor, bold = true) {
                background = ctx.roundedDp(UiColors.Price, 8)
                padDp(5, 1)
            }, flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.START) { bottomMargin = dp(2); leftMargin = dp(2) })
        }
    }

    private fun confirmDelete(b: ProductBundle) {
        val ctx = requireContext()
        track(ctx.confirmPopup(
            icon = R.drawable.ic_tb_trash,
            message = getString(R.string.bundle_delete_confirm, b.number),
            detail = b.name + "\n" + getString(R.string.bundle_delete_detail),
            confirmLabel = getString(R.string.delete),
            cancelLabel = getString(R.string.cancel),
            onConfirm = {
                vm.delete(b.id) { r -> context?.toastResult(r, R.string.bundle_deleted) }
            },
        ))
    }

    /** Round blue + at the bottom right: the edit page, empty, for a new bundle. */
    private fun addButton(): View {
        val ctx = requireContext()
        return ctx.frame {
            background = circle(UiColors.Blue)
            contentDescription = getString(R.string.bundle_add)
            ViewCompat.setElevation(this, dp(6).toFloat())
            isClickable = true
            onClick { nav.openBundleEdit(0L) }
            addView(ctx.text("+", 30, UiColors.OnColor) { gravity = Gravity.CENTER; includeFontPadding = false },
                FrameLayout.LayoutParams(MATCH, MATCH))
        }
    }
}

@HiltViewModel
class BundleViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: BundleRepository,
) : ViewModel() {
    val query: StateFlow<String> = saved.getStateFlow(KEY_QUERY, "")
    private val pageNo: StateFlow<Int> = saved.getStateFlow(KEY_PAGE, 1)
    private val tick = MutableStateFlow(0)

    val page: StateFlow<Page<ProductBundle>> = combine(query, pageNo, tick, repo.changes) { q, p, _, _ -> pageOf(q, p) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, pageOf(query.value, pageNo.value))

    private fun pageOf(q: String, page: Int): Page<ProductBundle> {
        val all = repo.bundles(q)
        val totalPages = maxOf(1, (all.size + PAGE_SIZE - 1) / PAGE_SIZE)
        val p = page.coerceIn(1, totalPages)
        return Page(all.drop((p - 1) * PAGE_SIZE).take(PAGE_SIZE), p, totalPages, all.size)
    }

    fun setQuery(q: String) { if (q != query.value) { saved[KEY_QUERY] = q; saved[KEY_PAGE] = 1 } }
    fun setPage(p: Int) { saved[KEY_PAGE] = p }
    val sync = repo.sync.status

    init { repo.sync.ensure() }

    fun setInUse(id: Long, on: Boolean, done: (ApiResult<*>) -> Unit) { viewModelScope.launch { done(repo.setInUse(id, on)) } }
    fun delete(id: Long, done: (ApiResult<*>) -> Unit) { viewModelScope.launch { done(repo.delete(id)) } }
    fun reload() {
        repo.sync.refresh()
        tick.value++
    }

    private companion object {
        const val PAGE_SIZE = 20
        const val KEY_QUERY = "query"
        const val KEY_PAGE = "page"
    }
}
