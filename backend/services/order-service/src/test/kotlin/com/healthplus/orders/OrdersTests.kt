package com.healthplus.orders

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.common.error.ApiException
import com.healthplus.orders.clients.OrderSettings
import com.healthplus.orders.clients.ProductFacts
import com.healthplus.orders.clients.ProductsClient
import com.healthplus.orders.clients.ShopClient
import com.healthplus.orders.clients.ShopInfo
import com.healthplus.orders.clients.ShopName
import com.healthplus.orders.clients.StaffClient
import com.healthplus.orders.clients.StaffDto
import com.healthplus.orders.clients.StockMoveRequest
import com.healthplus.orders.clients.StockMoveResult
import com.healthplus.orders.domain.OutboxRepository
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.isNull
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.test.mock.mockito.MockBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.request
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** products-service as order-service sees it: records the stock moves and knows which products are still listed. */
class FakeProducts : ProductsClient {
    val moves = mutableListOf<StockMoveRequest>()
    val undone = mutableListOf<String>()
    var unlisted = setOf<Long>()
    var outOfStock = false

    override fun move(req: StockMoveRequest): StockMoveResult {
        if (outOfStock) throw ApiException.conflict("NOT_ENOUGH_STOCK", "Not enough stock")
        if (moves.any { it.ref == req.ref }) return StockMoveResult(false)
        moves += req
        return StockMoveResult(true)
    }

    override fun undo(ref: String): StockMoveResult {
        undone += ref
        return StockMoveResult(moves.removeIf { it.ref == ref })
    }

    override fun products(ids: List<Long>): List<ProductFacts> =
        ids.map { ProductFacts(it, if (it in unlisted) null else "SELLING") }

    fun reset() {
        moves.clear(); undone.clear(); unlisted = emptySet(); outOfStock = false
    }
}

@TestConfiguration
class FakeProductsConfig {
    @Bean
    @Primary
    fun fakeProducts() = FakeProducts()
}

/**
 * order-service with shops-service and staff-service mocked and products-service faked; the gateway's X-Acting-*
 * headers are sent by hand.
 */
@SpringBootTest(classes = [OrderServiceApplication::class, FakeProductsConfig::class])
@AutoConfigureMockMvc
@ActiveProfiles("test")
abstract class OrderServiceTest {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var outbox: OutboxRepository
    @Autowired lateinit var products: FakeProducts

    @MockBean lateinit var shops: ShopClient
    @MockBean lateinit var staff: StaffClient

    protected val shop = 70L
    protected val otherShop = 71L
    protected val owner = 4101L
    protected val buyer = 5001L
    protected val admin = 9001L
    protected var settings = OrderSettings()

