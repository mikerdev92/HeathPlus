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
import com.healthplus.shop.history.HistoryType
import com.healthplus.shop.shop.UserClient
import com.healthplus.shop.shop.UserDto
import com.healthplus.kit.access.Permissions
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

/**
 * Every role permission, one by one: a member whose role holds only that permission gets past the access check on
 * an endpoint of its feature, and a member whose role holds an unrelated permission is refused (403). Also the
 * checks made inside the services, where one endpoint serves several permissions.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PermissionMatrixTests {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var caches: CacheManager
    @Autowired lateinit var orders: OrderRepository

    @MockBean lateinit var users: UserClient

    private val owner = 5301L
    private val member = 5302L

    @BeforeEach
    fun clean() {
        (listOf("shop_team_members", "shop_about") + WAREHOUSE_TABLES + FEATURE_TABLES + listOf(
            "notification_reads", "notification_marks", "notifications",
            "audit_log", "thread_messages", "threads", "staff", "shop_roles", "product_questions", "feedback", "order_events",
            "order_items", "orders", "price_changes", "inventory_changes", "product_variants", "products", "shop_daily_visits", "shops",
        )).forEach { jdbc.execute("DELETE FROM $it") }
        jdbc.update("UPDATE platform_settings SET maintenance_mode = 0, maintenance_message = NULL, order_process_hours = 24")
        caches.cacheNames.forEach { caches.getCache(it)?.clear() }
        `when`(users.get(anyLong())).thenAnswer { UserDto(it.getArgument(0), "Gao Min", "19912345678", "ACTIVE", if (it.getArgument<Long>(0) == member) "member.gao" else null) }
    }

    private fun call(method: HttpMethod, path: String, user: Long = owner, shop: Long? = null, body: Any? = null): ResultActionsDsl =
        mvc.request(method, path) {
            header("X-User-Id", user)
            header("X-User-Roles", "USER")
            shop?.let { header("X-Shop-Id", it) }
            body?.let { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(it) }
        }

    private fun ResultActionsDsl.data(): JsonNode = json.readTree(andReturn().response.contentAsString)["data"]

    private data class Probe(val method: HttpMethod, val path: String, val body: Any? = null)

    private val today = LocalDate.now()
    private val range = "from=${today.minusDays(7)}&to=$today"
    private val empty = emptyMap<String, Any>()

    /** One endpoint per permission (ids that do not exist are fine: past the access check they answer 404 or 409). */
    private val probes: Map<String, Probe> = mapOf(
        "ORDER_PROGRESS" to Probe(HttpMethod.GET, "/orders"),
        "ORDER_DETAILS" to Probe(HttpMethod.GET, "/orders/999999"),
        "ORDER_HISTORY" to Probe(HttpMethod.GET, "/orders/999999"), // the history part is checked below
        "ORDER_CANCEL" to Probe(HttpMethod.POST, "/orders/999999/cancel", mapOf("reason" to "test")),
        "ORDER_ACCEPT" to Probe(HttpMethod.POST, "/orders/999999/accept"),
        "ORDER_ASSIGN" to Probe(HttpMethod.GET, "/orders/deliverer-options"),
        "ORDER_PENDING_DELIVERY" to Probe(HttpMethod.GET, "/deliveries"),
        "ORDER_CHANGE_DELIVERER" to Probe(HttpMethod.PUT, "/orders/999999/deliverer", mapOf("delivererId" to null)),
        "ORDER_START_DELIVERY" to Probe(HttpMethod.POST, "/orders/999999/await-service"),
        "ORDER_COMPLETE" to Probe(HttpMethod.POST, "/orders/999999/arrive"),
        "ORDER_DELIVERY_TIME" to Probe(HttpMethod.PUT, "/orders/999999/delivery-time", empty),
        "ORDER_DELIVERY_INFO" to Probe(HttpMethod.PUT, "/orders/999999/delivery-info", empty),
        "ORDER_DELIVERY_FEE" to Probe(HttpMethod.PATCH, "/orders/delivery-fee", empty),
        "ORDER_ITEMS" to Probe(HttpMethod.PUT, "/orders/999999/products", empty),
        "ORDER_PRINT_STATUS" to Probe(HttpMethod.PATCH, "/orders/print-status", mapOf("ids" to listOf(999999), "printed" to true)),
        "ORDER_PRINT" to Probe(HttpMethod.POST, "/orders/print", mapOf("ids" to listOf(999999))),
        "ORDER_CONSOLIDATE" to Probe(HttpMethod.GET, "/orders/shipments"),
        "ORDER_PACKING" to Probe(HttpMethod.GET, "/orders/packing"),
        "ORDER_RETURNS" to Probe(HttpMethod.GET, "/orders/returnable"),
        "ORDER_DOWNLOAD" to Probe(HttpMethod.GET, "/orders/export?$range"),
        "DELIVERY_FEE" to Probe(HttpMethod.PUT, "/delivery-settings", empty),
        "DELIVERY_REGION" to Probe(HttpMethod.DELETE, "/region-services/999999"),
        "DELIVERY_METHOD" to Probe(HttpMethod.PUT, "/delivery-settings", empty),
        "DELIVERY_REGION_SHIPPING" to Probe(HttpMethod.PUT, "/region-services/999999", empty),
        "DELIVERY_FREE" to Probe(HttpMethod.PUT, "/delivery-settings", empty),
        "DELIVERY_ORDER_SHIPPING" to Probe(HttpMethod.GET, "/deliveries"),
        "DELIVERY_TOTAL_COST" to Probe(HttpMethod.GET, "/shipping-costs?$range"),
        "PRODUCT_INQUIRY" to Probe(HttpMethod.GET, "/listings"),
        "PRODUCT_LOAD" to Probe(HttpMethod.POST, "/submissions", empty),
        "PRODUCT_EDIT" to Probe(HttpMethod.PUT, "/listings/999999", empty),
        "PRODUCT_TRASH" to Probe(HttpMethod.GET, "/trash-classes"),
        "PRODUCT_TO_TRASH" to Probe(HttpMethod.POST, "/listings/999999/trash"),
        "PRODUCT_RESTORE" to Probe(HttpMethod.POST, "/listings/999999/restore"),
        "PRODUCT_DELETE" to Probe(HttpMethod.DELETE, "/listings/999999"),
        "PRODUCT_DUPLICATE" to Probe(HttpMethod.POST, "/duplicates", empty),
        "PRODUCT_FEATURED" to Probe(HttpMethod.PUT, "/listings/999999/featured", mapOf("featured" to true)),
        "PRODUCT_PREVIEW" to Probe(HttpMethod.GET, "/listings/999999/preview"),
        "PRODUCT_RESET" to Probe(HttpMethod.POST, "/listings/999999/reset"),
        "PRODUCT_DOWNLOAD" to Probe(HttpMethod.GET, "/listings/export"),
        "PRODUCT_INVENTORY" to Probe(HttpMethod.GET, "/listings/999999/inventory-history"),
        "PRODUCT_INVENTORY_DOWNLOAD" to Probe(HttpMethod.GET, "/listings/inventory-export"),
        "PRODUCT_PRICE" to Probe(HttpMethod.GET, "/preferentials"),
        "PRODUCT_QA" to Probe(HttpMethod.GET, "/questions"),
        "PRODUCT_HINTS" to Probe(HttpMethod.PUT, "/listings/999999/hints", mapOf("hints" to listOf("a"))),
        "PRODUCT_LOWEST_PRICE" to Probe(HttpMethod.GET, "/lowest-price"),
        "STORAGE_MANAGEMENT" to Probe(HttpMethod.GET, "/receipts"),
        "STORAGE_VERIFICATION" to Probe(HttpMethod.POST, "/receipts/999999/verify"),
        "STORAGE_RETURNS" to Probe(HttpMethod.POST, "/returns/999999/restock"),
        "SERVICE_ANNOUNCEMENTS" to Probe(HttpMethod.POST, "/ads/censor-news", empty),
        "SERVICE_WRITE_FEEDBACK" to Probe(HttpMethod.POST, "/threads", mapOf("channel" to "ADMIN", "purpose" to "Question", "content" to "Hello")),
        "SERVICE_RESPOND" to Probe(HttpMethod.POST, "/threads", mapOf("channel" to "USERS", "purpose" to "Notice", "content" to "Hello")),
        "SERVICE_PRODUCT_FEEDBACK" to Probe(HttpMethod.GET, "/feedback"),
        "SERVICE_COMPANY_FEEDBACK" to Probe(HttpMethod.GET, "/feedback"),
        "SERVICE_MORE_ITEMS" to Probe(HttpMethod.GET, "/threads/999999/items"),
        "FINANCE_SALES_VIEW" to Probe(HttpMethod.GET, "/dashboard/sales"),
        "FINANCE_SALES_DOWNLOAD" to Probe(HttpMethod.GET, "/sales-report/export?range=TODAY"),
        "FINANCE_INVOICES" to Probe(HttpMethod.GET, "/bills"),
        "FINANCE_INVOICE_STATUS" to Probe(HttpMethod.POST, "/bills/BL000/pay", mapOf("method" to "ALIPAY")),
        "FINANCE_WALLET" to Probe(HttpMethod.GET, "/deposits"),
        "FINANCE_WALLET_MANAGE" to Probe(HttpMethod.POST, "/deposits", empty),
        "AD_BUNDLES" to Probe(HttpMethod.GET, "/bundles"),
        "AD_BUNDLE_EDIT" to Probe(HttpMethod.POST, "/bundles", empty),
        "AD_PRIORITY" to Probe(HttpMethod.DELETE, "/ads/999999"),
        "AD_CATEGORY" to Probe(HttpMethod.GET, "/classification/themes"),
        "AD_WALLET" to Probe(HttpMethod.POST, "/ads/999999/pay-wallet"),
        "EMPLOYEE_VIEW" to Probe(HttpMethod.GET, "/employees"),
        "EMPLOYEE_ADD" to Probe(HttpMethod.POST, "/staff", empty),
        "EMPLOYEE_APPROVAL" to Probe(HttpMethod.PATCH, "/staff/999999/status", mapOf("status" to "DISABLED")),
        "EMPLOYEE_EDIT" to Probe(HttpMethod.PUT, "/staff/999999", empty),
        "EMPLOYEE_PASSWORD" to Probe(HttpMethod.POST, "/staff/999999/password", mapOf("password" to "password123")),
        "EMPLOYEE_ROLES" to Probe(HttpMethod.POST, "/roles", empty),
        "FILES_VIEW" to Probe(HttpMethod.GET, "/files"),
        "SITE_COMPANY" to Probe(HttpMethod.PUT, "/management-info", empty),
        "SITE_ABOUT" to Probe(HttpMethod.PUT, "/site/about", mapOf("content" to "About")),
        "SITE_TEAM" to Probe(HttpMethod.POST, "/site/team", mapOf("name" to "Liu", "position" to "Manager")),
        "ANALYZE_COMPREHENSIVE" to Probe(HttpMethod.GET, "/stats/credit"),
        "ANALYZE_ORDERS" to Probe(HttpMethod.GET, "/stats/orders"),
        "ANALYZE_PRODUCTS" to Probe(HttpMethod.GET, "/stats/products/999999"),
        "ANALYZE_EARNINGS" to Probe(HttpMethod.GET, "/stats/earnings"),
        "ANALYZE_CLIENTS" to Probe(HttpMethod.GET, "/stats/clients"),
        "ANALYZE_PRODUCT_TYPES" to Probe(HttpMethod.GET, "/stats/products"),
        "ANALYZE_VISITORS" to Probe(HttpMethod.GET, "/stats/visitors"),
        "ANALYZE_DELIVERY" to Probe(HttpMethod.GET, "/stats/deliveries"),
        "ANALYZE_STAFF" to Probe(HttpMethod.GET, "/stats/employees"),
        "ANALYZE_PRICE_COMPARE" to Probe(HttpMethod.GET, "/stats/price-compare"),
        "ANALYZE_INVENTORY" to Probe(HttpMethod.GET, "/stats/inventory"),
        "ANALYZE_DOWNLOAD" to Probe(HttpMethod.GET, "/stats/export/MONTHLY"),
        "ANALYZE_MONTHLY" to Probe(HttpMethod.GET, "/stats/monthly"),
        "CONSIGN_PRODUCTS" to Probe(HttpMethod.GET, "/consignment/products"),
        "CONSIGN_INVENTORY_REQUESTS" to Probe(HttpMethod.GET, "/consignment/inventory-requests"),
        "CONSIGN_PRICE_REQUESTS" to Probe(HttpMethod.GET, "/consignment/price-requests"),
        "CONSIGN_PAYMENT_REQUESTS" to Probe(HttpMethod.GET, "/consignment/payment-requests"),
        "CONSIGN_CONSIGNORS" to Probe(HttpMethod.POST, "/consignors", empty),
        "CONSIGN_FINANCE" to Probe(HttpMethod.GET, "/consignment/finance"),
        "CONSIGN_REFUNDS" to Probe(HttpMethod.GET, "/consignment/refunds"),
        "HISTORY_SCORE" to Probe(HttpMethod.GET, "/score"),
    ) + HistoryType.entries.associate { it.permission to Probe(HttpMethod.GET, "/history/${it.path}?$range") }

    private var roleId = 0L

    /** The member's role now holds exactly [permissions]. */
    private fun grant(vararg permissions: String) {
        call(HttpMethod.PUT, "/api/shop/roles/$roleId", body = mapOf("name" to "Probe", "permissions" to permissions.toList())).andExpect { status { isOk() } }
        caches.cacheNames.forEach { caches.getCache(it)?.clear() }
    }

    private fun setUp(): Long {
        val shop = call(HttpMethod.GET, "/api/shop/me").andExpect { status { isOk() } }.data()["id"].asLong()
        roleId = call(HttpMethod.POST, "/api/shop/roles", body = mapOf("name" to "Probe", "permissions" to listOf("FILES_VIEW")))
            .andExpect { status { isCreated() } }.data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/staff", body = mapOf(
            "kind" to "EMPLOYEE", "username" to "member.gao", "name" to "Gao", "roleId" to roleId, "password" to "password123", "phones" to listOf("19912345678"),
        )).andExpect { status { is2xxSuccessful() } }
        return shop
    }

    private fun status(shop: Long, p: Probe): Int =
        // Finance pages are finance-service's: what matters here is what shop-service tells it.
        if (FinancePaths.owns(p.path)) mvc.shopAccess(member, shop, p.method, p.path).andReturn().response.status
        else call(p.method, "/api/shop" + p.path, member, shop, p.body).andReturn().response.status

    @Test
    fun `every permission opens its own feature and nothing else opens it`() {
        val shop = setUp()
        assertEquals(Permissions.ALL, probes.keys, "every permission needs a probe")
        val failures = mutableListOf<String>()
        for ((permission, probe) in probes) {
            grant(permission)
            val allowed = status(shop, probe)
            if (allowed == 403) failures += "$permission: refused with its own permission at ${probe.method} ${probe.path}"
            grant(if (permission == "FILES_VIEW") "HISTORY_SCORE" else "FILES_VIEW")
            val denied = status(shop, probe)
            if (denied != 403) failures += "$permission: ${probe.method} ${probe.path} answered $denied without the permission"
        }
        assertTrue(failures.isEmpty(), failures.joinToString("\n"))
    }

    @Test
    fun `every permission can read the list its feature works on`() {
        val shop = setUp()
        val pages = mapOf(
            "ORDER" to "/orders", "PRODUCTS" to "/listings", "EMPLOYEE" to "/employees", "DELIVERY" to "/delivery-settings",
            "SERVICE" to "/threads?channel=USERS", "AD" to "/ads?kind=NEWS", "SITE" to "/management-info", "CONSIGNMENT" to "/consignment/summary",
        )
        val failures = mutableListOf<String>()
        for ((group, path) in pages) for (permission in Permissions.GROUPS.getValue(group)) {
            grant(permission)
            val st = status(shop, Probe(HttpMethod.GET, path))
            if (st == 403) failures += "$permission cannot read $path"
        }
        grant("FINANCE_SALES_DOWNLOAD")
        if (status(shop, Probe(HttpMethod.GET, "/stats/products")) == 403) failures += "FINANCE_SALES_DOWNLOAD cannot open the Sales report"
        grant("ANALYZE_MONTHLY")
        listOf("/stats/sale-status", "/stats/credit", "/stats/search-words").forEach {
            if (status(shop, Probe(HttpMethod.GET, it)) != 403) failures += "ANALYZE_MONTHLY opened $it"
        }
        grant("ORDER_PRINT")
        if (status(shop, Probe(HttpMethod.GET, "/orders/999999")) != 403) failures += "ORDER_PRINT opened order details"
        assertTrue(failures.isEmpty(), failures.joinToString("\n"))
    }

    @Test
    fun `checks inside the services split shared endpoints by permission`() {
        val shop = setUp()
        // Order history in order details.
        val o = orders.save(Order(
            shopId = shop, orderNo = "M700001", status = OrderStatus.NOT_PROCESSED, clientName = "Zhang San", contactName = "Zhang San",
            contactPhone = "19700000001", address = "1 Nanjing Road", paymentMethod = PaymentMethod.CASH_ON_DELIVERY, paid = false,
            deliveryMethod = DeliveryMethod.EXPRESS, salesPrice = BigDecimal("10.00"), itemCount = 1,
            createdAt = Instant.now().minus(Duration.ofHours(1)), deliveryRequestAt = Instant.now().plus(Duration.ofDays(1)), region = "Shanghai",
        ).also { it.events += OrderEvent(OrderEventType.CREATED) }).id!!
        grant("ORDER_DETAILS")
        call(HttpMethod.GET, "/api/shop/orders/$o", member, shop).andExpect { status { isOk() }; jsonPath("$.data.history[0]") { doesNotExist() } }
        grant("ORDER_DETAILS", "ORDER_HISTORY")
        call(HttpMethod.GET, "/api/shop/orders/$o", member, shop).andExpect { jsonPath("$.data.history[0]") { exists() } }

        // Writing to management vs answering customers.
        grant("SERVICE_RESPOND")
        call(HttpMethod.POST, "/api/shop/threads", member, shop, probes.getValue("SERVICE_WRITE_FEEDBACK").body).andExpect { status { isForbidden() } }
        grant("SERVICE_WRITE_FEEDBACK")
        call(HttpMethod.POST, "/api/shop/threads", member, shop, probes.getValue("SERVICE_RESPOND").body).andExpect { status { isForbidden() } }
        call(HttpMethod.POST, "/api/shop/threads", member, shop, probes.getValue("SERVICE_WRITE_FEEDBACK").body).andExpect { status { isCreated() } }

        // Ads: removing needs priority management; the wallet alone may only pay.
        grant("AD_WALLET")
        call(HttpMethod.DELETE, "/api/shop/ads/999999", member, shop).andExpect { status { isForbidden() } }
        call(HttpMethod.POST, "/api/shop/ads/999999/pay-wallet", member, shop).andExpect { status { isNotFound() } }
        mvc.shopAccess(member, shop, HttpMethod.GET, "/wallet").andExpect { status { isOk() } }

        // Region services: adding needs region settings; region shipping alone cannot.
        grant("DELIVERY_REGION_SHIPPING")
        val region = mapOf("name" to "East", "places" to listOf("Shanghai"),
            "normal" to mapOf("fee" to 5, "days" to "NEXT_DAY", "by" to "18:00"))
        call(HttpMethod.POST, "/api/shop/region-services", member, shop, region).andExpect { status { isForbidden() } }
        grant("DELIVERY_REGION")
        val id = call(HttpMethod.POST, "/api/shop/region-services", member, shop, region).andExpect { status { is2xxSuccessful() } }.data()["id"].asLong()
        call(HttpMethod.PUT, "/api/shop/region-services/$id", member, shop, region + ("normal" to mapOf("fee" to 9, "days" to "NEXT_DAY", "by" to "18:00")))
            .andExpect { status { isForbidden() } }
        grant("DELIVERY_REGION_SHIPPING")
        call(HttpMethod.PUT, "/api/shop/region-services/$id", member, shop, region + ("normal" to mapOf("fee" to 9, "days" to "NEXT_DAY", "by" to "18:00")))
            .andExpect { status { isOk() } }
        call(HttpMethod.DELETE, "/api/shop/region-services/$id", member, shop).andExpect { status { isForbidden() } }

        // Staff approval: ban and allow again.
        grant("EMPLOYEE_APPROVAL")
        val other = call(HttpMethod.POST, "/api/shop/staff", body = mapOf(
            "kind" to "EMPLOYEE", "username" to "other.zhu", "name" to "Zhu", "roleId" to roleId, "password" to "password123", "phones" to listOf("19912340000"),
        )).data()["id"].asLong()
        call(HttpMethod.PATCH, "/api/shop/staff/$other/status", member, shop, mapOf("status" to "DISABLED")).andExpect { status { isOk() } }
        call(HttpMethod.PATCH, "/api/shop/staff/$other/status", member, shop, mapOf("status" to "ACTIVE")).andExpect { status { isOk() } }
    }
}
