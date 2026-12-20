package com.healthplus.shops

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
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.request
import java.time.Instant
import kotlin.test.assertEquals

/**
 * What order-service sends shops-service: the read copy of orders (statistics, Home, History read it), what order
 * changes mean for the shop (each applied once), and the shop facts it asks for.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OrderCopyTests {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var caches: CacheManager

    @MockBean lateinit var users: UserClient

    private val owner = 6101L
    private val buyer = 6102L

    @BeforeEach
    fun clean() {
        (WAREHOUSE_TABLES + FEATURE_TABLES + listOf(
            "applied_order_effects", "notification_reads", "notification_marks", "notifications", "return_requests", "audit_log",
            "feedback", "order_events", "order_items", "orders", "staff", "shop_roles", "shops",
        )).forEach { jdbc.execute("DELETE FROM $it") }
        caches.cacheNames.forEach { caches.getCache(it)?.clear() }
        `when`(users.get(anyLong())).thenAnswer { UserDto(it.getArgument(0), "Wang Fang", "19912345678", "ACTIVE") }
    }

    private fun call(method: HttpMethod, path: String, body: Any? = null, user: Long? = owner): ResultActionsDsl =
        mvc.request(method, path) {
            user?.let { header("X-User-Id", it); header("X-User-Roles", "USER") }
            body?.let { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(it) }
        }

    private fun shopId(): Long = json.readTree(call(HttpMethod.GET, "/api/shop/me").andExpect { status { isOk() } }.andReturn().response.contentAsString)["data"]["id"].asLong()

    private fun snapshot(shop: Long, id: Long, status: String, version: Long, events: List<Map<String, Any?>>, quantity: Int = 2) = mapOf(
        "id" to id, "shopId" to shop, "orderNo" to "S$id", "status" to status, "badges" to null, "clientName" to "Dana", "contactName" to "Dana",
        "contactPhone" to "19911112222", "contactPhone2" to null, "address" to "Road 9", "country" to "China", "province" to null, "city" to null,
        "district" to null, "building" to null, "adminInfo" to null, "additionalInfo" to null, "reason" to null, "paymentMethod" to "WECHAT",
        "paid" to true, "deliveryMethod" to "EXPRESS", "salesPrice" to 40, "deliveryFee" to 8, "itemCount" to quantity, "hasPreferential" to false,
        "hasBundle" to false, "createdAt" to Instant.now(), "updatedAt" to Instant.now(), "acceptedAt" to null, "deliveryRequestAt" to Instant.now(),
        "arrivedAt" to null, "canceledAt" to null, "currency" to "RMB", "delivererId" to null, "region" to null, "clientUsername" to null,
        "buyerUserId" to buyer, "reviewedAt" to null, "printedAt" to null, "printCount" to 0, "packedAt" to null, "packedBy" to null,
        "shipmentNo" to null, "refundedAmount" to 0, "delivererName" to null, "shippingCost" to null, "shippingCostEntered" to false,
        "version" to version,
        "items" to listOf(mapOf(
            "id" to id * 10, "productId" to 999_999, "productNo" to "P1", "productName" to "Fish oil", "kind" to "VITAMIN", "inventoryId" to "INV1",
            "quantity" to quantity, "unitPrice" to 20, "preferential" to false, "returnedQuantity" to 0,
        )),
        "events" to events,
    )

    private fun event(id: Long, type: String) = mapOf("id" to id, "type" to type, "note" to null, "createdAt" to Instant.now())

    @Test
    fun `order snapshots replace the copy unless it is newer, and the other rows are upserted`() {
        val shop = shopId()
        call(HttpMethod.POST, "/internal/orders/sync", mapOf("orders" to listOf(snapshot(shop, 501, "NOT_PROCESSED", 0, listOf(event(1, "CREATED"))))), null)
            .andExpect { status { isOk() } }
        call(HttpMethod.POST, "/internal/orders/sync", mapOf("orders" to listOf(snapshot(shop, 501, "ACCEPTED", 1, listOf(event(1, "CREATED"), event(2, "ACCEPTED"))))), null)
            .andExpect { status { isOk() } }
        // A late, older snapshot changes nothing.
        call(HttpMethod.POST, "/internal/orders/sync", mapOf("orders" to listOf(snapshot(shop, 501, "NOT_PROCESSED", 0, listOf(event(1, "CREATED")), quantity = 9))), null)
            .andExpect { status { isOk() } }
        assertEquals("ACCEPTED", jdbc.queryForObject("SELECT status FROM orders WHERE id = 501", String::class.java))
        assertEquals(2, jdbc.queryForObject("SELECT quantity FROM order_items WHERE order_id = 501", Int::class.java))
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM order_events WHERE order_id = 501", Int::class.java))
        // The product may be gone from the products copy: the line keeps it.
        assertEquals(999_999L, jdbc.queryForObject("SELECT product_id FROM order_items WHERE order_id = 501", Long::class.java))

        val now = Instant.now()
        val review = mapOf(
            "id" to 71, "shopId" to shop, "source" to "PRODUCT", "productId" to 999_999, "productNo" to "P1", "productName" to "Fish oil", "kind" to "VITAMIN",
            "orderNo" to "S501", "userName" to "Dana", "rating" to 4, "explainScore" to 4, "priceScore" to 4, "deliveryScore" to 4, "content" to "Good",
            "photos" to 0, "paidPrice" to 40, "status" to "UNDER_REVIEW", "rejectReason" to null, "createdAt" to now, "moderatedAt" to null, "moderatedBy" to null,
        )
        val refund = mapOf("id" to 81, "shopId" to shop, "orderId" to 501, "orderNo" to "S501", "items" to "Fish oil ×1", "quantity" to 1, "amount" to 20,
            "reason" to "Broken", "held" to false, "createdBy" to null, "createdAt" to now)
        val request = mapOf("id" to 91, "shopId" to shop, "orderId" to 501, "userId" to buyer, "lines" to "5010:1", "items" to "Fish oil ×1", "amount" to 20,
            "reason" to "Broken", "status" to "PENDING", "createdAt" to now, "shopNote" to null, "decidedAt" to null, "decidedBy" to null)
        call(HttpMethod.POST, "/internal/orders/sync", mapOf("feedback" to listOf(review), "refunds" to listOf(refund), "returnRequests" to listOf(request)), null)
            .andExpect { status { isOk() } }
        call(HttpMethod.POST, "/internal/orders/sync", mapOf("feedback" to listOf(review + ("status" to "APPROVED")), "returnRequests" to listOf(request + ("status" to "APPROVED"))), null)
            .andExpect { status { isOk() } }
        assertEquals("APPROVED", jdbc.queryForObject("SELECT status FROM feedback WHERE id = 71", String::class.java))
        assertEquals("APPROVED", jdbc.queryForObject("SELECT status FROM return_requests WHERE id = 91", String::class.java))
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM order_refunds", Int::class.java))
    }

    @Test
    fun `order effects apply once each, and order-service gets the shop facts it asks for`() {
        val shop = shopId()
        val facts = mapOf("id" to 601, "shopId" to shop, "orderNo" to "S601", "salesPrice" to 120, "buyerUserId" to buyer,
            "items" to listOf(mapOf("id" to 6010, "productId" to 1, "productNo" to "P1", "productName" to "Fish oil", "kind" to "VITAMIN", "quantity" to 2, "unitPrice" to 60)))
        val score = mapOf("eventId" to "e-1", "kind" to "SCORE", "at" to Instant.now(), "order" to facts, "reason" to "ORDER")
        repeat(2) { call(HttpMethod.POST, "/internal/order-effects", score, null).andExpect { status { isOk() } } }
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM score_entries WHERE shop_id = ?", Int::class.java, shop))
        assertEquals(12, jdbc.queryForObject("SELECT points FROM score_entries WHERE shop_id = ?", Int::class.java, shop))

        // Held returns are warehouse-service's (order-service sends them there): one that still arrives here changes nothing.
        call(HttpMethod.POST, "/internal/order-effects", mapOf("eventId" to "e-2", "kind" to "HOLD_RETURNS", "at" to Instant.now(), "order" to facts,
            "lines" to mapOf("6010" to 1), "reason" to "Late"), null).andExpect { status { isOk() } }
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM order_returns WHERE order_id = 601", Int::class.java))

        call(HttpMethod.POST, "/internal/order-effects", mapOf("eventId" to "e-3", "kind" to "NOTIFY_USER", "at" to Instant.now(), "targetId" to buyer,
            "notice" to "ORDER_RETURNED", "params" to mapOf("orderNo" to "S601"), "linkId" to 601), null).andExpect { status { isOk() } }
        // Sent on to notification-service, which keeps the inbox.
        jdbc.notices(json).last().let { assertEquals("ORDER_RETURNED", it["type"].asText()); assertEquals(buyer, it["userId"].asLong()) }

        call(HttpMethod.GET, "/internal/shops/names?ids=$shop,123456", user = null).andExpect { jsonPath("$.data.length()") { value(1) }; jsonPath("$.data[0].id") { value(shop) } }
        call(HttpMethod.GET, "/internal/shops/$shop/order-settings", user = null).andExpect {
            status { isOk() }
            jsonPath("$.data.packingRequired") { value(false) }
            jsonPath("$.data.regions") { isArray() }
        }
        call(HttpMethod.GET, "/internal/shops/$shop", user = null).andExpect { jsonPath("$.data.ownerUserId") { value(owner) } }
    }
}