    @BeforeEach
    fun clean() {
        listOf("outbox_events", "feedback", "order_refunds", "return_requests", "order_events", "order_items", "orders")
            .forEach { jdbc.execute("DELETE FROM $it") }
        products.reset()
        settings = OrderSettings(normalCompany = java.math.BigDecimal("8.00"))
        `when`(shops.shop(anyLong())).thenAnswer {
            val id = it.getArgument<Long>(0)
            ShopInfo(id, if (id == shop) owner else 4102L, "Shop $id", "Owner", "ACTIVE", "19912345678", "Road 1")
        }
        `when`(shops.names(anyList())).thenAnswer { inv -> inv.getArgument<List<Long>>(0).map { ShopName(it, "Shop $it") } }
        `when`(shops.orderSettings(anyLong())).thenAnswer { settings }
        `when`(staff.ofShop(anyLong(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyBoolean())).thenReturn(
            listOf(StaffDto(31, "DELIVERER", "Li Wei", "liwei", 1, "ACTIVE", listOf("19900000001"))),
        )
        `when`(staff.member(anyLong(), anyLong())).thenAnswer {
            val id = it.getArgument<Long>(0)
            if (id == 31L) StaffDto(31, "DELIVERER", "Li Wei", "liwei", 1, "ACTIVE") else throw ApiException.notFound("Staff")
        }
        `when`(staff.actorName(anyLong(), anyLong())).thenReturn(com.healthplus.orders.clients.ActorNameDto("Staff"))
    }

    /**
     * A call as the gateway forwards it. [permissions]: a staff member's (null: the owner, who may do everything).
     */
    protected fun call(
        method: HttpMethod, path: String, user: Long = owner, roles: String = "USER", acting: Long? = shop, body: Any? = null,
        permissions: Set<String>? = null, status: String = "ACTIVE",
    ): ResultActionsDsl =
        mvc.request(method, path) {
            header("X-User-Id", user)
            header("X-User-Roles", roles)
            acting?.let {
                header("X-Acting-Shop-Id", it)
                header("X-Acting-Shop-Status", status)
                permissions?.let { p -> header("X-Acting-Permissions", p.joinToString(",")) }
            }
            body?.let { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(it) }
        }

    protected fun data(r: ResultActionsDsl): JsonNode = json.readTree(r.andReturn().response.contentAsString).path("data")

    /** What shops-service's checkout sends: one group per shop, two of each product at 10.00. */
    protected fun place(vararg groups: Pair<Long, List<Long>>, payment: String = "WECHAT", quantity: Int = 2, unitPrice: Int = 10): JsonNode {
        val body = mapOf(
            "buyerUserId" to buyer, "buyerRoles" to "USER", "buyerName" to "Dana",
            "address" to mapOf("name" to "Dana", "phone" to "19911112222", "address" to "Road 9", "country" to "China", "province" to "Hebei", "city" to "Tangshan", "district" to "Lubei", "building" to null),
            "deliveryMethod" to "EXPRESS", "paymentMethod" to payment, "note" to "Ring twice",
            "groups" to groups.map { (shopId, productIds) ->
                mapOf("shopId" to shopId, "shopName" to "Shop $shopId", "lines" to productIds.map { pid ->
                    mapOf("productId" to pid, "variantId" to null, "productNo" to "P$pid", "productName" to "Vitamin $pid", "kind" to "MEDICINE", "inventoryId" to "INV$pid", "quantity" to quantity, "unitPrice" to unitPrice)
                })
            },
        )
        val r = mvc.request(HttpMethod.POST, "/internal/orders") { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(body) }
            .andExpect { status { isOk() } }
        return json.readTree(r.andReturn().response.contentAsString).path("data")
    }

    protected fun effects(kind: String): List<JsonNode> =
        outbox.findAll().filter { it.eventType == (if (kind in WAREHOUSE_KINDS) "WAREHOUSE_EFFECT" else "ORDER_EFFECT") }.map { json.readTree(it.body) }.filter { it.path("kind").asText() == kind }

    protected fun deliver(id: Long) {
        call(HttpMethod.POST, "/api/shop/orders/$id/actions/accept").andExpect { status { isOk() } }
        call(HttpMethod.PUT, "/api/shop/orders/$id/deliverer", body = mapOf("delivererId" to 31)).andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/orders/$id/actions/await-service").andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/orders/$id/actions/arrive").andExpect { status { isOk() } }
    }
}

/** Checkout's orders, the shop's order flow, returns and reviews, and what each change tells shops-service (outbox events). */
class OrdersTests : OrderServiceTest() {
    @Test
    fun `checkout makes one order per shop, takes the stock and shows in both order lists`() {
        val placed = place(shop to listOf(1L, 2L), otherShop to listOf(3L))
        assertEquals(2, placed.size())
        val id = placed[0].path("id").asLong()
        assertEquals(listOf("order:${placed[0].path("number").asText()}:place", "order:${placed[1].path("number").asText()}:place"), products.moves.map { it.ref })
        assertEquals(listOf(-2, -2), products.moves[0].lines.map { it.delta })

        val mine = data(call(HttpMethod.GET, "/api/shop/store/orders?tab=TO_PAY", user = buyer, acting = null).andExpect { status { isOk() } })
        assertEquals(2, mine.path("page").path("total").asLong())
        assertEquals(2, mine.path("counts").path("TO_PAY").asLong())

        val list = data(call(HttpMethod.GET, "/api/shop/orders?status=NOT_PROCESSED").andExpect { status { isOk() } })
        assertEquals(1, list.path("page").path("total").asLong())
        call(HttpMethod.GET, "/api/shop/orders/$id").andExpect { status { isOk() }; jsonPath("$.data.number") { value(placed[0].path("number").asText()) } }
        // Another shop does not see it.
        call(HttpMethod.GET, "/api/shop/orders/$id", acting = otherShop).andExpect { status { isNotFound() } }

        // shops-service's read copy is told.
        assertTrue(outbox.findAll().any { it.eventType == "ORDER_SYNC" && json.readTree(it.body).path("orders").size() == 2 })
        // Reading writes nothing.
        val before = outbox.count()
        call(HttpMethod.GET, "/api/shop/orders/$id").andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/store/orders/$id", user = buyer, acting = null).andExpect { status { isOk() } }
        assertEquals(before, outbox.count())
    }

