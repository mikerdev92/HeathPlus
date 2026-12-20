package com.healthplus.shops

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.shops.domain.AuditRepository
import com.healthplus.shops.domain.DeliveryMethod
import com.healthplus.shops.domain.Feedback
import com.healthplus.shops.domain.FeedbackRepository
import com.healthplus.shops.domain.FeedbackSource
import com.healthplus.shops.domain.FeedbackStatus
import com.healthplus.shops.domain.Order
import com.healthplus.shops.domain.OrderEvent
import com.healthplus.shops.domain.OrderEventType
import com.healthplus.shops.domain.OrderItem
import com.healthplus.shops.domain.OrderRepository
import com.healthplus.shops.domain.OrderStatus
import com.healthplus.shops.domain.PaymentMethod
import com.healthplus.shops.domain.ProductKind
import com.healthplus.shops.domain.ProductRepository
import com.healthplus.shops.domain.ShopRepository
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
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.request
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Tables of V3 that point at shops, products or staff: emptied first. */
val FEATURE_TABLES = listOf(
    "product_images", "lowest_requests", "min_price_requests", "photo_requests", "trash_classes", "ads", "shop_notices",
    "classification_products", "shop_classifications", "bundle_items", "bundles", "preferentials", "price_reductions", "score_entries",
    "delivery_settings", "delivery_regions", "management_info", "product_daily_visits", "product_hourly_visits", "search_words",
    "staff_daily_work", "shop_hourly_visits", "shop_change_requests",
)

