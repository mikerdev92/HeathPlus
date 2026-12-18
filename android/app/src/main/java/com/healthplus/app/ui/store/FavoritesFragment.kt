package com.healthplus.app.ui.store

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.healthplus.app.ui.kit.ShimmerKind
import com.healthplus.app.ui.kit.shimmer
import com.healthplus.app.ui.kit.shimmerFooter
import androidx.fragment.app.viewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.SyncStatus
import com.healthplus.app.data.remote.shop.StoreProductDto
import com.healthplus.app.data.store.StoreRepository
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.loadFailedBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.offlineStrip
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.pressable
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class FavoritesState(val items: List<StoreProductDto> = emptyList(), val total: Long = 0, val page: Int = 0, val loading: Boolean = false, val status: SyncStatus = SyncStatus())

@HiltViewModel
class FavoritesViewModel @Inject constructor(private val store: StoreRepository) : ViewModel() {
    val state = MutableStateFlow(FavoritesState())
    private var job: Job? = null

    init { reload() }

    fun reload() {
        job?.cancel()
        state.value = FavoritesState()
        loadMore()
    }

    fun loadMore() {
        val s = state.value
        if (job?.isActive == true || (s.page > 0 && s.items.size >= s.total)) return
        state.value = s.copy(loading = true)
        job = viewModelScope.launch {
            val l = store.favorites(s.page + 1)
            val cur = state.value
            val d = l.data
            state.value = if (d != null) cur.copy(items = cur.items + d.items, total = d.total, page = s.page + 1, loading = false,
                status = SyncStatus(savedAt = if (l.fromCache) l.savedAt else null, failure = l.failure, hasData = true))
            else cur.copy(loading = false, status = SyncStatus(failure = l.failure, hasData = cur.items.isNotEmpty()))
        }
    }

    fun remove(p: StoreProductDto, done: (ApiResult<*>) -> Unit) {
        viewModelScope.launch {
            val r = store.setFavorite(p.id, false)
            if (r is ApiResult.Success) state.value = state.value.let { it.copy(items = it.items - p, total = (it.total - 1).coerceAtLeast(0)) }
            done(r)
        }
    }
}

/** Favourites: the products the user saved with the heart; tap to open, the heart removes. */
@AndroidEntryPoint
class FavoritesFragment : MainPageFragment() {
    private val vm: FavoritesViewModel by viewModels()
    override val selectedUserItem get() = UserDrawerItem.FAVORITES

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(R.string.mp_favorites)).view)
        val list = ctx.vertical { padDp(12) }
        val footer = ctx.vertical { gravity = Gravity.CENTER_HORIZONTAL; padDp(0, 12) }
        val offline = ctx.offlineStrip(vm::reload)
        val scroll = ctx.vScroll(ctx.vertical {
            addView(offline, lp())
            addView(list, lp())
            addView(footer, lp())
        }).apply { setBackgroundColor(UiColors.PageGrey) }
        scroll.viewTreeObserver.addOnScrollChangedListener { if (view != null && !scroll.canScrollVertically(1)) vm.loadMore() }
        frame.hideNavWhileScrolling(scroll)
        frame.setBody(scroll)
        collect(vm.state) { s ->
            offline.showOffline(s.status.savedAt)
            list.removeAllViews()
            if (s.loading && s.items.isEmpty()) list.addView(ctx.shimmer(ShimmerKind.PRODUCT, 6))
            else s.items.forEachIndexed { i, p -> list.addView(row(p), lp().apply { if (i > 0) topMargin = ctx.dp(8) }) }
            footer.removeAllViews()
            val f = s.status.failure
            when {
                s.loading && s.items.isNotEmpty() -> footer.addView(ctx.shimmerFooter(), lp(MATCH, WRAP))
                s.loading -> {}
                f != null && s.items.isEmpty() -> footer.addView(ctx.loadFailedBox(getString(f.messageRes()), vm::reload), lp(MATCH, WRAP))
                s.page > 0 && s.items.isEmpty() -> footer.addView(ctx.vertical {
                    gravity = Gravity.CENTER_HORIZONTAL
                    padDp(0, 50)
                    addView(ctx.icon(R.drawable.ic_tb_heart, UiColors.Disabled, 48))
                    addView(ctx.text(getString(R.string.fav_empty), 14, UiColors.Grey) { gravity = Gravity.CENTER }, lp(WRAP, WRAP).apply { topMargin = ctx.dp(10) })
                })
            }
        }
    }

    private fun row(p: StoreProductDto): View {
        val ctx = requireContext()
        return ctx.horizontal {
            background = ctx.pressable(UiColors.White, 14)
            padDp(10, 10, 4, 10)
            onClick { nav.openStoreProduct(p.id) }
            addView(ctx.storeImage(p.kind, p.imageUrl, 28), lp(ctx.dp(72), ctx.dp(72)))
            addView(ctx.vertical {
                addView(ctx.text(p.name, 14, UiColors.Title, maxLines = 2))
                addView(ctx.text(p.shopName, 12, UiColors.Grey, maxLines = 1))
                addView(ctx.text(if (p.stock > 0) money(p.price) else getString(R.string.sp_out_of_stock), 15, UiColors.Price, bold = true, maxLines = 1),
                    lp().apply { topMargin = ctx.dp(4) })
            }, lp(0, WRAP, 1f).apply { leftMargin = ctx.dp(10) })
            addView(ctx.iconButton(R.drawable.ic_tb_heart_filled, UiColors.Price, getString(R.string.sp_unfavorited)) {
                vm.remove(p) { r -> if (r is ApiResult.Success) ctx.toast(R.string.sp_unfavorited) else ctx.toastFailure(r) }
            })
        }
    }
}
