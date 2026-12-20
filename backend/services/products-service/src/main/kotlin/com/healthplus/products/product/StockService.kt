package com.healthplus.products.product

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import com.healthplus.common.error.ApiException
import com.healthplus.products.domain.HistoryReason
import com.healthplus.products.domain.ProductMove
import com.healthplus.products.domain.ProductMoveRepository
import com.healthplus.products.domain.ProductRepository
import com.healthplus.products.sync.ProductSnapshot
import com.healthplus.products.sync.ProductSync
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant

/**
 * One product's stock change. [delta] goes on the product's stock (and on the option's, when [variantId] is set and the
 * option keeps its own stock); [sales] is added to the product's sales count.
 */
data class StockLine(val productId: Long, val variantId: Long? = null, val delta: Int, val sales: Int = 0)

/**
 * Stock changes another service asks for: an order (sold), a cancel or a return (back in stock), a goods receipt or a
 * consignor's delivery. [ref] identifies the move (for example "order:O123:place"): a repeat is not applied again.
 */
data class StockMoveRequest(
    val ref: String,
    val shopId: Long,
    val reason: HistoryReason,
    val note: String? = null,
    val lines: List<StockLine>,
)

/** [applied] false: the ref was applied before (or undone) and nothing changed now. [products]: their current state. */
data class StockMoveResult(val applied: Boolean, val products: List<ProductSnapshot>)

/** A consignor's price request, approved in shops-service's consignment. */
data class PriceSetRequest(val shopId: Long, val price: BigDecimal, val reason: HistoryReason = HistoryReason.REQUEST, val note: String? = null)

data class ConsignorSetRequest(val shopId: Long, val consignorId: Long?)

@Service
class StockService(
    private val products: ProductRepository,
    private val moves: ProductMoveRepository,
    private val listings: ListingService,
    private val sync: ProductSync,
    private val json: ObjectMapper,
    private val clock: Clock,
) {
    /** All lines or none: 409 NOT_ENOUGH_STOCK when a product would go below zero. */
    @Transactional
    fun move(req: StockMoveRequest): StockMoveResult {
        val ids = req.lines.map { it.productId }.distinct()
        if (moves.findByRef(req.ref) != null) return StockMoveResult(false, sync.snapshots(ids))
        apply(req.shopId, req.reason, req.note, req.lines)
        moves.save(ProductMove(req.ref, json.writeValueAsString(req), createdAt = Instant.now(clock)))
        products.flush()
        return StockMoveResult(true, sync.snapshots(ids))
    }

    /**
     * Puts back what [ref] changed (the caller's own transaction rolled back after the move). Nothing happens for an
     * unknown or already undone ref.
     */
    @Transactional
    fun undo(ref: String): StockMoveResult {
        val move = moves.findByRef(ref) ?: return StockMoveResult(false, emptyList())
        val req = json.readValue<StockMoveRequest>(move.lines)
        val ids = req.lines.map { it.productId }.distinct()
        if (move.undone) return StockMoveResult(false, sync.snapshots(ids))
        apply(req.shopId, HistoryReason.ERROR, "Undo ${req.note ?: req.ref}".take(200), req.lines.map { it.copy(delta = -it.delta, sales = -it.sales) }, clamp = true)
        move.undone = true
        products.flush()
        return StockMoveResult(true, sync.snapshots(ids))
    }

    private fun apply(shopId: Long, reason: HistoryReason, note: String?, lines: List<StockLine>, clamp: Boolean = false) {
        val found = products.findWithVariants(lines.map { it.productId }.distinct()).associateBy { it.id!! }
        lines.groupBy { it.productId }.forEach { (productId, group) ->
            val p = found[productId]?.takeIf { it.shopId == shopId } ?: throw ApiException.notFound("Product")
            val delta = group.sumOf { it.delta }
            val after = (p.stock ?: 0) + delta
            if (after < 0 && !clamp) {
                throw ApiException.conflict("NOT_ENOUGH_STOCK", "Only ${p.stock ?: 0} of ${p.name} in stock")
            }
            group.forEach { line ->
                line.variantId?.let { vid ->
                    val v = p.variants.find { it.id == vid } ?: throw ApiException.badRequest("UNKNOWN_VARIANT", "Option $vid is not part of this product")
                    v.stock?.let { v.stock = (it + line.delta).coerceAtLeast(0) }
                }
            }
            if (p.listingStatus != null) listings.changeStock(p, after.coerceAtLeast(0), reason, note)
            else p.stock = after.coerceAtLeast(0)
            p.sales = (p.sales + group.sumOf { it.sales }).coerceAtLeast(0)
            p.updatedAt = Instant.now(clock)
        }
    }

    /** Consignor price request: the listing's price (and its history row). 409 HAS_OPTIONS for a product with options. */
    @Transactional
    fun setPrice(productId: Long, req: PriceSetRequest): ProductSnapshot {
        val p = listings.listing(req.shopId, productId)
        if (p.variants.isNotEmpty()) throw ApiException.conflict("HAS_OPTIONS", "This product has options; change their prices on the product")
        listings.changePrice(p, req.price, req.reason, req.note)
        p.updatedAt = Instant.now(clock)
        products.flush()
        return sync.snapshots(listOf(productId)).first()
    }

    /** Consignment: whose goods the listing is (null = the shop's own). */
    @Transactional
    fun setConsignor(productId: Long, req: ConsignorSetRequest): ProductSnapshot {
        val p = listings.listing(req.shopId, productId)
        p.consignorId = req.consignorId
        p.updatedAt = Instant.now(clock)
        products.flush()
        return sync.snapshots(listOf(productId)).first()
    }

    @Transactional(readOnly = true)
    fun snapshots(ids: List<Long>): List<ProductSnapshot> = sync.snapshots(ids)

    @Transactional(readOnly = true)
    fun shopProductIds(shopId: Long): List<Long> = products.findIdsByShopId(shopId)

}
