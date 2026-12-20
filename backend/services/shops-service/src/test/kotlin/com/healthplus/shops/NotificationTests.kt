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

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class NotificationTests {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var moves: OrderMoves
    @Autowired lateinit var caches: CacheManager
    @Autowired lateinit var orders: OrderRepository
    @Autowired lateinit var operations: ShopOperationService
    @Autowired lateinit var tx: TransactionTemplate

    @MockBean lateinit var users: UserClient

    private val owner = 4001L
    private val buyer = 4002L

    @BeforeEach
    fun clean() {
        (FEATURE_TABLES + listOf(
            "notification_reads", "notification_marks", "notifications",
            "audit_log", "thread_messages", "threads", "staff", "shop_roles", "product_questions", "feedback", "order_events",
            "order_items", "orders", "outbox_events", "price_changes", "inventory_changes", "product_variants", "products", "shop_daily_visits", "shops",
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

    /** What the notification rules sent to notification-service, newest first. */
    private fun sent(): List<JsonNode> = jdbc.notices(json).reversed()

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
    fun `order moves notify the other side, through the outbox to notification-service`() {
        val shop = call(HttpMethod.GET, "/api/shop/me").data()["id"].asLong()
        val first = order(shop, "N400001")
        val second = order(shop, "N400002")

        // The shop accepts and ships: the buyer hears about both, the shop about neither.
        moves.accept(first, owner)
        moves.awaitService(first, owner)
        // The buyer cancels the other order: the shop hears about it.
        moves.cancel(second, buyer, "Canceled by the buyer: Ordered twice")

        val toBuyer = sent().filter { it["audience"].asText() == "USER" && it["userId"].asLong() == buyer }
        assertEquals(listOf("ORDER_SHIPPED", "ORDER_ACCEPTED"), toBuyer.map { it["type"].asText() })
        assertEquals("N400001", json.readTree(toBuyer[0]["params"].asText())["orderNo"].asText())
        assertEquals(first.toString(), toBuyer[0]["linkId"].asText())

        val toShop = sent().filter { it["audience"].asText() == "SHOP" }
        assertEquals(listOf("ORDER_CANCELED_BY_BUYER"), toShop.map { it["type"].asText() })
        assertEquals(shop, toShop[0]["shopId"].asLong())
        assertEquals("Ordered twice", json.readTree(toShop[0]["params"].asText())["reason"].asText())
        // Each has its own event id, so notification-service writes it once however often it arrives.
        assertEquals(3, sent().map { it["eventId"].asText() }.toSet().size)
    }

    @Test
    fun `an automatic stop tells the shop and the staff`() {
        val shop = call(HttpMethod.GET, "/api/shop/me").data()["id"].asLong()
        order(shop, "N400003", hoursAgo = 30)
        assertEquals(1, operations.stopOverdueShops(tx))

        val toShop = sent().single { it["audience"].asText() == "SHOP" }
        assertEquals("SHOP_STOPPED", toShop["type"].asText())
        assertEquals("1", json.readTree(toShop["params"].asText())["orders"].asText())
        val toStaff = sent().single { it["audience"].asText() == "STAFF" }
        assertEquals("STAFF_SHOP_STOPPED", toStaff["type"].asText())
        assertEquals(shop.toString(), toStaff["linkId"].asText())
    }
}
