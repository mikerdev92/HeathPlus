package com.healthplus.shops

import com.healthplus.common.api.ApiResponse
import com.healthplus.common.error.ApiException
import com.healthplus.shops.catalog.ApplyProductChange
import com.healthplus.shops.catalog.ProductsClient
import com.healthplus.shops.shop.ShopContext
import com.healthplus.shops.support.Caller
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Primary
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.math.BigDecimal
import java.sql.Timestamp
import java.time.Instant

/*
 * products-service as shops-service's tests see it. Products live in this schema's read copy (the products,
 * product_variants and history tables), which the fake writes directly, as products-service's sync would.
 * products-service's own tests cover the real service.
 */

class FakeProducts : ProductsClient {
    /** Approved product changes shops-service forwarded, in order. */
    val applied: MutableList<ApplyProductChange> = java.util.Collections.synchronizedList(mutableListOf())

    fun reset() = applied.clear()

    override fun applyChange(req: ApplyProductChange) {
        applied += req
    }
}

@Configuration
class FakeProductsConfig {
    @Bean
    @Primary
    fun fakeProducts(): FakeProducts = FakeProducts()
}

/**
 * The three products-service calls shops-service's tests use to set up a Selling listing: create a draft, send it for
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

    @PostMapping("/api/shop/submissions/{id}/actions/submit")
    fun submit(caller: Caller, @PathVariable id: Long): ApiResponse<Map<String, Any?>> {
        val shopId = context.writable(caller).id
        if (jdbc.update("UPDATE products SET review_status = 'REVIEWING' WHERE id = ? AND shop_id = ?", id, shopId) == 0) throw ApiException.notFound("Product")
        return ApiResponse.ok(view(id))
    }

    @PutMapping("/api/admin/products/{id}/decision")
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