/** shops-service's old copies of the warehouse tables (warehouse-service's now; kept until the data move is checked). */
val WAREHOUSE_TABLES = listOf("order_refunds", "stock_receipts", "order_returns", "consign_entries", "consign_requests", "consignors")

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ShopApiTests {

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var caches: CacheManager
    @Autowired lateinit var shops: ShopRepository
    @Autowired lateinit var products: ProductRepository
    @Autowired lateinit var orders: OrderRepository
    @Autowired lateinit var feedback: FeedbackRepository
    @Autowired lateinit var audit: AuditRepository

    @MockBean lateinit var users: UserClient

    private val owner = 1001L
    private val other = 1002L

    @BeforeEach
    fun clean() {
        (FEATURE_TABLES + listOf(
            "audit_log", "thread_messages", "threads", "staff", "shop_roles", "product_questions", "feedback", "order_events",
            "order_items", "orders", "price_changes", "inventory_changes", "product_variants", "products", "shop_daily_visits", "shops",
        )).forEach { jdbc.execute("DELETE FROM $it") }
        FakeAdmin.reset()
        caches.cacheNames.forEach { caches.getCache(it)?.clear() }
        `when`(users.get(anyLong())).thenAnswer { UserDto(it.getArgument(0), "Li Wei", "19912345678", "ACTIVE") }
    }

    // ---- helpers ----

    private fun call(method: HttpMethod, path: String, user: Long? = owner, roles: String = "USER", body: Any? = null): ResultActionsDsl =
        mvc.request(method, path) {
            user?.let { header("X-User-Id", it) }
            header("X-User-Roles", roles)
            body?.let { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(it) }
        }

    private fun ResultActionsDsl.data(): JsonNode = json.readTree(andReturn().response.contentAsString)["data"]

    private fun shopId(user: Long = owner): Long = call(HttpMethod.GET, "/api/shop/me", user).andExpect { status { isOk() } }.data()["id"].asLong()

    /** Draft → submit → approve: a Selling listing with [stock]. */
    private fun approvedListing(name: String = "Vitamin C 1000mg", price: String = "59.00", stock: Int = 20, user: Long = owner): Long {
        shopId(user)
        val id = call(HttpMethod.POST, "/api/shop/submissions", user, body = mapOf("name" to name, "kind" to "VITAMIN", "currency" to "RMB", "price" to price, "stock" to stock))
            .andExpect { status { isCreated() } }.data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/submissions/$id/actions/submit", user).andExpect { status { isOk() }; jsonPath("$.data.reviewStatus") { value("REVIEWING") } }
        call(HttpMethod.PUT, "/api/admin/products/$id/decision", 1, "OPERATOR", body = mapOf("decision" to "APPROVED")).andExpect { status { isOk() }; jsonPath("$.data.listingStatus") { value("SELLING") } }
        return id
    }

    // ---- tests ----

    @Test
    fun `a new user gets a shop named after their profile`() {
        call(HttpMethod.GET, "/api/shop/me").andExpect {
            status { isOk() }
            jsonPath("$.data.name") { value("Li Wei's shop") }
            jsonPath("$.data.productsCurrent") { value(0) }
        }
        // Its built-in roles are staff-service's (StaffTests).
        assertEquals(1, shops.count())
    }

    @Test
    fun `admin endpoints need staff roles, shop endpoints need a signed-in user`() {
        call(HttpMethod.GET, "/api/admin/shops", roles = "USER").andExpect { status { isForbidden() } }
        call(HttpMethod.GET, "/api/admin/shops", roles = "").andExpect { status { isForbidden() } }
        call(HttpMethod.GET, "/api/admin/shops", roles = "OPERATOR").andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/me", user = null).andExpect { status { isUnauthorized() } }
        // Shop status changes are ADMIN only.
        val shop = shopId()
        call(HttpMethod.PUT, "/api/admin/shops/$shop/status", 9, "OPERATOR", mapOf("status" to "SUSPENDED")).andExpect { status { isForbidden() } }
    }

    @Test
    fun `a suspended shop can read but not change`() {
        val shop = shopId()
        call(HttpMethod.PUT, "/api/admin/shops/$shop/status", 9, "ADMIN", mapOf("status" to "SUSPENDED", "reason" to "Licence check")).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/operations").andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/operations/actions/resume").andExpect { status { isForbidden() }; jsonPath("$.error.code") { value("SHOP_SUSPENDED") } }
    }

    // The order flow (accept, deliver, arrive, cancel) is order-service's (OrdersTests there).

    @Test
    fun `changes are written to the audit trail`() {
        val shop = shopId()
        call(HttpMethod.PUT, "/api/admin/shops/$shop/status", 9, "ADMIN", mapOf("status" to "SUSPENDED", "reason" to "Licence check")).andExpect { status { isOk() } }
        call(HttpMethod.PUT, "/api/admin/shops/$shop/status", 9, "ADMIN", mapOf("status" to "ACTIVE")).andExpect { status { isOk() } }
        // Audit writes are asynchronous (after commit); wait briefly.
        val deadline = System.currentTimeMillis() + 5_000
        while (audit.count() < 2 && System.currentTimeMillis() < deadline) Thread.sleep(50)
        val actions = audit.findAll().map { it.action }
        assertEquals(2, actions.count { it == "SHOP_STATUS" }, "audit actions: $actions")
        assertNotNull(audit.findAll().first { it.action == "SHOP_STATUS" }.actorRoles)
        // Each entry also waits in the outbox for admin-service, which keeps the trail.
        val forwarded = jdbc.queryForList("SELECT body FROM outbox_events WHERE event_type = 'ADMIN_AUDIT'", String::class.java)
        assertEquals(2, forwarded.count { "\"action\":\"SHOP_STATUS\"" in it && "\"shopId\":$shop," in it }, forwarded.toString())
    }

    @Test
    fun `other services write account changes to the same audit trail`() {
        mvc.post("/internal/audit") {
            contentType = org.springframework.http.MediaType.APPLICATION_JSON
            content = """{"actorId":1,"actorRoles":"ADMIN","action":"ACCESS_CHANGED","entityType":"Account","entityId":"20","detail":"NONE -> OPERATOR"}"""
        }.andExpect { status { isOk() } }
        val deadline = System.currentTimeMillis() + 5_000
        while (audit.findAll().none { it.action == "ACCESS_CHANGED" } && System.currentTimeMillis() < deadline) Thread.sleep(50)
        val entry = audit.findAll().single { it.action == "ACCESS_CHANGED" }
        assertEquals("Account", entry.entityType)
        assertEquals("NONE -> OPERATOR", entry.detail)
        mvc.post("/internal/audit") {
            contentType = org.springframework.http.MediaType.APPLICATION_JSON
            content = """{"actorId":1,"action":"","entityType":"Account"}"""
        }.andExpect { status { isBadRequest() } }
    }

    @Test
    fun `invalid input is rejected with the standard error envelope`() {
        call(HttpMethod.GET, "/api/admin/changes?kind=NOPE", 9, "OPERATOR").andExpect { status { isBadRequest() }; jsonPath("$.success") { value(false) } }
        call(HttpMethod.GET, "/api/admin/changes?size=500", 9, "OPERATOR").andExpect { status { isBadRequest() } }
        call(HttpMethod.PUT, "/api/admin/changes/decisions", 9, "OPERATOR", mapOf("ids" to emptyList<Long>(), "decision" to "APPROVED")).andExpect {
            status { isBadRequest() }
            jsonPath("$.error.code") { value("VALIDATION_FAILED") }
        }
    }

    @Test
    fun `admin-service's settings - maintenance blocks shop changes but not reads`() {
        shopId()
        FakeAdmin.settings = com.healthplus.shops.settings.SettingsView(maintenanceMode = true, maintenanceMessage = "Back at 6", lowStockThreshold = 10, productsPermittedDefault = 300)
        call(HttpMethod.GET, "/api/shop/me").andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/submissions", body = mapOf("name" to "Zinc", "kind" to "VITAMIN", "currency" to "RMB"))
            .andExpect { status { isServiceUnavailable() }; jsonPath("$.error.code") { value("MAINTENANCE") } }

        // New shops get the configured product allowance.
        call(HttpMethod.GET, "/api/shop/me", other).andExpect { status { isOk() }; jsonPath("$.data.productsPermitted") { value(300) } }
        FakeAdmin.reset()
        call(HttpMethod.POST, "/api/shop/submissions", body = mapOf("name" to "Zinc", "kind" to "VITAMIN", "currency" to "RMB")).andExpect { status { isCreated() } }
    }
}