    @Test
    fun `the products a customer ordered from a shop, for the Suggestion Box`() {
        val placed = place(shop to listOf(1L, 2L))
        val name = jdbc.queryForObject("SELECT client_name FROM orders WHERE id = ?", String::class.java, placed[0].path("id").asLong())
        mvc.request(HttpMethod.GET, "/internal/orders/customer-items") { param("shopId", "$shop"); param("clientName", name!!) }.andExpect {
            status { isOk() }; jsonPath("$.data.length()") { value(2) }; jsonPath("$.data[0].orders") { value(1) }
        }
        mvc.request(HttpMethod.GET, "/internal/orders/customer-items") { param("shopId", "$otherShop"); param("clientName", name!!) }.andExpect { jsonPath("$.data.length()") { value(0) } }
    }

    @Test
    fun `out of stock places nothing`() {
        products.outOfStock = true
        val r = mvc.request(HttpMethod.POST, "/internal/orders") {
            contentType = MediaType.APPLICATION_JSON
            content = json.writeValueAsString(mapOf(
                "buyerUserId" to buyer, "buyerRoles" to "USER", "buyerName" to "Dana",
                "address" to mapOf("name" to "Dana", "phone" to "1", "address" to "Road", "country" to "China"),
                "deliveryMethod" to "EXPRESS", "paymentMethod" to "WECHAT",
                "groups" to listOf(mapOf("shopId" to shop, "shopName" to "S", "lines" to listOf(mapOf("productId" to 1, "productNo" to "P1", "productName" to "V", "kind" to "MEDICINE", "inventoryId" to "I", "quantity" to 1, "unitPrice" to 1)))),
            ))
        }
        r.andExpect { status { isConflict() } }
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM orders", Int::class.java))
    }

    @Test
    fun `delivery completes, the shop is scored and consignment told, then the buyer reviews`() {
        val id = place(shop to listOf(1L))[0].path("id").asLong()
        call(HttpMethod.POST, "/api/shop/store/orders/$id/actions/pay", user = buyer, acting = null).andExpect { status { isOk() }; jsonPath("$.data.paid") { value(true) } }
        deliver(id)
        val o = data(call(HttpMethod.GET, "/api/shop/orders/$id"))
        assertEquals("PROGRESSING", o.path("status").asText())
        assertEquals("Li Wei", o.path("delivererName").asText())
        assertEquals(1, effects("SCORE").count { it.path("reason").asText() == "ORDER" })
        assertEquals(1, effects("CONSIGN_SALES").size)
        assertEquals("8.00", jdbc.queryForObject("SELECT shipping_cost FROM orders WHERE id = ?", java.math.BigDecimal::class.java, id).toPlainString())

        call(HttpMethod.POST, "/api/shop/store/orders/$id/review", user = buyer, acting = null, body = mapOf("rating" to 4, "content" to "Fast"))
            .andExpect { status { isCreated() }; jsonPath("$.data.tab") { value("COMPLETED") } }
        assertEquals(1, effects("SCORE").count { it.path("reason").asText() == "REVIEW" })
        val reviewId = jdbc.queryForObject("SELECT id FROM feedback", Long::class.java)
        // The shop sees it under review; an admin approves it.
        call(HttpMethod.GET, "/api/shop/feedback").andExpect { status { isOk() }; jsonPath("$.data.page.total") { value(1) } }
        call(HttpMethod.PUT, "/api/admin/reviews/$reviewId/decision", user = owner, acting = null, body = mapOf("decision" to "APPROVED")).andExpect { status { isForbidden() } }
        call(HttpMethod.PUT, "/api/admin/reviews/$reviewId/decision", user = admin, roles = "ADMIN", acting = null, body = mapOf("decision" to "APPROVED"))
            .andExpect { status { isOk() }; jsonPath("$.data.status") { value("APPROVED") } }
        call(HttpMethod.GET, "/api/admin/orders?shopId=$shop", user = admin, roles = "ADMIN", acting = null)
            .andExpect { status { isOk() }; jsonPath("$.data.page.total") { value(1) } }
    }

