package com.healthplus.app.ui.main

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.animation.ValueAnimator
import android.os.SystemClock
import android.view.animation.DecelerateInterpolator
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.recyclerview.widget.RecyclerView
import com.healthplus.app.R
import com.healthplus.app.domain.Notice
import com.healthplus.app.ui.kit.EDGE_SHADOW_DP
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.edgeShadow
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.gradient
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.screenWidth
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.kit.tone

/**
 * Page frame shared by every signed-in page: [header], [body], then at the bottom the red notice panel (with X),
 * the "Don't show for a day" strip (Notice page only) and the white navigation bar. The navigation bar hides while
 * the page scrolls and comes back when scrolling stops. With [withDrawer] the frame is also the left sidebar's host.
 */
class PageFrame(context: Context, val withDrawer: Boolean) : DrawerLayout(context) {
    val header: FrameLayout = context.frame()
    val body: FrameLayout = context.frame()
    private val panel: FrameLayout = context.frame()
    private val strip: FrameLayout = context.frame()
    /** Opacity fade over the page, matching the navigation bar's top edge. */
    private val headerShadow: View = context.edgeShadow(down = true)
    private val navShadow: View = context.edgeShadow(down = false)
    private val bottomNav: LinearLayout = context.horizontal { setBackgroundColor(UiColors.White) }
    private val bottomArea: LinearLayout
    /** The sidebar (only with [withDrawer]); two thirds of the screen width, square corners. */
    val drawer: LinearLayout = context.vertical { setBackgroundColor(UiColors.White); isClickable = true }

    init {
        setBackgroundColor(UiColors.White)
        bottomArea = context.vertical {
            addView(bottomNav, lp(MATCH, dp(64)))
        }
        val bodySlot = context.frame {
            addView(body, FrameLayout.LayoutParams(MATCH, MATCH))
            addView(headerShadow, FrameLayout.LayoutParams(MATCH, dp(EDGE_SHADOW_DP), Gravity.TOP))
            addView(navShadow, FrameLayout.LayoutParams(MATCH, dp(EDGE_SHADOW_DP), Gravity.BOTTOM))
        }
        val content = context.vertical {
            setBackgroundColor(UiColors.White)
            addView(header, lp(MATCH, WRAP))
            addView(bodySlot, lp(MATCH, 0, 1f))
            addView(panel, lp(MATCH, WRAP))
            addView(strip, lp(MATCH, WRAP))
            addView(bottomArea, lp(MATCH, WRAP))
        }
        addView(content, LayoutParams(MATCH, MATCH))
        if (withDrawer) {
            // The sidebar scrolls when its items do not fit (small screens, larger fonts).
            addView(ScrollView(context).apply {
                setBackgroundColor(UiColors.White)
                isFillViewport = true
                isClickable = true
                addView(drawer, android.widget.FrameLayout.LayoutParams(MATCH, WRAP))
            }, LayoutParams(context.screenWidth() * 2 / 3, MATCH, Gravity.START))
        } else {
            setDrawerLockMode(LOCK_MODE_LOCKED_CLOSED)
        }
    }

    fun setHeader(view: View) {
        header.removeAllViews()
        header.addView(view, FrameLayout.LayoutParams(MATCH, WRAP))
    }

