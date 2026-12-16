package com.healthplus.shop

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.shop.domain.BuiltinRole
import com.healthplus.shop.shop.UserClient
import com.healthplus.shop.shop.UserDto
import com.healthplus.shop.staff.Permissions
import com.healthplus.shop.staff.StaffRules
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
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
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StaffAccessTests {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var caches: CacheManager
    @Autowired @Qualifier("requestMappingHandlerMapping") lateinit var mappings: RequestMappingHandlerMapping

    @MockBean lateinit var users: UserClient

    private val owner = 4101L
    private val deliverer = 4102L
    private val cashier = 4103L
    private val stranger = 4104L
    private val netIds = mutableMapOf(deliverer to "del.wang", cashier to "Cash.Li", stranger to "nobody")

    @BeforeEach
    fun clean() {
        (FEATURE_TABLES + listOf(
            "notification_reads", "notification_marks", "notifications",
            "audit_log", "thread_messages", "threads", "staff", "shop_roles", "product_questions", "feedback", "order_events",
            "order_items", "orders", "price_changes", "inventory_changes", "product_variants", "products", "shop_daily_visits", "shops",
        )).forEach { jdbc.execute("DELETE FROM $it") }
        jdbc.update("UPDATE platform_settings SET maintenance_mode = 0, maintenance_message = NULL, order_process_hours = 24")
        caches.cacheNames.forEach { caches.getCache(it)?.clear() }
        `when`(users.get(anyLong())).thenAnswer { UserDto(it.getArgument(0), "Wang Fang", "19912345678", "ACTIVE", netIds[it.getArgument(0)]) }
    }

    private fun call(method: HttpMethod, path: String, user: Long, shop: Long? = null, body: Any? = null, roles: String = "USER"): ResultActionsDsl =
        mvc.request(method, path) {
            header("X-User-Id", user)
            header("X-User-Roles", roles)
            shop?.let { header("X-Shop-Id", it) }
            body?.let { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(it) }
        }

    private fun ResultActionsDsl.data(): JsonNode = json.readTree(andReturn().response.contentAsString)["data"]

    private fun hire(username: String, role: BuiltinRole, kind: String = "EMPLOYEE"): Long =
        call(HttpMethod.POST, "/api/shop/staff", owner, body = mapOf(
            "kind" to kind, "username" to username, "name" to "Staff", "roleId" to role.roleNo, "password" to "password123",
            "phones" to listOf("19912345678"),
        )).andExpect { status { is2xxSuccessful() } }.data()["id"].asLong()

    @Test
    fun `staff see their shop's pages only as far as their role allows`() {
        val shop = call(HttpMethod.GET, "/api/shop/me", owner).data()["id"].asLong()
        hire("del.wang", BuiltinRole.DELIVERER, "DELIVERER")
        val cashierId = hire("cash.li", BuiltinRole.CASHIER)

        // The Net ID links the account (case-insensitive) to the staff member.
        val roles = call(HttpMethod.GET, "/api/shop/me/roles", cashier).andExpect { status { isOk() } }.data()
        assertEquals(1, roles.size())
        assertEquals(shop, roles[0]["shopId"].asLong())
        assertEquals("CASHIER", roles[0]["builtIn"].asText())
        assertTrue(roles[0]["permissions"].map { it.asText() }.contains("ORDER_ACCEPT"))
        assertEquals(0, call(HttpMethod.GET, "/api/shop/me/roles", stranger).data().size())
        // Opening the role page records the join: the employee is Active from then on.
        call(HttpMethod.POST, "/api/shop/me/roles/$shop/join", cashier).andExpect { status { isOk() } }
        assertEquals("ACTIVE", jdbc.queryForObject("SELECT status FROM staff WHERE id = ?", String::class.java, cashierId))
        call(HttpMethod.POST, "/api/shop/me/roles/$shop/join", stranger).andExpect { status { isForbidden() } }
        // The store's "me" carries it too, for the app's "To my role page" button.
        assertEquals(1, call(HttpMethod.GET, "/api/shop/store/me", cashier).data()["roles"].size())

        // As the shop: orders yes (both roles), wallet only the cashier, employees neither.
        call(HttpMethod.GET, "/api/shop/orders", deliverer, shop).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/me", deliverer, shop).andExpect { status { isOk() }; jsonPath("$.data.id") { value(shop) } }
        call(HttpMethod.GET, "/api/shop/wallet", deliverer, shop).andExpect { status { isForbidden() }; jsonPath("$.error.code") { value("PERMISSION_DENIED") } }
        call(HttpMethod.GET, "/api/shop/wallet", cashier, shop).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/employees", cashier, shop).andExpect { status { isForbidden() } }
        call(HttpMethod.POST, "/api/shop/roles", cashier, shop, mapOf("name" to "Boss", "permissions" to Permissions.ALL)).andExpect { status { isForbidden() } }
        // Not their shop / not staff at all.
        call(HttpMethod.GET, "/api/shop/orders", stranger, shop).andExpect { status { isForbidden() }; jsonPath("$.error.code") { value("NOT_STAFF") } }
        call(HttpMethod.GET, "/api/shop/orders", cashier, shop + 999).andExpect { status { isForbidden() } }
        // The owner with the header is unaffected.
        call(HttpMethod.GET, "/api/shop/employees", owner, shop).andExpect { status { isOk() } }

        // Banned: the role is gone at once.
        call(HttpMethod.PATCH, "/api/shop/staff/$cashierId/status", owner, body = mapOf("status" to "DISABLED")).andExpect { status { isOk() } }
        assertEquals(0, call(HttpMethod.GET, "/api/shop/me/roles", cashier).data().size())
        call(HttpMethod.GET, "/api/shop/wallet", cashier, shop).andExpect { status { isForbidden() } }
    }

    @Test
    fun `every shop endpoint has a staff rule`() {
        // A manager (every permission) must reach every shop endpoint; one missing from StaffRules would be refused.
        val missing = mappings.handlerMethods.keys.flatMap { info ->
            val open = listOf("/api/shop/store", "/api/shop/notifications", "/api/shop/me/roles", "/api/shop/consignor/")
            val paths = info.patternValues.filter { p -> p.startsWith("/api/shop") && open.none { p.startsWith(it) } }
            val methods = info.methodsCondition.methods.ifEmpty { setOf(org.springframework.web.bind.annotation.RequestMethod.GET) }
            paths.flatMap { p ->
                // {kind:inventory|price|payment} → its first word; any other variable → 1.
                val sample = p.removePrefix("/api/shop")
                    .replace(Regex("\\{\\w+:([a-z]+)(\\|[a-z]+)+}")) { it.groupValues[1] }
                    .replace(Regex("\\{[^}]*}"), "1")
                methods.filterNot { StaffRules.allows(it.name, sample, Permissions.ALL) }.map { "$it $p" }
            }
        }
        assertEquals(emptyList(), missing)
    }

    @Test
    fun `admin sees each user's shop and a renamed Net ID keeps the staff role`() {
        netIds[cashier] = "Cash.Li"
        val shop = call(HttpMethod.GET, "/api/shop/me", owner).data()["id"].asLong()
        hire("cash.li", BuiltinRole.CASHIER)

        val links = call(HttpMethod.GET, "/api/admin/shops/user-links?userIds=$owner,$stranger&netIds=CASH.LI,nobody", 1, roles = "OPERATOR")
            .andExpect { status { isOk() } }.data()
        assertEquals(2, links.size())
        val ownerLink = links.single { it["kind"].asText() == "OWNER" }
        assertEquals(owner, ownerLink["userId"].asLong())
        assertEquals(shop, ownerLink["shopId"].asLong())
        val staffLink = links.single { it["kind"].asText() == "STAFF" }
        assertEquals("cash.li", staffLink["netId"].asText())
        assertTrue(staffLink["roleName"].asText().isNotBlank())
        assertEquals("CASHIER", staffLink["builtinRole"].asText())

        val people = call(HttpMethod.GET, "/api/admin/shops/$shop/people", 1, roles = "OPERATOR").data()
        assertEquals(owner, people["ownerUserId"].asLong())
        assertEquals(listOf("cash.li"), people["staffNetIds"].map { it.asText() })
        call(HttpMethod.GET, "/api/admin/shops/user-links?userIds=$owner", cashier).andExpect { status { isForbidden() } }

        assertEquals(1, call(HttpMethod.GET, "/api/shop/me/roles", cashier).data().size())
        call(HttpMethod.PUT, "/internal/staff/net-id", 0, body = mapOf("userId" to cashier, "from" to "Cash.Li", "to" to "Cash.New"))
            .andExpect { status { isOk() } }
        netIds[cashier] = "cash.new" // user-service now returns the new Net ID
        assertEquals(1, call(HttpMethod.GET, "/api/shop/me/roles", cashier).data().size())
        assertEquals("cash.new", call(HttpMethod.GET, "/api/admin/shops/$shop/people", 1, roles = "ADMIN").data()["staffNetIds"][0].asText())

        hire("del.wang", BuiltinRole.DELIVERER, "DELIVERER")
        call(HttpMethod.PUT, "/internal/staff/net-id", 0, body = mapOf("userId" to cashier, "from" to "cash.new", "to" to "del.wang"))
            .andExpect { status { isConflict() }; jsonPath("$.error.code") { value("NET_ID_TAKEN") } }
    }
}
