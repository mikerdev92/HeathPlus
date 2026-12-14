package com.healthplus.app.data.preferential

import com.healthplus.app.data.shop.ShopRepository
import com.healthplus.app.domain.Listing
import com.healthplus.app.domain.ListingStatus
import com.healthplus.app.domain.PreferentialFilter
import com.healthplus.app.domain.PreferentialProblem
import com.healthplus.app.domain.PreferentialProduct
import com.healthplus.app.domain.PreferentialSort
import com.healthplus.app.domain.PreferentialStatus
import com.healthplus.app.domain.PreferentialType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Preferential products: in-memory example data (works offline) until the API exists. Rule: a product can be in
 * the service for at most [MAX_DAYS] days; after its period ends it must wait [MAX_DAYS] days before it can be
 * added again.
 */
@Singleton
class PreferentialRepository @Inject constructor() {
    private val entries: MutableList<PreferentialProduct> = build().toMutableList()
    private val _changes = MutableStateFlow(0)
    /** Bumped when entries are added or changed: lists reload. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    /** Entries in [status] matching [query] (product name or number) and [filter], in [sort] order. */
    fun list(status: PreferentialStatus, query: String, sort: PreferentialSort, filter: PreferentialFilter): List<PreferentialProduct> {
        val q = query.trim()
        return entries.filter { e ->
            e.status == status &&
                (q.isEmpty() || e.product.name.contains(q, ignoreCase = true) || e.product.number.contains(q, ignoreCase = true)) &&
                (filter.type == null || e.type == filter.type) &&
                (filter.kind == null || e.product.kind == filter.kind)
        }.let { list ->
            when (sort) {
                PreferentialSort.LATEST -> list.sortedByDescending { it.addedAt }
                PreferentialSort.START -> list.sortedBy { it.start }
                // Rates first (largest off), then points (most points).
                PreferentialSort.REDUCTION -> list.sortedWith(compareBy<PreferentialProduct> { it.type }.thenByDescending { it.value })
            }
        }
    }

    /** Entries per tab for the same search and filter (tab counts). */
    fun counts(query: String, filter: PreferentialFilter): Map<PreferentialStatus, Int> =
        TABS.associateWith { list(it, query, PreferentialSort.LATEST, filter).size }

    /** Products on sale with a price that are not in the service now (they may still be waiting out the 15 days). */
    fun candidates(query: String): List<Listing> {
        val q = query.trim()
        val busy = entries.filter { it.status != PreferentialStatus.ENDED && it.status != PreferentialStatus.REJECTED }.map { it.product.id }.toSet()
        return LISTINGS.filter {
            it.product.id !in busy &&
                (q.isEmpty() || it.product.name.contains(q, ignoreCase = true) || it.product.number.contains(q, ignoreCase = true))
        }
    }

    fun candidate(productId: Long): Listing? = LISTINGS.firstOrNull { it.product.id == productId }

    /**
     * The first rule [start]..[end] breaks for [productIds] (null = fine). [except] are entries being changed
     * (Set together), not counted against themselves.
     */
    fun problem(productIds: Collection<Long>, start: String, end: String, except: Set<Long> = emptySet()): PreferentialProblem? {
        if (start < today()) return PreferentialProblem.PAST_START
        if (end < start) return PreferentialProblem.END_BEFORE_START
        if (days(start, end) > MAX_DAYS) return PreferentialProblem.TOO_LONG
        val blocked = productIds.any { pid -> waitUntil(pid, except)?.let { start < it } == true }
        return if (blocked) PreferentialProblem.COOLDOWN else null
    }

    /** The first day [productId] may start again (its last period's end + [MAX_DAYS] days), or null when free. */
    fun waitUntil(productId: Long, except: Set<Long> = emptySet()): String? =
        entries.filter { it.product.id == productId && it.id !in except && it.status == PreferentialStatus.ENDED }
            .maxOfOrNull { it.end }?.let { shift(it, MAX_DAYS + 1) }?.takeIf { it > today() }

