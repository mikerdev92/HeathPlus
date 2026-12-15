package com.healthplus.app.ui.reduce

import android.os.Bundle
import android.view.Gravity
import android.view.View
import androidx.annotation.StringRes
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.fragment.findNavController
import com.healthplus.app.R
import com.healthplus.app.data.shop.PromoCandidates
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.data.bundle.BundleRepository
import com.healthplus.app.domain.Listing
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.blackButton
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
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.PageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteHeader
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.ui.products.productImage
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * Bundle edit → Select products: the product add page. A search box at the top, then the products on sale that are
 * not in the bundle yet: picture (check box on its top-left corner) with Name, Product No., Inventory ID, Inventory
 * and Price. Once one is ticked an Add button appears at the bottom; it adds the ticked products to the bundle.
 */
@AndroidEntryPoint
class BundleSelectFragment : PageFragment() {
    private val vm: BundleSelectViewModel by viewModels()
    override val withDrawer get() = false
    override val showBottomArea get() = false
    private lateinit var lazy: LazyList
    private var lastQuery: String? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(ctx.whiteHeader(getString(R.string.bundle_add_products), onMenu = {}, onBack = { nav.back() }).view)
        val field = ctx.plainField(getString(R.string.bundle_select_hint), 14, onChange = vm::setQuery).apply { setText(vm.query.value) }
        lazy = LazyList(ctx).apply { view.padDp(16, 0) }
        val done = ctx.blackButton("") { finish() }
        val doneBar = ctx.vertical {
            setBackgroundColor(UiColors.White)
            addView(ctx.divider())
            addView(done, lp(MATCH, dp(44)).apply { leftMargin = dp(16); rightMargin = dp(16); topMargin = dp(8); bottomMargin = dp(8) })
        }
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.White)
            addView(syncStatusView(vm.sync) { vm.reload() })
            addView(ctx.inputBox(field, 40) {
                gravity = Gravity.CENTER_VERTICAL
                background = ctx.roundedDp(UiColors.PageGrey, 20)
                padDp(14, 6)
                addView(ctx.icon(R.drawable.ic_tb_search, UiColors.Grey, 18), 0, lp(dp(18), dp(18)).apply { rightMargin = dp(8) })
            }, lp(MATCH, WRAP).apply { leftMargin = dp(12); rightMargin = dp(12); topMargin = dp(10); bottomMargin = dp(6) })
            addView(ctx.divider())
            addView(lazy.view, lp(MATCH, 0, 1f))
            addView(doneBar)
        })
        collect(combine(vm.list, vm.picked) { l, p -> l to p }) { (list, picked) ->
            // The Add button shows once a product is ticked.
            done.text = getString(R.string.bundle_select_done, picked.size)
            doneBar.visibility = if (picked.isEmpty()) View.GONE else View.VISIBLE
            val same = lastQuery == vm.query.value
            lastQuery = vm.query.value
            val head = mutableListOf<() -> View>()
            if (list.isEmpty()) head += { ctx.text(getString(R.string.ra_no_products), 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) } }
            lazy.submit(head, list.map { l -> { row(l, l.product.id in picked) } }, emptyList(), same)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        lastQuery = null
    }

    private fun row(l: Listing, checked: Boolean): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.TOP
            padDp(0, 12)
            background = selectable(ctx)
            onClick { vm.toggle(l.product.id) }
            addView(ctx.frame {
                contentDescription = l.product.name
                addView(ctx.productImage(l.product, 76), flp(dp(76), dp(76)))
                addView(AppCompatCheckBox(ctx).apply {
                    isChecked = checked
                    isClickable = false
                    minWidth = 0
                    minHeight = 0
                    setPadding(0, 0, 0, 0)
                }, flp(WRAP, WRAP, Gravity.TOP or Gravity.START))
            }, lp(dp(76), dp(76)))
            addView(ctx.vertical {
                addView(ctx.text(l.product.name, 15, if (checked) UiColors.Blue else UiColors.Title, bold = true, maxLines = 2))
                addView(info(R.string.reduce_number, l.product.number))
                addView(info(R.string.bundle_inventory_id, l.inventoryId))
                addView(info(R.string.reduce_inventory, (l.stock ?: 0).toString()))
                addView(info(R.string.reduce_price, "¥%.2f".format(BundleRepository.priceOf(l)), UiColors.Price))
            }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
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

    /** Hands the ticked products (in pick order) to the edit page, which adds them, and goes back. */
    private fun finish() {
        findNavController().previousBackStackEntry?.savedStateHandle?.set(RESULT, vm.picked.value.toLongArray())
        nav.back()
    }

    companion object {
        const val ARG_IDS = "ids"
        const val RESULT = "bundle_picked"
    }
}

@HiltViewModel
class BundleSelectViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: BundleRepository,
    private val promo: PromoCandidates,
) : ViewModel() {
    val query: StateFlow<String> = saved.getStateFlow(KEY_QUERY, "")
    /** Products already in the bundle: not listed. */
    private val inBundle: Set<Long> =
        saved.get<String>(BundleSelectFragment.ARG_IDS).orEmpty().split(",").mapNotNull { it.toLongOrNull() }.toSet()
    private val pickedArr: StateFlow<LongArray> = saved.getStateFlow(KEY_PICKED, LongArray(0))
    /** Ticked product IDs, in the order they were ticked. */
    val picked: StateFlow<List<Long>> = combine(pickedArr, query) { a, _ -> a.toList() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, pickedArr.value.toList())
    val list: StateFlow<List<Listing>> = combine(query, pickedArr, repo.changes) { q, _, _ -> candidates(q) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, candidates(query.value))

    private fun candidates(q: String) = repo.candidates(q).filter { it.product.id !in inBundle }

    fun setQuery(q: String) { saved[KEY_QUERY] = q }

    val sync = promo.sync.status

    init { promo.sync.ensure() }

    fun reload() { promo.sync.refresh() }

    fun toggle(productId: Long) {
        val now = pickedArr.value.toList()
        saved[KEY_PICKED] = (if (productId in now) now - productId else now + productId).toLongArray()
    }

    private companion object {
        const val KEY_QUERY = "query"
        const val KEY_PICKED = "picked"
    }
}
