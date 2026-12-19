package com.healthplus.shop

import com.healthplus.common.api.ApiResponse
import com.healthplus.common.error.ApiException
import com.healthplus.shop.catalog.ApplyProductChange
import com.healthplus.shop.catalog.ConsignorSetRequest
import com.healthplus.shop.catalog.PriceSetRequest
import com.healthplus.shop.catalog.ProductSnapshot
import com.healthplus.shop.catalog.ProductsClient
import com.healthplus.shop.catalog.StockMoveRequest
import com.healthplus.shop.catalog.StockMoveResult
import com.healthplus.shop.shop.ShopContext
import com.healthplus.shop.support.Caller
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Primary
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.math.BigDecimal
import java.sql.Timestamp
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/*
 * products-service as shop-service's tests see it. Products live in this schema's read copy (the products,
 * product_variants and history tables), which the fake writes directly, as products-service's sync would.
 * products-service's own tests cover the real service.
 */

/** A snapshot the read copy skips (its version is older than any row), for answers the fake already wrote. */
private fun unchanged(id: Long) = ProductSnapshot(id, version = -1)

class FakeProducts(private val jdbc: JdbcTemplate) : ProductsClient {
    private val moves = ConcurrentHashMap<String, StockMoveRequest>()
    private val undone = ConcurrentHashMap.newKeySet<String>()

    /** Approved product changes shop-service forwarded, in order. */
    val applied: MutableList<ApplyProductChange> = java.util.Collections.synchronizedList(mutableListOf())

    fun reset() {
        moves.clear()
        undone.clear()
        applied.clear()
    }

    override fun move(req: StockMoveRequest): StockMoveResult {
        if (moves.containsKey(req.ref)) return StockMoveResult(false)
        apply(req, 1)
        moves[req.ref] = req
        return StockMoveResult(true)
    }

    override fun undo(ref: String): StockMoveResult {
        val req = moves[ref] ?: return StockMoveResult(false)
        if (!undone.add(ref)) return StockMoveResult(false)
        apply(req.copy(reason = com.healthplus.shop.domain.HistoryReason.ERROR), -1)
        return StockMoveResult(true)
    }

    private fun apply(req: StockMoveRequest, sign: Int) {
        req.lines.groupBy { it.productId }.forEach { (id, lines) ->
            val before = jdbc.queryForList("SELECT stock, listing_status FROM products WHERE id = ? AND shop_id = ?", id, req.shopId).firstOrNull()
                ?: throw ApiException.notFound("Product")
            val stock = (before["STOCK"] as Number?)?.toInt()
            val after = (stock ?: 0) + sign * lines.sumOf { it.delta }
            if (after < 0 && sign > 0) throw ApiException.conflict("NOT_ENOUGH_STOCK", "Only ${stock ?: 0} in stock")
            lines.forEach { l ->
                l.variantId?.let { v ->
                    jdbc.update("UPDATE product_variants SET stock = GREATEST(stock + ?, 0) WHERE id = ? AND stock IS NOT NULL", sign * l.delta, v)
                }
            }
            jdbc.update(
                "UPDATE products SET stock = ?, sales = GREATEST(sales + ?, 0), updated_at = ? WHERE id = ?",
                after.coerceAtLeast(0), sign * lines.sumOf { it.sales }, Timestamp.from(Instant.now()), id,
            )
            if (before["LISTING_STATUS"] != null && stock != after.coerceAtLeast(0)) {
                jdbc.update(
                    "INSERT INTO inventory_changes (shop_id, product_id, before_qty, after_qty, reason, note, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                    req.shopId, id, stock, after.coerceAtLeast(0), req.reason.name, req.note, Timestamp.from(Instant.now()),
                )
            }
        }
    }

    override fun setPrice(id: Long, req: PriceSetRequest): ProductSnapshot {
        val before = jdbc.queryForList("SELECT price FROM products WHERE id = ? AND shop_id = ?", id, req.shopId).firstOrNull()
            ?: throw ApiException.notFound("Listing")
        if (jdbc.queryForObject("SELECT COUNT(*) FROM product_variants WHERE product_id = ?", Long::class.java, id)!! > 0) {
            throw ApiException.conflict("HAS_OPTIONS", "This product has options; change their prices on the product")
        }
        jdbc.update("UPDATE products SET price = ? WHERE id = ?", req.price, id)
        jdbc.update(
            "INSERT INTO price_changes (shop_id, product_id, before_price, after_price, reason, note, created_at, kind) VALUES (?, ?, ?, ?, ?, ?, ?, 'PRICE')",
            req.shopId, id, before["PRICE"], req.price, req.reason.name, req.note, Timestamp.from(Instant.now()),
        )
        return unchanged(id)
    }

