package com.healthplus.app.data.reduce

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Synced
import com.healthplus.app.data.remote.shop.ReducedPriceBody
import com.healthplus.app.data.remote.shop.ReductionBody
import com.healthplus.app.data.remote.shop.ReductionDto
import com.healthplus.app.data.remote.shop.ShopFeatureApi
import com.healthplus.app.data.remote.shop.map
import com.healthplus.app.data.remote.write
import com.healthplus.app.data.shop.PromoCandidates
import com.healthplus.app.data.shop.toProduct
import com.healthplus.app.domain.Listing
import com.healthplus.app.domain.PriceReduction
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.ReductionDateRange
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.builtins.ListSerializer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Normal reduce: price reductions from shops-service. A reduced price must be below the price, and a product's periods
 * may not overlap (OVERLAP). Saved for offline viewing; changes need the network.
 */
@Singleton
class ReduceRepository @Inject constructor(
    private val api: ShopFeatureApi,
    cached: CachedCall,
    private val products: PromoCandidates,
) {
    private val sync = Synced(emptyList<PriceReduction>()) {
        cached.get("reductions", ListSerializer(ReductionDto.serializer())) { api.reductions() }.map { l -> l.map { it.toDomain() } }
    }

    val status = sync.status

    /** Bumped when reductions or the products on sale reload: lists reload. */
    val changes: StateFlow<Int> = combine(sync.version, products.sync.version) { a, b -> a * 31 + b }
        .stateIn(CoroutineScope(SupervisorJob() + Dispatchers.Default), SharingStarted.Eagerly, 0)

    fun ensure() {
        sync.ensure()
        products.sync.ensure()
    }

    fun refresh() {
        sync.refresh()
        products.sync.refresh()
    }

    private val reductions: List<PriceReduction> get() = sync.also { it.loadIfNeeded() }.current

    /** Products that can be reduced (on sale with a price) whose name or number contains [query]. */
    fun candidates(query: String): List<Listing> = products.search(query)

    fun candidate(productId: Long): Listing? = products.listing(productId)

    /** Whether [productId] already has a reduction whose period overlaps [start]..[end] ("yyyy-MM-dd"). */
    fun overlaps(productId: Long, start: String, end: String): Boolean =
        reductions.any { it.product.id == productId && it.end >= start && it.start <= end }

    /** Edits the reduction price of reduction [id] (from the list). */
    suspend fun editReducedPrice(id: Long, reducedPrice: Double): ApiResult<*> = sync.write { api.editReduction(id, ReducedPriceBody(reducedPrice)) }

    /** Add reduction: [reducedPrice] for the product from [start] to [end]. */
    suspend fun add(productId: Long, reducedPrice: Double, start: String, end: String): ApiResult<*> =
        sync.write { api.addReduction(ReductionBody(productId, reducedPrice, start, end)) }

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

        /** The listing's price in yuan. */
        fun priceOf(l: Listing): Double = l.price!!.filter { it.isDigit() || it == '.' }.toDouble()

        /** Today, "yyyy-MM-dd". */
        fun today(): String = FORMAT.format(Calendar.getInstance().time)
    }
}

private fun ReductionDto.toDomain() = PriceReduction(id, product.toProduct(), price, reducedPrice, start, end, stock)