    @Test
    fun `a buyer cancel puts listed stock back, or holds it when the shop manages returns`() {
        products.unlisted = setOf(2L)
        val id = place(shop to listOf(1L, 2L))[0].path("id").asLong()
        call(HttpMethod.POST, "/api/shop/store/orders/$id/actions/cancel", user = buyer, acting = null, body = mapOf("reason" to "Changed my mind"))
            .andExpect { status { isOk() }; jsonPath("$.data.status") { value("CANCELED") } }
        val back = products.moves.single { it.ref.endsWith(":cancel") }
        assertEquals(listOf(1L to 2), back.lines.map { it.productId to it.delta })
        assertEquals(1, effects("CONSIGN_REFUNDS").size)
        assertTrue(effects("SCORE").isEmpty()) // never accepted

        settings = settings.copy(returnsManaged = true)
        val id2 = place(shop to listOf(1L))[0].path("id").asLong()
        call(HttpMethod.POST, "/api/shop/orders/$id2/actions/accept").andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/orders/$id2/actions/cancel", body = mapOf("reason" to "No stock")).andExpect { status { isOk() } }
        assertEquals(1, products.moves.count { it.ref.endsWith(":cancel") })
        assertEquals(1, effects("HOLD_RETURNS").size)
        assertEquals(1, effects("SCORE").count { it.path("reason").asText() == "CANCEL" })
        // The buyer cannot cancel what the shop accepted.
        val id3 = place(shop to listOf(1L))[0].path("id").asLong()
        call(HttpMethod.POST, "/api/shop/orders/$id3/actions/accept").andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/store/orders/$id3/actions/cancel", user = buyer, acting = null).andExpect { status { isConflict() } }
    }

    @Test
    fun `return request, the shop takes products back and refunds, the buyer is told`() {
        val placed = place(shop to listOf(1L, 2L))[0]
        val id = placed.path("id").asLong()
        deliver(id)
        val detail = data(call(HttpMethod.GET, "/api/shop/store/orders/$id", user = buyer, acting = null))
        assertTrue(detail.path("canRequestReturn").asBoolean())
        val itemId = detail.path("items")[0].path("itemId").asLong()

        call(HttpMethod.POST, "/api/shop/store/orders/$id/return-request", user = buyer, acting = null, body = mapOf("lines" to listOf(mapOf("itemId" to itemId, "quantity" to 1)), "reason" to "Broken"))
            .andExpect { status { isCreated() }; jsonPath("$.data.returnRequest.status") { value("PENDING") } }
        assertEquals(1, effects("NOTIFY_SHOP").size)
        call(HttpMethod.POST, "/api/shop/store/orders/$id/return-request", user = buyer, acting = null, body = mapOf("lines" to listOf(mapOf("itemId" to itemId, "quantity" to 1)), "reason" to "Again"))
            .andExpect { status { isConflict() } }

        call(HttpMethod.POST, "/api/shop/orders/$id/returns", body = mapOf("lines" to listOf(mapOf("itemId" to itemId, "quantity" to 1)), "refund" to 10, "reason" to "Broken"))
            .andExpect { status { isCreated() } }
        assertEquals(1, products.moves.count { it.ref.contains(":return:") })
        assertEquals(1, effects("CONSIGN_RETURN").size)
        assertEquals("ORDER_RETURNED", effects("NOTIFY_USER").single().path("notice").asText())
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM order_refunds", Int::class.java))
        call(HttpMethod.GET, "/api/shop/orders/refunds").andExpect { status { isOk() }; jsonPath("$.data.total") { value(1) } }
        assertEquals("APPROVED", jdbc.queryForObject("SELECT status FROM return_requests", String::class.java))
    }

