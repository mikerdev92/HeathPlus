package com.healthplus.warehouse

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.warehouse.clients.ShopState
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.request
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Warehouse (stock, Product verification, Return processing) and Consignment. Role checks are the gateway's (StaffRules). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(FakesConfig::class)
class WarehouseTests {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var products: FakeProducts
    @Autowired lateinit var shops: FakeShop
    @Autowired lateinit var finance: FakeFinance
    @Autowired lateinit var users: FakeUsers

    private val shop = 80L
    private val owner = 5101L
    private val supplier = 5103L
    private val stranger = 5104L

    @BeforeEach
    fun clean() {
        listOf("outbox_events", "applied_order_effects", "consign_entries", "consign_requests", "consignors", "order_returns", "stock_receipts")
            .forEach { jdbc.execute("DELETE FROM $it") }
        products.reset(); shops.reset(); finance.balances.clear(); finance.refs.clear(); users.netIds.clear(); users.down = false
        shops.shops[shop] = ShopState(shop, "Kang Pharmacy", "ACTIVE")
        users.netIds[supplier] = "supplier.zhao"
        users.netIds[stranger] = "nobody"
    }

    /** As the gateway forwards it: the acting shop resolved for shop pages, none for the consignor's own page. */
    private fun call(method: HttpMethod, path: String, body: Any? = null, user: Long = owner, acting: Long? = shop, status: String = "ACTIVE", roles: String = "USER"): ResultActionsDsl =
        mvc.request(method, path) {
            header("X-User-Id", user); header("X-User-Roles", roles)
            acting?.let { header("X-Acting-Shop-Id", it); header("X-Acting-Shop-Status", status) }
            body?.let { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(it) }
        }

    private fun consignor(path: String, method: HttpMethod = HttpMethod.GET, body: Any? = null, user: Long = supplier) = call(method, path, body, user, acting = null)

    private fun ResultActionsDsl.data(): JsonNode = json.readTree(andReturn().response.contentAsString).let { it["data"] ?: it }

    private fun stock(id: Long) = products.items.getValue(id).stock

    private fun effect(kind: String, orderNo: String, productId: Long, quantity: Int, unit: String, itemId: Long = 1, lines: Map<Long, Int>? = null, reason: String? = null, eventId: String = UUID.randomUUID().toString()) =
        call(HttpMethod.POST, "/internal/order-effects", mapOf(
            "eventId" to eventId, "kind" to kind, "at" to Instant.now().toString(), "lines" to lines, "reason" to reason,
            "order" to mapOf("id" to 900 + itemId, "shopId" to shop, "orderNo" to orderNo, "salesPrice" to BigDecimal(unit).multiply(BigDecimal(quantity)), "buyerUserId" to 7,
                "items" to listOf(mapOf("id" to itemId, "productId" to productId, "productNo" to "P$productId", "productName" to products.items.getValue(productId).name,
                    "kind" to "VITAMIN", "quantity" to quantity, "unitPrice" to unit))),
        ), acting = null).andExpect { status { isOk() } }

    private fun outbox(type: String): List<JsonNode> =
        jdbc.queryForList("SELECT body FROM outbox_events WHERE event_type = ? ORDER BY id", String::class.java, type).map { json.readTree(it) }

