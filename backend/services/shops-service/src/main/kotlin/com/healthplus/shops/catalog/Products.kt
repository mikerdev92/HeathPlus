package com.healthplus.shops.catalog

import com.fasterxml.jackson.databind.JsonNode
import com.healthplus.common.error.ApiException
import com.healthplus.shops.domain.HistoryReason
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

// products-service owns products. shops-service keeps a read copy of them (products, product_variants, product_images,
// inventory_changes and price_changes in its own schema) for orders, the store, statistics and the warehouse, which
// products-service keeps current: after each change it sends the products' state, and every stock change shops-service
// asks for comes back with the products' new state at once. Nothing in shops-service writes these tables otherwise.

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
                    c.id, c.shopId, c.productId, c.beforeQty, c.afterQty, c.reason, c.note, ts(c.createdAt),
                )
            }
        }
        batch.priceChanges.forEach { c ->
            insertOnce("price_changes", c.id) {
                jdbc.update(
                    "INSERT INTO price_changes (id, shop_id, product_id, before_price, after_price, reason, note, created_at, kind) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    c.id, c.shopId, c.productId, c.beforePrice, c.afterPrice, c.reason, c.note, ts(c.createdAt), c.kind,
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

    /** UTC wall time, like the rows Hibernate writes (hibernate.jdbc.time_zone: UTC). */
    private fun ts(i: Instant?) = i?.let { com.healthplus.shops.admin.utc(it) }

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

data class ApplyProductChange(
    val shopId: Long, val kind: String, val entityId: Long?, val payload: JsonNode?, val actorId: Long?, val actorRoles: String = "",
)

/** products-service's internal API (not routed by the gateway). */
@FeignClient(name = "products-service", url = "\${healthplus.services.products-service}", primary = false)
interface ProductsClient {
    @PostMapping("/internal/changes/actions/apply")
    fun applyChange(@RequestBody req: ApplyProductChange)
}

/** Approved listing and trash-class changes, run by products-service (it owns listings; this keeps a read copy). */
@Component
class ProductCatalog(private val client: ProductsClient) {
    fun applyChange(req: ApplyProductChange) = try {
        client.applyChange(req)
    } catch (e: ApiException) {
        throw e
    } catch (e: Exception) {
        throw ApiException(503, "PRODUCTS_SERVICE_UNAVAILABLE", "Products cannot be changed right now; try again")
    }
}