    @Test
    fun `an approved change runs through the internal apply`() {
        val id = place(shop to listOf(1L))[0].path("id").asLong()
        mvc.request(HttpMethod.POST, "/internal/changes/actions/apply") {
            contentType = MediaType.APPLICATION_JSON
            content = json.writeValueAsString(mapOf("shopId" to shop, "kind" to "ORDER_ACCEPT", "entityId" to id, "actorId" to owner, "actorRoles" to "USER"))
        }.andExpect { status { isOk() } }
        assertEquals("ACCEPTED", jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String::class.java, id))
        assertTrue(outbox.findAll().any { it.eventType == "AUDIT" && json.readTree(it.body).path("action").asText() == "ORDER_ACCEPT" })
        mvc.request(HttpMethod.POST, "/internal/changes/actions/apply") {
            contentType = MediaType.APPLICATION_JSON
            content = json.writeValueAsString(mapOf("shopId" to shop, "kind" to "LISTING_PRICE", "entityId" to id))
        }.andExpect { status { isBadRequest() } }
    }

    @Test
    fun `deliverer options come from staff-service with their busy counts, and validation answers 400`() {
        call(HttpMethod.GET, "/api/shop/orders/deliverer-options").andExpect { status { isOk() }; jsonPath("$.data[0].name") { value("Li Wei") } }
        val id = place(shop to listOf(1L))[0].path("id").asLong()
        call(HttpMethod.PUT, "/api/shop/orders/$id/deliverer", body = mapOf("delivererId" to 99)).andExpect { status { isBadRequest() } }
        call(HttpMethod.PUT, "/api/shop/orders/delivery-fee", body = mapOf("ids" to emptyList<Long>(), "fee" to 1)).andExpect { status { isBadRequest() } }
        // An old client still sending the verb this endpoint had before the API conventions gets 405, not 500.
        call(HttpMethod.PATCH, "/api/shop/orders/delivery-fee", body = mapOf("ids" to listOf(1), "fee" to 1)).andExpect {
            status { isMethodNotAllowed() }; jsonPath("$.error.code") { value("METHOD_NOT_ALLOWED") }
        }
        call(HttpMethod.GET, "/api/shop/orders", acting = null).andExpect { status { isForbidden() } }
        call(HttpMethod.GET, "/api/shop/shipping-costs?from=2026-01-01&to=2026-12-31").andExpect { status { isOk() } }
    }
    @Test
    fun `a deliverer is assigned before delivery and changed during it, each with its own permission`() {
        `when`(staff.ofShop(anyLong(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyBoolean())).thenReturn(
            listOf(StaffDto(41, "DELIVERER", "Wang", "dlv.wang", 1, "ACTIVE"), StaffDto(42, "DELIVERER", "Li", "dlv.li", 1, "ACTIVE")),
        )
        org.mockito.Mockito.doAnswer {
            when (it.getArgument<Long>(0)) {
                41L -> StaffDto(41, "DELIVERER", "Wang", "dlv.wang", 1, "ACTIVE")
                42L -> StaffDto(42, "DELIVERER", "Li", "dlv.li", 1, "ACTIVE")
                else -> throw ApiException.notFound("Staff")
            }
        }.`when`(staff).member(anyLong(), anyLong())
        val clerk = 5301L
        val o = place(shop to listOf(1L), quantity = 1, unitPrice = 50)[0].path("id").asLong()
        call(HttpMethod.GET, "/api/shop/orders/deliverer-options").andExpect { jsonPath("$.data.length()") { value(2) } }
        call(HttpMethod.PUT, "/api/shop/orders/$o/deliverer", body = mapOf("delivererId" to 999999)).andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("UNKNOWN_DELIVERER") } }

        val perms = setOf("ORDER_ASSIGN", "ORDER_DETAILS")
        call(HttpMethod.PUT, "/api/shop/orders/$o/deliverer", clerk, body = mapOf("delivererId" to 41), permissions = perms)
            .andExpect { status { isOk() }; jsonPath("$.data.delivererName") { value("Wang") } }
        // History needs its own permission.
        call(HttpMethod.GET, "/api/shop/orders/$o", clerk, permissions = perms).andExpect { status { isOk() }; jsonPath("$.data.history[0]") { doesNotExist() } }
        call(HttpMethod.GET, "/api/shop/orders/$o", clerk, permissions = perms + "ORDER_HISTORY").andExpect { jsonPath("$.data.history[0]") { exists() } }

        call(HttpMethod.POST, "/api/shop/orders/$o/actions/await-service").andExpect { status { isOk() } }
        call(HttpMethod.PUT, "/api/shop/orders/$o/deliverer", clerk, body = mapOf("delivererId" to 42), permissions = perms)
            .andExpect { status { isForbidden() }; jsonPath("$.error.code") { value("PERMISSION_DENIED") } }
        call(HttpMethod.PUT, "/api/shop/orders/$o/deliverer", body = mapOf("delivererId" to 42)).andExpect { status { isOk() }; jsonPath("$.data.delivererId") { value(42) } }

        // Delivered: the cost to the shop is set from the delivery settings, and can be entered.
        call(HttpMethod.POST, "/api/shop/orders/$o/actions/arrive").andExpect { status { isOk() } }
        call(HttpMethod.PUT, "/api/shop/orders/$o/deliverer", body = mapOf("delivererId" to 41)).andExpect { status { isConflict() } }
        val range = "from=${java.time.LocalDate.now().minusDays(1)}&to=${java.time.LocalDate.now().plusDays(1)}&tz=UTC"
        call(HttpMethod.GET, "/api/shop/shipping-costs?$range").andExpect {
            status { isOk() }
            jsonPath("$.data.orders") { value(1) }
            jsonPath("$.data.charged") { value(8.0) }
            jsonPath("$.data.page.items[0].estimated") { value(true) }
        }
        call(HttpMethod.PUT, "/api/shop/shipping-costs/$o", body = mapOf("cost" to 5.5)).andExpect { status { isOk() }; jsonPath("$.data.estimated") { value(false) } }
        call(HttpMethod.GET, "/api/shop/shipping-costs?$range").andExpect { jsonPath("$.data.cost") { value(5.5) }; jsonPath("$.data.balance") { value(2.5) } }
    }
    @Test
    fun `the Orders page filters and counts, and edits follow the rules`() {
        val a = place(shop to listOf(1L))[0].path("id").asLong()
        val b = place(shop to listOf(1L))[0].path("id").asLong()
        call(HttpMethod.GET, "/api/shop/orders?status=NOT_PROCESSED").andExpect {
            jsonPath("$.data.page.total") { value(2) }
            jsonPath("$.data.counts.NOT_PROCESSED") { value(2) }
            jsonPath("$.data.page.items[0].items[0].quantity") { value(2) }
        }
        call(HttpMethod.GET, "/api/shop/orders?status=NOT_PROCESSED&product=vitamin").andExpect { jsonPath("$.data.page.total") { value(2) } }
        call(HttpMethod.GET, "/api/shop/orders?status=NOT_PROCESSED&product=nothing-like-this").andExpect { jsonPath("$.data.page.total") { value(0) } }
        // LIKE wildcards in a search are matched literally.
        call(HttpMethod.GET, "/api/shop/orders?status=NOT_PROCESSED&product=%25").andExpect { jsonPath("$.data.page.total") { value(0) } }
        call(HttpMethod.GET, "/api/shop/orders?status=NOPE").andExpect { status { isBadRequest() }; jsonPath("$.success") { value(false) } }
        call(HttpMethod.GET, "/api/shop/orders?size=500").andExpect { status { isBadRequest() } }

        call(HttpMethod.POST, "/api/shop/orders/$a/actions/accept").andExpect { jsonPath("$.data.status") { value("ACCEPTED") } }
        call(HttpMethod.POST, "/api/shop/orders/$a/actions/await-service").andExpect { jsonPath("$.data.status") { value("PROGRESSING") } }
        call(HttpMethod.POST, "/api/shop/orders/$a/actions/arrive").andExpect { jsonPath("$.data.arrivedAt") { exists() } }
        call(HttpMethod.POST, "/api/shop/orders/$a/actions/cancel").andExpect { status { isConflict() } }
        call(HttpMethod.GET, "/api/shop/deliveries?stage=COMPLETED").andExpect { jsonPath("$.data.total") { value(1) } }
        call(HttpMethod.POST, "/api/shop/orders/$b/actions/cancel", body = mapOf("reason" to "Customer asked")).andExpect { jsonPath("$.data.status") { value("CANCELED") } }
        call(HttpMethod.GET, "/api/shop/orders?status=NOT_PROCESSED").andExpect { jsonPath("$.data.page.total") { value(0) } }

        // Delivery fee follows the method: express under 99 costs 8, same day 15.
        val c = place(shop to listOf(1L))[0]
        assertEquals(8.0, c.path("deliveryFee").asDouble())
        val cid = c.path("id").asLong()
        call(HttpMethod.PUT, "/api/shop/orders/$cid", body = mapOf("deliveryMethod" to "SAME_DAY")).andExpect { jsonPath("$.data.deliveryFee") { value(15.0) } }
        call(HttpMethod.PUT, "/api/shop/orders/$cid/delivery-info", body = mapOf("name" to "Li", "address" to "x", "phone" to "13800000000")).andExpect { status { isBadRequest() } }
        call(HttpMethod.GET, "/api/shop/orders/$cid").andExpect { jsonPath("$.data.history.length()") { value(2) } }
        // A suspended shop reads but does not change.
        call(HttpMethod.GET, "/api/shop/orders", status = "SUSPENDED").andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/orders/$cid/actions/accept", status = "SUSPENDED").andExpect { status { isForbidden() }; jsonPath("$.error.code") { value("SHOP_SUSPENDED") } }
    }

    @Test
    fun `reviews - summary for the app, moderation for the admin`() {
        listOf(5 to "APPROVED", 3 to "APPROVED", 1 to "UNDER_REVIEW").forEachIndexed { i, (stars, status) ->
            jdbc.update(
                """INSERT INTO feedback (shop_id, source, product_no, product_name, kind, order_no, user_name, rating, explain_score, price_score, delivery_score,
                       content, photos, paid_price, status, created_at) VALUES (?, 'PRODUCT', 'P1', 'Mask', 'MASK', ?, ?, ?, ?, ?, ?, ?, 0, 10, ?, ?)""",
                shop, "O$i", "User $i", stars, stars, stars, stars, "Review $i", status, java.sql.Timestamp.from(java.time.Instant.now()),
            )
        }
        call(HttpMethod.GET, "/api/shop/feedback?status=APPROVED").andExpect {
            jsonPath("$.data.page.total") { value(2) }
            jsonPath("$.data.counts.ALL") { value(3) }
            jsonPath("$.data.counts.UNDER_REVIEW") { value(1) }
            jsonPath("$.data.summary.average") { value(4.0) }
            jsonPath("$.data.summary.byStar.5") { value(1) }
        }
        call(HttpMethod.GET, "/api/shop/feedback?status=APPROVED", acting = otherShop).andExpect { jsonPath("$.data.page.total") { value(0) } }
        val pending = jdbc.queryForObject("SELECT id FROM feedback WHERE status = 'UNDER_REVIEW'", Long::class.java)
        call(HttpMethod.PUT, "/api/admin/reviews/$pending/decision", 9, "OPERATOR", acting = null, body = mapOf("decision" to "REJECTED")).andExpect { status { isBadRequest() } }
        call(HttpMethod.PUT, "/api/admin/reviews/$pending/decision", 9, "OPERATOR", acting = null, body = mapOf("decision" to "REJECTED", "reason" to "Offensive language")).andExpect {
            jsonPath("$.data.status") { value("REJECTED") }
            jsonPath("$.data.rejectReason") { value("Offensive language") }
        }
        call(HttpMethod.PUT, "/api/admin/reviews/decisions", 9, "OPERATOR", acting = null, body = mapOf("ids" to listOf(pending, 99999), "decision" to "APPROVED")).andExpect {
            jsonPath("$.data.succeeded.length()") { value(1) }
            jsonPath("$.data.failed.99999") { value("NOT_FOUND") }
        }
        // Moderation goes to the audit trail and the read copy.
        assertTrue(outbox.findAll().any { it.eventType == "AUDIT" && json.readTree(it.body).path("action").asText() == "REVIEW_REJECTED" })
        assertTrue(outbox.findAll().any { it.eventType == "ORDER_SYNC" && json.readTree(it.body).path("feedback").size() > 0 })
    }
}

