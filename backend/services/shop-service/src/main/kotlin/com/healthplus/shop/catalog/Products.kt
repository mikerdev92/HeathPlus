package com.healthplus.shop.catalog

import com.fasterxml.jackson.databind.JsonNode
import com.healthplus.common.error.ApiException
import com.healthplus.shop.domain.HistoryReason
import org.slf4j.LoggerFactory
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import java.math.BigDecimal
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate

// products-service owns products. shop-service keeps a read copy of them (products, product_variants, product_images,
// inventory_changes and price_changes in its own schema) for orders, the store, statistics and the warehouse, which
// products-service keeps current: after each change it sends the products' state, and every stock change shop-service
// asks for comes back with the products' new state at once. Nothing in shop-service writes these tables otherwise.

data class VariantSnapshot(
    val id: Long, val spec: String, val swatch: Long?, val price: BigDecimal?, val stock: Int?, val position: Int,
    val inventoryId: String, val imageUrl: String?,
)

/** A product's full state from products-service. [deleted]: it is gone (only [id] is set). */
data class ProductSnapshot(
    val id: Long,
    val deleted: Boolean = false,
    val shopId: Long? = null,
    val productNo: String? = null,
    val name: String? = null,
    val description: String? = null,
    val kind: String? = null,
    val imageUrl: String? = null,
    val reviewStatus: String? = null,
    val listingStatus: String? = null,
    val price: BigDecimal? = null,
    val minPrice: BigDecimal? = null,
    val stock: Int? = null,
    val sales: Int = 0,
    val inventoryId: String? = null,
    val currency: String? = null,
    val priceNo: String? = null,
    val priceApprovalNo: String? = null,
    val priceApprovalDate: LocalDate? = null,
    val additionalInfo: String? = null,
    val recommended: Boolean = false,
    val noDuplication: Boolean = false,
    val collateralDate: LocalDate? = null,
    val minBuyCount: Int = 1,
    val searchWords: String? = null,
    val banReason: String? = null,
    val rejectReason: String? = null,
    val scheduledShipment: Boolean = false,
    val costPrice: BigDecimal? = null,
    val trashClassId: Long? = null,
    val duplicatedFrom: Long? = null,
    val consignorId: Long? = null,
    val hints: String? = null,
    val submittedAt: Instant? = null,
    val approvedAt: Instant? = null,
    val createdAt: Instant? = null,
    val updatedAt: Instant? = null,
    val version: Long = 0,
    val variants: List<VariantSnapshot> = emptyList(),
    val imageKeys: List<String> = emptyList(),
)

data class InventoryChangeRow(
    val id: Long, val shopId: Long, val productId: Long, val beforeQty: Int?, val afterQty: Int, val reason: String, val note: String?,
    val createdAt: Instant,
)

data class PriceChangeRow(
    val id: Long, val shopId: Long, val productId: Long, val beforePrice: BigDecimal?, val afterPrice: BigDecimal, val reason: String,
    val note: String?, val createdAt: Instant, val kind: String,
)

data class ProductSyncBatch(
    val products: List<ProductSnapshot> = emptyList(),
    val inventoryChanges: List<InventoryChangeRow> = emptyList(),
    val priceChanges: List<PriceChangeRow> = emptyList(),
)

/** Writes what products-service sends into the read copy. A snapshot older than the copy's row is skipped. */
@Component
class ProductReplica(private val jdbc: JdbcTemplate) {
    @Transactional
    fun apply(batch: ProductSyncBatch) {
        batch.products.forEach { apply(it) }
        batch.inventoryChanges.forEach { c ->
            insertOnce("inventory_changes", c.id) {
                jdbc.update(
                    "INSERT INTO inventory_changes (id, shop_id, product_id, before_qty, after_qty, reason, note, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    c.id, c.shopId, c.productId, c.beforeQty, c.afterQty, c.reason, c.note, Timestamp.from(c.createdAt),
                )
            }
        }
        batch.priceChanges.forEach { c ->
            insertOnce("price_changes", c.id) {
                jdbc.update(
                    "INSERT INTO price_changes (id, shop_id, product_id, before_price, after_price, reason, note, created_at, kind) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    c.id, c.shopId, c.productId, c.beforePrice, c.afterPrice, c.reason, c.note, Timestamp.from(c.createdAt), c.kind,
                )
            }
        }
    }

    @Transactional
    fun apply(products: Collection<ProductSnapshot>) = products.forEach { apply(it) }

