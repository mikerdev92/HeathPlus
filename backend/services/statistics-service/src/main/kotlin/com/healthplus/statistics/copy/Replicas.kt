package com.healthplus.statistics.copy

import com.healthplus.statistics.support.utc
import com.healthplus.statistics.support.utcOrNull
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

/*
 * statistics-service keeps copies of what the statistics read. The owners send changes through their outboxes, at
 * least once and in order: order-service (orders with items, reviews, return requests), products-service (products,
 * price changes), shops-service (shops) and store-service (delivery addresses). A row carrying a version is skipped when
 * the copy already has a newer one; the rest are upserted. The bodies are the same as the ones shops-service's own copies
 * get; fields not listed here are ignored.
 */

// ---- Orders (order-service) ----

data class OrderItemCopy(
    val id: Long, val productId: Long?, val productName: String, val kind: String?, val inventoryId: String?, val quantity: Int,
    val unitPrice: BigDecimal,
)

data class OrderCopy(
    val id: Long, val shopId: Long, val orderNo: String, val status: String, val clientName: String, val contactPhone: String,
    val clientUsername: String?, val address: String, val region: String?, val country: String?, val province: String?,
    val city: String?, val district: String?, val currency: String, val salesPrice: BigDecimal, val deliveryFee: BigDecimal,
    val shippingCost: BigDecimal?, val refundedAmount: BigDecimal = BigDecimal.ZERO, val itemCount: Int, val paid: Boolean,
    val hasPreferential: Boolean, val buyerUserId: Long?, val delivererId: Long?, val createdAt: Instant, val deliveryRequestAt: Instant,
    val arrivedAt: Instant?, val canceledAt: Instant?, val version: Long, val items: List<OrderItemCopy> = emptyList(),
)

data class FeedbackCopy(val id: Long, val shopId: Long, val status: String)

data class ReturnRequestCopy(val id: Long, val shopId: Long, val orderId: Long, val status: String, val createdAt: Instant)

data class OrderSyncBatch(
    val orders: List<OrderCopy> = emptyList(),
    val feedback: List<FeedbackCopy> = emptyList(),
    val returnRequests: List<ReturnRequestCopy> = emptyList(),
)

// ---- Products (products-service) ----

data class ProductCopy(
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
    val costPrice: BigDecimal? = null,
    val stock: Int? = null,
    val sales: Int = 0,
    val inventoryId: String? = null,
    val currency: String? = null,
    val priceNo: String? = null,
    val priceApprovalNo: String? = null,
    val priceApprovalDate: LocalDate? = null,
    val recommended: Boolean = false,
    val banReason: String? = null,
    val rejectReason: String? = null,
    val scheduledShipment: Boolean = false,
    val trashClassId: Long? = null,
    val hints: String? = null,
    val submittedAt: Instant? = null,
    val approvedAt: Instant? = null,
    val version: Long = 0,
)

data class PriceChangeCopy(val id: Long, val shopId: Long, val productId: Long, val createdAt: Instant)

data class ProductSyncBatch(val products: List<ProductCopy> = emptyList(), val priceChanges: List<PriceChangeCopy> = emptyList())

// ---- Shops (shops-service) ----

data class ShopCopy(
    val id: Long,
    val deleted: Boolean = false,
    val ownerUserId: Long? = null,
    val name: String? = null,
    val status: String? = null,
    val country: String? = null,
    val province: String? = null,
    val city: String? = null,
    val district: String? = null,
    val creditLevel: Int = 1,
    val creditScore: Int = 60,
    val creditUpdated: LocalDate? = null,
    val createdAt: Instant? = null,
    val version: Long = 0,
)

data class ShopSyncBatch(val shops: List<ShopCopy> = emptyList())

// ---- Delivery addresses (store-service) ----

data class AddressCopy(val id: Long, val country: String?, val province: String?, val city: String?, val district: String?)

/** All of one shopper's addresses: the copy is replaced by them. */
data class AddressSyncBatch(val userId: Long, val addresses: List<AddressCopy> = emptyList())

@Service
class Replicas(private val jdbc: JdbcTemplate) {
    @Transactional
    fun orders(batch: OrderSyncBatch) {
        batch.orders.forEach(::order)
        batch.feedback.forEach { f -> upsert("feedback", f.id, listOf("shop_id", "status"), arrayOf(f.shopId, f.status)) }
        batch.returnRequests.forEach { r ->
            upsert("return_requests", r.id, listOf("shop_id", "order_id", "status", "created_at"), arrayOf(r.shopId, r.orderId, r.status, utc(r.createdAt)))
        }
    }

    private fun order(s: OrderCopy) {
        val values = arrayOf<Any?>(
            s.shopId, s.orderNo, s.status, s.clientName, s.contactPhone, s.clientUsername, s.address, s.region, s.country, s.province, s.city,
            s.district, s.currency, s.salesPrice, s.deliveryFee, s.shippingCost, s.refundedAmount, s.itemCount, s.paid.bit(), s.hasPreferential.bit(),
            s.buyerUserId, s.delivererId, utc(s.createdAt), utc(s.deliveryRequestAt), utcOrNull(s.arrivedAt), utcOrNull(s.canceledAt), s.version,
        )
        if (!versioned("orders", ORDER_COLUMNS, values, s.id, s.version)) return
        // Items as the order has them now.
        jdbc.update("DELETE FROM order_items WHERE order_id = ?", s.id)
        s.items.forEach { i ->
            jdbc.update(
                "INSERT INTO order_items (id, order_id, product_id, product_name, inventory_id, kind, quantity, unit_price) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                i.id, s.id, i.productId, i.productName, i.inventoryId, i.kind, i.quantity, i.unitPrice,
            )
        }
    }

