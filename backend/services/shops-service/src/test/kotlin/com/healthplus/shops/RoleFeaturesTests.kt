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
        FakeAdmin.reset()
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
        call(HttpMethod.POST, "/api/shop/submissions/$id/actions/submit").andExpect { status { isOk() } }
        call(HttpMethod.PUT, "/api/admin/products/$id/decision", 1, roles = "OPERATOR", body = mapOf("decision" to "APPROVED")).andExpect { status { isOk() } }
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
            "kind" to "DELIVERER", "username" to username, "name" to "Wang", "roleId" to com.healthplus.shops.domain.BuiltinRole.DELIVERER.roleNo, "password" to "password123", "phones" to listOf("19911112222"),
        )).andExpect { status { is2xxSuccessful() } }.data()["id"].asLong()

    @Test
    fun `preview needs its permission (the page is store-service's)`() {
        val shop = shopId()
        clerkWith("PRODUCT_INQUIRY", "PRODUCT_EDIT")
        mvc.shopAccess(clerk, shop, HttpMethod.GET, "/listings/1/preview").andExpect { status { isForbidden() } }
        clerkWith("PRODUCT_PREVIEW")
        mvc.shopAccess(clerk, shop, HttpMethod.GET, "/listings/1/preview").andExpect { status { isOk() } }
    }

    @Test
    fun `analysis pages and their downloads are opened by their own permissions (the pages are statistics-service's)`() {
        val shop = shopId()
        clerkWith("ANALYZE_MONTHLY")
        mvc.shopAccess(clerk, shop, HttpMethod.GET, "/stats/monthly").andExpect { status { isOk() } }
        mvc.shopAccess(clerk, shop, HttpMethod.GET, "/stats/inventory").andExpect { status { isForbidden() } }
        mvc.shopAccess(clerk, shop, HttpMethod.GET, "/stats/export/MONTHLY").andExpect { status { isForbidden() } }
        clerkWith("FINANCE_SALES_DOWNLOAD")
        mvc.shopAccess(clerk, shop, HttpMethod.GET, "/sales-report/export").andExpect { status { isOk() } }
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