    override fun setConsignor(id: Long, req: ConsignorSetRequest): ProductSnapshot {
        if (jdbc.update("UPDATE products SET consignor_id = ? WHERE id = ? AND shop_id = ?", req.consignorId, id, req.shopId) == 0) {
            throw ApiException.notFound("Listing")
        }
        return unchanged(id)
    }

    override fun snapshots(ids: List<Long>): List<ProductSnapshot> = ids.map { unchanged(it) }

    override fun applyChange(req: ApplyProductChange) {
        applied += req
    }
}

@Configuration
class FakeProductsConfig {
    @Bean
    @Primary
    fun fakeProducts(jdbc: JdbcTemplate): FakeProducts = FakeProducts(jdbc)
}

/**
 * The three products-service calls shop-service's tests use to set up a Selling listing: create a draft, send it for
 * review, approve it (stock enters the inventory history as Product add).
 */
@RestController
class FakeProductsController(private val jdbc: JdbcTemplate, private val context: ShopContext) {
    data class DraftBody(
        val name: String = "", val kind: String = "VITAMIN", val currency: String = "RMB", val price: BigDecimal? = null, val stock: Int? = null,
    )

    @PostMapping("/api/shop/submissions")
    @ResponseStatus(HttpStatus.CREATED)
    fun draft(caller: Caller, @RequestBody body: DraftBody): ApiResponse<Map<String, Any?>> {
        val shopId = context.writable(caller).id
        val no = jdbc.queryForObject("SELECT product_no_seq.NEXTVAL FROM dual", Long::class.java)!!
        val inv = jdbc.queryForObject("SELECT inventory_no_seq.NEXTVAL FROM dual", Long::class.java)!!
        val now = Timestamp.from(Instant.now())
        jdbc.update(
            """INSERT INTO products (shop_id, product_no, name, kind, review_status, price, stock, sales, inventory_id, currency, submitted_at, created_at, updated_at)
               VALUES (?, ?, ?, ?, 'DRAFT', ?, ?, 0, ?, ?, ?, ?, ?)""",
            shopId, "P$no", body.name, body.kind, body.price, body.stock, "INV$inv", body.currency, now, now, now,
        )
        val id = jdbc.queryForObject("SELECT id FROM products WHERE shop_id = ? AND product_no = ?", Long::class.java, shopId, "P$no")!!
        return ApiResponse.ok(view(id))
    }

    @PostMapping("/api/shop/submissions/{id}/submit")
    fun submit(caller: Caller, @PathVariable id: Long): ApiResponse<Map<String, Any?>> {
        val shopId = context.writable(caller).id
        if (jdbc.update("UPDATE products SET review_status = 'REVIEWING' WHERE id = ? AND shop_id = ?", id, shopId) == 0) throw ApiException.notFound("Product")
        return ApiResponse.ok(view(id))
    }

    @PostMapping("/api/admin/products/{id}/approve")
    fun approve(caller: Caller, @PathVariable id: Long): ApiResponse<Map<String, Any?>> {
        caller.requireStaff()
        val row = jdbc.queryForMap("SELECT shop_id, stock FROM products WHERE id = ?", id)
        val stock = (row["STOCK"] as Number?)?.toInt() ?: 1
        val now = Timestamp.from(Instant.now())
        jdbc.update(
            "UPDATE products SET review_status = NULL, listing_status = 'SELLING', approved_at = ?, updated_at = ?, stock = ? WHERE id = ?",
            now, now, stock, id,
        )
        jdbc.update(
            "INSERT INTO inventory_changes (shop_id, product_id, before_qty, after_qty, reason, note, created_at) VALUES (?, ?, NULL, ?, 'PRODUCT_ADD', 'Approved', ?)",
            (row["SHOP_ID"] as Number).toLong(), id, stock, now,
        )
        return ApiResponse.ok(view(id))
    }

    private fun view(id: Long): Map<String, Any?> =
        jdbc.queryForMap("SELECT id, review_status, listing_status, stock FROM products WHERE id = ?", id).let {
            mapOf(
                "id" to (it["ID"] as Number).toLong(), "reviewStatus" to it["REVIEW_STATUS"], "listingStatus" to it["LISTING_STATUS"],
                "stock" to (it["STOCK"] as Number?)?.toInt(),
            )
        }
}
