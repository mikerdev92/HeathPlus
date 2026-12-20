package com.healthplus.shops

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.kit.access.BuiltinRole
import com.healthplus.shops.domain.DeliveryMethod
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
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.request
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.test.assertEquals

/** History: entries from the audit trail and the shop's own records, by name; staff see only the types their role allows. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class HistoryTests {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var moves: OrderMoves
    @Autowired lateinit var caches: CacheManager
    @Autowired lateinit var products: ProductRepository
    @Autowired lateinit var orders: OrderRepository
    @Autowired lateinit var shops: ShopRepository

    @MockBean lateinit var users: UserClient

    private val owner = 5201L
    private val pharmacist = 5202L
    private val service = 5203L
    private val buyer = 5204L
    private val netIds = mapOf(pharmacist to "pharm.li", service to "cs.wang")

    @BeforeEach
    fun clean() {
        (WAREHOUSE_TABLES + FEATURE_TABLES + listOf(
            "media_files", "notification_reads", "notification_marks", "notifications",
            "audit_log", "thread_messages", "threads", "staff", "shop_roles", "product_questions", "feedback", "order_events",
            "order_items", "orders", "price_changes", "inventory_changes", "product_variants", "products", "shop_daily_visits", "shops",
        )).forEach { jdbc.execute("DELETE FROM $it") }
        FakeAdmin.reset()
        caches.cacheNames.forEach { caches.getCache(it)?.clear() }
        `when`(users.get(anyLong())).thenAnswer { UserDto(it.getArgument(0), "Zhao Lei", "19912345678", "ACTIVE", netIds[it.getArgument(0)]) }
    }

    private fun call(method: HttpMethod, path: String, user: Long = owner, shop: Long? = null, body: Any? = null, roles: String = "USER"): ResultActionsDsl =
        mvc.request(method, path) {
            header("X-User-Id", user)
            header("X-User-Roles", roles)
            shop?.let { header("X-Shop-Id", it) }
            body?.let { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(it) }
        }

    private fun ResultActionsDsl.data(): JsonNode = json.readTree(andReturn().response.contentAsString)["data"]

    private fun shopId(): Long = call(HttpMethod.GET, "/api/shop/me").andExpect { status { isOk() } }.data()["id"].asLong()

    private fun listing(name: String, price: String = "100.00", stock: Int = 20): Long {
        shopId()
        val id = call(HttpMethod.POST, "/api/shop/submissions", body = mapOf("name" to name, "kind" to "VITAMIN", "currency" to "RMB", "price" to price, "stock" to stock))
            .andExpect { status { isCreated() } }.data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/submissions/$id/actions/submit").andExpect { status { isOk() } }
        call(HttpMethod.PUT, "/api/admin/products/$id/decision", 1, roles = "OPERATOR", body = mapOf("decision" to "APPROVED")).andExpect { status { isOk() } }
        return id
    }

    private fun stock(id: Long) = products.findById(id).get().stock

    private fun order(shop: Long, no: String, productId: Long, quantity: Int, unit: String, phone: String = "19700000001", address: String = "1 Nanjing Road"): Long {
        val p = products.findById(productId).get()
        val o = Order(
            shopId = shop, orderNo = no, status = OrderStatus.NOT_PROCESSED, clientName = "Zhang San", contactName = "Zhang San",
            contactPhone = phone, address = address, paymentMethod = PaymentMethod.CASH_ON_DELIVERY, paid = false,
            deliveryMethod = DeliveryMethod.EXPRESS, salesPrice = BigDecimal(unit).multiply(BigDecimal(quantity)), itemCount = quantity,
            createdAt = Instant.now().minus(Duration.ofHours(1)), deliveryRequestAt = Instant.now().plus(Duration.ofDays(1)), region = "Shanghai",
        )
        o.items += OrderItem(productId, p.productNo, p.name, ProductKind.VITAMIN, p.inventoryId, quantity, BigDecimal(unit))
        o.events += OrderEvent(OrderEventType.CREATED)
        o.buyerUserId = buyer
        return orders.save(o).id!!
    }

    private fun hire(username: String, role: BuiltinRole) =
        call(HttpMethod.POST, "/api/shop/staff", body = mapOf(
            "kind" to "EMPLOYEE", "username" to username, "name" to "Staff", "roleId" to role.roleNo, "password" to "password123", "phones" to listOf("19912345678"),
        )).andExpect { status { is2xxSuccessful() } }

    /** Audit entries are written after commit on another thread: wait for [n] of them. */
    private fun awaitAudit(vararg actions: String) {
        val deadline = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < deadline) {
            val have = actions.all { (jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action = ?", Long::class.java, it) ?: 0L) > 0 }
            if (have) return
            Thread.sleep(50)
        }
        error("Audit entries not written: ${actions.toList()}")
    }

    private fun entries(type: String, query: String = "", user: Long = owner, shop: Long? = null): JsonNode =
        call(HttpMethod.GET, "/api/shop/history/$type$query", user, shop).andExpect { status { isOk() } }.data()

    @Test
    fun `history lists changes by name, per type, and staff see only the types their role allows`() {
        val shop = shopId()
        val vit = listing("Vitamin C")
        // products-service's side: its audit entries come over /internal/audit, its stock history in the read copy.
        fun audit(actor: Long, roles: String, action: String, detail: String) = mvc.post("/internal/audit") {
            contentType = org.springframework.http.MediaType.APPLICATION_JSON
            content = json.writeValueAsString(mapOf(
                "actorId" to actor, "actorRoles" to roles, "action" to action, "entityType" to "Product", "entityId" to vit.toString(),
                "shopId" to shop, "detail" to detail,
            ))
        }.andExpect { status { isOk() } }
        audit(1, "OPERATOR", "PRODUCT_APPROVE", "approved")
        audit(owner, "USER", "LISTING_INVENTORY", "20>30")
        jdbc.update("UPDATE products SET stock = 30 WHERE id = ?", vit)
        jdbc.update(
            "INSERT INTO inventory_changes (shop_id, product_id, before_qty, after_qty, reason, note, created_at) VALUES (?, ?, 20, 30, 'INVENTORY_UPGRADE', 'Recount', ?)",
            shop, vit, java.sql.Timestamp.from(java.time.Instant.now()),
        )
        hire("cs.wang", BuiltinRole.CUSTOMER_SERVICE)
        val o = order(shop, "H100001", vit, 2, "20.00")
        moves.accept(o, owner)
        // An upload, as media-service reports it: "<bytes> <content type> <name>".
        mvc.post("/internal/audit") {
            contentType = MediaType.APPLICATION_JSON
            content = json.writeValueAsString(mapOf(
                "actorId" to owner, "actorRoles" to "USER", "action" to "FILE_ADD", "entityType" to "File", "entityId" to "fabc.png",
                "detail" to "3 image/png pill.png", "shopId" to shop, "eventId" to "media-1",
            ))
        }.andExpect { status { isOk() } }
        awaitAudit("PRODUCT_APPROVE", "LISTING_INVENTORY", "STAFF_CREATE")

        // Product: the platform's approval by name; stock changes are under Inventory instead.
        val product = entries("product")
        val kinds = product["items"].map { it["kind"].asText() }
        assert("PRODUCT_APPROVE" in kinds) { kinds }
        assert("LISTING_INVENTORY" !in kinds) { kinds }
        val approve = product["items"].first { it["kind"].asText() == "PRODUCT_APPROVE" }
        assertEquals("@platform", approve["actor"].asText())
        assertEquals("Vitamin C", approve["subject"].asText())
        assert(entries("inventory")["items"].any { it["extra"].asText().endsWith(">30") && it["subject"].asText() == "Vitamin C" })

        // Account: the owner hired the staff member.
        val hired = entries("account")["items"].first { it["kind"].asText() == "STAFF_CREATE" }
        assertEquals("Zhao Lei", hired["actor"].asText())
        assertEquals("Staff", hired["subject"].asText())

        // Order items, shipping events, files.
        val item = entries("order-item")["items"][0]
        assertEquals("H100001", item["ref"].asText()); assertEquals("2/0", item["extra"].asText()); assertEquals(0, BigDecimal("40.00").compareTo(item["amount"].decimalValue()))
        assert(entries("shipping")["items"].any { it["kind"].asText() == "ACCEPTED" && it["ref"].asText() == "H100001" })
        val file = entries("file")["items"][0]
        assertEquals("pill.png", file["subject"].asText()); assertEquals("Zhao Lei", file["actor"].asText()); assertEquals(3, file["amount"].asInt())
        assertEquals("image/png", file["extra"].asText()); assertEquals("fabc.png", file["ref"].asText()); assertEquals("UPLOAD", file["kind"].asText())

        // Search and dates.
        assert(entries("product", "?q=vitamin")["total"].asLong() >= 1)
        assertEquals(0, entries("product", "?q=zzz")["total"].asLong())
        val today = LocalDate.now()
        assertEquals(0, entries("product", "?from=${today.minusDays(10)}&to=${today.minusDays(5)}&tz=UTC")["total"].asLong())
        call(HttpMethod.GET, "/api/shop/history/product?from=$today&to=${today.minusDays(1)}").andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("END_BEFORE_START") } }
        call(HttpMethod.GET, "/api/shop/history/nothing").andExpect { status { isNotFound() } }

        // Customer service: order items yes, accounts no.
        assertEquals(1, entries("order-item", user = service, shop = shop)["total"].asInt())
        call(HttpMethod.GET, "/api/shop/history/account", service, shop).andExpect { status { isForbidden() } }
    }
}
