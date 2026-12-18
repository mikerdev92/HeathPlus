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
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.request
import java.time.LocalDate
import kotlin.test.assertEquals

/** Product Q&A: a shopper asks, admin approves, then the shop (or staff with PRODUCT_QA) answers. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class QuestionTests {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var caches: CacheManager

    @MockBean lateinit var users: UserClient

    private val owner = 5301L
    private val buyer = 5302L
    private val other = 5303L
    private val clerk = 5304L

    @BeforeEach
    fun clean() {
        (listOf("shop_team_members", "shop_about") + WAREHOUSE_TABLES + FEATURE_TABLES + listOf(
            "notification_reads", "notification_marks", "notifications",
            "audit_log", "thread_messages", "threads", "staff", "shop_roles", "product_questions", "feedback", "order_events",
            "order_items", "orders", "price_changes", "inventory_changes", "product_variants", "products", "shop_daily_visits", "shops",
        )).forEach { jdbc.execute("DELETE FROM $it") }
        jdbc.update("UPDATE platform_settings SET maintenance_mode = 0, maintenance_message = NULL")
        caches.cacheNames.forEach { caches.getCache(it)?.clear() }
        `when`(users.get(anyLong())).thenAnswer {
            val id = it.getArgument<Long>(0)
            UserDto(id, if (id == buyer) "Li Na" else "Wang Fang", "19912345678", "ACTIVE", if (id == clerk) "clerk.qa" else null,
                birthday = LocalDate.now().minusYears(30).minusDays(1))
        }
    }

    private fun call(method: HttpMethod, path: String, user: Long = owner, shop: Long? = null, body: Any? = null, roles: String = "USER"): ResultActionsDsl =
        mvc.request(method, path) {
            header("X-User-Id", user)
            header("X-User-Roles", roles)
            shop?.let { header("X-Shop-Id", it) }
            body?.let { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(it) }
        }

    private fun ResultActionsDsl.data(): JsonNode = json.readTree(andReturn().response.contentAsString)["data"]

    private fun product(): Pair<Long, Long> {
        val shop = call(HttpMethod.GET, "/api/shop/me").data()["id"].asLong()
        val id = call(HttpMethod.POST, "/api/shop/submissions", body = mapOf("name" to "Vitamin D3", "kind" to "VITAMIN", "currency" to "RMB", "price" to "39.00", "stock" to 20))
            .andExpect { status { isCreated() } }.data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/submissions/$id/submit").andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/admin/products/$id/approve", 1, roles = "OPERATOR").andExpect { status { isOk() } }
        return shop to id
    }

    private fun ask(product: Long, text: String, user: Long = buyer) = call(HttpMethod.POST, "/api/shop/store/products/$product/questions", user, body = mapOf("content" to text))

    @Test
    fun `a shopper asks, the shop answers, and every shopper sees the answer`() {
        val (shop, product) = product()
        val asked = ask(product, "Can children take this?").andExpect {
            status { isOk() }; jsonPath("$.data.mine") { value(true) }; jsonPath("$.data.userName") { value("Li Na") }
            jsonPath("$.data.review") { value("PENDING") }
        }.data()
        val q = asked["id"].asLong()

        // Admin sees it; the shop does not, until it is approved. Other shoppers do not see it until it is answered.
        call(HttpMethod.GET, "/api/admin/questions?review=PENDING", 1, roles = "OPERATOR").andExpect { jsonPath("$.data.total") { value(1) } }
        call(HttpMethod.GET, "/api/admin/messages?channel=USERS&review=PENDING", 1, roles = "OPERATOR").andExpect { jsonPath("$.data.total") { value(1) } }
        call(HttpMethod.GET, "/api/shop/questions?open=true").andExpect { jsonPath("$.data.total") { value(0) } }
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE type = 'PRODUCT_QUESTION' AND shop_id = ?", Int::class.java, shop))
        call(HttpMethod.GET, "/api/shop/store/products/$product/questions", other).andExpect { jsonPath("$.data.total") { value(0) } }
        call(HttpMethod.GET, "/api/shop/store/products/$product/questions", buyer).andExpect {
            jsonPath("$.data.total") { value(1) }; jsonPath("$.data.items[0].review") { value("PENDING") }
        }

        call(HttpMethod.POST, "/api/shop/questions/$q/answer", body = mapOf("answer" to "From 4 years.")).andExpect {
            status { isConflict() }; jsonPath("$.error.code") { value("NOT_APPROVED") }
        }
        call(HttpMethod.POST, "/api/admin/questions/$q/decide", 1, roles = "OPERATOR", body = mapOf("approved" to true))
            .andExpect { jsonPath("$.data.review") { value("APPROVED") } }

        call(HttpMethod.GET, "/api/shop/questions?open=true").andExpect {
            jsonPath("$.data.total") { value(1) }; jsonPath("$.data.items[0].userAge") { value(30) }
            jsonPath("$.data.items[0].productId") { value(product) }; jsonPath("$.data.items[0].status") { value("PENDING") }
        }
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE type = 'PRODUCT_QUESTION' AND shop_id = ?", Int::class.java, shop))
        call(HttpMethod.GET, "/api/shop/store/products/$product/questions", other).andExpect { jsonPath("$.data.total") { value(0) } }

        call(HttpMethod.PATCH, "/api/shop/questions/$q/status", body = mapOf("status" to "RESOLVED")).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("ANSWER_FIRST") } }
        call(HttpMethod.PATCH, "/api/shop/questions/$q/status", body = mapOf("status" to "DISCUSSING")).andExpect { jsonPath("$.data.status") { value("DISCUSSING") } }
        call(HttpMethod.POST, "/api/shop/questions/$q/answer", body = mapOf("answer" to "From 4 years, one drop a day.")).andExpect {
            status { isOk() }; jsonPath("$.data.status") { value("RESOLVED") }; jsonPath("$.data.answer") { value("From 4 years, one drop a day.") }
        }
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE type = 'QUESTION_ANSWERED' AND user_id = ?", Int::class.java, buyer))

        call(HttpMethod.GET, "/api/shop/store/products/$product/questions", other).andExpect {
            jsonPath("$.data.total") { value(1) }; jsonPath("$.data.items[0].userName") { value("L***a") }; jsonPath("$.data.items[0].mine") { value(false) }
            jsonPath("$.data.items[0].answer") { value("From 4 years, one drop a day.") }
        }
        call(HttpMethod.GET, "/api/shop/questions?open=true").andExpect { jsonPath("$.data.total") { value(0) } }
        call(HttpMethod.PATCH, "/api/shop/questions/$q/status", body = mapOf("status" to "PENDING")).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("ALREADY_ANSWERED") } }
    }

    @Test
    fun `asking has limits`() {
        val (_, product) = product()
        ask(product, "Is it vegan?", owner).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("OWN_SHOP") } }
        ask(999999, "Anyone?").andExpect { status { isNotFound() } }
        ask(product, " ").andExpect { status { isBadRequest() } }
        repeat(20) { ask(product, "Question $it").andExpect { status { isOk() } } }
        ask(product, "One more").andExpect { status { isTooManyRequests() }; jsonPath("$.error.code") { value("TOO_MANY_QUESTIONS") } }
    }

    @Test
    fun `staff answer with PRODUCT_QA, not without it`() {
        val (shop, product) = product()
        val q = ask(product, "Does it contain gluten?").data()["id"].asLong()
        call(HttpMethod.POST, "/api/admin/questions/$q/decide", 1, roles = "OPERATOR", body = mapOf("approved" to true))
            .andExpect { jsonPath("$.data.review") { value("APPROVED") } }
        val role = call(HttpMethod.POST, "/api/shop/roles", body = mapOf("name" to "QA", "permissions" to listOf("PRODUCT_QA")))
            .andExpect { status { isCreated() } }.data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/staff", body = mapOf(
            "kind" to "EMPLOYEE", "username" to "clerk.qa", "name" to "Qa", "roleId" to role, "password" to "password123", "phones" to listOf("19912345678"),
        )).andExpect { status { is2xxSuccessful() } }
        call(HttpMethod.POST, "/api/shop/questions/$q/answer", clerk, shop, mapOf("answer" to "No gluten.")).andExpect { status { isOk() } }

        val other = call(HttpMethod.POST, "/api/shop/roles", body = mapOf("name" to "Files", "permissions" to listOf("FILES_VIEW")))
            .andExpect { status { isCreated() } }.data()["id"].asLong()
        val staffId = jdbc.queryForObject("SELECT id FROM staff WHERE username = 'clerk.qa'", Long::class.java)
        call(HttpMethod.PUT, "/api/shop/staff/$staffId", body = mapOf("roleId" to other, "phones" to listOf("19912345678"))).andExpect { status { isOk() } }
        caches.cacheNames.forEach { caches.getCache(it)?.clear() }
        call(HttpMethod.POST, "/api/shop/questions/$q/answer", clerk, shop, mapOf("answer" to "Changed.")).andExpect { status { isForbidden() } }
    }
}
