package com.healthplus.shop

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.shop.domain.BuiltinRole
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
import com.healthplus.shop.domain.ShopRepository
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

/** Warehouse (stock, Product verification, Return processing) and Consignment, with staff limited by their role. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class WarehouseConsignmentTests {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var caches: CacheManager
    @Autowired lateinit var products: ProductRepository
    @Autowired lateinit var orders: OrderRepository
    @Autowired lateinit var shops: ShopRepository

    @MockBean lateinit var users: UserClient

    private val owner = 5101L
    private val keeper = 5102L
    private val supplier = 5103L
    private val stranger = 5104L
    private val netIds = mapOf(keeper to "store.keeper", supplier to "supplier.zhao", stranger to "nobody")

    @BeforeEach
    fun clean() {
        (WAREHOUSE_TABLES + FEATURE_TABLES + listOf(
            "notification_reads", "notification_marks", "notifications",
            "audit_log", "thread_messages", "threads", "staff", "shop_roles", "product_questions", "feedback", "order_events",
            "order_items", "orders", "price_changes", "inventory_changes", "product_variants", "products", "shop_daily_visits", "shops",
        )).forEach { jdbc.execute("DELETE FROM $it") }
        jdbc.update("UPDATE platform_settings SET maintenance_mode = 0, maintenance_message = NULL, order_process_hours = 24")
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
        call(HttpMethod.POST, "/api/shop/submissions/$id/submit").andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/admin/products/$id/approve", 1, roles = "OPERATOR").andExpect { status { isOk() } }
        return id
    }

    private fun stock(id: Long) = products.findById(id).get().stock

    private fun order(shop: Long, no: String, productId: Long, quantity: Int, unit: String): Long {
        val p = products.findById(productId).get()
        val o = Order(
            shopId = shop, orderNo = no, status = OrderStatus.NOT_PROCESSED, clientName = "Zhang San", contactName = "Zhang San",
            contactPhone = "19700000001", address = "1 Nanjing Road", paymentMethod = PaymentMethod.CASH_ON_DELIVERY, paid = false,
            deliveryMethod = DeliveryMethod.EXPRESS, salesPrice = BigDecimal(unit).multiply(BigDecimal(quantity)), itemCount = quantity,
            createdAt = Instant.now().minus(Duration.ofHours(1)), deliveryRequestAt = Instant.now().plus(Duration.ofDays(1)), region = "Shanghai",
        )
        o.items += OrderItem(productId, p.productNo, p.name, ProductKind.VITAMIN, p.inventoryId, quantity, BigDecimal(unit))
        o.events += OrderEvent(OrderEventType.CREATED)
        return orders.save(o).id!!
    }

    private fun hire(username: String, role: BuiltinRole) =
        call(HttpMethod.POST, "/api/shop/staff", body = mapOf(
            "kind" to "EMPLOYEE", "username" to username, "name" to "Staff", "roleId" to role.roleNo, "password" to "password123", "phones" to listOf("19912345678"),
        )).andExpect { status { is2xxSuccessful() } }

    @Test
    fun `received goods count once verified, and managed returns wait for the warehouse`() {
        val shop = shopId()
        val vit = listing("Vitamin D3", stock = 5)
        listing("Zinc tablets", stock = 0)
        call(HttpMethod.GET, "/api/shop/storage/summary?low=10").andExpect {
            jsonPath("$.data.products") { value(2) }
            jsonPath("$.data.totalUnits") { value(5) }
            jsonPath("$.data.lowStock") { value(1) }
            jsonPath("$.data.outOfStock") { value(1) }
        }
        call(HttpMethod.GET, "/api/shop/storage/items?filter=OUT").andExpect { jsonPath("$.data.items[0].name") { value("Zinc tablets") }; jsonPath("$.data.total") { value(1) } }

        // Product verification: nothing changes until verified; a rejection needs a reason; decided once.
        call(HttpMethod.POST, "/api/shop/receipts", body = mapOf("productId" to vit, "quantity" to 30, "batchNo" to "B-2027", "expiryDate" to LocalDate.now().minusDays(2).toString()))
            .andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("EXPIRED") } }
        val r = call(HttpMethod.POST, "/api/shop/receipts", body = mapOf("productId" to vit, "quantity" to 30, "batchNo" to "B-2027", "expiryDate" to LocalDate.now().plusYears(1).toString()))
            .andExpect { status { isOk() }; jsonPath("$.data.status") { value("PENDING") } }.data()["id"].asLong()
        assertEquals(5, stock(vit))
        call(HttpMethod.POST, "/api/shop/receipts/$r/verify").andExpect { status { isOk() }; jsonPath("$.data.status") { value("VERIFIED") } }
        assertEquals(35, stock(vit))
        call(HttpMethod.POST, "/api/shop/receipts/$r/verify").andExpect { status { isConflict() } }
        val bad = call(HttpMethod.POST, "/api/shop/receipts", body = mapOf("productId" to vit, "quantity" to 3)).data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/receipts/$bad/reject", body = mapOf("reason" to "")).andExpect { status { isBadRequest() } }
        call(HttpMethod.POST, "/api/shop/receipts/$bad/reject", body = mapOf("reason" to "Box damaged")).andExpect { jsonPath("$.data.status") { value("REJECTED") } }
        assertEquals(35, stock(vit))

        // Without "Manage returns" a cancel restocks at once; with it, the products wait for Return processing.
        val first = order(shop, "W100001", vit, 2, "100.00")
        call(HttpMethod.POST, "/api/shop/orders/$first/cancel", body = mapOf("reason" to "Out of area")).andExpect { status { isOk() } }
        assertEquals(37, stock(vit))
        val info = call(HttpMethod.GET, "/api/shop/management-info").data()
        call(HttpMethod.PUT, "/api/shop/management-info", body = mapOf(
            "productKinds" to listOf("VITAMIN"), "payMethods" to listOf("ALIPAY"), "orderStatuses" to listOf("SUBMITTED"),
            "maxInventoryValue" to (info["maxInventoryValue"]?.takeIf { !it.isNull }?.asLong() ?: 100000), "returnsManaged" to true,
        )).andExpect { status { isOk() } }
        val second = order(shop, "W100002", vit, 4, "100.00")
        val third = order(shop, "W100003", vit, 1, "100.00")
        call(HttpMethod.POST, "/api/shop/orders/$second/cancel", body = mapOf("reason" to "Buyer changed mind")).andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/orders/$third/cancel", body = mapOf<String, Any>()).andExpect { status { isOk() } }
        assertEquals(37, stock(vit))
        val waiting = call(HttpMethod.GET, "/api/shop/returns?status=PENDING").andExpect { jsonPath("$.data.total") { value(2) } }.data()["items"]
        val ret4 = waiting.single { it["quantity"].asInt() == 4 }["id"].asLong()
        val ret1 = waiting.single { it["quantity"].asInt() == 1 }["id"].asLong()
        call(HttpMethod.POST, "/api/shop/returns/$ret4/restock", body = mapOf("reason" to "Sealed")).andExpect { jsonPath("$.data.status") { value("RESTOCKED") } }
        call(HttpMethod.POST, "/api/shop/returns/$ret1/discard", body = mapOf("reason" to "Opened")).andExpect { jsonPath("$.data.status") { value("DISCARDED") } }
        assertEquals(41, stock(vit))
        call(HttpMethod.GET, "/api/shop/storage/summary").andExpect { jsonPath("$.data.pendingReturns") { value(0) }; jsonPath("$.data.returnsManaged") { value(true) } }

        // A Warehouse employee verifies receipts but cannot touch consignment payments or the wallet.
        hire("store.keeper", BuiltinRole.WAREHOUSE)
        val r2 = call(HttpMethod.POST, "/api/shop/receipts", keeper, shop, mapOf("productId" to vit, "quantity" to 1)).andExpect { status { isOk() } }.data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/receipts/$r2/verify", keeper, shop).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/consignment/payment-requests", keeper, shop).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/wallet", keeper, shop).andExpect { status { isForbidden() } }
        call(HttpMethod.GET, "/api/shop/returns", stranger, shop).andExpect { status { isForbidden() } }
    }

    @Test
    fun `consignors ask, the shop decides, and payouts come from the shop wallet`() {
        val shop = shopId()
        val tea = listing("Herbal tea", price = "50.00", stock = 10)
        val own = listing("Masks", price = "10.00", stock = 10)
        val c = call(HttpMethod.POST, "/api/shop/consignors", body = mapOf("username" to "Supplier.Zhao", "name" to "Zhao Lei", "commissionRate" to 20))
            .andExpect { status { isOk() } }.data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/consignors", body = mapOf("username" to "supplier.zhao", "commissionRate" to 10)).andExpect { status { isConflict() } }
        call(HttpMethod.PUT, "/api/shop/consignment/products/$tea", body = mapOf("consignorId" to c)).andExpect { jsonPath("$.data.consignorName") { value("Zhao Lei") } }

        // The consignor (their Net ID) sees the shop on store/me and their goods on their page; others cannot.
        call(HttpMethod.GET, "/api/shop/store/me", supplier).andExpect { jsonPath("$.data.consignments[0].consignorId") { value(c) }; jsonPath("$.data.consignments[0].products") { value(1) } }
        call(HttpMethod.GET, "/api/shop/consignor/$c/products", supplier).andExpect { jsonPath("$.data.length()") { value(1) } }
        call(HttpMethod.GET, "/api/shop/consignor/$c/products", stranger).andExpect { status { isForbidden() } }
        // Only their own listings.
        call(HttpMethod.POST, "/api/shop/consignor/$c/requests", supplier, body = mapOf("kind" to "INVENTORY", "productId" to own, "quantity" to 5)).andExpect { status { isNotFound() } }

        // Inventory and price requests apply when approved.
        val inv = call(HttpMethod.POST, "/api/shop/consignor/$c/requests", supplier, body = mapOf("kind" to "INVENTORY", "productId" to tea, "quantity" to 15))
            .andExpect { status { isOk() } }.data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/consignment/price-requests/$inv/approve").andExpect { status { isNotFound() } }
        call(HttpMethod.POST, "/api/shop/consignment/inventory-requests/$inv/approve").andExpect { jsonPath("$.data.status") { value("APPROVED") } }
        assertEquals(25, stock(tea))
        val price = call(HttpMethod.POST, "/api/shop/consignor/$c/requests", supplier, body = mapOf("kind" to "PRICE", "productId" to tea, "price" to 60))
            .data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/consignment/price-requests/$price/reject", body = mapOf("reason" to "Too high")).andExpect { jsonPath("$.data.status") { value("REJECTED") } }
        assertEquals(0, BigDecimal("50.00").compareTo(products.findById(tea).get().price))
        // The consignor hears about the decision (their account was remembered from store/me).
        call(HttpMethod.GET, "/api/shop/notifications", supplier).andExpect { jsonPath("$.data.items[0].type") { value("CONSIGN_DECIDED") } }

        // A completed order: ¥100 sold, 20% commission, ¥80 owed. A canceled one is a refund, owed nothing.
        val sold = order(shop, "C200001", tea, 2, "50.00")
        call(HttpMethod.POST, "/api/shop/orders/$sold/await-service").andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/orders/$sold/arrive").andExpect { status { isOk() } }
        val gone = order(shop, "C200002", tea, 1, "50.00")
        call(HttpMethod.POST, "/api/shop/orders/$gone/cancel", body = mapOf<String, Any>()).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/consignment/refunds").andExpect { jsonPath("$.data.total") { value(1) }; jsonPath("$.data.items[0].orderNo") { value("C200002") } }
        val today = LocalDate.now()
        call(HttpMethod.GET, "/api/shop/consignment/finance?from=$today&to=$today").andExpect {
            jsonPath("$.data.salesAmount") { value(100.0) }
            jsonPath("$.data.commission") { value(20.0) }
            jsonPath("$.data.owed") { value(80.0) }
            jsonPath("$.data.rows[0].refunds") { value(1) }
        }

        // Payment: up to what is owed, one at a time, paid from the wallet (refused when it is short).
        call(HttpMethod.POST, "/api/shop/consignor/$c/requests", supplier, body = mapOf("kind" to "PAYMENT", "amount" to 90)).andExpect { status { isBadRequest() } }
        val pay = call(HttpMethod.POST, "/api/shop/consignor/$c/requests", supplier, body = mapOf("kind" to "PAYMENT", "amount" to 60)).data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/consignor/$c/requests", supplier, body = mapOf("kind" to "PAYMENT", "amount" to 10)).andExpect { status { isConflict() } }
        jdbc.update("UPDATE shops SET balance = 50 WHERE id = ?", shop)
        call(HttpMethod.POST, "/api/shop/consignment/payment-requests/$pay/approve").andExpect { status { isConflict() }; jsonPath("$.error.code") { value("INSUFFICIENT_BALANCE") } }
        jdbc.update("UPDATE shops SET balance = 500 WHERE id = ?", shop)
        call(HttpMethod.POST, "/api/shop/consignment/payment-requests/$pay/approve").andExpect { jsonPath("$.data.status") { value("APPROVED") } }
        assertEquals(0, BigDecimal("440").compareTo(shops.findById(shop).get().balance))
        call(HttpMethod.GET, "/api/shop/store/me", supplier).andExpect { jsonPath("$.data.consignments[0].balance") { value(20.0) } }
        call(HttpMethod.GET, "/api/shop/consignor/$c/entries?kind=PAYOUT", supplier).andExpect { jsonPath("$.data.items[0].payable") { value(-60.0) } }

        // A disabled consignor still sees their account but cannot ask for anything.
        call(HttpMethod.PATCH, "/api/shop/consignors/$c/status", body = mapOf("status" to "DISABLED")).andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/consignor/$c/requests", supplier, body = mapOf("kind" to "PAYMENT", "amount" to 5)).andExpect { status { isForbidden() } }
        call(HttpMethod.GET, "/api/shop/consignor/$c/requests", supplier).andExpect { status { isOk() }; jsonPath("$.data.total") { value(3) } }
    }
}

val WAREHOUSE_TABLES = listOf("order_refunds", "stock_receipts", "order_returns", "consign_entries", "consign_requests", "consignors")
