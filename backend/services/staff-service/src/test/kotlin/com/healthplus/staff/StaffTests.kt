package com.healthplus.staff

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.common.error.ApiException
import com.healthplus.kit.access.BuiltinRole
import com.healthplus.kit.access.Permissions
import com.healthplus.staff.clients.ShopClient
import com.healthplus.staff.clients.ShopInfo
import com.healthplus.staff.clients.UserClient
import com.healthplus.staff.clients.UserDto
import com.healthplus.staff.domain.OutboxRepository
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
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * staff-service: hiring and banning staff, the user's shop roles, and the gateway's access decision for /api/shop
 * calls. shops-service and user-service are mocked; the gateway's X-Acting-* headers are sent by hand.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StaffTests {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var caches: CacheManager
    @Autowired lateinit var outbox: OutboxRepository

    @MockBean lateinit var shops: ShopClient
    @MockBean lateinit var users: UserClient
    @MockBean lateinit var admin: com.healthplus.staff.clients.AdminClient

    private val shop = 70L
    private val owner = 4101L
    private val deliverer = 4102L
    private val cashier = 4103L
    private val stranger = 4104L
    private val netIds = mutableMapOf(deliverer to "del.wang", cashier to "Cash.Li", stranger to "nobody")
    private var shopStatus = "ACTIVE"

    @BeforeEach
    fun clean() {
        listOf("outbox_events", "staff", "shop_roles").forEach { jdbc.execute("DELETE FROM $it") }
        caches.cacheNames.forEach { caches.getCache(it)?.clear() }
        shopStatus = "ACTIVE"
        `when`(users.get(anyLong())).thenAnswer { UserDto(it.getArgument(0), "Wang Fang", netIds[it.getArgument(0)]) }
        `when`(shops.shop(anyLong())).thenAnswer {
            val id = it.getArgument<Long>(0)
            if (id == shop) ShopInfo(shop, owner, "Kang Pharmacy", "Gao Min", shopStatus) else throw ApiException.notFound("Shop")
        }
        `when`(shops.owned(anyLong())).thenAnswer {
            val id = it.getArgument<Long>(0)
            if (id == owner) ShopInfo(shop, owner, "Kang Pharmacy", "Gao Min", shopStatus) else ShopInfo(900 + id, id, "Other", null, "ACTIVE")
        }
        `when`(admin.maintenance()).thenReturn(false)
    }

    /** A call as the gateway forwards it: identity headers, and the acting shop it resolved (null: none, e.g. /me/roles). */
    private fun call(method: HttpMethod, path: String, user: Long, acting: Long? = shop, permissions: Set<String>? = null, body: Any? = null): ResultActionsDsl =
        mvc.request(method, path) {
            header("X-User-Id", user)
            header("X-User-Roles", "USER")
            acting?.let {
                header("X-Acting-Shop-Id", it)
                header("X-Acting-Shop-Status", shopStatus)
                permissions?.let { p -> header("X-Acting-Permissions", p.joinToString(",")) }
            }
            body?.let { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(it) }
        }

    private fun access(user: Long, shopId: Long?, method: String, path: String): ResultActionsDsl =
        mvc.request(HttpMethod.GET, "/internal/shop-access") {
            param("userId", user.toString())
            shopId?.let { param("shopId", it.toString()) }
            param("method", method)
            param("path", path)
        }

    private fun ResultActionsDsl.data(): JsonNode = json.readTree(andReturn().response.contentAsString).let { it["data"] ?: it }

    private fun hire(username: String, role: BuiltinRole, kind: String = "EMPLOYEE"): Long =
        call(HttpMethod.POST, "/api/shop/staff", owner, body = mapOf(
            "kind" to kind, "username" to username, "name" to "Staff $username", "roleId" to role.roleNo, "password" to "password123",
            "phones" to listOf("19912345678"),
        )).andExpect { status { isCreated() } }.data()["id"].asLong()

    @Test
    fun `built-in roles appear with a shop's first use, custom roles start at 100`() {
        val roles = call(HttpMethod.GET, "/api/shop/roles", owner).andExpect { status { isOk() } }.data()
        assertEquals(BuiltinRole.values().map { it.name }, roles.map { it["builtIn"].asText() })
        val custom = call(HttpMethod.POST, "/api/shop/roles", owner, body = mapOf("name" to "Night shift", "permissions" to listOf("ORDER_PROGRESS")))
            .andExpect { status { isCreated() } }.data()
        assertEquals(100, custom["id"].asLong())
        call(HttpMethod.POST, "/api/shop/roles", owner, body = mapOf("name" to "night SHIFT", "permissions" to listOf("ORDER_PROGRESS")))
            .andExpect { status { isConflict() }; jsonPath("$.error.code") { value("ROLE_NAME_TAKEN") } }
        call(HttpMethod.POST, "/api/shop/roles", owner, body = mapOf("name" to "Bad", "permissions" to listOf("NOT_A_PERMISSION")))
            .andExpect { status { isBadRequest() } }
        assertEquals(Permissions.GROUPS.keys, call(HttpMethod.GET, "/api/shop/permissions", owner).data().fieldNames().asSequence().toSet())
    }

    @Test
    fun `staff get their shop's role, and the gateway's check follows it`() {
        hire("del.wang", BuiltinRole.DELIVERER, "DELIVERER")
        val cashierId = hire("cash.li", BuiltinRole.CASHIER)
        call(HttpMethod.POST, "/api/shop/staff", owner, body = mapOf(
            "kind" to "EMPLOYEE", "username" to "CASH.LI", "roleId" to 3, "password" to "password123", "phones" to listOf("19912345678"),
        )).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("USERNAME_TAKEN") } }
        assertEquals(1, call(HttpMethod.GET, "/api/shop/employees", owner).data()["total"].asInt())
        assertEquals(1, call(HttpMethod.GET, "/api/shop/deliverers", owner).data()["total"].asInt())

        // The Net ID links the account (case-insensitive) to the staff member.
        val roles = call(HttpMethod.GET, "/api/shop/me/roles", cashier, acting = null).andExpect { status { isOk() } }.data()
        assertEquals(1, roles.size())
        assertEquals(shop, roles[0]["shopId"].asLong())
        assertEquals("CASHIER", roles[0]["builtIn"].asText())
        assertTrue(roles[0]["permissions"].map { it.asText() }.contains("ORDER_ACCEPT"))
        assertEquals(0, call(HttpMethod.GET, "/api/shop/me/roles", stranger, acting = null).data().size())
        // Opening the role page records the join: the employee is Active from then on.
        assertEquals("INACTIVE", jdbc.queryForObject("SELECT status FROM staff WHERE id = ?", String::class.java, cashierId))
        call(HttpMethod.POST, "/api/shop/me/roles/$shop/actions/join", cashier, acting = null).andExpect { status { isOk() } }
        assertEquals("ACTIVE", jdbc.queryForObject("SELECT status FROM staff WHERE id = ?", String::class.java, cashierId))
        call(HttpMethod.POST, "/api/shop/me/roles/$shop/actions/join", stranger, acting = null).andExpect { status { isForbidden() } }

        // The gateway's question: orders yes (both roles), wallet only the cashier, employees neither.
        access(deliverer, shop, "GET", "/orders").andExpect { status { isOk() }; jsonPath("$.success") { value(true) }; jsonPath("$.data.shopId") { value(shop) } }
        access(deliverer, shop, "GET", "/wallet").andExpect { status { isForbidden() }; jsonPath("$.error.code") { value("PERMISSION_DENIED") } }
        access(cashier, shop, "GET", "/wallet").andExpect { status { isOk() }; jsonPath("$.data.permissions") { isArray() } }
        access(cashier, shop, "GET", "/employees").andExpect { status { isForbidden() } }
        access(stranger, shop, "GET", "/orders").andExpect { status { isForbidden() }; jsonPath("$.error.code") { value("NOT_STAFF") } }
        access(cashier, shop + 999, "GET", "/orders").andExpect { status { isForbidden() } }
        // The owner, with or without the header: their shop, no permission list (they may do everything).
        val own = access(owner, shop, "GET", "/employees").andExpect { status { isOk() } }.data()
        assertTrue(own["permissions"].isNull)
        assertEquals(shop, access(owner, null, "POST", "/products").data()["shopId"].asLong())
        // A suspended shop is reported as such; the services refuse its changes.
        shopStatus = "SUSPENDED"
        caches.cacheNames.forEach { caches.getCache(it)?.clear() }
        assertEquals("SUSPENDED", access(cashier, shop, "GET", "/orders").data()["status"].asText())
        call(HttpMethod.POST, "/api/shop/roles", owner, body = mapOf("name" to "X", "permissions" to listOf("ORDER_PROGRESS")))
            .andExpect { status { isForbidden() }; jsonPath("$.error.code") { value("SHOP_SUSPENDED") } }
        shopStatus = "ACTIVE"
        caches.cacheNames.forEach { caches.getCache(it)?.clear() }

        // Banned: the role is gone at once.
        call(HttpMethod.PUT, "/api/shop/staff/$cashierId/status", owner, body = mapOf("status" to "DISABLED")).andExpect { status { isOk() } }
        assertEquals(0, call(HttpMethod.GET, "/api/shop/me/roles", cashier, acting = null).data().size())
        access(cashier, shop, "GET", "/wallet").andExpect { status { isForbidden() } }

        // Every change is written to the audit outbox with the change itself (the refused role is not).
        val actions = outbox.findAll().map { json.readTree(it.body)["action"].asText() }
        assertTrue(actions.containsAll(listOf("STAFF_CREATE", "STAFF_JOIN", "STAFF_STATUS")), actions.toString())
    }

    @Test
    fun `other services look staff up, and a renamed Net ID keeps the staff role`() {
        val id = hire("cash.li", BuiltinRole.CASHIER)
        hire("del.wang", BuiltinRole.DELIVERER, "DELIVERER")

        val links = call(HttpMethod.GET, "/internal/staff/by-usernames?usernames=CASH.LI,nobody", 0, acting = null).data()
        assertEquals(1, links.size())
        assertEquals("CASHIER", links[0]["builtIn"].asText())
        assertEquals(shop, links[0]["shopId"].asLong())
        assertEquals("del.wang", call(HttpMethod.GET, "/internal/staff?shopId=$shop&kind=DELIVERER", 0, acting = null).data()[0]["username"].asText())
        assertEquals(2, call(HttpMethod.POST, "/internal/staff/count", 0, acting = null, body = listOf(shop)).data().asLong())
        call(HttpMethod.GET, "/internal/staff/$id?shopId=${shop + 1}", 0, acting = null).andExpect { status { isNotFound() } }
        assertEquals("Staff cash.li", call(HttpMethod.GET, "/internal/actor-name?userId=$cashier&shopId=$shop", 0, acting = null).data()["name"].asText())
        assertEquals("Gao Min", call(HttpMethod.GET, "/internal/actor-name?userId=$owner&shopId=$shop", 0, acting = null).data()["name"].asText())
        assertTrue(call(HttpMethod.GET, "/internal/actor-name?userId=$stranger&shopId=$shop", 0, acting = null).data()["name"].isNull)

        call(HttpMethod.PUT, "/internal/staff/net-id", 0, acting = null, body = mapOf("userId" to cashier, "from" to "Cash.Li", "to" to "Cash.New"))
            .andExpect { status { isOk() } }
        netIds[cashier] = "cash.new" // user-service now returns the new Net ID
        assertEquals(1, call(HttpMethod.GET, "/api/shop/me/roles", cashier, acting = null).data().size())
        call(HttpMethod.PUT, "/internal/staff/net-id", 0, acting = null, body = mapOf("userId" to cashier, "from" to "cash.new", "to" to "del.wang"))
            .andExpect { status { isConflict() }; jsonPath("$.error.code") { value("NET_ID_TAKEN") } }
    }

    @Test
    fun `an approved change runs here without queueing again`() {
        val id = hire("cash.li", BuiltinRole.CASHIER)
        call(HttpMethod.POST, "/internal/changes/actions/apply", 0, acting = null, body = mapOf(
            "shopId" to shop, "kind" to "STAFF_UPDATE", "entityId" to id, "actorId" to owner, "actorRoles" to "USER",
            "payload" to mapOf("roleId" to BuiltinRole.WAREHOUSE.roleNo, "phones" to listOf("19912345678")),
        )).andExpect { status { isOk() } }
        assertEquals(BuiltinRole.WAREHOUSE.roleNo, jdbc.queryForObject("SELECT role_no FROM staff WHERE id = ?", Long::class.java, id))
        call(HttpMethod.POST, "/internal/changes/actions/apply", 0, acting = null, body = mapOf("shopId" to shop, "kind" to "ORDER_ACCEPT", "entityId" to 1))
            .andExpect { status { isBadRequest() } }
    }

    @Test
    fun `a staff member's own changes stay within the acting shop`() {
        val id = hire("cash.li", BuiltinRole.CASHIER)
        call(HttpMethod.DELETE, "/api/shop/staff/$id", owner, acting = shop + 1).andExpect { status { isNotFound() } }
        assertFalse(jdbc.queryForList("SELECT id FROM staff WHERE id = ?", Long::class.java, id).isEmpty())
        call(HttpMethod.DELETE, "/api/shop/staff/$id", owner).andExpect { status { isOk() } }
        assertNull(jdbc.queryForList("SELECT id FROM staff WHERE id = ?", Long::class.java, id).firstOrNull())
        // No acting shop (did not come through the gateway's check): refused.
        call(HttpMethod.GET, "/api/shop/employees", owner, acting = null).andExpect { status { isForbidden() }; jsonPath("$.error.code") { value("NO_SHOP") } }
    }
}
