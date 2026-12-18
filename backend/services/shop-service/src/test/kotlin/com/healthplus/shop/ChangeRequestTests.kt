package com.healthplus.shop

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.shop.shop.UserClient
import com.healthplus.shop.shop.UserDto
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.mock.mockito.MockBean
import org.springframework.cache.CacheManager
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.request
import java.math.BigDecimal
import kotlin.test.assertEquals

/** Shop live writes wait for Administration Department approval before they apply. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = ["healthplus.shop.changes.gate=true"])
class ChangeRequestTests {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var caches: CacheManager
    @Autowired lateinit var products: com.healthplus.shop.domain.ProductRepository

    @MockBean lateinit var users: UserClient

    private val owner = 5401L

    @BeforeEach
    fun clean() {
        (FEATURE_TABLES + listOf(
            "notification_reads", "notification_marks", "notifications",
            "audit_log", "thread_messages", "threads", "staff", "shop_roles", "product_questions", "feedback", "order_events",
            "order_items", "orders", "price_changes", "inventory_changes", "product_variants", "products", "shop_daily_visits", "shops",
        )).forEach { jdbc.execute("DELETE FROM $it") }
        jdbc.update("UPDATE platform_settings SET maintenance_mode = 0, maintenance_message = NULL, low_stock_threshold = 5, products_permitted_default = 500")
        caches.cacheNames.forEach { caches.getCache(it)?.clear() }
        `when`(users.get(anyLong())).thenAnswer { UserDto(it.getArgument(0), "Li Wei", "19912345678", "ACTIVE") }
    }

    private fun call(method: HttpMethod, path: String, user: Long = owner, roles: String = "USER", body: Any? = null): ResultActionsDsl =
        mvc.request(method, path) {
            header("X-User-Id", user)
            header("X-User-Roles", roles)
            body?.let { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(it) }
        }

    private fun ResultActionsDsl.data(): JsonNode = json.readTree(andReturn().response.contentAsString)["data"]

    private fun approvedListing(price: String = "59.00", stock: Int = 20): Long {
        call(HttpMethod.GET, "/api/shop/me").andExpect { status { isOk() } }
        val id = call(HttpMethod.POST, "/api/shop/submissions", body = mapOf("name" to "Vitamin C 1000mg", "kind" to "VITAMIN", "currency" to "RMB", "price" to price, "stock" to stock))
            .andExpect { status { isCreated() } }.data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/submissions/$id/submit").andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/admin/products/$id/approve", 1, "OPERATOR").andExpect { status { isOk() } }
        return id
    }

    private fun pendingChangeId(): Long =
        call(HttpMethod.GET, "/api/admin/changes?review=PENDING", 1, "OPERATOR").andExpect { status { isOk() } }.data()["items"][0]["id"].asLong()

    @Test
    fun `listing price stays the old value until admin approves, then history is written`() {
        val id = approvedListing()
        val shop = call(HttpMethod.GET, "/api/shop/me").data()["id"].asLong()
        call(HttpMethod.PATCH, "/api/shop/listings/$id/price", body = mapOf("price" to "49.50")).andExpect {
            status { isOk() }
            jsonPath("$.data.review") { value("PENDING") }
            jsonPath("$.data.price") { value(59.0) }
        }
        call(HttpMethod.GET, "/api/shop/listings/$id").andExpect { jsonPath("$.data.product.price") { value(59.0) } }
        assertEquals(BigDecimal("59.00").compareTo(products.findById(id).get().price), 0)
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM price_changes WHERE product_id = ?", Int::class.java, id))
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE type = 'STAFF_CHANGE' AND shop_id = ?", Int::class.java, shop))

        val changeId = pendingChangeId()
        call(HttpMethod.POST, "/api/admin/changes/$changeId/decide", 1, "OPERATOR", mapOf("approved" to true))
            .andExpect { jsonPath("$.data.review") { value("APPROVED") } }

        call(HttpMethod.GET, "/api/shop/listings/$id").andExpect { jsonPath("$.data.product.price") { value(49.5) } }
        call(HttpMethod.GET, "/api/shop/listings/$id/price-history").andExpect {
            jsonPath("$.data.entries.total") { value(1) }
            jsonPath("$.data.lowered") { value(1) }
        }
    }

    @Test
    fun `listing inventory stays the old value until admin approves`() {
        val id = approvedListing()
        call(HttpMethod.PATCH, "/api/shop/listings/$id/inventory", body = mapOf("stock" to 0, "reason" to "Stock count")).andExpect {
            status { isOk() }
            jsonPath("$.data.review") { value("PENDING") }
            jsonPath("$.data.stock") { value(20) }
        }
        call(HttpMethod.PATCH, "/api/shop/listings/$id/inventory", body = mapOf("stock" to 3, "reason" to "")).andExpect { status { isBadRequest() } }
        call(HttpMethod.GET, "/api/shop/listings/$id/inventory-history").andExpect { jsonPath("$.data.entries.total") { value(1) } }

        val changeId = pendingChangeId()
        call(HttpMethod.POST, "/api/admin/changes/$changeId/decide", 1, "OPERATOR", mapOf("approved" to true))
            .andExpect { jsonPath("$.data.review") { value("APPROVED") } }
        call(HttpMethod.GET, "/api/shop/listings/$id").andExpect { jsonPath("$.data.product.stock") { value(0) } }
        call(HttpMethod.GET, "/api/shop/listings/$id/inventory-history").andExpect {
            jsonPath("$.data.entries.total") { value(2) }
            jsonPath("$.data.entries.items[0].reason") { value("INVENTORY_UPGRADE") }
        }
    }

    @Test
    fun `reject leaves live values unchanged and notifies the shop`() {
        val id = approvedListing()
        val shop = call(HttpMethod.GET, "/api/shop/me").data()["id"].asLong()
        call(HttpMethod.PATCH, "/api/shop/listings/$id/price", body = mapOf("price" to "49.50")).andExpect { jsonPath("$.data.review") { value("PENDING") } }
        val changeId = pendingChangeId()
        call(HttpMethod.POST, "/api/admin/changes/$changeId/decide", 1, "OPERATOR", mapOf("approved" to false, "reason" to "Too low"))
            .andExpect { jsonPath("$.data.review") { value("REJECTED") } }
        call(HttpMethod.GET, "/api/shop/listings/$id").andExpect { jsonPath("$.data.product.price") { value(59.0) } }
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM price_changes WHERE product_id = ?", Int::class.java, id))
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE type = 'CHANGE_REJECTED' AND shop_id = ?", Int::class.java, shop))
    }

    @Test
    fun `product edit details stay visible on the listing while they wait for approval`() {
        val id = approvedListing()
        call(HttpMethod.PUT, "/api/shop/listings/$id", body = mapOf(
            "currency" to "RMB",
            "priceNumber" to "FIL-1001",
            "priceApprovalNumber" to "APR-9",
            "priceApprovalDate" to "2026-03-01",
            "price" to "59.00",
            "stock" to 20,
        )).andExpect {
            jsonPath("$.data.product.review") { value("PENDING") }
            jsonPath("$.data.details.priceNumber") { value("FIL-1001") }
            jsonPath("$.data.details.priceApprovalNumber") { value("APR-9") }
            jsonPath("$.data.details.priceApprovalDate") { value("2026-03-01") }
        }
        call(HttpMethod.GET, "/api/shop/listings/$id").andExpect {
            jsonPath("$.data.details.priceNumber") { value("FIL-1001") }
            jsonPath("$.data.details.priceApprovalNumber") { value("APR-9") }
            jsonPath("$.data.details.priceApprovalDate") { value("2026-03-01") }
        }
        assertEquals(null, products.findById(id).get().priceNo)
        call(HttpMethod.GET, "/api/admin/changes?review=PENDING", 1, "OPERATOR").andExpect {
            jsonPath("$.data.items[0].payload.priceNumber") { value("FIL-1001") }
        }
    }

    @Test
    fun `price below the minimum is refused before it is queued`() {
        val id = approvedListing()
        products.findById(id).get().also { it.minPrice = BigDecimal("50.00"); products.save(it) }
        call(HttpMethod.PATCH, "/api/shop/listings/$id/price", body = mapOf("price" to "40.00")).andExpect {
            status { isBadRequest() }
            jsonPath("$.error.code") { value("BELOW_MIN_PRICE") }
        }
        call(HttpMethod.GET, "/api/admin/changes?review=PENDING", 1, "OPERATOR").andExpect { jsonPath("$.data.total") { value(0) } }
    }
}
