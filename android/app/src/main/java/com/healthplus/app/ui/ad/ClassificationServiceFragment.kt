package com.healthplus.app.ui.ad

import android.content.Context
import androidx.navigation.fragment.findNavController
import com.healthplus.app.ui.reduce.BundleSelectFragment
import android.app.Dialog
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.core.view.ViewCompat
import com.healthplus.app.domain.ClassProduct
import com.healthplus.app.domain.ClassProductFilter
import com.healthplus.app.domain.ClassProductStatus
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.ui.common.endSheet
import com.healthplus.app.ui.common.confirmPopup
import com.healthplus.app.ui.kit.circle
import com.healthplus.app.ui.kit.hScroll
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.onBack
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.main.whiteSearchHeader
import com.healthplus.app.ui.products.label
import kotlinx.coroutines.flow.combine
import android.os.Bundle
import android.view.Gravity
import android.view.View
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import kotlinx.coroutines.launch
import com.healthplus.app.core.ApiResult
import com.healthplus.app.ui.kit.toastResult
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.data.ad.ClassificationServiceRepository
import com.healthplus.app.domain.ClassificationService
import com.healthplus.app.domain.ClassificationTheme
import com.healthplus.app.domain.Listing
import com.healthplus.app.ui.kit.LazyList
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
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.plainField
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectableBorderless
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.AdMenuItem
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.MainPageFragment
import com.healthplus.app.ui.main.PageFragment
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.main.whiteHeader
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.ui.products.productImage
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.util.Locale
import javax.inject.Inject
import com.healthplus.app.ui.kit.tone

/**
 * Ad manage → Classification service, first page: a search box, then the themes (For holiday, For farmers, For
 * baby…). Tapping a theme opens its classification list ([ClassificationListFragment]). From shops-service, saved for offline viewing.
 */
@AndroidEntryPoint
class ClassificationServiceFragment : MainPageFragment() {
    private val vm: ClassificationThemesViewModel by viewModels()
    override val selectedItem get() = DrawerItem.AD
    private lateinit var lazy: LazyList
    private var lastQuery: String? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(AdMenuItem.CLASSIFICATION.label)).view)
        lazy = LazyList(ctx).apply { view.padDp(12, 0, 12, 16) }
        frame.hideNavWhileScrolling(lazy.view)
        frame.setBody(ctx.vertical {
            addView(syncStatusView(vm.sync) { vm.reload() })
            addView(ctx.searchPage(getString(R.string.cls_theme_search_hint), vm.query.value, vm::setQuery, lazy.view), lp(MATCH, 0, 1f))
        })
        collect(vm.list) { list ->
            val same = lastQuery == vm.query.value
            lastQuery = vm.query.value
            val head = mutableListOf<() -> View>({ ctx.countLine(resources.getQuantityString(R.plurals.cls_themes, list.size, list.size)) })
            if (list.isEmpty()) head += { ctx.emptyLine(getString(R.string.cls_empty)) }
            lazy.submit(head, list.map { t -> { themeRow(t) } }, emptyList(), same)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        lastQuery = null
    }

    private fun themeRow(t: ClassificationTheme): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            background = ctx.roundedDp(UiColors.White, 10, UiColors.Border)
            padDp(14, 12)
            layoutParams = lp().apply { topMargin = dp(8) }
            isClickable = true
            onClick { nav.openClassificationTheme(t.id) }
            addView(ctx.iconTile(themeIcon(t.icon)), lp(dp(44), dp(44)))
            addView(ctx.vertical {
                addView(ctx.text(t.name, 16, UiColors.Title, bold = true, maxLines = 1))
                addView(ctx.text(t.description, 12, UiColors.Grey, maxLines = 2), lp().apply { topMargin = dp(2) })
                addView(ctx.text(resources.getQuantityString(R.plurals.cls_found, t.classifications, t.classifications), 12, UiColors.Blue,
                    maxLines = 1), lp().apply { topMargin = dp(2) })
            }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
            addView(ctx.icon(R.drawable.ic_tb_chevron_right, UiColors.Grey, 18), lp(dp(18), dp(18)).apply { leftMargin = dp(8) })
        }
    }
}

/**
 * A theme's classification services: back arrow and the theme's name, a search box, then the classifications under
 * their group headings. Each shows how many of the shop's products are in it, whether the shop's ad runs there,
 * and More, which opens its products ([ClassificationProductsFragment]).
 */
