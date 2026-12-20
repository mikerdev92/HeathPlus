package com.healthplus.app.data.preferential

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Synced
import com.healthplus.app.data.remote.shop.PreferentialBody
import com.healthplus.app.data.remote.shop.PreferentialDto
import com.healthplus.app.data.remote.shop.PreferentialPageDto
import com.healthplus.app.data.remote.shop.ShopFeatureApi
import com.healthplus.app.data.remote.shop.enumOr
import com.healthplus.app.data.remote.shop.map
import com.healthplus.app.data.remote.write
import com.healthplus.app.data.shop.IsoTime
import com.healthplus.app.data.shop.PromoCandidates
import com.healthplus.app.data.shop.toProduct
import com.healthplus.app.domain.Listing
import com.healthplus.app.domain.PreferentialFilter
import com.healthplus.app.domain.PreferentialProblem
import com.healthplus.app.domain.PreferentialProduct
import com.healthplus.app.domain.PreferentialSort
import com.healthplus.app.domain.PreferentialStatus
import com.healthplus.app.domain.PreferentialType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Preferential products from shops-service. Entries wait for the platform's review; their status follows the dates
 * (waiting display → active → ended). A product can have one entry at a time, for at most 15 days, and must wait 15
 * days after one ends. The same rules are checked here (for the form) and on the server.
 */
@Singleton
class PreferentialRepository @Inject constructor(
    private val api: ShopFeatureApi,
    cached: CachedCall,
    private val products: PromoCandidates,
) {
    private class Snapshot(val entries: List<PreferentialProduct>, val waitUntil: Map<Long, String>)

    private val sync = Synced(Snapshot(emptyList(), emptyMap())) {
        cached.get("preferentials", PreferentialPageDto.serializer()) { api.preferentials() }.map { p ->
            Snapshot(p.items.map { it.toDomain() }, p.waitUntil.mapNotNull { (k, v) -> k.toLongOrNull()?.let { it to v } }.toMap())
        }
    }

    val status = sync.status

    /** Bumped when entries or the products on sale reload: lists reload. */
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

    private val entries: List<PreferentialProduct> get() = sync.also { it.loadIfNeeded() }.current.entries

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
        val busy = entries.filter { it.status != PreferentialStatus.ENDED && it.status != PreferentialStatus.REJECTED }.map { it.product.id }.toSet()
        return products.search(query).filter { it.product.id !in busy }
    }

    fun candidate(productId: Long): Listing? = products.listing(productId)

    /**
     * The first rule [start]..[end] breaks for [productIds] (null = fine). [except] are entries being changed
     * (Set together): their own waiting time is left to the server.
     */
    fun problem(productIds: Collection<Long>, start: String, end: String, except: Set<Long> = emptySet()): PreferentialProblem? {
        if (start < today()) return PreferentialProblem.PAST_START
        if (end < start) return PreferentialProblem.END_BEFORE_START
        if (days(start, end) > MAX_DAYS) return PreferentialProblem.TOO_LONG
        val blocked = productIds.any { pid -> waitUntil(pid, except)?.let { start < it } == true }
        return if (blocked) PreferentialProblem.COOLDOWN else null
    }

    /** The first day [productId] may start again (its last period's end + 16 days), or null when free. */
    fun waitUntil(productId: Long, except: Set<Long> = emptySet()): String? {
        if (except.isNotEmpty()) return null
        return sync.current.waitUntil[productId]?.takeIf { it > today() }
    }

    /** Preferential add: new entries waiting for review. */
    suspend fun add(productIds: Collection<Long>, type: PreferentialType, value: Int, start: String, end: String): ApiResult<*> =
        sync.write { api.addPreferentials(PreferentialBody(productIds.toList(), type.name, value, start, end)) }

    /** Set together: the same reduction and period for entries [ids]; they go back to review. */
    suspend fun setTogether(ids: Collection<Long>, type: PreferentialType, value: Int, start: String, end: String): ApiResult<*> =
        sync.write { api.setPreferentials(PreferentialBody(ids.toList(), type.name, value, start, end)) }

    fun entry(id: Long): PreferentialProduct? = entries.firstOrNull { it.id == id }

    companion object {
        const val MAX_DAYS = 15
        val TABS = listOf(PreferentialStatus.ACTIVE, PreferentialStatus.WAITING_DISPLAY, PreferentialStatus.WAITING_REQUEST, PreferentialStatus.REJECTED)
        private val DAY = SimpleDateFormat("yyyy-MM-dd", Locale.US)

        fun priceOf(l: Listing): Double = l.price!!.filter { it.isDigit() || it == '.' }.toDouble()
        fun today(): String = DAY.format(Date())
        /** [day] moved by [n] days. */
        fun shift(day: String, n: Int): String = DAY.format(Calendar.getInstance().apply { time = DAY.parse(day)!!; add(Calendar.DAY_OF_MONTH, n) }.time)
        /** Days from [start] to [end], both included. */
        fun days(start: String, end: String): Int =
            (((DAY.parse(end)!!.time - DAY.parse(start)!!.time) / 86_400_000L) + 1).toInt()
    }
}

private fun PreferentialDto.toDomain() = PreferentialProduct(
    id = id, product = product.toProduct(), price = price, status = enumOr(status, PreferentialStatus.WAITING_REQUEST),
    type = enumOr(type, PreferentialType.RATE), value = value, start = start, end = end, addedAt = IsoTime.localMinute(addedAt),
    rejectReason = rejectReason,
)
