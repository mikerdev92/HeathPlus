package com.healthplus.app.data.bundle

import com.healthplus.app.data.shop.ShopRepository
import com.healthplus.app.domain.BundleItem
import com.healthplus.app.domain.Listing
import com.healthplus.app.domain.ListingStatus
import com.healthplus.app.domain.ProductBundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Bundle projects: in-memory example data (works offline) until the bundle API exists. */
@Singleton
class BundleRepository @Inject constructor() {
    private val bundles: MutableList<ProductBundle> = build().toMutableList()
    private val _changes = MutableStateFlow(0)
    /** Bumped when a bundle changes or is deleted: lists reload. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    /** Bundles whose number or name contains [query], the latest update first. */
    fun bundles(query: String): List<ProductBundle> {
        val q = query.trim()
        return bundles.filter { q.isEmpty() || it.number.contains(q, ignoreCase = true) || it.name.contains(q, ignoreCase = true) }
            .sortedWith(compareByDescending<ProductBundle> { it.updatedAt }.thenByDescending { it.id })
    }

    fun bundle(id: Long): ProductBundle? = bundles.firstOrNull { it.id == id }

    /** The used-status switch; counts as an update. */
    fun setInUse(id: Long, inUse: Boolean) = update(id) { it.copy(inUse = inUse) }

    /** Saves the edit page: name and products. */
    fun save(id: Long, name: String, items: List<BundleItem>) = update(id) { it.copy(name = name.trim(), items = items) }

    /** A new bundle (in use), numbered after the last one. */
    fun create(name: String, items: List<BundleItem>) {
        val id = (bundles.maxOfOrNull { it.id } ?: 0L) + 1
        val last = bundles.mapNotNull { it.number.removePrefix("BD-").toIntOrNull() }.maxOrNull() ?: 20480
        bundles += ProductBundle(id, "BD-%05d".format(last + 1), name.trim(), today(), true, items)
        _changes.value++
    }

    private fun update(id: Long, change: (ProductBundle) -> ProductBundle) {
        val i = bundles.indexOfFirst { it.id == id }
        if (i < 0) return
        bundles[i] = change(bundles[i]).copy(updatedAt = today())
        _changes.value++
    }

    fun delete(id: Long) {
        if (bundles.removeAll { it.id == id }) _changes.value++
    }

    /** Products on sale that can be put in a bundle, matching [query] (name, number or inventory ID). */
    fun candidates(query: String): List<Listing> {
        val q = query.trim()
        return LISTINGS.filter {
            q.isEmpty() || it.product.name.contains(q, ignoreCase = true) || it.product.number.contains(q, ignoreCase = true) ||
                it.inventoryId.contains(q, ignoreCase = true)
        }
    }

    /** A new bundle line for [productId] (1 piece, 10% off, shown), or null when it is not on sale. */
    fun newItem(productId: Long, count: Int = 1, reduction: Int = 10, display: Boolean = true): BundleItem? =
        LISTINGS.firstOrNull { it.product.id == productId }?.let { itemOf(it, count, reduction, display) }

    companion object {
        private val DAY = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        private fun today(): String = DAY.format(Date())
        private val LISTINGS: List<Listing> = ShopRepository.LISTINGS.filter { it.status == ListingStatus.SELLING && it.price != null }

        fun priceOf(l: Listing): Double = l.price!!.filter { it.isDigit() || it == '.' }.toDouble()

        /** Example cost: 45–75% of the price. */
        private fun costOf(l: Listing): Double = Math.round(priceOf(l) * (45 + l.product.id % 31)) / 100.0

        private fun itemOf(l: Listing, count: Int, reduction: Int, display: Boolean) =
            BundleItem(l.product, l.inventoryId, l.stock ?: 0, priceOf(l), costOf(l), count, reduction, display)

        private val NAMES = listOf(
            "Cold & flu care kit", "Daily vitamin pack", "Home health check set", "Family mask box", "Skin care duo",
            "Immunity booster set", "Travel first-aid kit", "Senior care bundle", "Baby care starter", "Sports recovery pack",
            "Winter wellness box", "Office protection set",
        )

        /** 26 example bundles of 2–6 products each, updated over the last two months. */
        private fun build(): List<ProductBundle> = (0 until 26).map { i ->
            val size = 2 + (i * 5) % 5
            ProductBundle(
                id = i + 1L,
                number = "BD-%05d".format(20481 + i * 7),
                name = NAMES[i % NAMES.size] + if (i >= NAMES.size) " ${i / NAMES.size + 1}" else "",
                updatedAt = DAY.format(Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, -(i * 2 + i % 3)) }.time),
                inUse = i % 4 != 3,
                items = (0 until size).map { k -> LISTINGS[(i * 11 + k * 7) % LISTINGS.size] }.distinctBy { it.product.id }
                    .mapIndexed { k, l -> itemOf(l, 1 + (i + k) % 3, 5 + ((i + k) * 5) % 26, (i + k) % 5 != 4) },
            )
        }
    }
}
