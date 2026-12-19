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
import kotlin.test.assertTrue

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

    @Autowired lateinit var fake: FakeProducts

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
        fake.reset()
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

    /** What products-service sends when a shop asks to change [id]'s price. */
    private fun submitPrice(id: Long, shop: Long, price: String) {
        mvc.request(HttpMethod.POST, "/internal/changes") {
            contentType = MediaType.APPLICATION_JSON
            content = json.writeValueAsString(mapOf(
                "shopId" to shop, "actorId" to owner, "actorRoles" to "USER", "kind" to "LISTING_PRICE", "entityType" to "Listing",
                "entityId" to id, "summary" to "Price 59.00 → $price", "payload" to mapOf("price" to price, "priceNumber" to "FIL-1001"),
            ))
        }.andExpect { status { isOk() }; jsonPath("$.review") { value("PENDING") } }
    }

    @Test
    fun `a listing change from products-service waits for approval, then goes back to it to apply`() {
        val id = approvedListing()
        val shop = call(HttpMethod.GET, "/api/shop/me").data()["id"].asLong()
        submitPrice(id, shop, "49.50")
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE type = 'STAFF_CHANGE' AND shop_id = ?", Int::class.java, shop))
        // products-service shows waiting values on the listing from here.
        mvc.request(HttpMethod.GET, "/internal/changes/pending?shopId=$shop&entityType=Listing&ids=$id")
            .andExpect { jsonPath("$[0].payload") { value(org.hamcrest.Matchers.containsString("FIL-1001")) } }
        call(HttpMethod.GET, "/api/admin/changes?review=PENDING", 1, "OPERATOR").andExpect {
            jsonPath("$.data.items[0].payload.priceNumber") { value("FIL-1001") }
        }
        assertTrue(fake.applied.isEmpty())

        call(HttpMethod.POST, "/api/admin/changes/${pendingChangeId()}/decide", 1, "OPERATOR", mapOf("approved" to true))
            .andExpect { jsonPath("$.data.review") { value("APPROVED") } }
        val sent = fake.applied.single()
        assertEquals("LISTING_PRICE", sent.kind)
        assertEquals(id, sent.entityId)
        assertEquals(shop, sent.shopId)
        assertTrue(sent.payload.toString().contains("49.50"))
    }

    @Test
    fun `reject leaves the listing alone and notifies the shop`() {
        val id = approvedListing()
        val shop = call(HttpMethod.GET, "/api/shop/me").data()["id"].asLong()
        submitPrice(id, shop, "49.50")
        call(HttpMethod.POST, "/api/admin/changes/${pendingChangeId()}/decide", 1, "OPERATOR", mapOf("approved" to false, "reason" to "Too low"))
            .andExpect { jsonPath("$.data.review") { value("REJECTED") } }
        assertTrue(fake.applied.isEmpty())
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE type = 'CHANGE_REJECTED' AND shop_id = ?", Int::class.java, shop))
    }
}