    fun setBody(view: View) {
        body.removeAllViews()
        body.addView(view, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    /** Hides the notice panel, strip and navigation bar (pages with their own footer). */
    fun hideBottomArea() {
        panel.visibility = View.GONE
        strip.visibility = View.GONE
        bottomArea.visibility = View.GONE
        hideBottom = true
        updateShadow()
    }
    private var hideBottom = false

    fun isDrawerOpen() = withDrawer && isDrawerOpen(GravityCompat.START)
    fun openDrawer() = openDrawer(GravityCompat.START)
    fun closeDrawer(animate: Boolean = true) = closeDrawer(GravityCompat.START, animate)

    /** The shop's bottom tabs (those the user's role opens); [selected] is highlighted. */
    fun setTabs(selected: MainTab?, onTab: (MainTab) -> Unit) {
        val tabs = MainTab.entries.filter(com.healthplus.app.data.store.RoleAccess::allowed)
        setTabItems(tabs.map { Triple(it.icon, it.label, it == selected) }) { onTab(tabs[it]) }
    }

    /** Bottom tabs from (icon, label, selected) triples; [onTab] gets the tapped index. */
    fun setTabItems(tabs: List<Triple<Int, Int, Boolean>>, badges: Map<Int, Int> = emptyMap(), onTab: (Int) -> Unit) {
        bottomNav.removeAllViews()
        tabs.forEachIndexed { i, (icon, label, selected) ->
            val color = if (selected) UiColors.Blue else UiColors.Grey
            bottomNav.addView(context.vertical {
                gravity = Gravity.CENTER
                background = selectable(context)
                onClick { onTab(i) }
                // The selected tab's icon sits on a soft blue pill.
                addView(context.frame {
                    addView(context.frame {
                        if (selected) background = context.roundedDp(UiColors.SoftBlue, 14)
                        addView(context.icon(icon, color, 22), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
                    }, FrameLayout.LayoutParams(dp(52), dp(28), Gravity.CENTER))
                    val count = badges[i] ?: 0
                    if (count > 0) addView(context.text(if (count > 99) "99+" else count.toString(), 9, UiColors.OnColor, bold = true, maxLines = 1) {
                        gravity = Gravity.CENTER
                        minWidth = dp(17)
                        padDp(4, 0)
                        background = context.roundedDp(UiColors.Price, 9, UiColors.White, 1.5f)
                    }, FrameLayout.LayoutParams(WRAP, dp(17), Gravity.TOP or Gravity.END))
                }, lp(dp(60), dp(30)))
                addView(context.text(context.getString(label), 11, color, bold = selected, maxLines = 1), lp(WRAP, WRAP).apply { topMargin = dp(2) })
            }, lp(0, MATCH, 1f))
        }
    }

    /** Red area: the top important / unread notice, a button to the full list and X. Null hides it. */
    fun setPanel(notice: Notice?, onOpen: (Long) -> Unit, onAll: () -> Unit, onDismiss: () -> Unit) {
        panel.removeAllViews()
        if (notice != null) {
            panel.addView(context.horizontal {
                background = context.gradient(intArrayOf(tone(0xFFF87171.toInt()), UiColors.PanelRed), orientation = GradientDrawable.Orientation.LEFT_RIGHT)
                padDp(16, 0, 0, 0)
                addView(context.icon(R.drawable.ic_tb_bell, UiColors.OnColor, 18))
                addView(context.text(notice.title, 14, UiColors.OnColor, bold = true, maxLines = 1) {
                    padDp(8, 12, 8, 12)
                    onClick { onOpen(notice.id) }
                }, lp(0, WRAP, 1f))
                addView(context.horizontal {
                    onClick(onAll)
                    addView(context.text(context.getString(R.string.all_notices), 13, UiColors.OnColor))
                    addView(context.icon(R.drawable.ic_tb_chevron_right, UiColors.OnColor, 18))
                })
                addView(context.iconButton(R.drawable.ic_tb_x, UiColors.OnColor, context.getString(R.string.close), onClick = onDismiss))
            }, FrameLayout.LayoutParams(MATCH, WRAP))
        }
        updateShadow()
    }

    /** White strip: the newest other notice and a "Don't show for a day" checkbox. Null hides it. */
    fun setStrip(notice: Notice?, onOpen: (Long) -> Unit, onHideForToday: () -> Unit) {
        strip.removeAllViews()
        if (notice != null) {
            strip.addView(context.vertical {
                setBackgroundColor(UiColors.White)
                addView(context.divider())
                addView(context.horizontal {
                    addView(context.text(notice.title, 14, UiColors.Title, maxLines = 1) {
                        padDp(16, 12, 0, 12)
                        onClick { onOpen(notice.id) }
                    }, lp(0, WRAP, 1f))
                    addView(context.horizontal {
                        padDp(8, 0, 12, 0)
                        val box = AppCompatCheckBox(context).apply { isChecked = false; isClickable = false }
                        addView(box)
                        addView(context.text(context.getString(R.string.dont_show_for_a_day), 13))
                        onClick { box.isChecked = true; onHideForToday() }
                    })
                })
            }, FrameLayout.LayoutParams(MATCH, WRAP))
        }
        updateShadow()
    }

    // Opacity fade on the page just above the nav; hidden when a notice row sits there, or the bar is off.
    private fun updateShadow() {
        val show = !hideBottom && navShown && panel.childCount == 0 && strip.childCount == 0
        navShadow.visibility = if (show) View.VISIBLE else View.GONE
    }

    private var ignoreScrollUntil = 0L
    private val showNav = Runnable { setNavVisible(true) }
    private var navShown = true
    private var navAnimator: ValueAnimator? = null

    /**
     * Slides the navigation bar (with the notice rows above it) down out of the page, or back up. The bar's bottom
     * margin goes from 0 to minus its height, so the page grows into the space as the bar leaves.
     */
    private fun setNavVisible(visible: Boolean) {
        if (hideBottom || navShown == visible) return
        navShown = visible
        updateShadow()
        val params = bottomArea.layoutParams as LinearLayout.LayoutParams
        val height = bottomArea.height.takeIf { it > 0 } ?: return
        navAnimator?.cancel()
        // Showing shrinks the page, which can move its scroll position; ignore the scroll events that causes.
        if (visible) ignoreScrollUntil = SystemClock.uptimeMillis() + NAV_ANIM_MS + 100
        navAnimator = ValueAnimator.ofInt(params.bottomMargin, if (visible) 0 else -height).apply {
            duration = NAV_ANIM_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                params.bottomMargin = it.animatedValue as Int
                bottomArea.requestLayout()
            }
            start()
        }
    }

    private fun onScrolled() {
        if (SystemClock.uptimeMillis() < ignoreScrollUntil) return
        setNavVisible(false)
        removeCallbacks(showNav)
        // Back once scrolling has stopped for a moment.
        postDelayed(showNav, 350)
    }

    /** Finger on the screen, or when it last left it (uptime ms): scrolling then is the user's doing. */
    private var touching = false
    private var lastTouchUp = 0L

    /**
     * On every page: anything the user scrolls (by dragging, or the fling after it) hides the navigation bar; it
     * comes back shortly after the scrolling stops. Scrolls the app makes by itself (e.g. back to the top) are
     * ignored.
     */
    private val anyScroll = android.view.ViewTreeObserver.OnScrollChangedListener {
        if (touching || SystemClock.uptimeMillis() - lastTouchUp < FLING_MS) onScrolled()
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> touching = true
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                touching = false
                lastTouchUp = SystemClock.uptimeMillis()
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnScrollChangedListener(anyScroll)
    }

    /** The navigation bar hides while [view] scrolls and returns shortly after it stops. */
    fun hideNavWhileScrolling(view: ScrollView) {
        var lastY = view.scrollY
        var atEnd = false
        view.viewTreeObserver.addOnScrollChangedListener {
            if (view.scrollY != lastY) {
                lastY = view.scrollY
                atEnd = !view.canScrollVertically(1)
                onScrolled()
            }
        }
        keepEndInView(view) { atEnd }
    }

    fun hideNavWhileScrolling(list: RecyclerView) {
        var atEnd = false
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (dy != 0) {
                    atEnd = !list.canScrollVertically(1)
                    this@PageFrame.onScrolled()
                }
            }
        })
        keepEndInView(list) { atEnd }
    }

    /**
     * When the navigation bar comes back the page gets shorter. If it was scrolled to the end (where the page
     * numbers are), it follows, so the end stays in view above the bar.
     */
    private fun keepEndInView(view: View, atEnd: () -> Boolean) {
        view.addOnLayoutChangeListener { v, _, top, _, bottom, _, oldTop, _, oldBottom ->
            val shrunk = (oldBottom - oldTop) - (bottom - top)
            if (shrunk > 0 && oldBottom != oldTop && atEnd()) v.post { v.scrollBy(0, shrunk) }
        }
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnScrollChangedListener(anyScroll)
        removeCallbacks(showNav)
        navAnimator?.cancel()
        super.onDetachedFromWindow()
    }
}

private const val NAV_ANIM_MS = 220L
/** How long after the finger leaves the screen a scroll still counts as the user's (a fling). */
private const val FLING_MS = 2_000L
