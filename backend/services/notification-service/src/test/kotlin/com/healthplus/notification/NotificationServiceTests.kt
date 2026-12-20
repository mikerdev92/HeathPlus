package com.healthplus.notification

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.notification.clients.ProductFacts
import com.healthplus.notification.clients.ShopInfo
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.request
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.test.assertEquals

/** The inbox, the Suggestion Box and product questions. Staff permissions are the gateway's (StaffRules). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(FakesConfig::class)
class NotificationServiceTests {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var shops: FakeShop
    @Autowired lateinit var products: FakeProducts
    @Autowired lateinit var orders: FakeOrders
    @Autowired lateinit var users: FakeUsers

    private val shop = 90L
    private val otherShop = 91L
    private val owner = 4001L
    private val otherOwner = 4005L
    private val buyer = 4002L
    private val stranger = 4003L
    private val admin = 9001L
    private val product = 300L

    @BeforeEach
    fun clean() {
        listOf("notification_reads", "notification_marks", "notifications", "product_questions", "thread_messages", "threads", "outbox_events")
            .forEach { jdbc.execute("DELETE FROM $it") }
        shops.shops.clear(); shops.audits.clear(); products.products.clear(); orders.items.clear(); users.names.clear()
        shops.shops[shop] = ShopInfo(shop, owner, "Kang Pharmacy", "Gao Min", "ACTIVE")
        shops.shops[otherShop] = ShopInfo(otherShop, otherOwner, "Other Shop", "Wu Lei", "ACTIVE")
        products.products[product] = ProductFacts(product, false, shop, "Vitamin D3", "SELLING")
        users.names[buyer] = "Li Na"
    }

    /** As the gateway forwards it: identity, and for shop pages the acting shop it resolved. */
    private fun call(
        method: HttpMethod, path: String, user: Long = owner, roles: String = "USER", body: Any? = null,
        acting: Long? = null, status: String = "ACTIVE", permissions: String? = null,
    ): ResultActionsDsl = mvc.request(method, path) {
        header("X-User-Id", user); header("X-User-Roles", roles)
        acting?.let { header("X-Acting-Shop-Id", it); header("X-Acting-Shop-Status", status) }
        permissions?.let { header("X-Acting-Permissions", it) }
        body?.let { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(it) }
    }

    private fun shopCall(method: HttpMethod, path: String, body: Any? = null, acting: Long = shop, status: String = "ACTIVE", permissions: String? = null) =
        call(method, path, if (acting == shop) owner else otherOwner, body = body, acting = acting, status = status, permissions = permissions)

    private fun staff(method: HttpMethod, path: String, body: Any? = null) = call(method, path, admin, "OPERATOR", body)

    private fun ResultActionsDsl.data(): JsonNode = json.readTree(andReturn().response.contentAsString)["data"]

    private fun send(vararg n: Map<String, Any?>) =
        mvc.request(HttpMethod.POST, "/internal/notifications") { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(n.toList()) }

    private fun notice(audience: String, type: String, userId: Long? = null, shopId: Long? = null, params: Map<String, String> = emptyMap(), link: String? = null, id: String = UUID.randomUUID().toString()) =
        mapOf("eventId" to id, "audience" to audience, "userId" to userId, "shopId" to shopId, "type" to type,
            "params" to json.writeValueAsString(params), "linkId" to link, "createdAt" to Instant.now().toString())

    private fun inbox(user: Long, query: String = ""): JsonNode = call(HttpMethod.GET, "/api/shop/notifications$query", user).andExpect { status { isOk() } }.data()

    private fun audits(): List<String> = jdbc.queryForList("SELECT body FROM outbox_events WHERE event_type = 'AUDIT' ORDER BY id", String::class.java)
        .map { json.readTree(it)["action"].asText() }

    @Test
    fun `notifications arrive once each, readers see their own and their shop's, and read marks work`() {
        val accepted = notice("USER", "ORDER_ACCEPTED", userId = buyer, params = mapOf("orderNo" to "N400001"), link = "11")
        send(accepted, notice("USER", "ORDER_SHIPPED", userId = buyer, params = mapOf("orderNo" to "N400001"), link = "11"),
            notice("SHOP", "ORDER_CANCELED_BY_BUYER", shopId = shop, params = mapOf("reason" to "Ordered twice"), link = "12"))
            .andExpect { status { isOk() }; jsonPath("$.data.written") { value(3) } }
        send(accepted).andExpect { jsonPath("$.data.written") { value(0) } }

        val mine = inbox(buyer)
        assertEquals(listOf("ORDER_SHIPPED", "ORDER_ACCEPTED"), mine["items"].map { it["type"].asText() })
        assertEquals("N400001", mine["items"][0]["params"]["orderNo"].asText())
        assertEquals("11", mine["items"][0]["linkId"].asText())
        assertEquals(2, mine["unread"].asInt())
        val shopSide = inbox(owner)
        assertEquals(listOf("ORDER_CANCELED_BY_BUYER"), shopSide["items"].map { it["type"].asText() })
        assertEquals("SHOP", shopSide["items"][0]["audience"].asText())

        // Nobody else sees them or can mark them.
        assertEquals(0, inbox(stranger)["total"].asInt())
        val id = mine["items"][0]["id"].asLong()
        call(HttpMethod.PUT, "/api/shop/notifications/$id/read", stranger).andExpect { status { isNotFound() } }

        // Read all up to an older id (a mark made offline): the newer one stays unread.
        call(HttpMethod.POST, "/api/shop/notifications/actions/read-all?upTo=${mine["items"][1]["id"].asLong()}", buyer).andExpect { jsonPath("$.data.count") { value(1) } }
        assertEquals(listOf(false, true), inbox(buyer)["items"].map { it["read"].asBoolean() })
        call(HttpMethod.PUT, "/api/shop/notifications/$id/read", buyer).andExpect { jsonPath("$.data.count") { value(0) } }
        assertEquals(0, inbox(buyer, "?unread=true")["total"].asInt())
        call(HttpMethod.GET, "/api/shop/notifications/unread", owner).andExpect { jsonPath("$.data.count") { value(1) } }
        assertEquals(0, inbox(owner, "?audience=USER")["total"].asInt())
        assertEquals(1, inbox(owner, "?audience=SHOP")["total"].asInt())

        // The staff inbox: staff only, each member's read state their own.
        send(notice("STAFF", "STAFF_SHOP_STOPPED", shopId = shop, link = "$shop"))
        call(HttpMethod.GET, "/api/admin/notifications", owner).andExpect { status { isForbidden() } }
        staff(HttpMethod.GET, "/api/admin/notifications").andExpect { jsonPath("$.data.items[0].type") { value("STAFF_SHOP_STOPPED") } }
        call(HttpMethod.POST, "/api/admin/notifications/actions/read-all", admin, "ADMIN").andExpect { jsonPath("$.data.count") { value(0) } }
        call(HttpMethod.GET, "/api/admin/notifications/unread", admin + 1, "OPERATOR").andExpect { jsonPath("$.data.count") { value(1) } }
        assertEquals(0, inbox(owner, "?audience=SHOP&unread=false")["items"].count { it["type"].asText() == "STAFF_SHOP_STOPPED" })
    }

    @Test
    fun `suggestion box - reviewed messages wait for the administration department`() {
        // A customer's Users conversation, started by a question (approved), then a second message still waiting.
        val q = call(HttpMethod.POST, "/api/shop/store/products/$product/questions", buyer, body = mapOf("content" to "Where is my order?")).data()["id"].asLong()
        staff(HttpMethod.PUT, "/api/admin/questions/$q/decision", mapOf("decision" to "APPROVED")).andExpect { status { isOk() } }
        val t = shopCall(HttpMethod.GET, "/api/shop/threads?channel=USERS").andExpect { jsonPath("$.data.page.total") { value(1) } }.data()["page"]["items"][0]
        val threadId = t["id"].asLong()
        jdbc.update("INSERT INTO thread_messages (thread_id, shop_id, sender, sender_name, body, review, created_at) VALUES (?, ?, 'OTHER', 'Li Na', 'Hello??', 'PENDING', CURRENT_TIMESTAMP)", threadId, shop)

        // The other side's pending message is hidden from the shop; another shop does not see the conversation at all.
        shopCall(HttpMethod.GET, "/api/shop/threads/$threadId/messages").andExpect { jsonPath("$.data.length()") { value(1) } }
        shopCall(HttpMethod.GET, "/api/shop/threads/$threadId/messages", acting = otherShop).andExpect { status { isNotFound() } }
        shopCall(HttpMethod.POST, "/api/shop/threads/$threadId/messages", mapOf("text" to "Hi"), acting = otherShop).andExpect { status { isNotFound() } }
        shopCall(HttpMethod.GET, "/api/shop/threads?channel=USERS", acting = otherShop).andExpect { jsonPath("$.data.page.total") { value(0) } }

        // Show more items: what this customer ordered from the shop (order-service).
        orders.bought(shop, "Li Na", "Vitamin D3")
        shopCall(HttpMethod.GET, "/api/shop/threads/$threadId/items").andExpect { jsonPath("$.data[0].name") { value("Vitamin D3") } }

        val sent = shopCall(HttpMethod.POST, "/api/shop/threads/$threadId/messages", mapOf("text" to "It ships today.")).andExpect {
            status { isCreated() }; jsonPath("$.data.review") { value("PENDING") }
        }.data()["id"].asLong()
        shopCall(HttpMethod.GET, "/api/shop/threads/$threadId").andExpect { jsonPath("$.data.status") { value("WAITING") } }
        shopCall(HttpMethod.GET, "/api/shop/threads?channel=USERS").andExpect { jsonPath("$.data.counts.WAITING") { value(1) } }
        mvc.request(HttpMethod.GET, "/internal/threads/pending?shopId=$shop").andExpect { jsonPath("$.success") { value(true) }; jsonPath("$.data") { value(2) } }

        staff(HttpMethod.GET, "/api/admin/messages").andExpect { jsonPath("$.data.total") { value(2) }; jsonPath("$.data.items[0].shopName") { value("Kang Pharmacy") } }
        val pending = jdbc.queryForList("SELECT id FROM thread_messages WHERE review = 'PENDING'", Long::class.java)
        staff(HttpMethod.PUT, "/api/admin/messages/decisions", mapOf("ids" to pending, "decision" to "APPROVED")).andExpect { jsonPath("$.data.succeeded.length()") { value(2) } }
        staff(HttpMethod.PUT, "/api/admin/messages/$sent/decision", mapOf("decision" to "APPROVED")).andExpect { status { isConflict() } }
        shopCall(HttpMethod.GET, "/api/shop/threads/$threadId").andExpect { jsonPath("$.data.status") { value("DISCUSSING") } }
        shopCall(HttpMethod.GET, "/api/shop/threads/$threadId/messages").andExpect { jsonPath("$.data.length()") { value(3) } }
        mvc.request(HttpMethod.GET, "/internal/threads/pending").andExpect { jsonPath("$.data") { value(0) } }

        // Company ↔ Administration Department: delivered at once; the department replies.
        val admin = shopCall(HttpMethod.POST, "/api/shop/threads", mapOf("purpose" to "Fee question", "content" to "Why the new fee?")).andExpect { status { isCreated() } }.data()["id"].asLong()
        staff(HttpMethod.POST, "/api/admin/threads/$admin/messages", mapOf("text" to "It covers packaging.")).andExpect { status { isCreated() } }
        shopCall(HttpMethod.GET, "/api/shop/threads/$admin/messages").andExpect { jsonPath("$.data.length()") { value(2) } }
        staff(HttpMethod.PUT, "/api/admin/threads/$admin/status", mapOf("status" to "COMPLETED")).andExpect { status { isOk() } }
        shopCall(HttpMethod.POST, "/api/shop/threads/$admin/messages", mapOf("text" to "Thanks")).andExpect { status { isConflict() } }

        // A shop-started Users ↔ Company conversation: Waiting, and its first message awaits approval.
        val started = shopCall(HttpMethod.POST, "/api/shop/threads", mapOf("purpose" to "Delivery delay", "content" to "Orders ship Monday.", "channel" to "USERS"))
            .andExpect { status { isCreated() }; jsonPath("$.data.status") { value("WAITING") } }.data()["id"].asLong()
        shopCall(HttpMethod.GET, "/api/shop/threads/$started/messages").andExpect { jsonPath("$.data[0].approved") { value(false) } }

        // Writing to management needs SERVICE_WRITE_FEEDBACK; answering customers SERVICE_RESPOND. A suspended shop only reads.
        shopCall(HttpMethod.POST, "/api/shop/threads", mapOf("purpose" to "Q", "content" to "Hello"), permissions = "SERVICE_RESPOND").andExpect { status { isForbidden() } }
        shopCall(HttpMethod.POST, "/api/shop/threads", mapOf("purpose" to "Q", "content" to "Hello", "channel" to "USERS"), permissions = "SERVICE_RESPOND").andExpect { status { isCreated() } }
        shopCall(HttpMethod.POST, "/api/shop/threads/$threadId/messages", mapOf("text" to "Later"), status = "SUSPENDED").andExpect { status { isForbidden() }; jsonPath("$.error.code") { value("SHOP_SUSPENDED") } }
        shopCall(HttpMethod.GET, "/api/shop/threads?channel=USERS", status = "SUSPENDED").andExpect { status { isOk() } }

        // Invalid input; LIKE wildcards in a search are matched literally.
        shopCall(HttpMethod.GET, "/api/shop/threads?channel=NOPE").andExpect { status { isBadRequest() }; jsonPath("$.success") { value(false) } }
        shopCall(HttpMethod.GET, "/api/shop/threads?channel=USERS&size=500").andExpect { status { isBadRequest() } }
        shopCall(HttpMethod.POST, "/api/shop/threads", mapOf("purpose" to "", "content" to "Hello")).andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("VALIDATION_FAILED") } }
        shopCall(HttpMethod.GET, "/api/shop/threads?channel=USERS&q=%25").andExpect { jsonPath("$.data.page.total") { value(0) } }
        shopCall(HttpMethod.GET, "/api/shop/threads").andExpect { status { isBadRequest() } }

        // shops-service hears of each change (History, the staff notification rules, admin-service's trail).
        assertEquals(listOf("QUESTION_ASK", "QUESTION_APPROVE", "MESSAGE_SEND", "MESSAGE_APPROVE", "MESSAGE_APPROVE"), audits().take(5))
        assert("THREAD_CREATE" in audits() && "MESSAGE_REPLY" in audits() && "THREAD_STATUS" in audits())
    }

    @Test
    fun `a shopper asks, the platform approves, the shop answers, and every shopper sees the answer`() {
        val asked = call(HttpMethod.POST, "/api/shop/store/products/$product/questions", buyer, body = mapOf("content" to "Can children take this?")).andExpect {
            status { isOk() }; jsonPath("$.data.mine") { value(true) }; jsonPath("$.data.userName") { value("Li Na") }; jsonPath("$.data.review") { value("PENDING") }
        }.data()
        val q = asked["id"].asLong()

        staff(HttpMethod.GET, "/api/admin/questions?review=PENDING").andExpect { jsonPath("$.data.total") { value(1) }; jsonPath("$.data.items[0].shopName") { value("Kang Pharmacy") } }
        staff(HttpMethod.GET, "/api/admin/messages?channel=USERS&review=PENDING").andExpect { jsonPath("$.data.total") { value(1) } }
        shopCall(HttpMethod.GET, "/api/shop/questions?open=true").andExpect { jsonPath("$.data.total") { value(0) } }
        call(HttpMethod.GET, "/api/shop/store/products/$product/questions", stranger).andExpect { jsonPath("$.data.total") { value(0) } }
        call(HttpMethod.GET, "/api/shop/store/products/$product/questions", buyer).andExpect { jsonPath("$.data.items[0].review") { value("PENDING") } }

        shopCall(HttpMethod.PUT, "/api/shop/questions/$q/answer", mapOf("answer" to "From 4 years.")).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("NOT_APPROVED") } }
        staff(HttpMethod.PUT, "/api/admin/questions/$q/decision", mapOf("decision" to "REJECTED")).andExpect { status { isBadRequest() } }
        staff(HttpMethod.PUT, "/api/admin/questions/$q/decision", mapOf("decision" to "APPROVED")).andExpect { jsonPath("$.data.review") { value("APPROVED") } }
        // Its Users ↔ Company message was decided with it.
        staff(HttpMethod.GET, "/api/admin/messages?channel=USERS&review=PENDING").andExpect { jsonPath("$.data.total") { value(0) } }
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE type = 'PRODUCT_QUESTION' AND shop_id = ?", Int::class.java, shop))

        shopCall(HttpMethod.GET, "/api/shop/questions?open=true").andExpect {
            jsonPath("$.data.total") { value(1) }; jsonPath("$.data.items[0].userAge") { value(30) }; jsonPath("$.data.items[0].productId") { value(product) }
        }
        shopCall(HttpMethod.GET, "/api/shop/questions", acting = otherShop).andExpect { jsonPath("$.data.total") { value(0) } }
        shopCall(HttpMethod.PUT, "/api/shop/questions/$q/answer", mapOf("answer" to "Mine."), acting = otherShop).andExpect { status { isNotFound() } }
        shopCall(HttpMethod.PUT, "/api/shop/questions/$q/status", mapOf("status" to "RESOLVED")).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("ANSWER_FIRST") } }
        shopCall(HttpMethod.PUT, "/api/shop/questions/$q/status", mapOf("status" to "DISCUSSING")).andExpect { jsonPath("$.data.status") { value("DISCUSSING") } }
        shopCall(HttpMethod.PUT, "/api/shop/questions/$q/answer", mapOf("answer" to "From 4 years, one drop a day.")).andExpect {
            status { isOk() }; jsonPath("$.data.status") { value("RESOLVED") }
        }
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE type = 'QUESTION_ANSWERED' AND user_id = ?", Int::class.java, buyer))
        call(HttpMethod.GET, "/api/shop/store/products/$product/questions", stranger).andExpect {
            jsonPath("$.data.total") { value(1) }; jsonPath("$.data.items[0].userName") { value("L***a") }; jsonPath("$.data.items[0].mine") { value(false) }
        }
        shopCall(HttpMethod.PUT, "/api/shop/questions/$q/status", mapOf("status" to "PENDING")).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("ALREADY_ANSWERED") } }

        // History → Comment (shops-service asks here).
        val from = Instant.now().minus(1, ChronoUnit.DAYS); val to = Instant.now().plus(1, ChronoUnit.DAYS)
        mvc.request(HttpMethod.GET, "/internal/questions/history?shopId=$shop&from=$from&to=$to&q=children").andExpect {
            jsonPath("$.data.total") { value(1) }; jsonPath("$.data.items[0].productName") { value("Vitamin D3") }; jsonPath("$.data.items[0].status") { value("RESOLVED") }
        }
        mvc.request(HttpMethod.GET, "/internal/questions/history?shopId=$shop&from=$from&to=$to&q=nothing").andExpect { jsonPath("$.data.total") { value(0) } }

        // A rejected question tells the asker why; only they see it.
        val q2 = call(HttpMethod.POST, "/api/shop/store/products/$product/questions", buyer, body = mapOf("content" to "Is it cheap elsewhere?")).data()["id"].asLong()
        staff(HttpMethod.PUT, "/api/admin/questions/decisions", mapOf("ids" to listOf(q2, 999999), "decision" to "REJECTED", "reason" to "Off topic"))
            .andExpect { jsonPath("$.data.succeeded.length()") { value(1) }; jsonPath("$.data.failed.999999") { value("NOT_FOUND") } }
        call(HttpMethod.GET, "/api/shop/store/products/$product/questions", buyer).andExpect { jsonPath("$.data.items[?(@.id == $q2)].rejectReason") { value("Off topic") } }
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE type = 'QUESTION_REJECTED' AND user_id = ?", Int::class.java, buyer))
    }

    @Test
    fun `asking has limits`() {
        call(HttpMethod.POST, "/api/shop/store/products/$product/questions", owner, body = mapOf("content" to "Is it vegan?"))
            .andExpect { status { isConflict() }; jsonPath("$.error.code") { value("OWN_SHOP") } }
        call(HttpMethod.POST, "/api/shop/store/products/999999/questions", buyer, body = mapOf("content" to "Anyone?")).andExpect { status { isNotFound() } }
        call(HttpMethod.POST, "/api/shop/store/products/$product/questions", buyer, body = mapOf("content" to " ")).andExpect { status { isBadRequest() } }
        repeat(20) { call(HttpMethod.POST, "/api/shop/store/products/$product/questions", buyer, body = mapOf("content" to "Question $it")).andExpect { status { isOk() } } }
        call(HttpMethod.POST, "/api/shop/store/products/$product/questions", buyer, body = mapOf("content" to "One more"))
            .andExpect { status { isTooManyRequests() }; jsonPath("$.error.code") { value("TOO_MANY_QUESTIONS") } }
    }
}