@AndroidEntryPoint
class ClassificationListFragment : PageFragment() {
    private val vm: ClassificationListViewModel by viewModels()
    override val withDrawer get() = false
    override val showBottomArea get() = false
    private lateinit var lazy: LazyList
    private var lastQuery: String? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(ctx.whiteHeader(vm.theme?.name ?: getString(AdMenuItem.CLASSIFICATION.label), onMenu = {}, onBack = { nav.back() }).view)
        lazy = LazyList(ctx).apply { view.padDp(12, 0, 12, 16) }
        frame.setBody(ctx.vertical {
            addView(syncStatusView(vm.sync) { vm.reload() })
            addView(ctx.searchPage(getString(R.string.cls_search_hint), vm.query.value, vm::setQuery, lazy.view), lp(MATCH, 0, 1f))
        })
        collect(vm.list) { list ->
            val same = lastQuery == vm.query.value
            lastQuery = vm.query.value
            val head = mutableListOf<() -> View>({ ctx.countLine(resources.getQuantityString(R.plurals.cls_found, list.size, list.size)) })
            if (list.isEmpty()) head += { ctx.emptyLine(getString(R.string.cls_empty)) }
            // A group heading before the first service of each group.
            lazy.submit(head, list.mapIndexed { i, c -> { row(c, showGroup = i == 0 || list[i - 1].group != c.group) } }, emptyList(), same)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        lastQuery = null
    }

    private fun row(c: ClassificationService, showGroup: Boolean): View {
        val ctx = requireContext()
        return ctx.vertical {
            if (showGroup) addView(ctx.text(c.group, 14, UiColors.Title, bold = true) { padDp(4, 14, 4, 4) })
            addView(ctx.vertical {
                background = ctx.roundedDp(UiColors.White, 10, UiColors.Border)
                padDp(14, 12, 14, 4)
                addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ctx.iconTile(R.drawable.ic_tb_category), lp(dp(40), dp(40)))
                    addView(ctx.vertical {
                        addView(ctx.text(c.name, 15, UiColors.Title, bold = true, maxLines = 2))
                        addView(ctx.text(resources.getQuantityString(R.plurals.cls_products, c.products, c.products), 12, UiColors.Grey, maxLines = 1),
                            lp().apply { topMargin = dp(2) })
                    }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
                    addView(ctx.vertical {
                        gravity = Gravity.END
                        val (fg, bg) = if (c.inService) tone(0xFF15803D.toInt()) to tone(0xFFE7F6EC.toInt()) else UiColors.Grey to UiColors.PageGrey
                        addView(ctx.text(getString(if (c.inService) R.string.cls_in_service else R.string.cls_not_in_service), 11, fg,
                            bold = true, maxLines = 1) {
                            background = ctx.roundedDp(bg, 10)
                            padDp(8, 2)
                        })
                        c.until?.let { addView(ctx.text(getString(R.string.cls_until, it), 11, UiColors.Grey, maxLines = 1), lp(WRAP, WRAP).apply { topMargin = dp(4) }) }
                    }, lp(WRAP, WRAP).apply { leftMargin = dp(8) })
                })
                // More → the classification's products.
                addView(ctx.horizontal {
                    gravity = Gravity.END
                    addView(ctx.horizontal {
                        gravity = Gravity.CENTER_VERTICAL
                        background = selectableBorderless(ctx)
                        padDp(6, 8, 0, 6)
                        onClick { nav.openClassificationProducts(c.id) }
                        addView(ctx.text(getString(R.string.reduce_more), 13, UiColors.Blue, maxLines = 1))
                        addView(ctx.icon(R.drawable.ic_tb_chevron_right, UiColors.Blue, 14), lp(dp(14), dp(14)).apply { leftMargin = dp(2) })
                    })
                })
            }, lp().apply { topMargin = dp(6) })
        }
    }

    companion object {
        const val ARG_THEME = "theme"
    }
}

/**
 * A classification's products: back arrow, the classification's name and a search button; tabs All / Approved /
 * Submitted / Rejected; product type tabs; Filter (stock) at the right below them; then the products. Each has a
 * check box on its picture's top-left corner, its details, and a trash button (takes it out of the classification).
 * The blue + at the bottom right adds products.
 */
