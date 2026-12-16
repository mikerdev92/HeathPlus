package com.healthplus.shop

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.shop.domain.DeliveryMethod
import com.healthplus.shop.domain.Order
import com.healthplus.shop.domain.OrderEvent
import com.healthplus.shop.domain.OrderEventType
import com.healthplus.shop.domain.OrderRepository
import com.healthplus.shop.domain.OrderStatus
import com.healthplus.shop.domain.PaymentMethod
import com.healthplus.shop.shop.ShopOperationService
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
import org.springframework.transaction.support.TransactionTemplate
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class NotificationTests {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var caches: CacheManager
    @Autowired lateinit var orders: OrderRepository
    @Autowired lateinit var operations: ShopOperationService
    @Autowired lateinit var tx: TransactionTemplate

    @MockBean lateinit var users: UserClient

    private val owner = 4001L
    private val buyer = 4002L
    private val stranger = 4003L
    private val admin = 9001L

    @BeforeEach
    fun clean() {
        (FEATURE_TABLES + listOf(
            "notification_reads", "notification_marks", "notifications",
            "audit_log", "thread_messages", "threads", "staff", "shop_roles", "product_questions", "feedback", "order_events",
            "order_items", "orders", "price_changes", "inventory_changes", "product_variants", "products", "shop_daily_visits", "shops",
        )).forEach { jdbc.execute("DELETE FROM $it") }
        jdbc.update("UPDATE platform_settings SET maintenance_mode = 0, maintenance_message = NULL, order_process_hours = 24")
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

    private fun inbox(user: Long, query: String = ""): JsonNode =
        call(HttpMethod.GET, "/api/shop/notifications$query", user).andExpect { status { isOk() } }.data()

    private fun staffInbox(): JsonNode =
        call(HttpMethod.GET, "/api/admin/notifications", admin, "ADMIN").andExpect { status { isOk() } }.data()

    private fun order(shop: Long, no: String, hoursAgo: Long = 1, buyerId: Long? = buyer): Long {
        val o = Order(
            shopId = shop, orderNo = no, status = OrderStatus.NOT_PROCESSED, clientName = "Zhang San", contactName = "Zhang San",
            contactPhone = "19700000001", address = "1 Nanjing Road", paymentMethod = PaymentMethod.CASH_ON_DELIVERY, paid = false,
            deliveryMethod = DeliveryMethod.EXPRESS, salesPrice = BigDecimal("59.00"), itemCount = 1,
            createdAt = Instant.now().minus(Duration.ofHours(hoursAgo)), deliveryRequestAt = Instant.now().plus(Duration.ofDays(1)), region = "Shanghai",
        )
        o.buyerUserId = buyerId
        o.events += OrderEvent(OrderEventType.CREATED)
        return orders.save(o).id!!
    }

    @Test
    fun `order moves notify the other side, and read marks work`() {
        val shop = call(HttpMethod.GET, "/api/shop/me").data()["id"].asLong()
        val first = order(shop, "N400001")
        val second = order(shop, "N400002")

        // The shop accepts and ships: the buyer hears about both, the shop about neither.
        call(HttpMethod.POST, "/api/shop/orders/$first/accept").andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/orders/$first/await-service").andExpect { status { isOk() } }
        // The buyer cancels the other order: the shop hears about it.
        call(HttpMethod.POST, "/api/shop/store/orders/$second/cancel", buyer, body = mapOf("reason" to "Ordered twice")).andExpect { status { isOk() } }

        val mine = inbox(buyer)
        assertEquals(2, mine["total"].asInt())
        assertEquals(listOf("ORDER_SHIPPED", "ORDER_ACCEPTED"), mine["items"].map { it["type"].asText() })
        assertEquals("N400001", mine["items"][0]["params"]["orderNo"].asText())
        assertEquals(first.toString(), mine["items"][0]["linkId"].asText())
        assertEquals(2, mine["unread"].asInt())

        val shopSide = inbox(owner)
        assertEquals(listOf("ORDER_CANCELED_BY_BUYER"), shopSide["items"].map { it["type"].asText() })
        assertEquals("Ordered twice", shopSide["items"][0]["params"]["reason"].asText())
        assertEquals("SHOP", shopSide["items"][0]["audience"].asText())

        // Nobody else sees them or can mark them.
        assertEquals(0, inbox(stranger)["total"].asInt())
        val id = mine["items"][0]["id"].asLong()
        call(HttpMethod.POST, "/api/shop/notifications/$id/read", stranger).andExpect { status { isNotFound() } }

        // Read all up to an older id (a mark made offline): the newer one stays unread.
        call(HttpMethod.POST, "/api/shop/notifications/read-all?upTo=${mine["items"][1]["id"].asLong()}", buyer).andExpect { status { isOk() }; jsonPath("$.data.count") { value(1) } }
        assertEquals(listOf(false, true), inbox(buyer)["items"].map { it["read"].asBoolean() })
        // Read one, then (again) all.
        call(HttpMethod.POST, "/api/shop/notifications/$id/read", buyer).andExpect { status { isOk() }; jsonPath("$.data.count") { value(0) } }
        assertEquals(true, inbox(buyer)["items"][0]["read"].asBoolean())
        assertEquals(0, inbox(buyer, "?unread=true")["total"].asInt())
        call(HttpMethod.POST, "/api/shop/notifications/read-all", buyer).andExpect { status { isOk() }; jsonPath("$.data.count") { value(0) } }
        call(HttpMethod.GET, "/api/shop/notifications/unread", buyer).andExpect { jsonPath("$.data.count") { value(0) } }
        // The shop's own unread state is separate.
        call(HttpMethod.GET, "/api/shop/notifications/unread", owner).andExpect { jsonPath("$.data.count") { value(1) } }
        // Audience filter.
        assertEquals(0, inbox(owner, "?audience=USER")["total"].asInt())
        assertEquals(1, inbox(owner, "?audience=SHOP")["total"].asInt())
    }

    @Test
    fun `an automatic stop tells the shop and the staff, and app users cannot read the staff inbox`() {
        val shop = call(HttpMethod.GET, "/api/shop/me").data()["id"].asLong()
        order(shop, "N400003", hoursAgo = 30)
        assertEquals(1, operations.stopOverdueShops(tx))

        val shopSide = inbox(owner)
        assertEquals("SHOP_STOPPED", shopSide["items"][0]["type"].asText())
        assertEquals("1", shopSide["items"][0]["params"]["orders"].asText())

        val staff = staffInbox()
        assertEquals("STAFF_SHOP_STOPPED", staff["items"][0]["type"].asText())
        assertEquals(shop.toString(), staff["items"][0]["linkId"].asText())
        call(HttpMethod.GET, "/api/admin/notifications", owner).andExpect { status { isForbidden() } }

        call(HttpMethod.POST, "/api/admin/notifications/read-all", admin, "ADMIN").andExpect { jsonPath("$.data.count") { value(0) } }
        // Another staff member still has it unread.
        call(HttpMethod.GET, "/api/admin/notifications/unread", admin + 1, "OPERATOR").andExpect { jsonPath("$.data.count") { value(1) } }
    }
}