    /** Preferential add: new entries waiting for review. */
    fun add(productIds: Collection<Long>, type: PreferentialType, value: Int, start: String, end: String) {
        var id = (entries.maxOfOrNull { it.id } ?: 0L)
        productIds.mapNotNull(::candidate).forEach { l ->
            entries += PreferentialProduct(++id, l.product, priceOf(l), PreferentialStatus.WAITING_REQUEST, type, value, start, end, now())
        }
        _changes.value++
    }

    /** Set together: the same reduction and period for entries [ids]; they go back to review. */
    fun setTogether(ids: Collection<Long>, type: PreferentialType, value: Int, start: String, end: String) {
        val stamp = now()
        entries.replaceAll { e ->
            if (e.id in ids) e.copy(type = type, value = value, start = start, end = end, status = PreferentialStatus.WAITING_REQUEST,
                addedAt = stamp, rejectReason = null) else e
        }
        _changes.value++
    }

    fun entry(id: Long): PreferentialProduct? = entries.firstOrNull { it.id == id }

    companion object {
        const val MAX_DAYS = 15
        val TABS = listOf(PreferentialStatus.ACTIVE, PreferentialStatus.WAITING_DISPLAY, PreferentialStatus.WAITING_REQUEST, PreferentialStatus.REJECTED)
        private val DAY = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        private val LISTINGS: List<Listing> = ShopRepository.LISTINGS.filter { it.status == ListingStatus.SELLING && it.price != null }

        fun priceOf(l: Listing): Double = l.price!!.filter { it.isDigit() || it == '.' }.toDouble()
        fun today(): String = DAY.format(Date())
        /** [day] moved by [n] days. */
        fun shift(day: String, n: Int): String = DAY.format(Calendar.getInstance().apply { time = DAY.parse(day)!!; add(Calendar.DAY_OF_MONTH, n) }.time)
        /** Days from [start] to [end], both included. */
        fun days(start: String, end: String): Int =
            (((DAY.parse(end)!!.time - DAY.parse(start)!!.time) / 86_400_000L) + 1).toInt()
        private fun now(): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())

        private val REASONS = listOf(
            "The price after reduction is below the cost price.", "The product photo does not match the product.",
            "Points value is higher than allowed for this product type.", "The product is already in another promotion.",
        )

        /** Example entries over the first 64 products: each tab has some; a few ended ones wait out the 15 days. */
        private fun build(): List<PreferentialProduct> {
            val today = today()
            return LISTINGS.take(64).mapIndexed { i, l ->
                val status = when (i % 9) {
                    0, 1, 2 -> PreferentialStatus.ACTIVE
                    3, 4 -> PreferentialStatus.WAITING_DISPLAY
                    5, 6 -> PreferentialStatus.WAITING_REQUEST
                    7 -> PreferentialStatus.REJECTED
                    else -> PreferentialStatus.ENDED
                }
                val length = 3 + i % 13
                val start = when (status) {
                    PreferentialStatus.ACTIVE -> shift(today, -(i % length))
                    PreferentialStatus.ENDED -> shift(today, -(length + 2 + i % 10))
                    else -> shift(today, 2 + i % 12)
                }
                val type = if (i % 3 == 0) PreferentialType.POINTS else PreferentialType.RATE
                PreferentialProduct(
                    id = i + 1L, product = l.product, price = priceOf(l), status = status, type = type,
                    value = if (type == PreferentialType.RATE) 5 + (i * 7) % 26 else 50 + (i * 37) % 450,
                    start = start, end = shift(start, length - 1),
                    addedAt = "${shift(today, -(i % 20) - 1)} ${"%02d".format(8 + i % 12)}:${"%02d".format((i * 13) % 60)}",
                    rejectReason = if (status == PreferentialStatus.REJECTED) REASONS[i % REASONS.size] else null,
                )
            }
        }
    }
}
