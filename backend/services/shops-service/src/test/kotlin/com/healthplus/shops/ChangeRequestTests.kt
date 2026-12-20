package com.healthplus.shops

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.shops.shop.UserClient
import com.healthplus.shops.shop.UserDto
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
    @Autowired lateinit var products: com.healthplus.shops.domain.ProductRepository

    @Autowired lateinit var fake: FakeProducts

    @MockBean lateinit var users: UserClient

    private val owner = 5401L

    @BeforeEach
    fun clean() {
        (FEATURE_TABLES + listOf(
            "audit_log", "staff", "shop_roles", "feedback", "order_events",
            "order_items", "orders", "price_changes", "inventory_changes", "product_variants", "products", "shops",
        )).forEach { jdbc.execute("DELETE FROM $it") }
        FakeAdmin.reset()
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
        call(HttpMethod.POST, "/api/shop/submissions/$id/actions/submit").andExpect { status { isOk() } }
        call(HttpMethod.PUT, "/api/admin/products/$id/decision", 1, "OPERATOR", body = mapOf("decision" to "APPROVED")).andExpect { status { isOk() } }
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
        }.andExpect { status { isOk() }; jsonPath("$.data.review") { value("PENDING") } }
    }

    @Test
    fun `a listing change from products-service waits for approval, then goes back to it to apply`() {
        val id = approvedListing()
        val shop = call(HttpMethod.GET, "/api/shop/me").data()["id"].asLong()
        submitPrice(id, shop, "49.50")
        assertEquals(1, jdbc.notices(json).count { it["type"].asText() == "STAFF_CHANGE" && it["shopId"].asLong() == shop })
        // products-service shows waiting values on the listing from here.
        mvc.request(HttpMethod.GET, "/internal/changes/pending?shopId=$shop&entityType=Listing&ids=$id")
            .andExpect { jsonPath("$.data[0].payload") { value(org.hamcrest.Matchers.containsString("FIL-1001")) } }
        call(HttpMethod.GET, "/api/admin/changes?review=PENDING", 1, "OPERATOR").andExpect {
            jsonPath("$.data.items[0].payload.priceNumber") { value("FIL-1001") }
        }
        // A page of one kind, or every kind but one (the Changes page leaves order service requests to their own page).
        call(HttpMethod.GET, "/api/admin/changes?review=PENDING&kind=LISTING_PRICE", 1, "OPERATOR").andExpect { jsonPath("$.data.total") { value(1) } }
        call(HttpMethod.GET, "/api/admin/changes?review=PENDING&exceptKind=LISTING_PRICE", 1, "OPERATOR").andExpect { jsonPath("$.data.total") { value(0) } }
        call(HttpMethod.GET, "/api/admin/changes?review=PENDING&exceptKind=ORDER_AWAIT_SERVICE", 1, "OPERATOR").andExpect { jsonPath("$.data.total") { value(1) } }
        assertTrue(fake.applied.isEmpty())

        call(HttpMethod.PUT, "/api/admin/changes/${pendingChangeId()}/decision", 1, "OPERATOR", mapOf("decision" to "APPROVED"))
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
        call(HttpMethod.PUT, "/api/admin/changes/${pendingChangeId()}/decision", 1, "OPERATOR", mapOf("decision" to "REJECTED", "reason" to "Too low"))
            .andExpect { jsonPath("$.data.review") { value("REJECTED") } }
        assertTrue(fake.applied.isEmpty())
        assertEquals(1, jdbc.notices(json).count { it["type"].asText() == "CHANGE_REJECTED" && it["shopId"].asLong() == shop })
    }
}
