package com.healthplus.products.sync

import com.healthplus.products.domain.InventoryChange
import com.healthplus.products.domain.InventoryChangeRepository
import com.healthplus.products.domain.PriceChange
import com.healthplus.products.domain.PriceChangeRepository
import com.healthplus.products.domain.Product
import com.healthplus.products.domain.ProductRepository
import com.healthplus.products.outbox.Outbox
import org.springframework.context.ApplicationContext
import org.springframework.context.ApplicationContextAware
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import javax.persistence.EntityManager
import javax.persistence.PostPersist
import javax.persistence.PostRemove
import javax.persistence.PostUpdate

data class VariantSnapshot(
    val id: Long, val spec: String, val swatch: Long?, val price: BigDecimal?, val stock: Int?, val position: Int,
    val inventoryId: String, val imageUrl: String?,
)

/**
 * A product as shops-service keeps it in its read copy (orders, the store, statistics and the warehouse read products
 * there). [deleted]: the product is gone; only [id] is set then.
 */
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

/** A row of a product's inventory history, as shops-service's copy keeps it (its history page lists them). */
data class InventoryChangeRow(
    val id: Long, val shopId: Long, val productId: Long, val beforeQty: Int?, val afterQty: Int, val reason: String, val note: String?,
    val createdAt: Instant,
)

data class PriceChangeRow(
    val id: Long, val shopId: Long, val productId: Long, val beforePrice: BigDecimal?, val afterPrice: BigDecimal, val reason: String,
    val note: String?, val createdAt: Instant, val kind: String,
)

/** What shops-service's read copy receives: products (current state) and new history rows (append only). */
data class ProductSyncBatch(
    val products: List<ProductSnapshot> = emptyList(),
    val inventoryChanges: List<InventoryChangeRow> = emptyList(),
    val priceChanges: List<PriceChangeRow> = emptyList(),
)

/** JPA callbacks: every product written in a transaction is sent to shops-service's read copy once it commits. */
class ProductListener {
    /**
     * A loaded product may be changed later and written only by the flush at commit, whose callbacks come too late to
     * be collected; watching the transaction from the load on makes [ProductSync]'s flush run before that.
     */
    @javax.persistence.PostLoad
    fun loaded(p: Product) {
        ProductSync.watch()
    }

    @PostPersist
    @PostUpdate
    @PostRemove
    fun changed(p: Product) {
        p.id?.let { ProductSync.mark(it) }
    }
}

/** New history rows go to the read copy too (JPA allows one callback per event and listener class, hence two). */
class InventoryHistoryListener {
    @PostPersist
    fun added(c: InventoryChange) {
        c.id?.let { ProductSync.markHistory(ProductSync.INVENTORY, it) }
    }
}

class PriceHistoryListener {
    @PostPersist
    fun added(c: PriceChange) {
        c.id?.let { ProductSync.markHistory(ProductSync.PRICE, it) }
    }
}

/**
 * Collects the products a transaction changed and, just before it commits, writes one PRODUCT_SYNC outbox event per
 * product; the relay then sends each product's current state to shops-service. Changes made with SQL (pictures) call
 * [changed] themselves.
 */
@Component
class ProductSync : ApplicationContextAware {
    fun changed(productId: Long) = mark(productId)

    override fun setApplicationContext(applicationContext: ApplicationContext) {
        context = applicationContext
    }

    /** Current state of [ids] as snapshots (a missing id is a deleted product). */
    fun snapshots(ids: Collection<Long>): List<ProductSnapshot> {
        val ctx = context ?: return emptyList()
        val products = ctx.getBean(ProductRepository::class.java).findWithVariants(ids).associateBy { it.id!! }
        val images = linkedMapOf<Long, MutableList<String>>()
        if (ids.isNotEmpty()) {
            ids.distinct().chunked(900).forEach { chunk ->
                ctx.getBean(JdbcTemplate::class.java).query(
                    "SELECT product_id, media_key FROM product_images WHERE product_id IN (${chunk.joinToString(",") { "?" }}) ORDER BY product_id, position, id",
                    { rs -> images.getOrPut(rs.getLong(1)) { mutableListOf() } += rs.getString(2) },
                    *chunk.toTypedArray(),
                )
            }
        }
        return ids.distinct().map { id -> products[id]?.snapshot(images[id].orEmpty()) ?: ProductSnapshot(id, deleted = true) }
    }

