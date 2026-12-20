package com.healthplus.app.data.ad

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Synced
import com.healthplus.app.data.remote.shop.ClassProductDto
import com.healthplus.app.data.remote.shop.ClassServiceDto
import com.healthplus.app.data.remote.shop.ProductIdsBody
import com.healthplus.app.data.remote.shop.ShopFeatureApi
import com.healthplus.app.data.remote.shop.ThemeDto
import com.healthplus.app.data.remote.shop.enumOr
import com.healthplus.app.data.remote.shop.map
import com.healthplus.app.data.remote.shop.zip
import com.healthplus.app.data.remote.write
import com.healthplus.app.data.shop.toPlainListing
import com.healthplus.app.domain.ClassProduct
import com.healthplus.app.domain.ClassProductFilter
import com.healthplus.app.domain.ClassProductStatus
import com.healthplus.app.domain.ClassificationService
import com.healthplus.app.domain.ClassificationTheme
import com.healthplus.app.domain.ProductKind
import kotlinx.serialization.builtins.ListSerializer
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Classification services from shops-service, grouped in themes (For holiday, For farmers, For baby…), with the
 * shop's products put in each (reviewed by the platform). Saved for offline viewing; changes need the network.
 */
@Singleton
class ClassificationServiceRepository @Inject constructor(private val api: ShopFeatureApi, private val cached: CachedCall) {
    val themes = Synced(emptyList<ClassificationTheme>()) {
        cached.get("cls.themes", ListSerializer(ThemeDto.serializer())) { api.themes() }
            .map { l -> l.map { ClassificationTheme(it.id, it.name, it.description, it.icon, it.classifications) } }
    }

    private val lists = ConcurrentHashMap<Long, Synced<List<ClassificationService>>>()
    private val entries = ConcurrentHashMap<Long, Synced<Pair<ClassificationService?, List<ClassProduct>>>>()

    /** The classifications of theme [themeId] (with the shop's product counts). */
    fun services(themeId: Long): Synced<List<ClassificationService>> = lists.getOrPut(themeId) {
        Synced(emptyList()) {
            cached.get("cls.services.$themeId", ListSerializer(ClassServiceDto.serializer())) { api.classServices(themeId) }
                .map { l -> l.map { it.toDomain() } }
        }
    }

    /** Classification [id] and the shop's products in it. */
    fun entries(id: Long): Synced<Pair<ClassificationService?, List<ClassProduct>>> = entries.getOrPut(id) {
        Synced(null as ClassificationService? to emptyList()) {
            val service = cached.get("cls.service.$id", ClassServiceDto.serializer()) { api.classService(id) }
            val products = cached.get("cls.products.$id", ListSerializer(ClassProductDto.serializer())) { api.classProducts(id) }
            service.zip(products).map { (s, p) ->
                s.toDomain() to p.map { ClassProduct(it.listing.toPlainListing(), enumOr(it.status, ClassProductStatus.SUBMITTED)) }
            }
        }
    }

    /** Themes whose name or description contains [query]. */
    fun themes(query: String): List<ClassificationTheme> {
        val q = query.trim()
        return themes.also { it.loadIfNeeded() }.current
            .filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) || it.description.contains(q, ignoreCase = true) }
    }

    fun theme(id: Long): ClassificationTheme? = themes.current.firstOrNull { it.id == id }

    /** The theme's classifications whose name or group contains [query], in catalogue order. */
    fun list(themeId: Long, query: String): List<ClassificationService> {
        val q = query.trim()
        return services(themeId).also { it.loadIfNeeded() }.current
            .filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) || it.group.contains(q, ignoreCase = true) }
    }

    fun service(id: Long): ClassificationService? = entries(id).current.first

    /**
     * Products in classification [id] matching [query] (name or number), review [status] (null = all), product
     * [kind] (null = all) and stock [filter].
     */
    fun products(id: Long, query: String, status: ClassProductStatus?, kind: ProductKind?, filter: ClassProductFilter): List<ClassProduct> {
        val q = query.trim()
        return entries(id).also { it.loadIfNeeded() }.current.second.filter { e ->
            val p = e.listing.product
            (q.isEmpty() || p.name.contains(q, ignoreCase = true) || p.number.contains(q, ignoreCase = true)) &&
                (status == null || e.status == status) && (kind == null || p.kind == kind) &&
                when (filter) {
                    ClassProductFilter.ALL -> true
                    ClassProductFilter.IN_STOCK -> (e.listing.stock ?: 0) > 0
                    ClassProductFilter.OUT_OF_STOCK -> (e.listing.stock ?: 0) <= 0
                    ClassProductFilter.NO_PRICE -> e.listing.price == null
                }
        }
    }

    /** All product ids in classification [id]. */
    fun productIds(id: Long): List<Long> = entries(id).current.second.map { it.listing.product.id }

    /** Puts products [productIds] in classification [id], waiting for review (Submitted). */
    suspend fun add(id: Long, productIds: Collection<Long>): ApiResult<*> =
        entries(id).write(*lists.values.toTypedArray()) { api.addClassProducts(id, ProductIdsBody(productIds.toList())) }

    /** Takes products [productIds] out of classification [id]. */
    suspend fun remove(id: Long, productIds: Collection<Long>): ApiResult<*> =
        entries(id).write(*lists.values.toTypedArray()) { api.removeClassProducts(id, ProductIdsBody(productIds.toList())) }
}

private fun ClassServiceDto.toDomain() =
    ClassificationService(id, group, name, enumOr(kind, ProductKind.MEDICINE), products.toInt(), inService, until)