    @Transactional
    fun products(batch: ProductSyncBatch) {
        batch.products.forEach { p ->
            if (p.deleted) {
                jdbc.update("DELETE FROM products WHERE id = ?", p.id)
                jdbc.update("DELETE FROM product_daily_visits WHERE product_id = ?", p.id)
                jdbc.update("DELETE FROM product_hourly_visits WHERE product_id = ?", p.id)
                return@forEach
            }
            val values = arrayOf<Any?>(
                p.shopId, p.productNo, p.name, p.description, p.kind, p.imageUrl, p.reviewStatus, p.listingStatus, p.price, p.minPrice, p.costPrice,
                p.stock, p.sales, p.inventoryId, p.currency ?: "RMB", p.priceNo, p.priceApprovalNo, p.priceApprovalDate?.let { java.sql.Date.valueOf(it) },
                p.recommended.bit(), p.banReason, p.rejectReason, p.scheduledShipment.bit(), p.trashClassId, p.hints,
                utc(p.submittedAt ?: Instant.EPOCH), utcOrNull(p.approvedAt), p.version,
            )
            versioned("products", PRODUCT_COLUMNS, values, p.id, p.version)
        }
        batch.priceChanges.forEach { c ->
            upsert("price_changes", c.id, listOf("shop_id", "product_id", "created_at"), arrayOf(c.shopId, c.productId, utc(c.createdAt)))
        }
    }

    @Transactional
    fun shops(batch: ShopSyncBatch) {
        batch.shops.forEach { s ->
            if (s.deleted) {
                jdbc.update("DELETE FROM shops WHERE id = ?", s.id)
                return@forEach
            }
            val values = arrayOf<Any?>(
                s.ownerUserId, s.name, s.status, s.country, s.province, s.city, s.district, s.creditLevel, s.creditScore,
                s.creditUpdated?.let { java.sql.Date.valueOf(it) }, utc(s.createdAt ?: Instant.EPOCH), s.version,
            )
            versioned("shops", SHOP_COLUMNS, values, s.id, s.version)
        }
    }

    @Transactional
    fun addresses(batch: AddressSyncBatch) {
        jdbc.update("DELETE FROM buyer_addresses WHERE user_id = ?", batch.userId)
        batch.addresses.forEach { a ->
            jdbc.update(
                "INSERT INTO buyer_addresses (id, user_id, country, province, city, district) VALUES (?, ?, ?, ?, ?, ?)",
                a.id, batch.userId, a.country, a.province, a.city, a.district,
            )
        }
    }

    /** Writes the row unless the copy has a newer version; true when it was written. */
    private fun versioned(table: String, columns: List<String>, values: Array<Any?>, id: Long, version: Long): Boolean {
        val set = columns.joinToString(", ") { "$it = ?" }
        if (jdbc.update("UPDATE $table SET $set WHERE id = ? AND version <= ?", *values, id, version) > 0) return true
        if (jdbc.queryForObject("SELECT COUNT(*) FROM $table WHERE id = ?", Long::class.java, id)!! > 0) return false
        return try {
            jdbc.update("INSERT INTO $table (${columns.joinToString(", ")}, id) VALUES (${columns.joinToString(", ") { "?" }}, ?)", *values, id)
            true
        } catch (e: DuplicateKeyException) {
            jdbc.update("UPDATE $table SET $set WHERE id = ? AND version <= ?", *values, id, version) > 0
        }
    }

    private fun upsert(table: String, id: Long, columns: List<String>, values: Array<Any?>) {
        val set = columns.joinToString(", ") { "$it = ?" }
        if (jdbc.update("UPDATE $table SET $set WHERE id = ?", *values, id) > 0) return
        try {
            jdbc.update("INSERT INTO $table (${columns.joinToString(", ")}, id) VALUES (${columns.joinToString(", ") { "?" }}, ?)", *values, id)
        } catch (e: DuplicateKeyException) {
            jdbc.update("UPDATE $table SET $set WHERE id = ?", *values, id)
        }
    }

    private fun Boolean.bit() = if (this) 1 else 0

    companion object {
        private val ORDER_COLUMNS = listOf(
            "shop_id", "order_no", "status", "client_name", "contact_phone", "client_username", "address", "region", "country", "province", "city",
            "district", "currency", "sales_price", "delivery_fee", "shipping_cost", "refunded_amount", "item_count", "paid", "has_preferential",
            "buyer_user_id", "deliverer_id", "created_at", "delivery_request_at", "arrived_at", "canceled_at", "version",
        )
        private val PRODUCT_COLUMNS = listOf(
            "shop_id", "product_no", "name", "description", "kind", "image_url", "review_status", "listing_status", "price", "min_price", "cost_price",
            "stock", "sales", "inventory_id", "currency", "price_no", "price_approval_no", "price_approval_date", "recommended", "ban_reason",
            "reject_reason", "scheduled_shipment", "trash_class_id", "hints", "submitted_at", "approved_at", "version",
        )
        private val SHOP_COLUMNS = listOf(
            "owner_user_id", "name", "status", "country", "province", "city", "district", "credit_level", "credit_score", "credit_updated",
            "created_at", "version",
        )
    }
}
