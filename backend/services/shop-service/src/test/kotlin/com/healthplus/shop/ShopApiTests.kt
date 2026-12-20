package com.healthplus.shop

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.shop.domain.AuditRepository
import com.healthplus.shop.domain.DeliveryMethod
import com.healthplus.shop.domain.Feedback
import com.healthplus.shop.domain.FeedbackRepository
import com.healthplus.shop.domain.FeedbackSource
import com.healthplus.shop.domain.FeedbackStatus
import com.healthplus.shop.domain.MessageReview
import com.healthplus.shop.domain.MessageSender
import com.healthplus.shop.domain.Order
import com.healthplus.shop.domain.OrderEvent
import com.healthplus.shop.domain.OrderEventType
import com.healthplus.shop.domain.OrderItem
import com.healthplus.shop.domain.OrderRepository
import com.healthplus.shop.domain.OrderStatus
import com.healthplus.shop.domain.PaymentMethod
import com.healthplus.shop.domain.ProductKind
import com.healthplus.shop.domain.ProductRepository
import com.healthplus.shop.domain.ShopRepository
import com.healthplus.shop.domain.SuggestionThread
import com.healthplus.shop.domain.ThreadChannel
import com.healthplus.shop.domain.ThreadMessage
import com.healthplus.shop.domain.ThreadMessageRepository
import com.healthplus.shop.domain.ThreadRepository
import com.healthplus.shop.domain.ThreadStatus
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
    @Autowired lateinit var threads: ThreadRepository
    @Autowired lateinit var messages: ThreadMessageRepository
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
        call(HttpMethod.POST, "/api/shop/submissions/$id/submit", user).andExpect { status { isOk() }; jsonPath("$.data.reviewStatus") { value("REVIEWING") } }
        call(HttpMethod.POST, "/api/admin/products/$id/approve", 1, "OPERATOR").andExpect { status { isOk() }; jsonPath("$.data.listingStatus") { value("SELLING") } }
        return id
    }

    /** A Suggestion Box conversation of [shop] (users channel). */
    private fun thread(shop: Long, title: String = "Late delivery"): Long {
        val now = Instant.now()
        val t = threads.save(SuggestionThread(shop, ThreadChannel.USERS, ThreadStatus.DISCUSSING, title, "Chen Jing", MessageSender.OTHER, "Chen Jing", now, "Where is my order?", 1, now))
        messages.save(ThreadMessage(t.id!!, shop, MessageSender.OTHER, "Chen Jing", "Where is my order?", MessageReview.APPROVED, createdAt = now))
        return t.id!!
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
    fun `a shop cannot see or change another shop's data`() {
        val id = thread(shopId())
        shopId(other)
        call(HttpMethod.GET, "/api/shop/threads/$id/messages", other).andExpect { status { isNotFound() } }
        call(HttpMethod.POST, "/api/shop/threads/$id/messages", other, body = mapOf("text" to "Hi")).andExpect { status { isNotFound() } }
        call(HttpMethod.GET, "/api/shop/threads?channel=USERS", other).andExpect { jsonPath("$.data.page.total") { value(0) } }
    }

    @Test
    fun `admin endpoints need staff roles, shop endpoints need a signed-in user`() {
        call(HttpMethod.GET, "/api/admin/shops", roles = "USER").andExpect { status { isForbidden() } }
        call(HttpMethod.GET, "/api/admin/shops", roles = "").andExpect { status { isForbidden() } }
        call(HttpMethod.GET, "/api/admin/shops", roles = "OPERATOR").andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/me", user = null).andExpect { status { isUnauthorized() } }
        // Shop status changes are ADMIN only.
        val shop = shopId()
        call(HttpMethod.PATCH, "/api/admin/shops/$shop/status", 9, "OPERATOR", mapOf("status" to "SUSPENDED")).andExpect { status { isForbidden() } }
    }

    @Test
    fun `a suspended shop can read but not change`() {
        val shop = shopId()
        val id = thread(shop)
        call(HttpMethod.PATCH, "/api/admin/shops/$shop/status", 9, "ADMIN", mapOf("status" to "SUSPENDED", "reason" to "Licence check")).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/threads?channel=USERS").andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/threads/$id/messages", body = mapOf("text" to "It ships today.")).andExpect { status { isForbidden() }; jsonPath("$.error.code") { value("SHOP_SUSPENDED") } }
    }

    // The order flow (accept, deliver, arrive, cancel) is order-service's (OrdersTests there).

    @Test
    fun `suggestion box - reviewed messages wait for the administration department`() {
        val shop = shopId()
        val now = Instant.now()
        val t = threads.save(
            SuggestionThread(shop, ThreadChannel.USERS, ThreadStatus.DISCUSSING, "Late delivery", "Chen Jing", MessageSender.OTHER, "Chen Jing", now, "Where is my order?", 1, now),
        )
        messages.save(ThreadMessage(t.id!!, shop, MessageSender.OTHER, "Chen Jing", "Where is my order?", MessageReview.APPROVED, createdAt = now))
        messages.save(ThreadMessage(t.id!!, shop, MessageSender.OTHER, "Chen Jing", "Hello??", MessageReview.PENDING, createdAt = now))

        // The other side's pending message is hidden from the shop.
        call(HttpMethod.GET, "/api/shop/threads/${t.id}/messages").andExpect { jsonPath("$.data.length()") { value(1) } }

        val sent = call(HttpMethod.POST, "/api/shop/threads/${t.id}/messages", body = mapOf("text" to "It ships today.")).andExpect {
            status { isCreated() }
            jsonPath("$.data.review") { value("PENDING") }
        }.data()["id"].asLong()
        call(HttpMethod.GET, "/api/shop/threads/${t.id}").andExpect { jsonPath("$.data.status") { value("WAITING") } }
        call(HttpMethod.GET, "/api/shop/threads?channel=USERS").andExpect { jsonPath("$.data.counts.WAITING") { value(1) } }

        call(HttpMethod.GET, "/api/admin/messages", 9, "OPERATOR").andExpect { jsonPath("$.data.total") { value(2) } }
        call(HttpMethod.POST, "/api/admin/messages/bulk/approve", 9, "OPERATOR", mapOf("ids" to messages.findAll().filter { it.review == MessageReview.PENDING }.map { it.id }))
            .andExpect { jsonPath("$.data.succeeded.length()") { value(2) } }
        call(HttpMethod.POST, "/api/admin/messages/$sent/approve", 9, "OPERATOR").andExpect { status { isConflict() } }
        call(HttpMethod.GET, "/api/shop/threads/${t.id}").andExpect { jsonPath("$.data.status") { value("DISCUSSING") } }
        call(HttpMethod.GET, "/api/shop/threads/${t.id}/messages").andExpect { jsonPath("$.data.length()") { value(3) } }

        // Company ↔ Administration Department: delivered at once; the department replies.
        val admin = call(HttpMethod.POST, "/api/shop/threads", body = mapOf("purpose" to "Fee question", "content" to "Why the new fee?")).andExpect { status { isCreated() } }.data()["id"].asLong()
        call(HttpMethod.POST, "/api/admin/threads/$admin/messages", 9, "OPERATOR", mapOf("text" to "It covers packaging.")).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/threads/$admin/messages").andExpect { jsonPath("$.data.length()") { value(2) } }
        call(HttpMethod.PATCH, "/api/admin/threads/$admin/status", 9, "OPERATOR", mapOf("status" to "COMPLETED")).andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/threads/$admin/messages", body = mapOf("text" to "Thanks")).andExpect { status { isConflict() } }

        // A shop-started Users ↔ Company conversation: Waiting, and its first message awaits approval.
        val started = call(HttpMethod.POST, "/api/shop/threads", body = mapOf("purpose" to "Delivery delay", "content" to "Orders ship Monday.", "channel" to "USERS"))
            .andExpect { status { isCreated() }; jsonPath("$.data.status") { value("WAITING") }; jsonPath("$.data.channel") { value("USERS") } }
            .data()["id"].asLong()
        call(HttpMethod.GET, "/api/shop/threads/$started/messages").andExpect {
            jsonPath("$.data.length()") { value(1) }
            jsonPath("$.data[0].approved") { value(false) }
        }
    }

    @Test
    fun `changes are written to the audit trail`() {
        val shop = shopId()
        call(HttpMethod.PATCH, "/api/admin/shops/$shop/status", 9, "ADMIN", mapOf("status" to "SUSPENDED", "reason" to "Licence check")).andExpect { status { isOk() } }
        call(HttpMethod.PATCH, "/api/admin/shops/$shop/status", 9, "ADMIN", mapOf("status" to "ACTIVE")).andExpect { status { isOk() } }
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
        val shop = shopId()
        call(HttpMethod.GET, "/api/shop/threads?channel=NOPE").andExpect { status { isBadRequest() }; jsonPath("$.success") { value(false) } }
        call(HttpMethod.GET, "/api/shop/threads?channel=USERS&size=500").andExpect { status { isBadRequest() } }
        call(HttpMethod.POST, "/api/shop/threads", body = mapOf("purpose" to "", "content" to "Hello")).andExpect {
            status { isBadRequest() }
            jsonPath("$.error.code") { value("VALIDATION_FAILED") }
        }
        // LIKE wildcards in a search are matched literally.
        thread(shop, "Plain mask")
        call(HttpMethod.GET, "/api/shop/threads?channel=USERS&q=%25").andExpect { jsonPath("$.data.page.total") { value(0) } }
    }

    @Test
    fun `admin-service's settings - maintenance blocks shop changes but not reads`() {
        shopId()
        FakeAdmin.settings = com.healthplus.shop.settings.SettingsView(maintenanceMode = true, maintenanceMessage = "Back at 6", lowStockThreshold = 10, productsPermittedDefault = 300)
        call(HttpMethod.GET, "/api/shop/me").andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/submissions", body = mapOf("name" to "Zinc", "kind" to "VITAMIN", "currency" to "RMB"))
            .andExpect { status { isServiceUnavailable() }; jsonPath("$.error.code") { value("MAINTENANCE") } }

        // New shops get the configured product allowance.
        call(HttpMethod.GET, "/api/shop/me", other).andExpect { status { isOk() }; jsonPath("$.data.productsPermitted") { value(300) } }
        FakeAdmin.reset()
        call(HttpMethod.POST, "/api/shop/submissions", body = mapOf("name" to "Zinc", "kind" to "VITAMIN", "currency" to "RMB")).andExpect { status { isCreated() } }
    }
}
