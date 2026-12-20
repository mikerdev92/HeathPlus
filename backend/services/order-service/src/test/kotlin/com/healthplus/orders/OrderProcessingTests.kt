package com.healthplus.orders

import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod
import java.sql.Timestamp
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Order processing: print, packing, ship together, returns after delivery, return requests, download. (Which staff
 * may call which page is the gateway's check; here staff come with their permissions already checked.)
 */
class OrderProcessingTests : OrderServiceTest() {
    private val pharmacist = 5202L

    /** A cash-on-delivery order of [quantity] × product 1 at [unit], made an hour ago. */
    private fun order(no: String, quantity: Int, unit: String, phone: String = "19700000001", address: String = "1 Nanjing Road"): Long {
        val now = Instant.now()
        jdbc.update(
            """INSERT INTO orders (shop_id, order_no, status, badges, client_name, contact_name, contact_phone, address, country, payment_method, paid,
                   delivery_method, sales_price, delivery_fee, item_count, created_at, updated_at, delivery_request_at, region, buyer_user_id)
               VALUES (?, ?, 'NOT_PROCESSED', NULL, 'Zhang San', 'Zhang San', ?, ?, 'China', 'CASH_ON_DELIVERY', 0, 'EXPRESS', ?, 0, ?, ?, ?, ?, 'Shanghai', ?)""",
            shop, no, phone, address, java.math.BigDecimal(unit).multiply(java.math.BigDecimal(quantity)), quantity,
            Timestamp.from(now.minus(Duration.ofHours(1))), Timestamp.from(now), Timestamp.from(now.plus(Duration.ofDays(1))), buyer,
        )
        val id = jdbc.queryForObject("SELECT id FROM orders WHERE order_no = ?", Long::class.java, no)!!
        jdbc.update(
            "INSERT INTO order_items (order_id, product_id, product_no, product_name, kind, inventory_id, quantity, unit_price) VALUES (?, 1, 'P1', 'Fish oil', 'VITAMIN', 'INV1', ?, ?)",
            id, quantity, java.math.BigDecimal(unit),
        )
        jdbc.update("INSERT INTO order_events (order_id, event_type, created_at) VALUES (?, 'CREATED', ?)", id, Timestamp.from(now))
        return id
    }

    private fun status(id: Long) = jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String::class.java, id)

    @Test
    fun `print marks, packing required before delivery, and orders shipped together go out together`() {
        val a = order("P300001", 1, "20.00")
        val b = order("P300002", 2, "20.00")
        val other = order("P300003", 1, "20.00", phone = "19700000009", address = "9 Huaihai Road")
        listOf(a, b, other).forEach { call(HttpMethod.POST, "/api/shop/orders/$it/actions/accept").andExpect { status { isOk() } } }

        // Print: accepted orders wait to be printed; printing marks them (and counts); the mark can be cleared.
        call(HttpMethod.GET, "/api/shop/order-processing/summary").andExpect { jsonPath("$.data.toPrint") { value(3) }; jsonPath("$.data.toPack") { value(3) } }
        call(HttpMethod.POST, "/api/shop/orders/actions/print", body = mapOf("ids" to listOf(a, b))).andExpect { jsonPath("$.data[0].printCount") { value(1) }; jsonPath("$.data[0].items.length()") { value(1) } }
        call(HttpMethod.POST, "/api/shop/orders/actions/print", body = mapOf("ids" to listOf(a))).andExpect { jsonPath("$.data[0].printCount") { value(2) } }
        call(HttpMethod.GET, "/api/shop/orders/print-queue?filter=PRINTED").andExpect { jsonPath("$.data.total") { value(2) } }
        call(HttpMethod.PUT, "/api/shop/orders/print-status", body = mapOf("ids" to listOf(b), "printed" to false)).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/orders/print-queue").andExpect { jsonPath("$.data.total") { value(2) } }

        // Ship together: same phone and address only; the pair is offered, the other order is not.
        call(HttpMethod.GET, "/api/shop/orders/shipments").andExpect { jsonPath("$.data.length()") { value(1) }; jsonPath("$.data[0].orders.length()") { value(2) } }
        call(HttpMethod.POST, "/api/shop/orders/shipments", body = mapOf("ids" to listOf(a, other))).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("NOT_SAME_ADDRESS") } }
        call(HttpMethod.POST, "/api/shop/orders/shipments", body = mapOf("ids" to listOf(a, b))).andExpect { jsonPath("$.data.shipmentNo") { value("SP300001") } }

        // Packing required (the shop's setting): the shipment goes out only when every order in it is packed, and then together.
        settings = settings.copy(packingRequired = true)
        call(HttpMethod.POST, "/api/shop/orders/$a/actions/pack").andExpect { jsonPath("$.data.packedAt") { exists() } }
        call(HttpMethod.POST, "/api/shop/orders/$a/actions/await-service").andExpect { status { isConflict() }; jsonPath("$.error.code") { value("NOT_PACKED") } }
        call(HttpMethod.POST, "/api/shop/orders/$b/actions/pack", user = pharmacist, permissions = setOf("ORDER_PACK"))
            .andExpect { status { isOk() }; jsonPath("$.data.packedBy") { value("Staff") } }
        call(HttpMethod.POST, "/api/shop/orders/$a/actions/await-service").andExpect { status { isOk() } }
        assertEquals("PROGRESSING", status(b))
        call(HttpMethod.POST, "/api/shop/orders/$b/actions/arrive").andExpect { status { isOk() } }
        assertTrue(jdbc.queryForObject("SELECT arrived_at FROM orders WHERE id = ?", Timestamp::class.java, a) != null)
        assertEquals(2, effects("CONSIGN_SALES").size) // both arrived
        call(HttpMethod.POST, "/api/shop/orders/$a/actions/unpack").andExpect { status { isConflict() } }
    }

    @Test
    fun `returns after delivery restock, refund at most the price, and tell the buyer`() {
        val o = order("R400001", 3, "30.00")
        call(HttpMethod.POST, "/api/shop/orders/$o/actions/await-service").andExpect { status { isOk() } }
        val item = data(call(HttpMethod.GET, "/api/shop/orders/$o"))["items"][0]["id"].asLong()
        call(HttpMethod.POST, "/api/shop/orders/$o/returns", body = mapOf("lines" to listOf(mapOf("itemId" to item, "quantity" to 1)), "refund" to 30, "reason" to "Broken"))
            .andExpect { status { isConflict() } }
        call(HttpMethod.POST, "/api/shop/orders/$o/actions/arrive").andExpect { status { isOk() } }

        call(HttpMethod.GET, "/api/shop/orders/returnable").andExpect { jsonPath("$.data.total") { value(1) } }
        call(HttpMethod.POST, "/api/shop/orders/$o/returns", body = mapOf("lines" to listOf(mapOf("itemId" to item, "quantity" to 2)), "refund" to 61, "reason" to "Broken"))
            .andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("REFUND_TOO_HIGH") } }
        call(HttpMethod.POST, "/api/shop/orders/$o/returns", body = mapOf("lines" to listOf(mapOf("itemId" to item, "quantity" to 2)), "refund" to 60, "reason" to "Broken"))
            .andExpect { jsonPath("$.data.refundedAmount") { value(60.0) }; jsonPath("$.data.items[0].returnedQuantity") { value(2) } }
        // Back into stock (products-service), and the consignor's share taken back.
        val back = products.moves.single { it.ref.contains(":return:") }
        assertEquals(listOf(1L to 2), back.lines.map { it.productId to it.delta })
        assertEquals(mapOf(item.toString() to 2), effects("CONSIGN_RETURN").single()["lines"].fields().asSequence().associate { it.key to it.value.asInt() })
        call(HttpMethod.POST, "/api/shop/orders/$o/returns", body = mapOf("lines" to listOf(mapOf("itemId" to item, "quantity" to 2)), "refund" to 0, "reason" to "Again"))
            .andExpect { status { isConflict() }; jsonPath("$.error.code") { value("TOO_MANY_RETURNED") } }
        call(HttpMethod.GET, "/api/shop/orders/refunds").andExpect { jsonPath("$.data.items[0].amount") { value(60.0) }; jsonPath("$.data.items[0].items") { value("Fish oil ×2") } }
        assertEquals("ORDER_RETURNED", effects("NOTIFY_USER").single()["notice"].asText())
        assertEquals(buyer, effects("NOTIFY_USER").single()["targetId"].asLong())

        // With "Manage returns" on, the products wait in the warehouse instead.
        settings = settings.copy(returnsManaged = true)
        call(HttpMethod.POST, "/api/shop/orders/$o/returns", body = mapOf("lines" to listOf(mapOf("itemId" to item, "quantity" to 1)), "refund" to 0, "reason" to "Late"))
            .andExpect { status { isCreated() } }
        assertEquals(1, products.moves.count { it.ref.contains(":return:") })
        assertEquals("Late", effects("HOLD_RETURNS").single()["reason"].asText())

        // Up to tomorrow: the rows above are written through JDBC in the JVM's zone and read back as UTC, so late in the
        // day an order can fall on the next Shanghai day.
        val csv = call(HttpMethod.GET, "/api/shop/orders/export?from=${LocalDate.now().minusDays(1)}&to=${LocalDate.now().plusDays(1)}")
            .andExpect { status { isOk() } }.andReturn().response.getContentAsString(Charsets.UTF_8)
        assert(csv.startsWith("\uFEFF\"Order No.\"")) { csv.take(80) }
        assert("\"R400001\"" in csv && "\"60.00\"" in csv) { csv }
    }

    @Test
    fun `shoppers ask for returns and the shop approves by taking back or rejects`() {
        val o = order("R400002", 3, "30.00")
        val item = data(call(HttpMethod.GET, "/api/shop/orders/$o"))["items"][0]["id"].asLong()
        fun ask(q: Int) = call(HttpMethod.POST, "/api/shop/store/orders/$o/return-request", buyer, acting = null,
            body = mapOf("lines" to listOf(mapOf("itemId" to item, "quantity" to q)), "reason" to "Box was damaged"))

        // Not before delivery, and only the buyer.
        ask(1).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("RETURN_NOT_ALLOWED") } }
        call(HttpMethod.POST, "/api/shop/orders/$o/actions/await-service").andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/orders/$o/actions/arrive").andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/store/orders/$o", buyer, acting = null).andExpect { jsonPath("$.data.canRequestReturn") { value(true) } }
        call(HttpMethod.POST, "/api/shop/store/orders/$o/return-request", owner, acting = null,
            body = mapOf("lines" to listOf(mapOf("itemId" to item, "quantity" to 1)), "reason" to "x")).andExpect { status { isNotFound() } }
        ask(4).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("TOO_MANY_RETURNED") } }

        // Asked: the shop sees it waiting, with the badge; a second one waits for the first.
        ask(2).andExpect {
            status { isCreated() }
            jsonPath("$.data.returnRequest.status") { value("PENDING") }; jsonPath("$.data.returnRequest.amount") { value(60.0) }
            jsonPath("$.data.canRequestReturn") { value(false) }
        }
        ask(1).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("RETURN_PENDING") } }
        call(HttpMethod.GET, "/api/shop/orders/returnable?requested=true").andExpect {
            jsonPath("$.data.total") { value(1) }; jsonPath("$.data.items[0].returnRequest.lines[0].quantity") { value(2) }
            jsonPath("$.data.items[0].badges[0]") { value("RETURN_REQUEST") }
        }
        call(HttpMethod.GET, "/api/shop/order-processing/summary").andExpect { jsonPath("$.data.returnRequests") { value(1) } }
        assertEquals(listOf(shop), effects("NOTIFY_SHOP").map { it["targetId"].asLong() })
        assertEquals("RETURN_REQUESTED", effects("NOTIFY_SHOP").single()["notice"].asText())

        // Rejected with a note the buyer sees; then asked again and approved by taking one back.
        call(HttpMethod.PUT, "/api/shop/orders/$o/return-request/decision", body = mapOf("decision" to "APPROVED")).andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("APPROVE_BY_RETURN") } }
        call(HttpMethod.PUT, "/api/shop/orders/$o/return-request/decision", body = mapOf("decision" to "REJECTED", "reason" to "Opened medicines cannot be returned"))
            .andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/store/orders/$o", buyer, acting = null).andExpect {
            jsonPath("$.data.returnRequest.status") { value("REJECTED") }
            jsonPath("$.data.returnRequest.shopNote") { value("Opened medicines cannot be returned") }
            jsonPath("$.data.canRequestReturn") { value(true) }
        }
        assertEquals("RETURN_REJECTED", effects("NOTIFY_USER").single()["notice"].asText())
        call(HttpMethod.GET, "/api/shop/orders/returnable?requested=true").andExpect { jsonPath("$.data.total") { value(0) } }

        ask(1).andExpect { status { isCreated() } }
        call(HttpMethod.POST, "/api/shop/orders/$o/returns", body = mapOf("lines" to listOf(mapOf("itemId" to item, "quantity" to 1)), "refund" to 30, "reason" to "Box was damaged"))
            .andExpect { status { isCreated() } }
        call(HttpMethod.GET, "/api/shop/store/orders/$o", buyer, acting = null).andExpect {
            jsonPath("$.data.returnRequest.status") { value("APPROVED") }; jsonPath("$.data.refundedAmount") { value(30.0) }
            jsonPath("$.data.items[0].returnedQuantity") { value(1) }
        }

        // Withdrawn by the buyer; more than 7 days after delivery no more requests.
        ask(1).andExpect { status { isCreated() } }
        call(HttpMethod.DELETE, "/api/shop/store/orders/$o/return-request", buyer, acting = null).andExpect { jsonPath("$.data.returnRequest.status") { value("WITHDRAWN") } }
        jdbc.update("UPDATE orders SET arrived_at = ? WHERE id = ?", Timestamp.from(Instant.now().minus(Duration.ofDays(8))), o)
        ask(1).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("RETURN_NOT_ALLOWED") } }
    }
}