    private fun apply(s: ProductSnapshot) {
        if (s.deleted) {
            jdbc.update("DELETE FROM products WHERE id = ?", s.id)
            return
        }
        val values = arrayOf<Any?>(
            s.shopId, s.productNo, s.name, s.description, s.kind, s.imageUrl, s.reviewStatus, s.listingStatus, s.price, s.minPrice, s.stock,
            s.sales, s.inventoryId, s.currency, s.priceNo, s.priceApprovalNo, s.priceApprovalDate?.let { java.sql.Date.valueOf(it) },
            s.additionalInfo, s.recommended.bit(), s.noDuplication.bit(), s.collateralDate?.let { java.sql.Date.valueOf(it) }, s.minBuyCount,
            s.searchWords, s.banReason, s.rejectReason, s.scheduledShipment.bit(), ts(s.submittedAt), ts(s.approvedAt), ts(s.createdAt),
            ts(s.updatedAt), s.version, s.costPrice, s.trashClassId, s.duplicatedFrom, s.consignorId, s.hints,
        )
        val updated = jdbc.update("UPDATE products SET ${COLUMNS.joinToString(", ") { "$it = ?" }} WHERE id = ? AND version <= ?", *values, s.id, s.version)
        if (updated == 0) {
            val exists = jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE id = ?", Long::class.java, s.id)!! > 0
            if (exists) return // the copy already has a newer state
            try {
                jdbc.update("INSERT INTO products (${COLUMNS.joinToString(", ")}, id) VALUES (${COLUMNS.joinToString(", ") { "?" }}, ?)", *values, s.id)
            } catch (e: DuplicateKeyException) {
                jdbc.update("UPDATE products SET ${COLUMNS.joinToString(", ") { "$it = ?" }} WHERE id = ? AND version <= ?", *values, s.id, s.version)
            }
        }
        val keep = s.variants.map { it.id }
        if (keep.isEmpty()) jdbc.update("DELETE FROM product_variants WHERE product_id = ?", s.id)
        else jdbc.update("DELETE FROM product_variants WHERE product_id = ? AND id NOT IN (${keep.joinToString(",") { "?" }})", s.id, *keep.toTypedArray())
        s.variants.forEach { v ->
            val n = jdbc.update(
                "UPDATE product_variants SET spec = ?, swatch = ?, price = ?, stock = ?, position = ?, inventory_id = ?, image_url = ? WHERE id = ?",
                v.spec, v.swatch, v.price, v.stock, v.position, v.inventoryId, v.imageUrl, v.id,
            )
            if (n == 0) {
                jdbc.update(
                    "INSERT INTO product_variants (id, product_id, spec, swatch, price, stock, position, inventory_id, image_url) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    v.id, s.id, v.spec, v.swatch, v.price, v.stock, v.position, v.inventoryId, v.imageUrl,
                )
            }
        }
        jdbc.update("DELETE FROM product_images WHERE product_id = ?", s.id)
        s.imageKeys.forEachIndexed { i, k ->
            jdbc.update("INSERT INTO product_images (product_id, media_key, position) VALUES (?, ?, ?)", s.id, k, i)
        }
    }

    private fun insertOnce(table: String, id: Long, insert: () -> Unit) {
        if (jdbc.queryForObject("SELECT COUNT(*) FROM $table WHERE id = ?", Long::class.java, id)!! > 0) return
        try {
            insert()
        } catch (e: DuplicateKeyException) {
            // sent twice at the same time: the row is there
        } catch (e: org.springframework.dao.DataIntegrityViolationException) {
            // its product was deleted meanwhile (the row would have gone with it)
        }
    }

    private fun Boolean.bit() = if (this) 1 else 0

    private fun ts(i: Instant?) = i?.let { Timestamp.from(it) }

    companion object {
        private val COLUMNS = listOf(
            "shop_id", "product_no", "name", "description", "kind", "image_url", "review_status", "listing_status", "price", "min_price", "stock",
            "sales", "inventory_id", "currency", "price_no", "price_approval_no", "price_approval_date", "additional_info", "recommended",
            "no_duplication", "collateral_date", "min_buy_count", "search_words", "ban_reason", "reject_reason", "scheduled_shipment",
            "submitted_at", "approved_at", "created_at", "updated_at", "version", "cost_price", "trash_class_id", "duplicated_from",
            "consignor_id", "hints",
        )
    }
}

data class StockLine(val productId: Long, val variantId: Long? = null, val delta: Int, val sales: Int = 0)

data class StockMoveRequest(val ref: String, val shopId: Long, val reason: HistoryReason, val note: String? = null, val lines: List<StockLine>)

data class StockMoveResult(val applied: Boolean, val products: List<ProductSnapshot> = emptyList())

