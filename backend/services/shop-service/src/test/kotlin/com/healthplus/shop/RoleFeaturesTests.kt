package com.healthplus.shop

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.shop.domain.DeliveryMethod
import com.healthplus.shop.domain.Order
import com.healthplus.shop.domain.OrderEvent
import com.healthplus.shop.domain.OrderEventType
import com.healthplus.shop.domain.OrderItem
import com.healthplus.shop.domain.OrderRepository
import com.healthplus.shop.domain.OrderStatus
import com.healthplus.shop.domain.PaymentMethod
import com.healthplus.shop.domain.ProductKind
import com.healthplus.shop.domain.ProductRepository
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
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The features behind single role permissions: deliverers, product extras, downloads, analysis, site pages, shipping costs. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RoleFeaturesTests {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var caches: CacheManager
    @Autowired lateinit var products: ProductRepository
    @Autowired lateinit var orders: OrderRepository

    @MockBean lateinit var users: UserClient

    private val owner = 5201L
    private val clerk = 5202L
    private val netIds = mapOf(clerk to "clerk.chen")

    @BeforeEach
    fun clean() {
        (listOf("shop_team_members", "shop_about") + WAREHOUSE_TABLES + FEATURE_TABLES + listOf(
            "notification_reads", "notification_marks", "notifications",
            "audit_log", "thread_messages", "threads", "staff", "shop_roles", "product_questions", "feedback", "order_events",
            "order_items", "orders", "price_changes", "inventory_changes", "product_variants", "products", "shop_daily_visits", "shops",
        )).forEach { jdbc.execute("DELETE FROM $it") }
        jdbc.update("UPDATE platform_settings SET maintenance_mode = 0, maintenance_message = NULL, order_process_hours = 24")
        caches.cacheNames.forEach { caches.getCache(it)?.clear() }
        `when`(users.get(anyLong())).thenAnswer { UserDto(it.getArgument(0), "Chen Jing", "19912345678", "ACTIVE", netIds[it.getArgument(0)]) }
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
        call(HttpMethod.POST, "/api/shop/submissions/$id/submit").andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/admin/products/$id/approve", 1, roles = "OPERATOR").andExpect { status { isOk() } }
        return id
    }

    private fun order(shop: Long, no: String, productId: Long, quantity: Int, unit: String, fee: String = "8.00"): Long {
        val p = products.findById(productId).get()
        val o = Order(
            shopId = shop, orderNo = no, status = OrderStatus.NOT_PROCESSED, clientName = "Zhang San", contactName = "Zhang San",
            contactPhone = "19700000001", address = "1 Nanjing Road", paymentMethod = PaymentMethod.CASH_ON_DELIVERY, paid = false,
            deliveryMethod = DeliveryMethod.EXPRESS, salesPrice = BigDecimal(unit).multiply(BigDecimal(quantity)), itemCount = quantity,
            createdAt = Instant.now().minus(Duration.ofHours(1)), deliveryRequestAt = Instant.now().plus(Duration.ofDays(1)), region = "Shanghai",
        )
        o.deliveryFee = BigDecimal(fee)
        o.items += OrderItem(productId, p.productNo, p.name, ProductKind.VITAMIN, p.inventoryId, quantity, BigDecimal(unit))
        o.events += OrderEvent(OrderEventType.CREATED)
        return orders.save(o).id!!
    }

    /** A custom role holding exactly [permissions], given to the clerk. */
    private fun clerkWith(vararg permissions: String) {
        val role = call(HttpMethod.POST, "/api/shop/roles", body = mapOf("name" to "Role ${permissions.joinToString("").hashCode()}", "permissions" to permissions.toList()))
            .andExpect { status { isCreated() } }.data()["id"].asLong()
        val existing = jdbc.queryForList("SELECT id FROM staff WHERE username = 'clerk.chen'", Long::class.java).firstOrNull()
        if (existing == null) call(HttpMethod.POST, "/api/shop/staff", body = mapOf(
            "kind" to "EMPLOYEE", "username" to "clerk.chen", "name" to "Chen", "roleId" to role, "password" to "password123", "phones" to listOf("19912345678"),
        )).andExpect { status { is2xxSuccessful() } }
        else call(HttpMethod.PUT, "/api/shop/staff/$existing", body = mapOf("roleId" to role, "phones" to listOf("19912345678"))).andExpect { status { isOk() } }
    }

    private fun deliverer(username: String): Long =
        call(HttpMethod.POST, "/api/shop/staff", body = mapOf(
            "kind" to "DELIVERER", "username" to username, "name" to "Wang", "roleId" to com.healthplus.shop.domain.BuiltinRole.DELIVERER.roleNo, "password" to "password123", "phones" to listOf("19911112222"),
        )).andExpect { status { is2xxSuccessful() } }.data()["id"].asLong()

    @Test
    fun `a deliverer is assigned before delivery and changed during it, each with its own permission`() {
        val shop = shopId()
        val vit = listing("Vitamin C")
        val o = order(shop, "D500001", vit, 1, "50.00")
        val wang = deliverer("dlv.wang")
        val li = deliverer("dlv.li")
        call(HttpMethod.GET, "/api/shop/orders/deliverer-options").andExpect { jsonPath("$.data.length()") { value(2) } }
        call(HttpMethod.PUT, "/api/shop/orders/$o/deliverer", body = mapOf("delivererId" to 999999)).andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("UNKNOWN_DELIVERER") } }

        clerkWith("ORDER_ASSIGN", "ORDER_DETAILS")
        call(HttpMethod.PUT, "/api/shop/orders/$o/deliverer", clerk, shop, mapOf("delivererId" to wang))
            .andExpect { status { isOk() }; jsonPath("$.data.delivererName") { value("Wang") } }
        // History needs its own permission.
        call(HttpMethod.GET, "/api/shop/orders/$o", clerk, shop).andExpect { status { isOk() }; jsonPath("$.data.history[0]") { doesNotExist() } }

        call(HttpMethod.POST, "/api/shop/orders/$o/await-service").andExpect { status { isOk() } }
        call(HttpMethod.PUT, "/api/shop/orders/$o/deliverer", clerk, shop, mapOf("delivererId" to li))
            .andExpect { status { isForbidden() }; jsonPath("$.error.code") { value("PERMISSION_DENIED") } }
        call(HttpMethod.PUT, "/api/shop/orders/$o/deliverer", body = mapOf("delivererId" to li)).andExpect { status { isOk() }; jsonPath("$.data.delivererId") { value(li) } }

        // Delivered: the cost to the shop is set from the delivery settings, and can be entered.
        call(HttpMethod.POST, "/api/shop/orders/$o/arrive").andExpect { status { isOk() } }
        call(HttpMethod.PUT, "/api/shop/orders/$o/deliverer", body = mapOf("delivererId" to wang)).andExpect { status { isConflict() } }
        val today = LocalDate.now().toString()
        val range = "from=${LocalDate.now().minusDays(1)}&to=${LocalDate.now().plusDays(1)}&tz=UTC"
        call(HttpMethod.GET, "/api/shop/shipping-costs?$range").andExpect {
            status { isOk() }
            jsonPath("$.data.orders") { value(1) }
            jsonPath("$.data.charged") { value(8.0) }
            jsonPath("$.data.page.items[0].estimated") { value(true) }
        }
        call(HttpMethod.PUT, "/api/shop/shipping-costs/$o", body = mapOf("cost" to 5.5)).andExpect { status { isOk() }; jsonPath("$.data.estimated") { value(false) } }
        call(HttpMethod.GET, "/api/shop/shipping-costs?$range").andExpect { jsonPath("$.data.cost") { value(5.5) }; jsonPath("$.data.balance") { value(2.5) } }
        call(HttpMethod.GET, "/api/shop/shipping-costs?$range", clerk, shop).andExpect { status { isForbidden() } }
        assertTrue(today.isNotEmpty())
    }

    @Test
    fun `featured, hints, reset and preview each need their permission`() {
        val shop = shopId()
        val id = listing("Fish oil", price = "88.00")
        call(HttpMethod.PUT, "/api/shop/listings/$id/featured", body = mapOf("featured" to true)).andExpect { status { isOk() }; jsonPath("$.data.featured") { value(true) } }
        call(HttpMethod.PUT, "/api/shop/listings/$id/hints", body = mapOf("hints" to listOf("Take after meals", " ", "Keep dry")))
            .andExpect { status { isOk() }; jsonPath("$.data.hints.length()") { value(2) } }
        call(HttpMethod.PUT, "/api/shop/listings/$id/hints", body = mapOf("hints" to listOf("x".repeat(61)))).andExpect { status { isBadRequest() } }
        call(HttpMethod.PUT, "/api/shop/listings/$id/hints", body = mapOf("hints" to List(6) { "h$it" })).andExpect { status { isBadRequest() } }
        call(HttpMethod.GET, "/api/shop/listings/$id/preview").andExpect { status { isOk() }; jsonPath("$.data.hints[0]") { value("Take after meals") } }

        call(HttpMethod.POST, "/api/shop/listings/$id/reset").andExpect { status { isConflict() }; jsonPath("$.error.code") { value("NOTHING_TO_RESET") } }
        call(HttpMethod.PUT, "/api/shop/listings/$id", body = mapOf("currency" to "RMB", "price" to 99.0, "additionalInfo" to "New text", "recommended" to true))
            .andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/listings/$id/reset").andExpect { status { isOk() } }
        assertEquals(0, BigDecimal("88.00").compareTo(products.findById(id).get().price))

        clerkWith("PRODUCT_INQUIRY", "PRODUCT_EDIT")
        call(HttpMethod.PUT, "/api/shop/listings/$id/featured", clerk, shop, mapOf("featured" to false)).andExpect { status { isForbidden() } }
        call(HttpMethod.PUT, "/api/shop/listings/$id/hints", clerk, shop, mapOf("hints" to listOf("a"))).andExpect { status { isForbidden() } }
        call(HttpMethod.GET, "/api/shop/listings/$id/preview", clerk, shop).andExpect { status { isForbidden() } }
        // Editing may not switch Featured without that permission.
        call(HttpMethod.PUT, "/api/shop/listings/$id", clerk, shop, mapOf("currency" to "RMB", "price" to 90.0, "recommended" to false))
            .andExpect { status { isForbidden() } }
    }

    @Test
    fun `downloads are CSV files and analysis pages answer`() {
        val shop = shopId()
        val id = listing("Calcium =tablets", stock = 3)
        order(shop, "A600001", id, 2, "100.00")
        val csv = call(HttpMethod.GET, "/api/shop/listings/export").andExpect { status { isOk() } }.andReturn().response
        assertTrue(csv.contentType!!.startsWith("text/csv"))
        assertTrue(csv.getContentAsString(Charsets.UTF_8).contains("'=tablets") || csv.getContentAsString(Charsets.UTF_8).contains("Calcium =tablets"))
        call(HttpMethod.GET, "/api/shop/listings/inventory-export").andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/stats/monthly?year=${LocalDate.now().year}&tz=UTC").andExpect { status { isOk() }; jsonPath("$.data.months.length()") { value(12) } }
        call(HttpMethod.GET, "/api/shop/stats/inventory?lowAt=5").andExpect { status { isOk() }; jsonPath("$.data.items[0].level") { value("LOW") } }
        call(HttpMethod.GET, "/api/shop/stats/price-compare").andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/stats/export/MONTHLY?year=${LocalDate.now().year}").andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/sales-report/export?range=TODAY").andExpect { status { isOk() } }

        clerkWith("ANALYZE_MONTHLY")
        call(HttpMethod.GET, "/api/shop/stats/monthly?year=${LocalDate.now().year}", clerk, shop).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/stats/inventory", clerk, shop).andExpect { status { isForbidden() } }
        call(HttpMethod.GET, "/api/shop/stats/export/MONTHLY", clerk, shop).andExpect { status { isForbidden() } }
        call(HttpMethod.GET, "/api/shop/listings/export", clerk, shop).andExpect { status { isForbidden() } }
    }

    @Test
    fun `about us and the team are kept by their own permissions`() {
        val shop = shopId()
        call(HttpMethod.PUT, "/api/shop/site/about", body = mapOf("content" to "Since 2010.")).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/site/about").andExpect { jsonPath("$.data.content") { value("Since 2010.") } }
        val a = call(HttpMethod.POST, "/api/shop/site/team", body = mapOf("name" to "Liu", "position" to "Manager")).andExpect { status { is2xxSuccessful() } }.data()
        val b = call(HttpMethod.POST, "/api/shop/site/team", body = mapOf("name" to "Sun", "position" to "Pharmacist", "intro" to "10 years")).data()
        val first = a.last()["id"].asLong()
        val second = b.last()["id"].asLong()
        call(HttpMethod.PUT, "/api/shop/site/team/order", body = mapOf("ids" to listOf(second, first))).andExpect { jsonPath("$.data[0].name") { value("Sun") } }
        call(HttpMethod.PUT, "/api/shop/site/team/$first", body = mapOf("name" to "Liu", "position" to "Owner")).andExpect { status { isOk() } }
        call(HttpMethod.DELETE, "/api/shop/site/team/$second").andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/site/team").andExpect { jsonPath("$.data.length()") { value(1) }; jsonPath("$.data[0].position") { value("Owner") } }

        clerkWith("SITE_ABOUT")
        call(HttpMethod.GET, "/api/shop/site/team", clerk, shop).andExpect { status { isOk() } }
        call(HttpMethod.PUT, "/api/shop/site/about", clerk, shop, mapOf("content" to "Hello")).andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/site/team", clerk, shop, mapOf("name" to "X", "position" to "Y")).andExpect { status { isForbidden() } }
    }

    @Test
    fun `the delivery method page changes only the parts a role holds`() {
        val shop = shopId()
        val settings = call(HttpMethod.GET, "/api/shop/delivery-settings").andExpect { status { isOk() } }.data()
        @Suppress("UNCHECKED_CAST")
        val body = (json.convertValue(settings, Map::class.java) as Map<String, Any?>) + ("freeFrom" to 100)
        call(HttpMethod.PUT, "/api/shop/delivery-settings", body = body).andExpect { status { isOk() } }
        clerkWith("DELIVERY_FEE")
        val fee = (body["normal"] as Map<*, *>).toMutableMap().apply { put("fee", 12.5) }
        call(HttpMethod.PUT, "/api/shop/delivery-settings", clerk, shop, body + ("normal" to fee)).andExpect { status { isOk() } }
        call(HttpMethod.PUT, "/api/shop/delivery-settings", clerk, shop, body + ("normal" to fee) + ("freeShipping" to "ALWAYS"))
            .andExpect { status { isForbidden() }; jsonPath("$.error.code") { value("PERMISSION_DENIED") } }
    }
}