    /** The batch for one PRODUCT_SYNC event: products as they are now, history rows by id. */
    fun batch(productIds: Collection<Long>, inventoryIds: Collection<Long>, priceIds: Collection<Long>): ProductSyncBatch {
        val ctx = context ?: return ProductSyncBatch()
        val inventory = if (inventoryIds.isEmpty()) emptyList() else ctx.getBean(InventoryChangeRepository::class.java).findAllById(inventoryIds)
            .map { InventoryChangeRow(it.id!!, it.shopId, it.productId, it.beforeQty, it.afterQty, it.reason.name, it.note, it.createdAt) }
        val prices = if (priceIds.isEmpty()) emptyList() else ctx.getBean(PriceChangeRepository::class.java).findAllById(priceIds)
            .map { PriceChangeRow(it.id!!, it.shopId, it.productId, it.beforePrice, it.afterPrice, it.reason.name, it.note, it.createdAt, it.kind.name) }
        return ProductSyncBatch(snapshots(productIds), inventory, prices)
    }

    companion object {
        const val INVENTORY = "inventory"
        const val PRICE = "price"
        private const val KEY = "com.healthplus.products.sync.changed"

        @Volatile
        private var context: ApplicationContext? = null

        /** Collect this transaction's changes from now on (its flush before commit runs the pending callbacks). */
        fun watch() {
            changes()
        }

        fun mark(productId: Long) {
            changes()?.products?.add(productId)
        }

        fun markHistory(kind: String, id: Long) {
            changes()?.let { if (kind == INVENTORY) it.inventory += id else it.prices += id }
        }

        private fun changes(): Changes? {
            if (!TransactionSynchronizationManager.isSynchronizationActive()) return null
            return TransactionSynchronizationManager.getResource(KEY) as Changes? ?: Changes().also { c ->
                TransactionSynchronizationManager.bindResource(KEY, c)
                TransactionSynchronizationManager.registerSynchronization(Flush(c))
            }
        }
    }

    private class Changes {
        val products = linkedSetOf<Long>()
        val inventory = linkedSetOf<Long>()
        val prices = linkedSetOf<Long>()
    }

    private class Flush(private val c: Changes) : TransactionSynchronization {
        override fun beforeCommit(readOnly: Boolean) {
            if (readOnly && c.products.isEmpty() && c.inventory.isEmpty() && c.prices.isEmpty()) return
            val ctx = context ?: return
            // Flush first: that runs the JPA callbacks of changes still pending in the persistence context.
            ctx.getBean(EntityManager::class.java).flush()
            if (c.products.isNotEmpty() || c.inventory.isNotEmpty() || c.prices.isNotEmpty()) {
                ctx.getBean(Outbox::class.java).productsChanged(c.products.toList(), c.inventory.toList(), c.prices.toList())
            }
        }

        override fun afterCompletion(status: Int) {
            if (TransactionSynchronizationManager.hasResource(KEY)) TransactionSynchronizationManager.unbindResource(KEY)
        }
    }
}

fun Product.snapshot(imageKeys: List<String>) = ProductSnapshot(
    id = id!!, shopId = shopId, productNo = productNo, name = name, description = description, kind = kind.name, imageUrl = imageUrl,
    reviewStatus = reviewStatus?.name, listingStatus = listingStatus?.name, price = price, minPrice = minPrice, stock = stock,
    sales = sales, inventoryId = inventoryId, currency = currency.name, priceNo = priceNo, priceApprovalNo = priceApprovalNo,
    priceApprovalDate = priceApprovalDate, additionalInfo = additionalInfo, recommended = recommended, noDuplication = noDuplication,
    collateralDate = collateralDate, minBuyCount = minBuyCount, searchWords = searchWords, banReason = banReason,
    rejectReason = rejectReason, scheduledShipment = scheduledShipment, costPrice = costPrice, trashClassId = trashClassId,
    duplicatedFrom = duplicatedFrom, consignorId = consignorId, hints = hints, submittedAt = submittedAt, approvedAt = approvedAt,
    createdAt = createdAt, updatedAt = updatedAt, version = version,
    variants = variants.map { VariantSnapshot(it.id!!, it.spec, it.swatch, it.price, it.stock, it.position, it.inventoryId, it.imageUrl) },
    imageKeys = imageKeys,
)