@AndroidEntryPoint
class ClassificationProductsFragment : PageFragment() {
    private val vm: ClassificationProductsViewModel by viewModels()
    override val withDrawer get() = false
    override val showBottomArea get() = false
    private var searchShown = false
    private lateinit var bar: LinearLayout
    private lateinit var lazy: LazyList
    private var lastKey: Any? = null

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        bar = ctx.vertical { setBackgroundColor(UiColors.White) }
        lazy = LazyList(ctx).apply { view.padDp(12, 0, 12, 88) }
        frame.setBody(ctx.frame {
            setBackgroundColor(UiColors.PageGrey)
            addView(ctx.vertical {
                addView(syncStatusView(vm.sync) { vm.reload() })
                addView(bar)
                addView(lazy.view, lp(MATCH, 0, 1f))
            }, flp())
            addView(addButton(), flp(dp(56), dp(56), Gravity.BOTTOM or Gravity.END) { rightMargin = dp(16); bottomMargin = dp(16) })
        })
        onBack({ vm.headerSearch.value }) { vm.setHeaderSearch(false) }
        // The header shows the classification's name once it has loaded.
        collect(combine(vm.headerSearch, vm.sync) { s, st -> s to st.hasData }) { (s, _) -> renderHeader(s) }
        collect(vm.options) { renderBar() }
        collect(combine(vm.list, vm.selected) { l, s -> l to s }) { (list, selected) -> renderList(list, selected) }
        // Products picked on the product picker page (+).
        findNavController().currentBackStackEntry?.savedStateHandle?.let { result ->
            collect(result.getStateFlow<LongArray?>(BundleSelectFragment.RESULT, null)) { picked ->
                if (picked == null || picked.isEmpty()) return@collect
                result[BundleSelectFragment.RESULT] = null
                vm.add(picked.toList()) { r ->
                    val c = context ?: return@add
                    if (r is ApiResult.Success) {
                        Toast.makeText(c, resources.getQuantityString(R.plurals.cls_added_n, picked.size, picked.size), Toast.LENGTH_SHORT).show()
                    } else c.toastResult(r)
                }
            }
        }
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
                getString(R.string.reduce_search_hint)).view)
            return
        }
        val search = ctx.iconButton(R.drawable.ic_tb_search, UiColors.Title, getString(R.string.search)) { vm.setHeaderSearch(true) }
        frame.setHeader(ctx.whiteHeader(vm.service?.name ?: "", onMenu = {}, actions = listOf(search), onBack = { nav.back() }).view)
    }

    /** Status tabs, product type tabs, then Filter at the right. */
    private fun renderBar() {
        val ctx = requireContext()
        bar.removeAllViews()
        bar.addView(tabs(listOf<ClassProductStatus?>(null) + ClassProductStatus.entries, vm.statusValue,
            { getString(it?.label() ?: R.string.pref_all) }, vm::setStatus))
        bar.addView(ctx.divider())
        bar.addView(tabs(listOf<ProductKind?>(null) + ProductKind.entries, vm.kindValue,
            { getString(it?.label() ?: R.string.kind_all) }, vm::setKind, small = true))
        bar.addView(ctx.divider())
        val on = vm.filterValue != ClassProductFilter.ALL
        val color = if (on) UiColors.Blue else UiColors.Title
        bar.addView(ctx.horizontal {
            gravity = Gravity.END
            addView(ctx.horizontal {
                padDp(14, 8)
                gravity = Gravity.CENTER_VERTICAL
                background = selectable(ctx)
                onClick { showFilterSheet() }
                addView(ctx.text(if (on) getString(vm.filterValue.label()) else getString(R.string.filter), 14, color, bold = on, maxLines = 1))
                addView(ctx.frame {
                    addView(ctx.icon(R.drawable.ic_tb_filter, color, 18), flp(dp(18), dp(18)))
                    if (on) addView(View(ctx).apply { background = circle(UiColors.Price) }, flp(dp(6), dp(6), Gravity.TOP or Gravity.END))
                }, lp(dp(18), dp(18)).apply { leftMargin = dp(6) })
            })
        })
        bar.addView(ctx.divider())
    }

    /** A sideways-scrolling tab bar; the current tab is blue and underlined. */
    private fun <T> tabs(items: List<T>, current: T, label: (T) -> String, onPick: (T) -> Unit, small: Boolean = false): View {
        val ctx = requireContext()
        return ctx.hScroll(ctx.horizontal {
            padDp(4, 0)
            items.forEach { t ->
                val on = t == current
                addView(ctx.vertical {
                    background = selectable(ctx)
                    padDp(12, 0)
                    onClick { onPick(t) }
                    addView(ctx.text(label(t), if (small) 13 else 14, if (on) UiColors.Blue else UiColors.Title, bold = on, maxLines = 1) {
                        gravity = Gravity.CENTER
                        padDp(0, if (small) 9 else 12)
                    }, lp(WRAP, WRAP))
                    addView(View(ctx).apply { setBackgroundColor(if (on) UiColors.Blue else 0) }, lp(MATCH, dp(2)))
                }, lp(WRAP, WRAP))
            }
        })
    }

    private fun renderList(list: List<ClassProduct>, selected: Set<Long>) {
        val ctx = requireContext()
        val key = listOf(vm.query.value, vm.status.value, vm.kind.value, vm.filter.value, list.size)
        val same = key == lastKey
        lastKey = key
        val head = mutableListOf<() -> View>({
            ctx.countLine(resources.getQuantityString(R.plurals.products_found, list.size, list.size) +
                if (selected.isNotEmpty()) " · " + getString(R.string.cls_selected, selected.size) else "")
        })
        if (list.isEmpty()) head += { ctx.emptyLine(getString(R.string.ra_no_products)) }
        lazy.submit(head, list.map { e -> { productRow(e, e.listing.product.id in selected) } }, emptyList(), same)
    }

    private fun productRow(e: ClassProduct, checked: Boolean): View {
        val ctx = requireContext()
        val l = e.listing
        return ctx.horizontal {
            gravity = Gravity.TOP
            background = ctx.roundedDp(UiColors.White, 10, UiColors.Border)
            padDp(12, 12, 8, 4)
            layoutParams = lp().apply { topMargin = dp(8) }
            // Picture with the check box on its top-left corner; tapping the picture ticks it.
            addView(ctx.frame {
                contentDescription = l.product.name
                onClick { vm.toggle(l.product.id) }
                addView(ctx.productImage(l.product, 72), flp(dp(72), dp(72)))
                addView(AppCompatCheckBox(ctx).apply {
                    isChecked = checked
                    isClickable = false
                    minWidth = 0
                    minHeight = 0
                    setPadding(0, 0, 0, 0)
                }, flp(WRAP, WRAP, Gravity.TOP or Gravity.START))
            }, lp(dp(72), dp(72)))
            addView(ctx.vertical {
                addView(ctx.horizontal {
                    gravity = Gravity.TOP
                    addView(ctx.text(l.product.name, 15, UiColors.Title, bold = true, maxLines = 2), lp(0, WRAP, 1f))
                    addView(statusBadge(e.status), lp(WRAP, WRAP).apply { leftMargin = dp(6) })
                })
                addView(info(R.string.reduce_number, l.product.number))
                addView(info(R.string.bundle_inventory_id, l.inventoryId))
                addView(info(R.string.reduce_inventory, (l.stock ?: 0).toString()))
                addView(info(R.string.reduce_price, l.price ?: "-", UiColors.Price))
                addView(ctx.horizontal {
                    gravity = Gravity.END
                    addView(ctx.iconButton(R.drawable.ic_tb_trash, UiColors.Price, getString(R.string.delete)) { confirmRemove(e) })
                })
            }, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })
        }
    }

    private fun statusBadge(s: ClassProductStatus): View {
        val ctx = requireContext()
        val (fg, bg) = when (s) {
            ClassProductStatus.APPROVED -> tone(0xFF15803D.toInt()) to tone(0xFFE7F6EC.toInt())
            ClassProductStatus.SUBMITTED -> UiColors.Blue to UiColors.SoftBlue
            ClassProductStatus.REJECTED -> UiColors.Price to tone(0xFFFDECEC.toInt())
        }
        return ctx.text(getString(s.label()), 11, fg, bold = true, maxLines = 1) {
            background = ctx.roundedDp(bg, 10)
            padDp(8, 2)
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

    /** Trash: takes the product out of this classification (after asking). */
    private fun confirmRemove(e: ClassProduct) {
        val ctx = requireContext()
        track(ctx.confirmPopup(
            icon = R.drawable.ic_tb_trash,
            message = getString(R.string.cls_remove_confirm),
            detail = e.listing.product.name,
            confirmLabel = getString(R.string.delete),
            cancelLabel = getString(R.string.cancel),
            onConfirm = {
                vm.remove(e.listing.product.id) { r -> context?.toastResult(r, R.string.cls_removed) }
            },
        ))
    }

    /** Right side sheet: All, In stock, Out of stock, No price; the current one is blue with a check. */
    private fun showFilterSheet() {
        val ctx = requireContext()
        lateinit var sheet: Dialog
        val content = ctx.vertical {
            setBackgroundColor(UiColors.White)
            padDp(0, 16, 0, 16)
            addView(ctx.text(getString(R.string.filter), 17, UiColors.Title, bold = true) { padDp(16, 8, 16, 8) })
            ClassProductFilter.entries.forEach { f ->
                addView(ctx.divider())
                val on = f == vm.filterValue
                addView(ctx.horizontal {
                    padDp(16, 14)
                    gravity = Gravity.CENTER_VERTICAL
                    background = selectable(ctx)
                    onClick { vm.setFilter(f); sheet.dismiss() }
                    addView(ctx.text(getString(f.label()), 15, if (on) UiColors.Blue else UiColors.Title, bold = on), lp(0, WRAP, 1f))
                    if (on) addView(ctx.icon(R.drawable.ic_tb_check, UiColors.Blue, 18))
                })
            }
            addView(ctx.divider())
        }
        sheet = track(ctx.endSheet(content))
    }

    /**
     * Round blue + at the bottom right: the product picker page (search, products not in this classification yet,
     * check boxes, Add); the picked products join as Submitted.
     */
    private fun addButton(): View {
        val ctx = requireContext()
        return ctx.frame {
            background = circle(UiColors.Blue)
            contentDescription = getString(R.string.cls_add)
            ViewCompat.setElevation(this, dp(6).toFloat())
            isClickable = true
            onClick { nav.openBundleSelect(vm.productIds()) }
            addView(ctx.text("+", 30, UiColors.OnColor) { gravity = Gravity.CENTER; includeFontPadding = false },
                FrameLayout.LayoutParams(MATCH, MATCH))
        }
    }

    companion object {
        const val ARG_ID = "id"
    }
}

@StringRes
private fun ClassProductStatus.label(): Int = when (this) {
    ClassProductStatus.APPROVED -> R.string.cls_status_approved
    ClassProductStatus.SUBMITTED -> R.string.cls_status_submitted
    ClassProductStatus.REJECTED -> R.string.cls_status_rejected
}

@StringRes
private fun ClassProductFilter.label(): Int = when (this) {
    ClassProductFilter.ALL -> R.string.pref_all
    ClassProductFilter.IN_STOCK -> R.string.cls_filter_in_stock
    ClassProductFilter.OUT_OF_STOCK -> R.string.cls_filter_out_of_stock
    ClassProductFilter.NO_PRICE -> R.string.cls_filter_no_price
}

// ---- Shared pieces ------------------------------------------------------------------------------------------

/** Grey page with a white strip holding a rounded search box, then [list]. */
private fun Context.searchPage(hint: String, query: String, onChange: (String) -> Unit, list: View): View {
    val field = plainField(hint, 14, onChange = onChange).apply { setText(query) }
    return vertical {
        setBackgroundColor(UiColors.PageGrey)
        addView(vertical {
            setBackgroundColor(UiColors.White)
            addView(inputBox(field, 40) {
                gravity = Gravity.CENTER_VERTICAL
                background = roundedDp(UiColors.PageGrey, 20)
                padDp(14, 6)
                addView(icon(R.drawable.ic_tb_search, UiColors.Grey, 18), 0, lp(dp(18), dp(18)).apply { rightMargin = dp(8) })
            }, lp(MATCH, WRAP).apply { leftMargin = dp(12); rightMargin = dp(12); topMargin = dp(10); bottomMargin = dp(10) })
            addView(divider())
        })
        addView(list, lp(MATCH, 0, 1f))
    }
}

private fun Context.countLine(text: String): View = text(text, 13, UiColors.Grey) { padDp(4, 12, 4, 0) }

private fun Context.emptyLine(text: String): View = text(text, 14, UiColors.Grey) { gravity = Gravity.CENTER; padDp(0, 40) }

private fun Context.iconTile(@DrawableRes icon: Int): View = frame {
    background = roundedDp(UiColors.SoftBlue, 10)
    addView(icon(icon, UiColors.Blue, 22), flp(dp(22), dp(22), Gravity.CENTER))
}

@DrawableRes
private fun themeIcon(name: String): Int = when (name.lowercase(Locale.US)) {
    "gift" -> R.drawable.ic_tb_gift
    "plant" -> R.drawable.ic_tb_plant
    "baby_carriage" -> R.drawable.ic_tb_baby_carriage
    "heart" -> R.drawable.ic_tb_heart
    "gender_female" -> R.drawable.ic_tb_gender_female
    "school" -> R.drawable.ic_tb_school
    "run" -> R.drawable.ic_tb_run
    "plane" -> R.drawable.ic_tb_plane
    else -> R.drawable.ic_tb_category
}

@HiltViewModel
class ClassificationThemesViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: ClassificationServiceRepository,
) : ViewModel() {
    val query: StateFlow<String> = saved.getStateFlow("query", "")
    val sync = repo.themes.status
    val list: StateFlow<List<ClassificationTheme>> = combine(query, repo.themes.version) { q, _ -> repo.themes(q) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, repo.themes(query.value))

    init { repo.themes.ensure() }

    fun reload() { repo.themes.refresh() }

    fun setQuery(q: String) { saved["query"] = q }
}

