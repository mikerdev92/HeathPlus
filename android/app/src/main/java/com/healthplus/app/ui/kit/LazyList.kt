package com.healthplus.app.ui.kit

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * A list that only builds what is on screen. Rows are made from small "build" functions:
 * - At first only [chunk] items are loaded; the next chunk is loaded (with a small spinner row while it comes)
 *   when the user scrolls within [prefetch] rows of the end.
 * - Rows that scroll off screen are taken down (their views released) and their slots reused for new rows.
 * Head rows (e.g. "105 products found") come before the items, tail rows (e.g. page numbers) after the last item,
 * once every item is loaded.
 */
class LazyList(
    context: Context,
    private val chunk: Int = 15,
    private val prefetch: Int = 5,
    /** A divider line between items. */
    private val dividers: Boolean = true,
) {
    private var head: List<() -> View> = emptyList()
    private var items: List<() -> View> = emptyList()
    private var tail: List<() -> View> = emptyList()
    /** Items loaded so far. */
    private var loaded = 0
    private var loading = false
    private val adapter = Adapter()

    val view: RecyclerView = RecyclerView(context).apply {
        layoutManager = LinearLayoutManager(context)
        adapter = this@LazyList.adapter
        clipToPadding = false
        // Rows are rebuilt when bound, so change animations only flicker.
        itemAnimator = null
        addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = loadMoreIfNeeded()
        })
    }

    /**
     * Show new content. With [keepPosition] (the same list, e.g. after an edit) as many items stay loaded as
     * before and the scroll position stays; otherwise the list starts again at the top with one chunk.
     */
    fun submit(head: List<() -> View>, items: List<() -> View>, tail: List<() -> View>, keepPosition: Boolean) {
        this.head = head
        this.items = items
        this.tail = tail
        loading = false
        loaded = minOf(items.size, if (keepPosition) maxOf(loaded, chunk) else chunk)
        adapter.notifyDataSetChanged()
        if (!keepPosition) view.scrollToPosition(0)
        // The first chunk may not fill the screen.
        view.post { loadMoreIfNeeded() }
    }

    /** Rebuild the rows on screen (e.g. after ticking every item). */
    fun refreshVisible() = adapter.notifyItemRangeChanged(0, adapter.itemCount)

    private fun loadMoreIfNeeded() {
        if (loading || loaded >= items.size) return
        val lm = view.layoutManager as LinearLayoutManager
        if (lm.findLastVisibleItemPosition() < adapter.itemCount - 1 - prefetch) return
        loading = true
        // Next frame: lets the spinner row show and keeps the scroll smooth while the chunk is built.
        view.post {
            if (!loading) return@post
            val from = loaded
            loaded = minOf(items.size, loaded + chunk)
            loading = false
            val start = head.size + from
            // The spinner row becomes the first new item; after the rest comes a new spinner, or the tail.
            adapter.notifyItemChanged(start)
            adapter.notifyItemRangeInserted(start + 1, loaded - from - 1 + if (loaded >= items.size) tail.size else 1)
        }
    }

    private inner class Adapter : RecyclerView.Adapter<Holder>() {
        private val allLoaded get() = loaded >= items.size

        override fun getItemCount() = head.size + loaded + if (allLoaded) tail.size else 1

        override fun getItemViewType(position: Int) = if (!allLoaded && position == head.size + loaded) SPINNER else ROW

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val ctx = parent.context
            val root = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            }
            if (viewType == SPINNER) {
                root.gravity = Gravity.CENTER_HORIZONTAL
                root.padDp(0, 12)
                root.addView(ProgressBar(ctx), LinearLayout.LayoutParams(ctx.dp(24), ctx.dp(24)))
            }
            return Holder(root)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            if (getItemViewType(position) == SPINNER) return
            val root = holder.root
            root.removeAllViews()
            val itemIndex = position - head.size
            val build = when {
                position < head.size -> head[position]
                itemIndex < loaded -> items[itemIndex]
                else -> tail[itemIndex - loaded]
            }
            if (dividers && itemIndex in 1 until loaded) root.addView(root.context.divider())
            root.addView(build())
        }

        /** A row that left the screen: release its views. */
        override fun onViewRecycled(holder: Holder) {
            if (holder.itemViewType == ROW) holder.root.removeAllViews()
        }
    }

    private class Holder(val root: LinearLayout) : RecyclerView.ViewHolder(root)

    private companion object {
        const val ROW = 0
        const val SPINNER = 1
    }
}