    @Test
    fun `received goods count once verified, and managed returns wait for the warehouse`() {
        products.add(1, shop, "Vitamin D3", "100.00", 5)
        products.add(2, shop, "Zinc tablets", "20.00", 0)
        products.add(3, shop, "Draft", "20.00", 9, listed = false)
        call(HttpMethod.GET, "/api/shop/storage/summary?low=10").andExpect {
            jsonPath("$.data.products") { value(2) }
            jsonPath("$.data.totalUnits") { value(5) }
            jsonPath("$.data.lowStock") { value(1) }
            jsonPath("$.data.outOfStock") { value(1) }
            jsonPath("$.data.returnsManaged") { value(false) }
        }
        call(HttpMethod.GET, "/api/shop/storage/items?filter=OUT").andExpect { jsonPath("$.data.items[0].name") { value("Zinc tablets") }; jsonPath("$.data.total") { value(1) } }

        // Product verification: nothing changes until verified; a rejection needs a reason; decided once.
        call(HttpMethod.POST, "/api/shop/receipts", mapOf("productId" to 1, "quantity" to 30, "expiryDate" to LocalDate.now().minusDays(2).toString()))
            .andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("EXPIRED") } }
        call(HttpMethod.POST, "/api/shop/receipts", mapOf("productId" to 3, "quantity" to 1)).andExpect { status { isNotFound() } }
        val r = call(HttpMethod.POST, "/api/shop/receipts", mapOf("productId" to 1, "quantity" to 30, "batchNo" to "B-2027", "expiryDate" to LocalDate.now().plusYears(1).toString()))
            .andExpect { status { isCreated() }; jsonPath("$.data.status") { value("PENDING") } }.data()["id"].asLong()
        assertEquals(5, stock(1))
        call(HttpMethod.PUT, "/api/shop/receipts/$r/decision", mapOf("decision" to "APPROVED")).andExpect { status { isOk() }; jsonPath("$.data.status") { value("VERIFIED") } }
        assertEquals(35, stock(1))
        assertEquals("PRODUCT_ADD", products.moves.getValue("receipt:$r:verify").reason.name)
        call(HttpMethod.PUT, "/api/shop/receipts/$r/decision", mapOf("decision" to "APPROVED")).andExpect { status { isConflict() } }
        val bad = call(HttpMethod.POST, "/api/shop/receipts", mapOf("productId" to 1, "quantity" to 3)).data()["id"].asLong()
        call(HttpMethod.PUT, "/api/shop/receipts/$bad/decision", mapOf("decision" to "REJECTED", "reason" to "")).andExpect { status { isBadRequest() } }
        call(HttpMethod.PUT, "/api/shop/receipts/$bad/decision", mapOf("decision" to "REJECTED", "reason" to "Box damaged")).andExpect { jsonPath("$.data.status") { value("REJECTED") } }
        assertEquals(35, stock(1))
        call(HttpMethod.GET, "/api/shop/receipts?status=PENDING").andExpect { jsonPath("$.data.total") { value(0) } }
        // A suspended shop reads but does not change.
        call(HttpMethod.POST, "/api/shop/receipts", mapOf("productId" to 1, "quantity" to 1), status = "SUSPENDED").andExpect { status { isForbidden() } }
        call(HttpMethod.GET, "/api/shop/receipts", status = "SUSPENDED").andExpect { status { isOk() } }

        // Canceled orders of a shop that manages returns wait for Return processing (order-service sends them, once each).
        shops.returnsManaged += shop
        val once = UUID.randomUUID().toString()
        effect("HOLD_RETURNS", "W100002", 1, 4, "100.00", itemId = 11, lines = mapOf(11L to 4), reason = "Buyer changed mind", eventId = once)
        effect("HOLD_RETURNS", "W100002", 1, 4, "100.00", itemId = 11, lines = mapOf(11L to 4), reason = "Buyer changed mind", eventId = once)
        effect("HOLD_RETURNS", "W100003", 1, 1, "100.00", itemId = 12, lines = mapOf(12L to 1))
        val waiting = call(HttpMethod.GET, "/api/shop/returns?status=PENDING").andExpect { jsonPath("$.data.total") { value(2) } }.data()["items"]
        val ret4 = waiting.single { it["quantity"].asInt() == 4 }["id"].asLong()
        val ret1 = waiting.single { it["quantity"].asInt() == 1 }["id"].asLong()
        call(HttpMethod.POST, "/api/shop/returns/$ret4/actions/restock", mapOf("reason" to "Sealed")).andExpect { jsonPath("$.data.status") { value("RESTOCKED") } }
        call(HttpMethod.POST, "/api/shop/returns/$ret1/actions/discard", mapOf("reason" to "Opened")).andExpect { jsonPath("$.data.status") { value("DISCARDED") } }
        assertEquals(39, stock(1))
        call(HttpMethod.GET, "/api/shop/storage/summary").andExpect { jsonPath("$.data.pendingReturns") { value(0) }; jsonPath("$.data.returnsManaged") { value(true) } }

        // The admin panel's read-only view of the shop.
        call(HttpMethod.GET, "/api/admin/shops/$shop/warehouse", user = 1, acting = null, roles = "ADMIN")
            .andExpect { jsonPath("$.data.storage.products") { value(2) }; jsonPath("$.data.consignment.consignors") { value(0) } }
        call(HttpMethod.GET, "/api/admin/shops/$shop/warehouse", acting = null).andExpect { status { isForbidden() } }

        // Audit entries reach shops-service (History, notifications) through the outbox.
        assertEquals(listOf("RECEIPT_CREATE", "RECEIPT_VERIFY", "RECEIPT_CREATE", "RECEIPT_REJECT", "RETURN_RESTOCK", "RETURN_DISCARD"), outbox("AUDIT").map { it["action"].asText() })
    }

    @Test
    fun `consignors ask, the shop decides, and payouts come from the shop wallet`() {
        products.add(1, shop, "Herbal tea", "50.00", 10)
        products.add(2, shop, "Masks", "10.00", 10)
        val c = call(HttpMethod.POST, "/api/shop/consignors", mapOf("username" to "Supplier.Zhao", "name" to "Zhao Lei", "commissionRate" to 20))
            .andExpect { status { isCreated() } }.data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/consignors", mapOf("username" to "supplier.zhao", "commissionRate" to 10)).andExpect { status { isConflict() } }
        call(HttpMethod.PUT, "/api/shop/consignment/products/1", mapOf("consignorId" to c)).andExpect { jsonPath("$.data.consignorName") { value("Zhao Lei") } }
        assertEquals(c, products.items.getValue(1).consignorId)

        // The consignor (their Net ID) sees the shop (store-service asks here) and their goods on their page; others cannot.
        call(HttpMethod.GET, "/internal/consignors/memberships?userId=$supplier", acting = null)
            .andExpect { jsonPath("$.data[0].consignorId") { value(c) }; jsonPath("$.data[0].shopName") { value("Kang Pharmacy") }; jsonPath("$.data[0].products") { value(1) } }
        consignor("/api/shop/consignor/$c/products").andExpect { jsonPath("$.data.length()") { value(1) } }
        consignor("/api/shop/consignor/$c/products", user = stranger).andExpect { status { isForbidden() } }
        consignor("/api/shop/consignor/$c/requests", HttpMethod.POST, mapOf("kind" to "INVENTORY", "productId" to 2, "quantity" to 5)).andExpect { status { isNotFound() } }

        // Inventory and price requests apply when approved.
        val inv = consignor("/api/shop/consignor/$c/requests", HttpMethod.POST, mapOf("kind" to "INVENTORY", "productId" to 1, "quantity" to 15))
            .andExpect { status { isCreated() } }.data()["id"].asLong()
        call(HttpMethod.PUT, "/api/shop/consignment/price-requests/$inv/decision", mapOf("decision" to "APPROVED")).andExpect { status { isNotFound() } }
        call(HttpMethod.PUT, "/api/shop/consignment/inventory-requests/$inv/decision", mapOf("decision" to "APPROVED")).andExpect { jsonPath("$.data.status") { value("APPROVED") } }
        assertEquals(25, stock(1))
        val price = consignor("/api/shop/consignor/$c/requests", HttpMethod.POST, mapOf("kind" to "PRICE", "productId" to 1, "price" to 60)).data()["id"].asLong()
        call(HttpMethod.PUT, "/api/shop/consignment/price-requests/$price/decision", mapOf("decision" to "REJECTED", "reason" to "Too high")).andExpect { jsonPath("$.data.status") { value("REJECTED") } }
        assertEquals(0, BigDecimal("50.00").compareTo(products.items.getValue(1).price))
        // The shop hears of each request; the consignor of each decision (their account was remembered from memberships).
        val notices = outbox("NOTIFY")
        assertEquals(listOf("CONSIGN_REQUEST", "CONSIGN_DECIDED", "CONSIGN_REQUEST", "CONSIGN_DECIDED"), notices.map { it["notice"].asText() })
        assertEquals(supplier, notices[1]["targetId"].asLong())
        assertEquals("Kang Pharmacy", notices[1]["params"]["shop"].asText())

        // A completed order: ¥100 sold, 20% commission, ¥80 owed. A canceled one is a refund, owed nothing.
        effect("CONSIGN_SALES", "C200001", 1, 2, "50.00")
        effect("CONSIGN_REFUNDS", "C200002", 1, 1, "50.00")
        effect("CONSIGN_SALES", "C200003", 2, 1, "10.00") // the shop's own goods: nothing
        call(HttpMethod.GET, "/api/shop/consignment/refunds").andExpect { jsonPath("$.data.total") { value(1) }; jsonPath("$.data.items[0].orderNo") { value("C200002") } }
        val today = LocalDate.now()
        call(HttpMethod.GET, "/api/shop/consignment/finance?from=$today&to=$today").andExpect {
            jsonPath("$.data.salesAmount") { value(100.0) }
            jsonPath("$.data.commission") { value(20.0) }
            jsonPath("$.data.owed") { value(80.0) }
            jsonPath("$.data.rows[0].refunds") { value(1) }
        }
        call(HttpMethod.GET, "/api/shop/consignment/summary").andExpect { jsonPath("$.data.products") { value(1) }; jsonPath("$.data.owed") { value(80.0) } }

        // Payment: up to what is owed, one at a time, paid from the wallet (refused when it is short).
        consignor("/api/shop/consignor/$c/requests", HttpMethod.POST, mapOf("kind" to "PAYMENT", "amount" to 90)).andExpect { status { isBadRequest() } }
        val pay = consignor("/api/shop/consignor/$c/requests", HttpMethod.POST, mapOf("kind" to "PAYMENT", "amount" to 60)).data()["id"].asLong()
        consignor("/api/shop/consignor/$c/requests", HttpMethod.POST, mapOf("kind" to "PAYMENT", "amount" to 10)).andExpect { status { isConflict() } }
        finance.balances[shop] = BigDecimal("50")
        call(HttpMethod.PUT, "/api/shop/consignment/payment-requests/$pay/decision", mapOf("decision" to "APPROVED")).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("INSUFFICIENT_BALANCE") } }
        call(HttpMethod.GET, "/api/shop/consignment/entries?kind=PAYOUT").andExpect { jsonPath("$.data.total") { value(0) } } // rolled back
        finance.balances[shop] = BigDecimal("500")
        call(HttpMethod.PUT, "/api/shop/consignment/payment-requests/$pay/decision", mapOf("decision" to "APPROVED")).andExpect { jsonPath("$.data.status") { value("APPROVED") } }
        assertEquals(0, BigDecimal("440").compareTo(finance.balances[shop]))
        call(HttpMethod.GET, "/internal/consignors/memberships?userId=$supplier", acting = null).andExpect { jsonPath("$.data[0].balance") { value(20.0) } }
        consignor("/api/shop/consignor/$c/entries?kind=PAYOUT").andExpect { jsonPath("$.data.items[0].payable") { value(-60.0) } }

        // A disabled consignor still sees their account but cannot ask for anything.
        call(HttpMethod.PUT, "/api/shop/consignors/$c/status", mapOf("status" to "DISABLED")).andExpect { status { isOk() } }
        consignor("/api/shop/consignor/$c/requests", HttpMethod.POST, mapOf("kind" to "PAYMENT", "amount" to 5)).andExpect { status { isForbidden() } }
        consignor("/api/shop/consignor/$c/requests").andExpect { status { isOk() }; jsonPath("$.data.total") { value(3) } }

        // user-service down: the memberships are unknown (503), not empty.
        users.down = true
        call(HttpMethod.GET, "/internal/consignors/memberships?userId=$supplier", acting = null).andExpect { status { isServiceUnavailable() } }
    }

    @Test
    fun `approved changes run here, as shops-service's queue sends them`() {
        products.add(1, shop, "Vitamin D3", "100.00", 5)
        val r = call(HttpMethod.POST, "/api/shop/receipts", mapOf("productId" to 1, "quantity" to 3)).data()["id"].asLong()
        call(HttpMethod.POST, "/internal/changes/actions/apply", mapOf("shopId" to shop, "kind" to "RECEIPT_VERIFY", "entityId" to r, "actorId" to owner, "actorRoles" to "USER"), acting = null)
            .andExpect { status { isOk() } }
        assertEquals(8, stock(1))
        call(HttpMethod.POST, "/internal/changes/actions/apply", mapOf(
            "shopId" to shop, "kind" to "CONSIGNOR_CREATE", "payload" to mapOf("username" to "supplier.zhao", "commissionRate" to 15), "actorId" to owner, "actorRoles" to "USER",
        ), acting = null).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/consignors").andExpect { jsonPath("$.data[0].username") { value("supplier.zhao") } }
        call(HttpMethod.POST, "/internal/changes/actions/apply", mapOf("shopId" to shop, "kind" to "LISTING_PRICE", "entityId" to 1, "actorRoles" to ""), acting = null)
            .andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("UNKNOWN_CHANGE") } }
        assertTrue(outbox("AUDIT").any { it["action"].asText() == "CONSIGNOR_CREATE" })
    }
}