@HiltViewModel
class ClassificationListViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: ClassificationServiceRepository,
) : ViewModel() {
    private val themeId: Long = saved[ClassificationListFragment.ARG_THEME] ?: 0L
    val theme: ClassificationTheme? get() = repo.theme(themeId)
    val query: StateFlow<String> = saved.getStateFlow("query", "")
    private val services = repo.services(themeId)
    val sync = services.status
    val list: StateFlow<List<ClassificationService>> = combine(query, services.version) { q, _ -> repo.list(themeId, q) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, repo.list(themeId, query.value))

    init {
        services.ensure()
        repo.themes.ensure()
    }

    fun reload() { services.refresh() }

    fun setQuery(q: String) { saved["query"] = q }
}

@HiltViewModel
class ClassificationProductsViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: ClassificationServiceRepository,
) : ViewModel() {
    private val id: Long = saved[ClassificationProductsFragment.ARG_ID] ?: 0L
    val service: ClassificationService? get() = repo.service(id)
    private val entries = repo.entries(id)
    val sync = entries.status

    init { entries.ensure() }

    fun reload() { entries.refresh() }
    val query: StateFlow<String> = saved.getStateFlow("query", "")
    val headerSearch: StateFlow<Boolean> = saved.getStateFlow("header_search", false)
    val status: StateFlow<String> = saved.getStateFlow("status", "")
    val kind: StateFlow<String> = saved.getStateFlow("kind", "")
    val filter: StateFlow<String> = saved.getStateFlow("filter", ClassProductFilter.ALL.name)
    private val selectedArr: StateFlow<LongArray> = saved.getStateFlow("selected", LongArray(0))

    val statusValue: ClassProductStatus? get() = status.value.takeIf { it.isNotEmpty() }?.let(ClassProductStatus::valueOf)
    val kindValue: ProductKind? get() = kind.value.takeIf { it.isNotEmpty() }?.let(ProductKind::valueOf)
    val filterValue: ClassProductFilter get() = ClassProductFilter.valueOf(filter.value)

    /** Changes whenever a tab or the filter changes (the bar redraws). */
    val options: StateFlow<Triple<String, String, String>> = combine(status, kind, filter) { a, b, c -> Triple(a, b, c) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, Triple(status.value, kind.value, filter.value))
    val list: StateFlow<List<ClassProduct>> = combine(query, options, entries.version) { _, _, _ -> current() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, current())
    val selected: StateFlow<Set<Long>> = selectedArr.map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, selectedArr.value.toSet())

    private fun current() = repo.products(id, query.value, statusValue, kindValue, filterValue)

    fun setQuery(q: String) { saved["query"] = q }
    fun setStatus(s: ClassProductStatus?) { saved["status"] = s?.name ?: "" }
    fun setKind(k: ProductKind?) { saved["kind"] = k?.name ?: "" }
    fun setFilter(f: ClassProductFilter) { saved["filter"] = f.name }
    fun setHeaderSearch(open: Boolean) {
        saved["header_search"] = open
        if (!open) setQuery("")
    }

    fun toggle(productId: Long) {
        val now = selectedArr.value.toSet()
        saved["selected"] = (if (productId in now) now - productId else now + productId).toLongArray()
    }

    fun productIds(): List<Long> = repo.productIds(id)

    /** Picked products join as Submitted; show them (All tabs, no filter). */
    fun add(productIds: List<Long>, done: (ApiResult<*>) -> Unit) {
        viewModelScope.launch {
            val r = repo.add(id, productIds)
            if (r is ApiResult.Success) {
                setStatus(null)
                setKind(null)
                setFilter(ClassProductFilter.ALL)
            }
            done(r)
        }
    }

    fun remove(productId: Long, done: (ApiResult<*>) -> Unit) {
        viewModelScope.launch {
            val r = repo.remove(id, listOf(productId))
            if (r is ApiResult.Success) saved["selected"] = (selectedArr.value.toSet() - productId).toLongArray()
            done(r)
        }
    }
}