/** What store-service reads for its product cards and pages. */
class StoreReviewTests : OrderServiceTest() {
    @Test
    fun `ratings and the latest reviews count approved product reviews only`() {
        listOf(Triple(5, "APPROVED", "PRODUCT"), Triple(4, "APPROVED", "PRODUCT"), Triple(1, "UNDER_REVIEW", "PRODUCT"), Triple(2, "APPROVED", "COMPANY"))
            .forEachIndexed { i, (stars, status, source) ->
                jdbc.update(
                    """INSERT INTO feedback (shop_id, source, product_id, product_no, product_name, kind, order_no, user_name, rating, explain_score, price_score,
                           delivery_score, content, photos, paid_price, status, created_at) VALUES (?, ?, 501, 'P1', 'Mask', 'MASK', ?, ?, ?, ?, ?, ?, ?, 0, 10, ?, ?)""",
                    shop, source, "R$i", "User $i", stars, stars, stars, stars, "Review $i", status,
                    java.sql.Timestamp.from(java.time.Instant.now().plusSeconds(i.toLong())),
                )
            }
        mvc.request(HttpMethod.GET, "/internal/reviews/ratings?ids=501,502").andExpect {
            jsonPath("$.data.length()") { value(1) }
            jsonPath("$.data[0].average") { value(4.5) }
            jsonPath("$.data[0].total") { value(2) }
        }
        mvc.request(HttpMethod.GET, "/internal/reviews/latest?productId=501&limit=3").andExpect {
            jsonPath("$.data.length()") { value(2) }
            jsonPath("$.data[0].content") { value("Review 1") }
        }
    }
}

