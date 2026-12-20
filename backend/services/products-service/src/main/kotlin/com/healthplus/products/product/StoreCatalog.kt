package com.healthplus.products.product

import com.healthplus.common.api.PageResult
import com.healthplus.kit.Queries
import com.healthplus.kit.SortBy
import com.healthplus.kit.Where
import com.healthplus.kit.containsAny
import com.healthplus.kit.pageRequest
import com.healthplus.products.domain.ListingStatus
import com.healthplus.products.domain.Product
import com.healthplus.products.domain.ProductKind
import com.healthplus.products.domain.ProductRepository
import com.healthplus.products.support.Pictures
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.Instant
import javax.persistence.criteria.Predicate

data class CatalogVariant(val id: Long, val spec: String, val price: BigDecimal?, val stock: Int?, val inventoryId: String)

/** A product as store-service shows and sells it. [images] only in details. */
data class CatalogProduct(
    val id: Long,
    val shopId: Long,
    val productNo: String,
    val name: String,
    val kind: ProductKind,
    val imageUrl: String?,
    val price: BigDecimal?,
    val stock: Int?,
    val sales: Int,
    val listingStatus: ListingStatus?,
    val minBuyCount: Int,
    val description: String?,
    val additionalInfo: String?,
    val inventoryId: String,
    val approvedAt: Instant?,
    val hints: List<String>,
    val variants: List<CatalogVariant>,
    val images: List<String> = emptyList(),
)

enum class CatalogSort { LATEST, SALES, PRICE_ASC, PRICE_DESC }

/** The store's view of the catalogue (store-service owns the store; the products are here). */
@Service
class StoreCatalog(
    private val products: ProductRepository,
    private val queries: Queries,
    private val pictures: Pictures,
) {
    /** Products on sale in the shops [shopIds] (the open ones, as store-service knows them from shops-service). */
    @Transactional(readOnly = true)
    fun search(shopIds: List<Long>, q: String?, kind: ProductKind?, shopId: Long?, sort: CatalogSort, page: Int, size: Int): PageResult<CatalogProduct> {
        if (shopIds.isEmpty()) return PageResult(emptyList(), 0, page, size)
        val where: Where<Product> = { r, _, cb ->
            val p = mutableListOf<Predicate>(
                cb.equal(r.get<ListingStatus>("listingStatus"), ListingStatus.SELLING),
                cb.isNotNull(r.get<BigDecimal>("price")),
                r.get<Long>("shopId").`in`(shopIds.distinct()),
            )
            kind?.let { p += cb.equal(r.get<ProductKind>("kind"), it) }
            shopId?.let { p += cb.equal(r.get<Long>("shopId"), it) }
            q?.takeIf { it.isNotBlank() }?.let { p += cb.containsAny(r, it, "name", "productNo", "searchWords") }
            p
        }
        val order = when (sort) {
            CatalogSort.LATEST -> listOf(SortBy("approvedAt", false, nullsLast = true))
            CatalogSort.SALES -> listOf(SortBy("sales", false))
            CatalogSort.PRICE_ASC -> listOf(SortBy("price", true))
            CatalogSort.PRICE_DESC -> listOf(SortBy("price", false))
        } + SortBy("id", false)
        val result = queries.page(Product::class.java, where, order, pageRequest(page, size))
        val full = if (result.content.isEmpty()) emptyMap() else products.findWithVariants(result.content.map { it.id!! }).associateBy { it.id }
        return PageResult(result.content.map { (full[it.id] ?: it).catalog() }, result.totalElements, result.number + 1, result.size)
    }

    /** Products by id in any state (the store decides what it may sell), with their pictures; a missing id is left out. */
    @Transactional(readOnly = true)
    fun details(ids: List<Long>): List<CatalogProduct> {
        if (ids.isEmpty()) return emptyList()
        val found = products.findWithVariants(ids.distinct())
        val images = pictures.imagesOf(found.map { it.id!! })
        return found.map { it.catalog(images[it.id].orEmpty()) }
    }

    private fun Product.catalog(images: List<String> = emptyList()) = CatalogProduct(
        id!!, shopId, productNo, name, kind, imageUrl, price, stock, sales, listingStatus, minBuyCount, description, additionalInfo,
        inventoryId, approvedAt, hintList(), variants.map { CatalogVariant(it.id!!, it.spec, it.price, it.stock, it.inventoryId) }, images,
    )
}
