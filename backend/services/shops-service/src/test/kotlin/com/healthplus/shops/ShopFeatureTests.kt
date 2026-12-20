package com.healthplus.shops

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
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
import org.springframework.test.web.servlet.request
import org.springframework.test.web.servlet.post
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The shop features of V3 still here: the wallet copy, settings and score (ads and promotions are promotion-service's). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ShopFeatureTests {

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var finance: FakeFinance
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var moves: OrderMoves
    @Autowired lateinit var caches: CacheManager
    @Autowired lateinit var shops: ShopRepository
    @Autowired lateinit var products: ProductRepository
    @Autowired lateinit var orders: OrderRepository

    @MockBean lateinit var users: UserClient

    private val owner = 2001L
    private val other = 2002L
    private val today: LocalDate = LocalDate.now(ZoneId.of("Asia/Shanghai"))

    @BeforeEach
    fun clean() {
        (FEATURE_TABLES + listOf(
            "audit_log", "staff", "shop_roles", "feedback", "order_events",
            "order_items", "orders", "price_changes", "inventory_changes", "product_variants", "products", "shops",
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

    private fun listing(name: String = "Vitamin C 1000mg", price: String = "100.00", stock: Int = 20, user: Long = owner): Long {
        shopId(user)
        val id = call(HttpMethod.POST, "/api/shop/submissions", user, body = mapOf("name" to name, "kind" to "VITAMIN", "currency" to "RMB", "price" to price, "stock" to stock))
            .andExpect { status { isCreated() } }.data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/submissions/$id/actions/submit", user).andExpect { status { isOk() } }
        call(HttpMethod.PUT, "/api/admin/products/$id/decision", 1, "OPERATOR", body = mapOf("decision" to "APPROVED")).andExpect { status { isOk() } }
        return id
    }

    private fun admin(method: HttpMethod, path: String, body: Any? = null) = call(method, path, 1, "ADMIN", body)

    @Test
    fun `finance-service keeps the shop's copy of the wallet, newest version only`() {
        val shop = shopId()
        fun changed(version: Long, rmb: String) = mvc.post("/internal/finance-events") {
            contentType = MediaType.APPLICATION_JSON
            content = json.writeValueAsString(mapOf("type" to "WALLET_CHANGED", "eventId" to "e$version", "shopId" to shop, "balance" to rmb, "walletUsd" to "1.00", "version" to version))
        }.andExpect { status { isOk() } }
        changed(2, "82.00")
        changed(1, "100.00")
        changed(2, "82.00")
        shops.findById(shop).get().let { assertEquals(0, BigDecimal("82.00").compareTo(it.balance)); assertEquals(2L, it.walletVersion) }
    }

    @Test
    fun `finance-service keeps the copies of bills and deposits History lists, newest version only`() {
        val shop = shopId()
        val id = 990_001L
        fun event(body: Map<String, Any?>) = mvc.post("/internal/finance-events") {
            contentType = MediaType.APPLICATION_JSON
            content = json.writeValueAsString(body + ("shopId" to shop) + ("eventId" to java.util.UUID.randomUUID().toString()))
        }.andExpect { status { isOk() } }
        fun bill(version: Long, status: String, paidAt: String?) = event(mapOf(
            "type" to "BILL_CHANGED", "id" to id, "billNo" to "BL20261210990001", "kind" to "LOWEST_SERVICE", "status" to status,
            "amount" to 18, "issuedAt" to "2026-12-10T01:00:00Z", "dueDate" to "2026-12-17", "paidAt" to paidAt, "confirmedAt" to paidAt,
            "payMethod" to paidAt?.let { "SHOP_WALLET" }, "sourceType" to "LOWEST", "sourceId" to 4, "version" to version,
        ))
        fun billRow() = jdbc.queryForMap("SELECT status, version, issued_at FROM bills WHERE id = ?", id)

        bill(0, "WAITING_PAYMENT", null)                      // a new bill: inserted with finance-service's id
        bill(1, "COMPLETED", "2026-12-11T02:30:00Z")
        bill(0, "WAITING_PAYMENT", null)                      // late and older: ignored
        bill(1, "COMPLETED", "2026-12-11T02:30:00Z")          // a repeat: changes nothing
        billRow().let {
            assertEquals("COMPLETED", it["STATUS"]); assertEquals(1L, (it["VERSION"] as Number).toLong())
            // UTC wall time, like the rows finance-service writes through Hibernate.
            assertEquals(java.time.LocalDateTime.of(2026, 12, 10, 1, 0), (it["ISSUED_AT"] as java.sql.Timestamp).toLocalDateTime())
        }

        fun deposit(version: Long, status: String) = event(mapOf(
            "type" to "DEPOSIT_CHANGED", "id" to id, "amount" to "100.00", "currency" to "RMB", "method" to "ALIPAY", "collateral" to false,
            "status" to status, "requestedAt" to "2026-12-10T03:00:00Z", "decidedAt" to (if (status == "PENDING") null else "2026-12-10T04:00:00Z"),
            "version" to version,
        ))
        deposit(0, "PENDING")
        deposit(1, "COMPLETED")
        assertEquals("COMPLETED", jdbc.queryForObject("SELECT status FROM wallet_deposits WHERE id = ?", String::class.java, id))

        // Both show in History -> Financial.
        call(HttpMethod.GET, "/api/shop/history/financial?from=2026-12-01&to=2026-12-31").andExpect {
            status { isOk() }
            jsonPath("$.data.items[?(@.kind == 'BILL_LOWEST_SERVICE')].ref") { value(org.hamcrest.Matchers.hasItem("BL20261210990001")) }
            // The time the bill was issued, not shifted by the JVM's zone (these tests run in Asia/Tokyo).
            jsonPath("$.data.items[?(@.kind == 'BILL_LOWEST_SERVICE')].at") { value(org.hamcrest.Matchers.hasItem("2026-12-10T01:00:00Z")) }
            jsonPath("$.data.items[?(@.kind == 'DEPOSIT')].extra") { value(org.hamcrest.Matchers.hasItem("COMPLETED")) }
        }

        // A withdrawn unpaid bill: the copy goes; a repeat finds nothing to drop.
        repeat(2) { event(mapOf("type" to "BILL_DELETED", "id" to id, "billNo" to "BL20261210990001")) }
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM bills WHERE id = ?", Long::class.java, id))
        jdbc.update("DELETE FROM wallet_deposits WHERE id = ?", id)
    }

    @Test
    fun `settings - delivery method, regions and management information (the FAQ is admin-service's)`() {
        call(HttpMethod.GET, "/api/shop/delivery-settings").andExpect { jsonPath("$.data.currency") { value("RMB") } }
        val option = mapOf("fee" to "8.00", "companyFee" to "6.00", "days" to "NEXT_DAY", "by" to "18:00")
        val settings = mapOf("currency" to "RMB", "regions" to listOf("Beijing", "Shanghai"), "normal" to option, "outFee" to "2.00", "usePaid" to true,
            "paid" to option + ("days" to "SAME_DAY"), "freeShipping" to "CONDITIONAL", "freeFrom" to "99.00")
        call(HttpMethod.PUT, "/api/shop/delivery-settings", body = settings + ("regions" to listOf("Atlantis"))).andExpect { status { isBadRequest() } }
        call(HttpMethod.PUT, "/api/shop/delivery-settings", body = settings + ("normal" to option + ("by" to "25:00"))).andExpect { status { isBadRequest() } }
        call(HttpMethod.PUT, "/api/shop/delivery-settings", body = settings).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/delivery-settings").andExpect { jsonPath("$.data.regions.length()") { value(2) }; jsonPath("$.data.freeFrom") { value(99.0) } }

        val region = call(HttpMethod.POST, "/api/shop/region-services", body = mapOf("name" to "Major cities", "places" to listOf("Beijing"), "normal" to option))
            .andExpect { jsonPath("$.data.paid") { doesNotExist() } }.data()["id"].asLong()
        call(HttpMethod.PUT, "/api/shop/region-services/$region", body = mapOf("name" to "North", "places" to listOf("Beijing", "Tianjin"), "normal" to option, "paid" to option))
            .andExpect { jsonPath("$.data.places.length()") { value(2) }; jsonPath("$.data.paid.fee") { value(8.0) } }
        call(HttpMethod.DELETE, "/api/shop/region-services/$region").andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/region-services").andExpect { jsonPath("$.data.length()") { value(0) } }

        call(HttpMethod.GET, "/api/shop/management-info").andExpect { jsonPath("$.data.currency") { value("RMB_ONLY") } }
        val info = mapOf("productKinds" to listOf("MEDICINE"), "customTypes" to listOf("Herbal"), "selectedCustom" to listOf("Herbal"), "currency" to "USD_ONLY",
            "contactNumbers" to listOf("19912345678"), "orderStatuses" to listOf("SUBMITTED"), "payMethods" to listOf("WECHAT"), "maxInventoryValue" to 500000, "priceDiscussion" to true)
        call(HttpMethod.PUT, "/api/shop/management-info", body = info + ("contactNumbers" to listOf("123"))).andExpect { status { isBadRequest() } }
        // Any 11 digits starting with 1 used to pass here; only 199 / 197 mobile numbers do now.
        call(HttpMethod.PUT, "/api/shop/management-info", body = info + ("contactNumbers" to listOf("13800000000"))).andExpect { status { isBadRequest() } }
        call(HttpMethod.PUT, "/api/shop/management-info", body = info).andExpect { jsonPath("$.data.currency") { value("RMB_ONLY") } }
        call(HttpMethod.GET, "/api/shop/management-info").andExpect { jsonPath("$.data.customTypes[0]") { value("Herbal") }; jsonPath("$.data.priceDiscussion") { value(true) } }

    }

    @Test
    fun `completed and cancelled orders change the score (the statistics are statistics-service's)`() {
        val p = listing(price = "59.00")
        val shop = shopId()
        fun order(no: String, currency: com.healthplus.shops.domain.Currency = com.healthplus.shops.domain.Currency.RMB): Long {
            val prod = products.findById(p).get()
            val o = Order(
                shopId = shop, orderNo = no, status = OrderStatus.PAID, clientName = "Zhang San", contactName = "Zhang San", contactPhone = "19700000001",
                address = "1 Nanjing Road", paymentMethod = PaymentMethod.ALIPAY, paid = true, deliveryMethod = DeliveryMethod.EXPRESS,
                salesPrice = BigDecimal("118.00"), itemCount = 2, deliveryRequestAt = Instant.now().plus(Duration.ofDays(1)), currency = currency, region = "Shanghai",
            )
            o.items += OrderItem(p, prod.productNo, prod.name, ProductKind.VITAMIN, prod.inventoryId, 2, BigDecimal("59.00"))
            o.events += OrderEvent(OrderEventType.CREATED)
            return orders.save(o).id!!
        }
        val a = order("O200001")
        val b = order("O200002")
        order("O200003", com.healthplus.shops.domain.Currency.USD)
        moves.accept(a, owner)
        moves.awaitService(a, owner)
        moves.arrive(a, owner)
        moves.accept(b, owner)
        moves.cancel(b, owner)

        call(HttpMethod.GET, "/api/shop/score?from=${today.minusDays(1)}&to=$today").andExpect {
            jsonPath("$.data.total") { value(2) }
            jsonPath("$.data.items[0].reason") { value("CANCEL") }
            jsonPath("$.data.items[0].total") { value(1007) }
            jsonPath("$.data.items[1].change") { value(12) }
        }
    }
}