/** shops-service turns order audit entries into notifications by reading its read copy: the copy must be sent first. */
class OutboxOrderTests : OrderServiceTest() {
    @Test
    fun `an order change's audit entry goes out after the order's new state`() {
        val id = place(shop to listOf(1L))[0].path("id").asLong()
        call(HttpMethod.POST, "/api/shop/orders/$id/actions/accept").andExpect { status { isOk() } }
        val events = outbox.findAll().sortedBy { it.id }.map { it.eventType to json.readTree(it.body) }
        fun firstIndex(type: String, action: String? = null) =
            events.indexOfFirst { (t, b) -> t == type && (action == null || b.path("action").asText() == action) }
        val placed = firstIndex("AUDIT", "STORE_ORDER_PLACE")
        val accepted = events.indexOfLast { (t, b) -> t == "AUDIT" && b.path("action").asText() == "ORDER_ACCEPT" }
        assertTrue(firstIndex("ORDER_SYNC") in 0 until placed, events.map { it.first }.toString())
        assertTrue(events.subList(placed + 1, accepted).any { it.first == "ORDER_SYNC" }, events.map { it.first }.toString())
    }
}

/** order-service sends these effect kinds to warehouse-service, the rest to shops-service. */
private val WAREHOUSE_KINDS = setOf("CONSIGN_SALES", "CONSIGN_REFUNDS", "CONSIGN_RETURN", "HOLD_RETURNS")
