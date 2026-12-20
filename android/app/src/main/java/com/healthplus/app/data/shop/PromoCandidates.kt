package com.healthplus.app.data.shop

import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Synced
import com.healthplus.app.data.remote.shop.PAGE_SIZE
import com.healthplus.app.data.remote.shop.ProductDto
import com.healthplus.app.data.remote.shop.ShopFeatureApi
import com.healthplus.app.data.remote.shop.allPages
import com.healthplus.app.domain.Listing
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The shop's products on sale with a price, from shops-service: what bundles, preferential and price reductions can
 * use. Loaded once per screen visit (all pages, saved for offline use) and searched on the phone.
 */
@Singleton
class PromoCandidates @Inject constructor(private val api: ShopFeatureApi, cached: CachedCall) {
    val sync = Synced(emptyList<ProductDto>()) {
        cached.allPages("promo.candidates", ProductDto.serializer(), maxPages = 20) { api.candidates(null, it, PAGE_SIZE) }
    }

    fun all(): List<ProductDto> = sync.also { it.loadIfNeeded() }.current

    /** Listings whose name, number or inventory ID contains [query]. */
    fun search(query: String): List<Listing> {
        val q = query.trim()
        return all().filter {
            q.isEmpty() || it.name.contains(q, ignoreCase = true) || it.number.contains(q, ignoreCase = true) || it.inventoryId.contains(q, ignoreCase = true)
        }.map { it.toPlainListing() }
    }

    fun dto(productId: Long): ProductDto? = all().firstOrNull { it.id == productId }

    fun listing(productId: Long): Listing? = dto(productId)?.toPlainListing()
}
