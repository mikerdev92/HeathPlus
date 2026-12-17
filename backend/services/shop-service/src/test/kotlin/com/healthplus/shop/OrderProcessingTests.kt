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

/** Order processing: print, packing, ship together, returns after delivery, download; staff limited by their role. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OrderProcessingTests {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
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
            "notification_reads", "notification_marks", "notifications", "return_requests",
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

    @Test
    fun `print marks, packing required before delivery, and orders shipped together go out together`() {
        val shop = shopId()
        val vit = listing("Vitamin C", stock = 50)
        val a = order(shop, "P300001", vit, 1, "20.00")
        val b = order(shop, "P300002", vit, 2, "20.00")
        val other = order(shop, "P300003", vit, 1, "20.00", phone = "19700000009", address = "9 Huaihai Road")
        listOf(a, b, other).forEach { call(HttpMethod.POST, "/api/shop/orders/$it/accept").andExpect { status { isOk() } } }

        // Print: accepted orders wait to be printed; printing marks them (and counts); the mark can be cleared.
        call(HttpMethod.GET, "/api/shop/order-processing/summary").andExpect { jsonPath("$.data.toPrint") { value(3) }; jsonPath("$.data.toPack") { value(3) } }
        call(HttpMethod.POST, "/api/shop/orders/print", body = mapOf("ids" to listOf(a, b))).andExpect { jsonPath("$.data[0].printCount") { value(1) }; jsonPath("$.data[0].items.length()") { value(1) } }
        call(HttpMethod.POST, "/api/shop/orders/print", body = mapOf("ids" to listOf(a))).andExpect { jsonPath("$.data[0].printCount") { value(2) } }
        call(HttpMethod.GET, "/api/shop/orders/print-queue?filter=PRINTED").andExpect { jsonPath("$.data.total") { value(2) } }
        call(HttpMethod.PATCH, "/api/shop/orders/print-status", body = mapOf("ids" to listOf(b), "printed" to false)).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/orders/print-queue").andExpect { jsonPath("$.data.total") { value(2) } }

        // Ship together: same phone and address only; the pair is offered, the other order is not.
        call(HttpMethod.GET, "/api/shop/orders/shipments").andExpect { jsonPath("$.data.length()") { value(1) }; jsonPath("$.data[0].orders.length()") { value(2) } }
        call(HttpMethod.POST, "/api/shop/orders/shipments", body = mapOf("ids" to listOf(a, other))).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("NOT_SAME_ADDRESS") } }
        call(HttpMethod.POST, "/api/shop/orders/shipments", body = mapOf("ids" to listOf(a, b))).andExpect { jsonPath("$.data.shipmentNo") { value("SP300001") } }

        // Packing required: the shipment goes out only when every order in it is packed, and then together.
        val info = call(HttpMethod.GET, "/api/shop/management-info").data()
        call(HttpMethod.PUT, "/api/shop/management-info", body = mapOf(
            "productKinds" to listOf("VITAMIN"), "payMethods" to listOf("ALIPAY"), "orderStatuses" to listOf("SUBMITTED"),
            "maxInventoryValue" to (info["maxInventoryValue"]?.takeIf { !it.isNull }?.asLong() ?: 100000), "packingRequired" to true,
        )).andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/orders/$a/pack").andExpect { jsonPath("$.data.packedAt") { exists() } }
        call(HttpMethod.POST, "/api/shop/orders/$a/await-service").andExpect { status { isConflict() }; jsonPath("$.error.code") { value("NOT_PACKED") } }
        hire("pharm.li", BuiltinRole.PHARMACIST)
        call(HttpMethod.POST, "/api/shop/orders/$b/pack", pharmacist, shop).andExpect { status { isOk() }; jsonPath("$.data.packedBy") { value("Staff") } }
        call(HttpMethod.POST, "/api/shop/orders/print", pharmacist, shop, mapOf("ids" to listOf(b))).andExpect { status { isForbidden() } }
        call(HttpMethod.POST, "/api/shop/orders/$a/await-service").andExpect { status { isOk() } }
        assertEquals(OrderStatus.PROGRESSING, orders.findById(b).get().status)
        call(HttpMethod.POST, "/api/shop/orders/$b/arrive").andExpect { status { isOk() } }
        assertEquals(true, orders.findById(a).get().arrivedAt != null)
        call(HttpMethod.POST, "/api/shop/orders/$a/unpack").andExpect { status { isConflict() } }
    }

    @Test
    fun `returns after delivery restock, refund at most the price, and tell the buyer`() {
        val shop = shopId()
        val vit = listing("Fish oil", stock = 10)
        val o = order(shop, "R400001", vit, 3, "30.00")
        call(HttpMethod.POST, "/api/shop/orders/$o/await-service").andExpect { status { isOk() } }
        val item = call(HttpMethod.GET, "/api/shop/orders/$o").data()["items"][0]["id"].asLong()
        call(HttpMethod.POST, "/api/shop/orders/$o/return", body = mapOf("lines" to listOf(mapOf("itemId" to item, "quantity" to 1)), "refund" to 30, "reason" to "Broken"))
            .andExpect { status { isConflict() } }
        call(HttpMethod.POST, "/api/shop/orders/$o/arrive").andExpect { status { isOk() } }
        assertEquals(10, stock(vit))

        call(HttpMethod.GET, "/api/shop/orders/returnable").andExpect { jsonPath("$.data.total") { value(1) } }
        call(HttpMethod.POST, "/api/shop/orders/$o/return", body = mapOf("lines" to listOf(mapOf("itemId" to item, "quantity" to 2)), "refund" to 61, "reason" to "Broken"))
            .andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("REFUND_TOO_HIGH") } }
        call(HttpMethod.POST, "/api/shop/orders/$o/return", body = mapOf("lines" to listOf(mapOf("itemId" to item, "quantity" to 2)), "refund" to 60, "reason" to "Broken"))
            .andExpect { jsonPath("$.data.refundedAmount") { value(60.0) }; jsonPath("$.data.items[0].returnedQuantity") { value(2) } }
        assertEquals(12, stock(vit))
        call(HttpMethod.POST, "/api/shop/orders/$o/return", body = mapOf("lines" to listOf(mapOf("itemId" to item, "quantity" to 2)), "refund" to 0, "reason" to "Again"))
            .andExpect { status { isConflict() }; jsonPath("$.error.code") { value("TOO_MANY_RETURNED") } }
        call(HttpMethod.GET, "/api/shop/orders/refunds").andExpect { jsonPath("$.data.items[0].amount") { value(60.0) }; jsonPath("$.data.items[0].items") { value("Fish oil ×2") } }
        call(HttpMethod.GET, "/api/shop/notifications", buyer).andExpect { jsonPath("$.data.items[0].type") { value("ORDER_RETURNED") } }

        // Customer service may take returns; the CSV download needs its own permission.
        hire("cs.wang", BuiltinRole.CUSTOMER_SERVICE)
        call(HttpMethod.GET, "/api/shop/orders/returnable", service, shop).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/orders/export?from=${LocalDate.now()}&to=${LocalDate.now()}", service, shop).andExpect { status { isForbidden() } }
        val csv = mvc.request(HttpMethod.GET, "/api/shop/orders/export?from=${LocalDate.now().minusDays(1)}&to=${LocalDate.now()}") {
            header("X-User-Id", owner); header("X-User-Roles", "USER")
        }.andExpect { status { isOk() } }.andReturn().response.getContentAsString(Charsets.UTF_8)
        assert(csv.startsWith("\uFEFF\"Order No.\"")) { csv.take(80) }
        assert("\"R400001\"" in csv && "\"60.00\"" in csv) { csv }
    }

    @Test
    fun `shoppers ask for returns and the shop approves by taking back or rejects`() {
        val shop = shopId()
        val oil = listing("Fish oil", stock = 10)
        val o = order(shop, "R400002", oil, 3, "30.00")
        val item = call(HttpMethod.GET, "/api/shop/orders/$o").data()["items"][0]["id"].asLong()
        fun ask(q: Int) = call(HttpMethod.POST, "/api/shop/store/orders/$o/return-request", buyer,
            body = mapOf("lines" to listOf(mapOf("itemId" to item, "quantity" to q)), "reason" to "Box was damaged"))

        // Not before delivery, and only the buyer.
        ask(1).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("RETURN_NOT_ALLOWED") } }
        call(HttpMethod.POST, "/api/shop/orders/$o/await-service").andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/orders/$o/arrive").andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/store/orders/$o", buyer).andExpect { jsonPath("$.data.canRequestReturn") { value(true) } }
        call(HttpMethod.POST, "/api/shop/store/orders/$o/return-request", owner,
            body = mapOf("lines" to listOf(mapOf("itemId" to item, "quantity" to 1)), "reason" to "x")).andExpect { status { isNotFound() } }
        ask(4).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("TOO_MANY_RETURNED") } }

        // Asked: the shop sees it waiting, with the badge; a second one waits for the first.
        ask(2).andExpect {
            status { isOk() }
            jsonPath("$.data.returnRequest.status") { value("PENDING") }; jsonPath("$.data.returnRequest.amount") { value(60.0) }
            jsonPath("$.data.canRequestReturn") { value(false) }
        }
        ask(1).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("RETURN_PENDING") } }
        call(HttpMethod.GET, "/api/shop/orders/returnable?requested=true").andExpect {
            jsonPath("$.data.total") { value(1) }; jsonPath("$.data.items[0].returnRequest.lines[0].quantity") { value(2) }
            jsonPath("$.data.items[0].badges[0]") { value("RETURN_REQUEST") }
        }
        call(HttpMethod.GET, "/api/shop/order-processing/summary").andExpect { jsonPath("$.data.returnRequests") { value(1) } }
        call(HttpMethod.GET, "/api/shop/notifications", owner, shop).andExpect { jsonPath("$.data.items[0].type") { value("RETURN_REQUESTED") } }

        // Rejected with a note the buyer sees; then asked again and approved by taking one back.
        call(HttpMethod.POST, "/api/shop/orders/$o/return-request/reject", body = mapOf("note" to "Opened medicines cannot be returned"))
            .andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/store/orders/$o", buyer).andExpect {
            jsonPath("$.data.returnRequest.status") { value("REJECTED") }
            jsonPath("$.data.returnRequest.shopNote") { value("Opened medicines cannot be returned") }
            jsonPath("$.data.canRequestReturn") { value(true) }
        }
        call(HttpMethod.GET, "/api/shop/notifications", buyer).andExpect { jsonPath("$.data.items[0].type") { value("RETURN_REJECTED") } }
        call(HttpMethod.GET, "/api/shop/orders/returnable?requested=true").andExpect { jsonPath("$.data.total") { value(0) } }

        ask(1).andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/orders/$o/return", body = mapOf("lines" to listOf(mapOf("itemId" to item, "quantity" to 1)), "refund" to 30, "reason" to "Box was damaged"))
            .andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/store/orders/$o", buyer).andExpect {
            jsonPath("$.data.returnRequest.status") { value("APPROVED") }; jsonPath("$.data.refundedAmount") { value(30.0) }
            jsonPath("$.data.items[0].returnedQuantity") { value(1) }
        }

        // Withdrawn by the buyer; more than 7 days after delivery no more requests.
        ask(1).andExpect { status { isOk() } }
        call(HttpMethod.DELETE, "/api/shop/store/orders/$o/return-request", buyer).andExpect { jsonPath("$.data.returnRequest.status") { value("WITHDRAWN") } }
        jdbc.update("UPDATE orders SET arrived_at = ? WHERE id = ?", java.sql.Timestamp.from(Instant.now().minus(Duration.ofDays(8))), o)
        ask(1).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("RETURN_NOT_ALLOWED") } }
    }
}
