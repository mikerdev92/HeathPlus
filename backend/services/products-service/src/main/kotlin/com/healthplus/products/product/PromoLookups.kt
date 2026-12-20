package com.healthplus.products.product

import com.healthplus.common.api.PageResult
import com.healthplus.kit.Queries
import com.healthplus.kit.SortBy
import com.healthplus.kit.Where
import com.healthplus.kit.containsAny
import com.healthplus.kit.pageRequest
import com.healthplus.kit.toResult
import com.healthplus.products.domain.ListingStatus
import com.healthplus.products.domain.Product
import com.healthplus.products.domain.ProductRepository
import org.springframework.data.jpa.domain.Specification
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal

/** What promotion-service reads about products: bundles, preferentials, reductions, classifications, the Lowest service. */
@Service
@Transactional(readOnly = true)
class PromoLookups(private val products: ProductRepository, private val queries: Queries) {
    /** The products that still exist (any shop), as the shop's lists show them, without options. */
    fun products(ids: Collection<Long>): List<ProductView> =
        if (ids.isEmpty()) emptyList() else products.findAllById(ids.distinct()).map { it.view(withVariants = false) }

    /** Products on sale with a price, newest first (the pickers of Bundle, Preferential and Reduce). */
    fun candidates(shopId: Long, q: String?, page: Int, size: Int): PageResult<ProductView> {
        val where: Where<Product> = { r, _, cb ->
            listOfNotNull(
                cb.equal(r.get<Long>("shopId"), shopId), cb.equal(r.get<ListingStatus>("listingStatus"), ListingStatus.SELLING),
                cb.isNotNull(r.get<BigDecimal>("price")), q?.takeIf { it.isNotBlank() }?.let { cb.containsAny(r, it, "name", "productNo", "inventoryId") },
            )
        }
        return queries.page(Product::class.java, where, listOf(SortBy("id", false)), pageRequest(page, size)).toResult { it.view(withVariants = false) }
    }

    /** Which of [numbers] are the shop's products on sale (upper case). */
    fun sellingNumbers(shopId: Long, numbers: Collection<String>): List<String> {
        val wanted = numbers.map { it.trim().uppercase() }.filter { it.isNotEmpty() }.distinct()
        if (wanted.isEmpty()) return emptyList()
        return wanted.chunked(500).flatMap { chunk ->
            products.findAll(Specification<Product> { r, _, cb ->
                cb.and(cb.equal(r.get<Long>("shopId"), shopId), cb.equal(r.get<ListingStatus>("listingStatus"), ListingStatus.SELLING), r.get<String>("productNo").`in`(chunk))
            }).map { it.productNo.uppercase() }
        }.distinct()
    }
}
