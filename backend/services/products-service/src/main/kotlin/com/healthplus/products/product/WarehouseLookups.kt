package com.healthplus.products.product

import com.healthplus.common.api.PageResult
import com.healthplus.kit.Queries
import com.healthplus.kit.SortBy
import com.healthplus.kit.Where
import com.healthplus.kit.containsAny
import com.healthplus.kit.pageRequest
import com.healthplus.kit.toResult
import com.healthplus.products.domain.Product
import com.healthplus.products.domain.ProductKind
import com.healthplus.products.domain.ProductRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.io.Serializable
import java.math.BigDecimal
import java.time.Instant

/** A listing as the Warehouse and Consignment pages show it (warehouse-service). */
data class StockItem(
    val id: Long, val shopId: Long, val productNo: String, val inventoryId: String, val name: String, val kind: ProductKind,
    val imageUrl: String?, val stock: Int, val price: BigDecimal?, val minPrice: BigDecimal?, val sales: Int, val consignorId: Long?,
    /** Still listed (not a draft, submission or deleted listing). */
    val listed: Boolean, val hasOptions: Boolean, val updatedAt: Instant,
) : Serializable

data class StockSummary(val products: Long, val units: Long, val low: Long, val out: Long, val consigned: Long, val byConsignor: Map<Long, Long>)

enum class StockFilter { ALL, LOW, OUT }

/** What warehouse-service reads about the shop's listings: stock and consignors. Changes go through the stock and product endpoints. */
@Service
@Transactional(readOnly = true)
class WarehouseLookups(private val products: ProductRepository, private val queries: Queries) {
    private fun listed(shopId: Long): Where<Product> = { r, _, cb -> listOf(cb.equal(r.get<Long>("shopId"), shopId), cb.isNotNull(r.get<Any>("listingStatus"))) }

    fun summary(shopId: Long, low: Int): StockSummary {
        val listed = listed(shopId)
        val byConsignor = queries.countBy(Product::class.java, "consignorId") { r, q, cb -> listed(r, q, cb) + cb.isNotNull(r.get<Any>("consignorId")) }
            .mapNotNull { (k, v) -> k.toLongOrNull()?.let { it to v } }.toMap()
        return StockSummary(
            queries.count(Product::class.java, listed),
            products.stockUnits(shopId),
            queries.count(Product::class.java) { r, q, cb ->
                val s = cb.coalesce(r.get<Int>("stock"), 0)
                listed(r, q, cb) + cb.greaterThan(s, 0) + cb.lessThanOrEqualTo(s, low)
            },
            queries.count(Product::class.java) { r, q, cb -> listed(r, q, cb) + cb.lessThanOrEqualTo(cb.coalesce(r.get<Int>("stock"), 0), 0) },
            byConsignor.values.sum(), byConsignor,
        )
    }

    /** Listings by stock, fewest first. */
    fun items(shopId: Long, filter: StockFilter, low: Int, q: String?, page: Int, size: Int): PageResult<StockItem> {
        val where: Where<Product> = { r, qq, cb ->
            val s = cb.coalesce(r.get<Int>("stock"), 0)
            listed(shopId)(r, qq, cb) + listOfNotNull(
                when (filter) {
                    StockFilter.ALL -> null
                    StockFilter.LOW -> cb.and(cb.greaterThan(s, 0), cb.lessThanOrEqualTo(s, low))
                    StockFilter.OUT -> cb.lessThanOrEqualTo(s, 0)
                },
                q?.takeIf { it.isNotBlank() }?.let { cb.containsAny(r, it, "name", "productNo", "inventoryId") },
            )
        }
        return queries.page(Product::class.java, where, listOf(SortBy("stock", true, nullsLast = false), SortBy("id", true)), pageRequest(page, size))
            .toResult { it.item() }
    }

    /** Listings with their consignor ([consignorId] 0 = the shop's own), consigned first, by name. */
    fun consigned(shopId: Long, consignorId: Long?, q: String?, page: Int, size: Int): PageResult<StockItem> {
        val where: Where<Product> = { r, qq, cb ->
            listed(shopId)(r, qq, cb) + listOfNotNull(
                when (consignorId) {
                    null -> null
                    0L -> cb.isNull(r.get<Any>("consignorId"))
                    else -> cb.equal(r.get<Long>("consignorId"), consignorId)
                },
                q?.takeIf { it.isNotBlank() }?.let { cb.containsAny(r, it, "name", "productNo") },
            )
        }
        return queries.page(Product::class.java, where, listOf(SortBy("consignorId", true, nullsLast = true), SortBy("name", true), SortBy("id", true)), pageRequest(page, size))
            .toResult { it.item() }
    }

    /** Products by id, any shop, listed or not (what is gone is left out). */
    fun byIds(ids: Collection<Long>): List<StockItem> = if (ids.isEmpty()) emptyList() else products.findAllById(ids.distinct()).map { it.item() }

    private fun Product.item() = StockItem(
        id!!, shopId, productNo, inventoryId, name, kind, imageUrl, stock ?: 0, price, minPrice, sales, consignorId, listingStatus != null,
        variants.isNotEmpty(), updatedAt,
    )
}