data class PriceSetRequest(val shopId: Long, val price: BigDecimal, val reason: HistoryReason = HistoryReason.REQUEST, val note: String? = null)

data class ConsignorSetRequest(val shopId: Long, val consignorId: Long?)

data class ApplyProductChange(
    val shopId: Long, val kind: String, val entityId: Long?, val payload: JsonNode?, val actorId: Long?, val actorRoles: String = "",
)

/** products-service's internal API (not routed by the gateway). */
@FeignClient(name = "products-service", url = "\${healthplus.services.products-service}", primary = false)
interface ProductsClient {
    @PostMapping("/internal/stock/moves")
    fun move(@RequestBody req: StockMoveRequest): StockMoveResult

    @PostMapping("/internal/stock/moves/undo")
    fun undo(@RequestParam ref: String): StockMoveResult

    @PostMapping("/internal/products/{id}/price")
    fun setPrice(@PathVariable id: Long, @RequestBody req: PriceSetRequest): ProductSnapshot

    @PutMapping("/internal/products/{id}/consignor")
    fun setConsignor(@PathVariable id: Long, @RequestBody req: ConsignorSetRequest): ProductSnapshot

    @GetMapping("/internal/products/snapshots")
    fun snapshots(@RequestParam ids: List<Long>): List<ProductSnapshot>

    @PostMapping("/internal/changes/apply")
    fun applyChange(@RequestBody req: ApplyProductChange)
}

/**
 * Product changes shop-service needs (stock for orders, returns and goods receipts; consignment's price and consignor),
 * made by products-service. The answer is written into the read copy at once, so the rest of the request sees it.
 * Stock taken inside a transaction that then rolls back is put back ([StockMoveRequest.ref] undone).
 */
@Component
class ProductCatalog(
    private val client: ProductsClient,
    private val replica: ProductReplica,
    private val products: com.healthplus.shop.domain.ProductRepository,
    private val em: javax.persistence.EntityManager,
    txManager: org.springframework.transaction.PlatformTransactionManager,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** The undo runs after the caller's transaction ended, so in a transaction of its own. */
    private val fresh = org.springframework.transaction.support.TransactionTemplate(txManager).apply {
        propagationBehavior = org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW
    }

    fun move(ref: String, shopId: Long, reason: HistoryReason, note: String?, lines: List<StockLine>): StockMoveResult {
        if (lines.isEmpty()) return StockMoveResult(false)
        val result = call { client.move(StockMoveRequest(ref, shopId, reason, note?.take(200), lines)) }
        replica.apply(result.products)
        if (result.applied && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
                override fun afterCompletion(status: Int) {
                    if (status != TransactionSynchronization.STATUS_COMMITTED) undo(ref)
                }
            })
        }
        return result
    }

    /** Best effort, after a rollback: products-service puts the stock back and the read copy follows. */
    fun undo(ref: String) {
        try {
            val products = client.undo(ref).products
            fresh.executeWithoutResult { replica.apply(products) }
        } catch (e: Exception) {
            log.error("Stock move {} could not be undone after a rollback; check the products' stock: {}", ref, e.message)
        }
    }

    fun setPrice(productId: Long, shopId: Long, price: BigDecimal, note: String?) {
        replica.apply(listOf(call { client.setPrice(productId, PriceSetRequest(shopId, price, HistoryReason.REQUEST, note)) }))
    }

    fun setConsignor(productId: Long, shopId: Long, consignorId: Long?) {
        replica.apply(listOf(call { client.setConsignor(productId, ConsignorSetRequest(shopId, consignorId)) }))
    }

    fun applyChange(req: ApplyProductChange) = call { client.applyChange(req) }

    /** An approved listing of the shop, from the read copy (404 Listing otherwise). */
    fun listing(shopId: Long, id: Long): com.healthplus.shop.domain.Product =
        products.findByIdAndShopId(id, shopId)?.takeIf { it.listingStatus != null } ?: throw ApiException.notFound("Listing")

    /** Re-reads a loaded product (and its options) after its read copy changed in this transaction. */
    fun reload(p: com.healthplus.shop.domain.Product) = em.refresh(p)

    /** Brings the read copy of [ids] up to date now (instead of waiting for products-service's next sync). */
    fun refresh(ids: Collection<Long>) {
        if (ids.isNotEmpty()) replica.apply(call { client.snapshots(ids.distinct()) })
    }

    private fun <T> call(block: () -> T): T = try {
        block()
    } catch (e: ApiException) {
        throw e
    } catch (e: Exception) {
        throw ApiException(503, "PRODUCTS_SERVICE_UNAVAILABLE", "Products cannot be changed right now; try again")
    }
}
