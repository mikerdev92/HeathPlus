package com.healthplus.app.data.bundle

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Synced
import com.healthplus.app.data.remote.shop.BundleBody
import com.healthplus.app.data.remote.shop.BundleDto
import com.healthplus.app.data.remote.shop.BundleItemBody
import com.healthplus.app.data.remote.shop.InUseBody
import com.healthplus.app.data.remote.shop.ShopFeatureApi
import com.healthplus.app.data.remote.shop.map
import com.healthplus.app.data.remote.write
import com.healthplus.app.data.shop.IsoTime
import com.healthplus.app.data.shop.PromoCandidates
import com.healthplus.app.data.shop.toProduct
import com.healthplus.app.domain.BundleItem
import com.healthplus.app.domain.Listing
import com.healthplus.app.domain.ProductBundle
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.builtins.ListSerializer
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bundle projects from shops-service (numbers BD-xxxxx are given by the server). Saved for offline viewing; changes
 * need the network. Items carry the product's current price, cost and stock.
 */
@Singleton
class BundleRepository @Inject constructor(
    private val api: ShopFeatureApi,
    cached: CachedCall,
    private val candidates: PromoCandidates,
) {
    val sync = Synced(emptyList<ProductBundle>()) {
        cached.get("bundles", ListSerializer(BundleDto.serializer())) { api.bundles() }.map { l -> l.map { it.toDomain() } }
    }

    /** Bumped when the bundles or the products on sale reload: lists reload. */
    val changes: StateFlow<Int> = combine(sync.version, candidates.sync.version) { a, b -> a * 31 + b }
        .stateIn(CoroutineScope(SupervisorJob() + Dispatchers.Default), SharingStarted.Eagerly, 0)

    /** Bundles whose number or name contains [query], the latest update first. */
    fun bundles(query: String): List<ProductBundle> {
        sync.loadIfNeeded()
        val q = query.trim()
        return sync.current.filter { q.isEmpty() || it.number.contains(q, ignoreCase = true) || it.name.contains(q, ignoreCase = true) }
            .sortedWith(compareByDescending<ProductBundle> { it.updatedAt }.thenByDescending { it.id })
    }

    fun bundle(id: Long): ProductBundle? = sync.current.firstOrNull { it.id == id }

    /** The used-status switch; counts as an update. */
    suspend fun setInUse(id: Long, inUse: Boolean): ApiResult<*> = sync.write { api.bundleInUse(id, InUseBody(inUse)) }

    /** Saves the edit page: name and products. */
    suspend fun save(id: Long, name: String, items: List<BundleItem>): ApiResult<*> = sync.write { api.updateBundle(id, body(name, items)) }

    /** A new bundle (in use), numbered by the server. */
    suspend fun create(name: String, items: List<BundleItem>): ApiResult<*> = sync.write { api.createBundle(body(name, items)) }

    suspend fun delete(id: Long): ApiResult<*> = sync.write { api.deleteBundle(id) }

    /** Products on sale that can be put in a bundle, matching [query] (name, number or inventory ID). */
    fun candidates(query: String): List<Listing> = candidates.search(query)

    /** A new bundle line for [productId] (1 piece, 10% off, shown), or null when it is not on sale. */
    fun newItem(productId: Long, count: Int = 1, reduction: Int = 10, display: Boolean = true): BundleItem? =
        candidates.dto(productId)?.let { d ->
            BundleItem(d.toProduct(), d.inventoryId, d.stock ?: 0, d.price ?: 0.0, d.costPrice ?: 0.0, count, reduction, display)
        }

    private fun body(name: String, items: List<BundleItem>) =
        BundleBody(name.trim(), items.map { BundleItemBody(it.product.id, it.count, it.reduction, it.display) })

    companion object {
        fun priceOf(l: Listing): Double = l.price!!.filter { it.isDigit() || it == '.' }.toDouble()
    }
}

private fun BundleDto.toDomain() = ProductBundle(
    id = id, number = number, name = name, updatedAt = IsoTime.localDay(updatedAt), inUse = inUse,
    items = items.map { BundleItem(it.product.toProduct(), it.inventoryId, it.stock, it.price, it.cost, it.count, it.reduction, it.display) },
)
