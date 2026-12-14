package com.healthplus.app.data.reduce

import com.healthplus.app.data.shop.ShopRepository
import com.healthplus.app.domain.Listing
import com.healthplus.app.domain.ListingStatus
import com.healthplus.app.domain.PriceReduction
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.ReductionDateRange
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Price reductions: in-memory example data (works offline) until the reduction API exists. */
@Singleton
class ReduceRepository @Inject constructor() {
    private val reductions: MutableList<PriceReduction> = build().toMutableList()
    private val _changes = MutableStateFlow(0)
    /** Bumped when a reduction is added: lists reload. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    /** Products that can be reduced (on sale with a price) whose name or number contains [query]. */
    fun candidates(query: String): List<Listing> {
        val q = query.trim()
        return CANDIDATES.filter { q.isEmpty() || it.product.name.contains(q, ignoreCase = true) || it.product.number.contains(q, ignoreCase = true) }
    }

    fun candidate(productId: Long): Listing? = CANDIDATES.firstOrNull { it.product.id == productId }

    /** Whether [productId] already has a reduction whose period overlaps [start]..[end] ("yyyy-MM-dd"). */
    fun overlaps(productId: Long, start: String, end: String): Boolean =
        reductions.any { it.product.id == productId && it.end >= start && it.start <= end }

    /** Edits the reduction price of reduction [id] (from the list). */
    fun editReducedPrice(id: Long, reducedPrice: Double) {
        val i = reductions.indexOfFirst { it.id == id }
        if (i < 0) return
        reductions[i] = reductions[i].copy(reducedPrice = reducedPrice)
        _changes.value++
    }

    /** Add reduction: [reducedPrice] for the product from [start] to [end]. */
    fun add(productId: Long, reducedPrice: Double, start: String, end: String) {
        val l = candidate(productId) ?: return
        reductions += PriceReduction(
            id = (reductions.maxOfOrNull { it.id } ?: 0L) + 1,
            product = l.product, price = priceOf(l), reducedPrice = reducedPrice, start = start, end = end, stock = l.stock,
        )
        _changes.value++
    }

    /**
     * Reductions of [kind] (null = all types) whose product name or number contains [query] and whose period
     * overlaps [range] (null = any), the latest period first.
     */
    fun reductions(kind: ProductKind?, query: String, range: ReductionDateRange?): List<PriceReduction> {
        val q = query.trim()
        val (from, to) = range?.let(::bounds) ?: (null to null)
        return reductions.filter { r ->
            (kind == null || r.product.kind == kind) &&
                (q.isEmpty() || r.product.name.contains(q, ignoreCase = true) || r.product.number.contains(q, ignoreCase = true)) &&
                // Days are "yyyy-MM-dd", so text order is date order.
                (from == null || (r.end >= from && r.start <= to!!))
        }.sortedWith(compareByDescending<PriceReduction> { it.start }.thenBy { it.id })
    }

    /** First and last day of [range]; weeks start on Monday. */
    private fun bounds(range: ReductionDateRange): Pair<String, String> {
        fun day(block: Calendar.() -> Unit): String = FORMAT.format(Calendar.getInstance().apply(block).time)
        fun Calendar.toMonday() { add(Calendar.DAY_OF_MONTH, -((get(Calendar.DAY_OF_WEEK) + 5) % 7)) }
        val today = day {}
        return when (range) {
            ReductionDateRange.TODAY -> today to today
            ReductionDateRange.YESTERDAY -> day { add(Calendar.DAY_OF_MONTH, -1) }.let { it to it }
            ReductionDateRange.LAST_7_DAYS -> day { add(Calendar.DAY_OF_MONTH, -6) } to today
            ReductionDateRange.THIS_WEEK -> day { toMonday() } to today
            ReductionDateRange.LAST_WEEK -> day { toMonday(); add(Calendar.DAY_OF_MONTH, -7) } to day { toMonday(); add(Calendar.DAY_OF_MONTH, -1) }
            ReductionDateRange.LAST_30_DAYS -> day { add(Calendar.DAY_OF_MONTH, -29) } to today
            ReductionDateRange.THIS_MONTH -> day { set(Calendar.DAY_OF_MONTH, 1) } to today
        }
    }

    companion object {
        private val FORMAT = SimpleDateFormat("yyyy-MM-dd", Locale.US)

        /** Listings on sale with a price. */
        private val CANDIDATES: List<Listing> = ShopRepository.LISTINGS.filter { it.status == ListingStatus.SELLING && it.price != null }

        /** The listing's price in yuan. */
        fun priceOf(l: Listing): Double = l.price!!.filter { it.isDigit() || it == '.' }.toDouble()

        /** Today, "yyyy-MM-dd". */
        fun today(): String = FORMAT.format(Calendar.getInstance().time)

        /** One reduction per listing on sale with a price: 5–30% off, periods of 3–14 days over the last ~6 weeks. */
        private fun build(): List<PriceReduction> = CANDIDATES
            .mapIndexed { i, l ->
                val price = priceOf(l)
                val off = 5 + (i * 7) % 26
                val startAgo = (i * 5) % 45 - 3
                val length = 3 + (i * 3) % 12
                PriceReduction(
                    id = i + 1L,
                    product = l.product,
                    price = price,
                    reducedPrice = Math.round(price * (100 - off)) / 100.0,
                    start = FORMAT.format(Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, -startAgo) }.time),
                    end = FORMAT.format(Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, -startAgo + length - 1) }.time),
                    stock = l.stock,
                )
            }
    }
}
