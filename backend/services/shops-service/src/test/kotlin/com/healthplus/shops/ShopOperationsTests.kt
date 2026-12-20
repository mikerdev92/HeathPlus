package com.healthplus.shops

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.shops.domain.DeliveryMethod
import com.healthplus.shops.domain.Order
import com.healthplus.shops.domain.OrderEvent
import com.healthplus.shops.domain.OrderEventType
import com.healthplus.shops.domain.OrderRepository
import com.healthplus.shops.domain.OrderStatus
import com.healthplus.shops.domain.PaymentMethod
import com.healthplus.shops.shop.ShopOperationService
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
import org.springframework.transaction.support.TransactionTemplate
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals

/** Orders page, Return to Operations: the automatic stop for overdue orders and the shop's own return. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ShopOperationsTests {

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var moves: OrderMoves
    @Autowired lateinit var caches: CacheManager
    @Autowired lateinit var orders: OrderRepository
    @Autowired lateinit var operations: ShopOperationService
    @Autowired lateinit var tx: TransactionTemplate

    @MockBean lateinit var users: UserClient

    private val owner = 3001L
    private val other = 3002L

    @BeforeEach
    fun clean() {
        (FEATURE_TABLES + listOf(
            "audit_log", "thread_messages", "threads", "staff", "shop_roles", "product_questions", "feedback", "order_events",
            "order_items", "orders", "price_changes", "inventory_changes", "product_variants", "products", "shop_daily_visits", "shops",
        )).forEach { jdbc.execute("DELETE FROM $it") }
        FakeAdmin.reset()
        caches.cacheNames.forEach { caches.getCache(it)?.clear() }
        `when`(users.get(anyLong())).thenAnswer { UserDto(it.getArgument(0), "Wang Fang", "19912345678", "ACTIVE") }
    }

    private fun call(method: HttpMethod, path: String, user: Long? = owner, roles: String = "USER", body: Any? = null): ResultActionsDsl =
        mvc.request(method, path) {
            user?.let { header("X-User-Id", it) }
            header("X-User-Roles", roles)
            body?.let { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(it) }
        }

    private fun ResultActionsDsl.data(): JsonNode = json.readTree(andReturn().response.contentAsString)["data"]

    private fun shopId(user: Long = owner): Long = call(HttpMethod.GET, "/api/shop/me", user).andExpect { status { isOk() } }.data()["id"].asLong()

    /** An order placed [hoursAgo] hours ago, waiting to be accepted. */
    private fun order(shop: Long, no: String, hoursAgo: Long, status: OrderStatus = OrderStatus.NOT_PROCESSED): Long {
        val o = Order(
            shopId = shop, orderNo = no, status = status, clientName = "Zhang San", contactName = "Zhang San", contactPhone = "19700000001",
            address = "1 Nanjing Road", paymentMethod = PaymentMethod.ALIPAY, paid = status == OrderStatus.PAID, deliveryMethod = DeliveryMethod.EXPRESS,
            salesPrice = BigDecimal("59.00"), itemCount = 1, createdAt = Instant.now().minus(Duration.ofHours(hoursAgo)),
            deliveryRequestAt = Instant.now().plus(Duration.ofDays(1)), region = "Shanghai",
        )
        o.events += OrderEvent(OrderEventType.CREATED)
        return orders.save(o).id!!
    }

    @Test
    fun `overdue orders stop the shop, and it returns to operations once they are handled`() {
        val shop = shopId()
        val late = order(shop, "O300001", hoursAgo = 30)
        val latePaid = order(shop, "O300002", hoursAgo = 25, status = OrderStatus.PAID)
        order(shop, "O300003", hoursAgo = 23) // overdue within 2 hours
        order(shop, "O300004", hoursAgo = 1)
        val calm = shopId(other)
        order(calm, "O300005", hoursAgo = 2)

        call(HttpMethod.GET, "/api/shop/operations").andExpect {
            status { isOk() }
            jsonPath("$.data.running") { value(true) }
            jsonPath("$.data.overdueOrders") { value(2) }
            jsonPath("$.data.dueSoon") { value(1) }
            jsonPath("$.data.processHours") { value(24) }
        }
        // Running: Return to Operations changes nothing.
        call(HttpMethod.POST, "/api/shop/operations/actions/resume").andExpect { status { isOk() }; jsonPath("$.data.running") { value(true) } }

        // The check stops only the shop with overdue orders, once, however often it runs.
        assertEquals(1, operations.stopOverdueShops(tx))
        assertEquals(0, operations.stopOverdueShops(tx))
        call(HttpMethod.GET, "/api/shop/operations").andExpect {
            jsonPath("$.data.running") { value(false) }
            jsonPath("$.data.stoppedWithOrders") { value(2) }
        }
        call(HttpMethod.GET, "/api/shop/operations", other).andExpect { jsonPath("$.data.running") { value(true) } }
        call(HttpMethod.GET, "/api/admin/shops?stopped=true", 1, "OPERATOR").andExpect {
            jsonPath("$.data.total") { value(1) }
            jsonPath("$.data.items[0].id") { value(shop) }
            jsonPath("$.data.items[0].operationStopOrders") { value(2) }
        }

        // A stopped shop still processes its orders, but cannot return while overdue ones are left.
        moves.accept(late, owner)
        call(HttpMethod.POST, "/api/shop/operations/actions/resume").andExpect {
            status { isConflict() }
            jsonPath("$.error.code") { value("ORDERS_OVERDUE") }
        }
        moves.cancel(latePaid, owner, "Out of stock")
        call(HttpMethod.POST, "/api/shop/operations/actions/resume").andExpect {
            status { isOk() }
            jsonPath("$.data.running") { value(true) }
            jsonPath("$.data.overdueOrders") { value(0) }
            jsonPath("$.data.resumedAt") { exists() }
        }
        assertEquals(0, operations.stopOverdueShops(tx))

        // Both changes are in the audit log.
        val actions = jdbc.queryForList("SELECT action FROM audit_log WHERE shop_id = ? ORDER BY id", String::class.java, shop)
        assertEquals(true, "SHOP_AUTO_STOP" in actions && "SHOP_RESUME" in actions, actions.toString())
    }

    @Test
    fun `the processing hours come from the platform settings`() {
        val shop = shopId()
        order(shop, "O300011", hoursAgo = 10)
        assertEquals(0, operations.stopOverdueShops(tx))

        FakeAdmin.settings = com.healthplus.shops.settings.SettingsView(orderProcessHours = 8)

        assertEquals(1, operations.stopOverdueShops(tx))
        call(HttpMethod.GET, "/api/shop/operations").andExpect {
            jsonPath("$.data.running") { value(false) }
            jsonPath("$.data.processHours") { value(8) }
        }
    }

    @Test
    fun `a suspended shop is not stopped and cannot return to operations itself`() {
        val shop = shopId()
        order(shop, "O300021", hoursAgo = 48)
        call(HttpMethod.PUT, "/api/admin/shops/$shop/status", 1, "ADMIN", mapOf("status" to "SUSPENDED", "reason" to "Compliance check"))
            .andExpect { status { isOk() } }
        assertEquals(0, operations.stopOverdueShops(tx))
        call(HttpMethod.GET, "/api/shop/operations").andExpect { jsonPath("$.data.suspended") { value(true) } }
        call(HttpMethod.POST, "/api/shop/operations/actions/resume").andExpect {
            status { isForbidden() }
            jsonPath("$.error.code") { value("SHOP_SUSPENDED") }
        }
    }
}
