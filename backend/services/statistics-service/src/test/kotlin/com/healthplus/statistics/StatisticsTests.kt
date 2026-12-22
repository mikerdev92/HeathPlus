package com.healthplus.statistics

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.statistics.clients.PendingCounts
import com.healthplus.statistics.clients.ShopClient
import com.healthplus.statistics.clients.StaffClient
import com.healthplus.statistics.clients.StaffDto
import com.healthplus.statistics.clients.UserClient
import com.healthplus.statistics.clients.UserStatsDto
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.request
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The services statistics-service asks live, in memory. */
class FakeOthers : StaffClient, UserClient, ShopClient {
    val staff = mutableListOf<StaffDto>()
    var down = false

    fun reset() { staff.clear(); down = false }

    override fun ofShop(shopId: Long, kind: String?, all: Boolean): List<StaffDto> = staff.toList()

    override fun count(shopIds: List<Long>?): Long = if (down) throw IllegalStateException("down") else staff.size.toLong()

    override fun stats(from: Instant, to: Instant): UserStatsDto = if (down) throw IllegalStateException("down") else UserStatsDto(10, 8, 2, 1)

    override fun pending(shopId: Long?): PendingCounts = if (down) throw IllegalStateException("down") else PendingCounts(2, 1)
}

@TestConfiguration
class FakeOthersConfig {
    /** Stands in for the staff-, user- and shops-service clients (one bean of all three types). */
    @Bean @Primary
    fun fakeOthers() = FakeOthers()

    /**
     * 01:30 UTC = 10:30 in Tokyo and Shanghai: the UTC day and the local day differ by a date line for the JVM's zone
     * on a machine east of UTC, so a TIMESTAMP read in the JVM's zone would move today's orders to yesterday.
     */
    @Bean @Primary
    fun fixedClock(): Clock = Clock.fixed(NOW, ZoneOffset.UTC)

    companion object {
        val NOW: Instant = Instant.parse("2026-12-20T01:30:00Z")
    }
}

@SpringBootTest(classes = [StatisticsServiceApplication::class, FakeOthersConfig::class])
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StatisticsTests {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var others: FakeOthers

    private val now = FakeOthersConfig.NOW
    private val shop = 1L
    private val owner = 7L
    private var orderId = 100L

    @BeforeEach
    fun clean() {
        listOf(
            "order_items", "orders", "feedback", "return_requests", "price_changes", "products", "shops", "buyer_addresses",
            "shop_daily_visits", "shop_hourly_visits", "product_daily_visits", "product_hourly_visits", "search_words", "staff_daily_work",
        ).forEach { jdbc.update("DELETE FROM $it") }
        others.reset()
        syncShop(shop, "Kangjian Pharmacy", version = 1)
    }

    private fun call(method: HttpMethod, path: String, user: Long = owner, roles: String = "USER", acting: Long? = shop, body: Any? = null): ResultActionsDsl =
        mvc.request(method, path) {
            header("X-User-Id", user)
            header("X-User-Roles", roles)
            acting?.let { header("X-Acting-Shop-Id", it); header("X-Acting-Shop-Status", "ACTIVE") }
            body?.let { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(it) }
        }

    private fun ResultActionsDsl.data(): JsonNode = json.readTree(andReturn().response.contentAsString)["data"]

    private fun sync(path: String, body: Any) = call(HttpMethod.POST, "/internal/$path/sync", acting = null, body = body).andExpect { status { isOk() } }

    private fun syncShop(id: Long, name: String, version: Long, status: String = "ACTIVE") = sync("shops", mapOf("shops" to listOf(mapOf(
        "id" to id, "ownerUserId" to owner, "name" to name, "status" to status, "country" to "China", "province" to "Guangdong", "city" to "Guangzhou",
        "creditLevel" to 1, "creditScore" to 60, "createdAt" to now.minus(Duration.ofDays(400)), "version" to version,
    ))))

    private fun product(id: Long, name: String, price: String, stock: Int, shopId: Long = shop, version: Long = 1) = sync("products", mapOf("products" to listOf(mapOf(
        "id" to id, "shopId" to shopId, "productNo" to "P$id", "name" to name, "kind" to "VITAMIN", "listingStatus" to "SELLING", "price" to price,
        "costPrice" to "20.00", "stock" to stock, "sales" to 0, "inventoryId" to "INV$id", "currency" to "RMB", "submittedAt" to now.minus(Duration.ofDays(30)),
        "approvedAt" to now.minus(Duration.ofDays(29)), "version" to version,
    ))))

    /** An order created [ago] before now with [qty] of product [productId] at [unit]. */
    private fun order(
        status: String = "PAID", currency: String = "RMB", qty: Int = 2, unit: String = "59.00", productId: Long = 10, fee: String = "0.00",
        arrived: Boolean = false, canceled: Boolean = false, ago: Duration = Duration.ofMinutes(30), shopId: Long = shop, buyer: Long? = 67,
        /** How long after it was placed an [arrived] order was delivered. */
        deliveredAfter: Duration = Duration.ofMinutes(10),
    ): Long {
        val id = ++orderId
        val created = now.minus(ago)
        sync("orders", mapOf("orders" to listOf(mapOf(
            "id" to id, "shopId" to shopId, "orderNo" to "O$id", "status" to if (canceled) "CANCELED" else status, "clientName" to "Zhang San",
            "contactPhone" to "19700000001", "clientUsername" to null, "address" to "1 Nanjing Road", "region" to "Shanghai", "country" to "China",
            "province" to "Shanghai", "city" to "Shanghai", "currency" to currency, "salesPrice" to java.math.BigDecimal(unit).multiply(java.math.BigDecimal(qty)),
            "deliveryFee" to fee, "itemCount" to qty, "paid" to true, "hasPreferential" to false, "buyerUserId" to buyer, "createdAt" to created,
            "deliveryRequestAt" to created.plus(Duration.ofDays(1)), "arrivedAt" to if (arrived) created.plus(deliveredAfter) else null,
            "canceledAt" to if (canceled) created.plus(Duration.ofMinutes(5)) else null, "version" to 1,
            "items" to listOf(mapOf("id" to id * 10, "productId" to productId, "productName" to "Vitamin C", "kind" to "VITAMIN", "inventoryId" to "INV$productId",
                "quantity" to qty, "unitPrice" to unit)),
        ))))
        return id
    }

    @Test
    fun `the copies keep the newest version, follow deletes and replace a shopper's addresses`() {
        syncShop(shop, "Renamed", version = 3)
        syncShop(shop, "Older name", version = 2)
        assertEquals("Renamed", jdbc.queryForObject("SELECT name FROM shops WHERE id = ?", String::class.java, shop))

        product(10, "Vitamin C", "59.00", 5, version = 2)
        product(10, "Old Vitamin C", "50.00", 5, version = 1)
        assertEquals("Vitamin C", jdbc.queryForObject("SELECT name FROM products WHERE id = 10", String::class.java))
        jdbc.update("INSERT INTO product_daily_visits (product_id, day, shop_id, visitors) VALUES (10, DATE '2026-12-19', ?, 4)", shop)
        sync("products", mapOf("products" to listOf(mapOf("id" to 10, "deleted" to true))))
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM products", Int::class.java))
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM product_daily_visits", Int::class.java))

        val id = order()
        sync("orders", mapOf("orders" to listOf(mapOf(
            "id" to id, "shopId" to shop, "orderNo" to "O$id", "status" to "CANCELED", "clientName" to "Zhang San", "contactPhone" to "19700000001",
            "address" to "x", "currency" to "RMB", "salesPrice" to "1.00", "deliveryFee" to "0", "itemCount" to 1, "paid" to false, "hasPreferential" to false,
            "createdAt" to now, "deliveryRequestAt" to now, "version" to 0, "items" to emptyList<Any>(),
        ))))
        assertEquals("PAID", jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String::class.java, id))
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM order_items WHERE order_id = ?", Int::class.java, id))

        sync("addresses", mapOf("userId" to 67, "addresses" to listOf(mapOf("id" to 1, "city" to "Guangzhou"), mapOf("id" to 2, "city" to "Shenzhen"))))
        sync("addresses", mapOf("userId" to 67, "addresses" to listOf(mapOf("id" to 2, "city" to "Shenzhen"))))
        assertEquals(listOf(2L), jdbc.queryForList("SELECT id FROM buyer_addresses WHERE user_id = 67", Long::class.java))

        jdbc.update("INSERT INTO shop_daily_visits (shop_id, day, wired, mobile) VALUES (?, DATE '2026-12-20', 3, 4)", shop)
        call(HttpMethod.GET, "/internal/visits?shopId=$shop&day=2026-12-20", acting = null).andExpect {
            status { isOk() }
            jsonPath("$.data.wired") { value(3) }
            jsonPath("$.data.mobile") { value(4) }
        }
    }

    @Test
    fun `Analyze counts the shop's orders, products and clients`() {
        product(10, "Vitamin C", "59.00", 30)
        order(arrived = true)
        order(canceled = true)
        order(currency = "USD")

        call(HttpMethod.GET, "/api/shop/stats/sale-status?range=TODAY").andExpect {
            status { isOk() }
            jsonPath("$.data.totals.SUBMITTED.RMB.orders") { value(2) }
            jsonPath("$.data.totals.COMPLETED.RMB.orders") { value(1) }
            jsonPath("$.data.totals.REJECTED.RMB.orders") { value(1) }
            jsonPath("$.data.totals.SUBMITTED.USD.orders") { value(1) }
        }
        call(HttpMethod.GET, "/api/shop/stats/earnings?range=LAST_7_DAYS&currency=RMB").andExpect {
            jsonPath("$.data.current.orders") { value(2) }
            jsonPath("$.data.current.cancelled") { value(1) }
            jsonPath("$.data.current.completed") { value(1) }
            jsonPath("$.data.current.salePrice") { value(118.0) }
            jsonPath("$.data.labels.length()") { value(7) }
        }
        call(HttpMethod.GET, "/api/shop/stats/orders?range=TODAY").andExpect { jsonPath("$.data.length()") { value(3) }; jsonPath("$.data[0].items[0].quantity") { value(2) } }
        call(HttpMethod.GET, "/api/shop/stats/clients?range=TODAY").andExpect { jsonPath("$.data.length()") { value(2) } }
        call(HttpMethod.GET, "/api/shop/stats/products?range=TODAY").andExpect {
            jsonPath("$.data[0].salesCount") { value(4) }
            jsonPath("$.data[0].orders") { value(2) }
            jsonPath("$.data[0].listing.number") { value("P10") }
        }
        call(HttpMethod.GET, "/api/shop/stats/products/10").andExpect { jsonPath("$.data.name") { value("Vitamin C") } }
        call(HttpMethod.GET, "/api/shop/stats/products/10/orders?range=TODAY").andExpect { jsonPath("$.data.length()") { value(3) } }
        val history = call(HttpMethod.GET, "/api/shop/stats/products/10/history?range=LAST_7_DAYS").data()
        assertEquals(7, history.size())
        assertEquals(4, history[0]["salesCount"].asInt())
        call(HttpMethod.GET, "/api/shop/stats/credit").andExpect { jsonPath("$.data.level") { value(1) } }
        call(HttpMethod.GET, "/api/shop/stats/visitors?range=TODAY").andExpect { jsonPath("$.data.previous.values.length()") { value(24) } }
        call(HttpMethod.GET, "/api/shop/stats/employees?range=LAST_30_DAYS").andExpect { jsonPath("$.data.inspections.length()") { value(0) } }
        call(HttpMethod.GET, "/api/shop/stats/search-words").andExpect { jsonPath("$.data.length()") { value(0) } }
        call(HttpMethod.GET, "/api/shop/stats/deliveries?range=TODAY").andExpect { jsonPath("$.data.records.length()") { value(0) } }
        // Another shop's product is not this shop's.
        call(HttpMethod.GET, "/api/shop/stats/products/10", acting = 2).andExpect { status { isNotFound() } }
    }

    @Test
    fun `earnings count completed orders on the day they were delivered`() {
        product(10, "Vitamin C", "59.00", 30)
        // Placed three days ago, delivered 20 minutes ago: today's earning, not that day's.
        order(arrived = true, fee = "8.00", ago = Duration.ofDays(3).plusMinutes(20), deliveredAfter = Duration.ofDays(3))
        // Paid but not delivered yet, and canceled: no earnings.
        order(qty = 5)
        order(canceled = true)

        val days = call(HttpMethod.GET, "/api/shop/stats/earning-days?range=LAST_7_DAYS&currency=RMB").data()
        assertEquals(7, days.size())
        assertEquals(118.0, days[0]["salePrice"].asDouble())
        assertEquals(8.0, days[0]["deliveryFee"].asDouble())
        assertEquals(1, days[0]["completedOrders"].asInt())
        assertEquals(1, (0 until days.size()).count { days[it]["salePrice"].asDouble() > 0 })
        call(HttpMethod.GET, "/api/shop/stats/earnings?range=LAST_7_DAYS&currency=RMB").andExpect {
            jsonPath("$.data.current.salePrice") { value(118.0) }
            jsonPath("$.data.current.deliveryFee") { value(8.0) }
            jsonPath("$.data.current.completed") { value(1) }
            // Orders placed in the period: all three, the canceled one too.
            jsonPath("$.data.current.orders") { value(3) }
            jsonPath("$.data.current.cancelled") { value(1) }
        }
    }

    @Test
    fun `employees, deliveries and search words read staff-service's people`() {
        others.staff += StaffDto(5, "DELIVERER", "Wang", listOf("19912345678"), "SHOP")
        others.staff += StaffDto(6, "EMPLOYEE", "Li")
        val id = order(arrived = true)
        jdbc.update("UPDATE orders SET deliverer_id = 5 WHERE id = ?", id)
        jdbc.update("INSERT INTO staff_daily_work (staff_id, day, shop_id, reviews, kinds) VALUES (6, DATE '2026-12-19', ?, 4, 'VITAMIN,MASK')", shop)
        jdbc.update("INSERT INTO search_words (shop_id, day, word, hits) VALUES (?, DATE '2026-12-18', 'mask', 9)", shop)

        call(HttpMethod.GET, "/api/shop/stats/deliveries?range=TODAY").andExpect {
            jsonPath("$.data.deliverers[0].name") { value("Wang") }
            jsonPath("$.data.deliverers[0].phone") { value("199****5678") }
            jsonPath("$.data.deliverers[0].completed") { value(1) }
            jsonPath("$.data.records[0].outputFee") { value(5.0) }
        }
        call(HttpMethod.GET, "/api/shop/stats/employees?range=LAST_7_DAYS").andExpect {
            jsonPath("$.data.inspections[0].name") { value("Li") }
            jsonPath("$.data.inspections[0].reviews") { value(4) }
        }
        call(HttpMethod.GET, "/api/shop/stats/search-words").andExpect { jsonPath("$.data[0].word") { value("mask") }; jsonPath("$.data[0].count") { value(9) } }
    }

    @Test
    fun `analysis pages and their downloads answer`() {
        product(10, "Calcium =tablets", "59.00", 3)
        product(11, "Calcium =tablets", "40.00", 9, shopId = 2)
        syncShop(2, "Other pharmacy", version = 1)
        order(qty = 2, unit = "50.00")

        call(HttpMethod.GET, "/api/shop/stats/monthly?year=2026&tz=UTC").andExpect {
            status { isOk() }
            jsonPath("$.data.months.length()") { value(12) }
            jsonPath("$.data.months[11].orders") { value(1) }
        }
        call(HttpMethod.GET, "/api/shop/stats/inventory?lowAt=5").andExpect { status { isOk() }; jsonPath("$.data.items[0].level") { value("LOW") } }
        call(HttpMethod.GET, "/api/shop/stats/price-compare").andExpect {
            status { isOk() }
            jsonPath("$.data.items[0].position") { value("HIGHEST") }
            jsonPath("$.data.items[0].lowest") { value(40.0) }
        }
        val csv = call(HttpMethod.GET, "/api/shop/stats/export/INVENTORY").andExpect { status { isOk() } }.andReturn().response.contentAsString
        assertTrue("\"Calcium =tablets\",\"VITAMIN\",\"3\"" in csv, csv)
        call(HttpMethod.GET, "/api/shop/stats/export/MONTHLY?year=2026").andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/sales-report/export?range=TODAY").andExpect { status { isOk() } }
        // A page of a shop needs the acting shop the gateway resolved.
        call(HttpMethod.GET, "/api/shop/stats/monthly", acting = null).andExpect { status { isForbidden() }; jsonPath("$.error.code") { value("NO_SHOP") } }
    }

    @Test
    fun `Home charts and the admin dashboard count today's orders whatever the hour and the zone`() {
        product(10, "Vitamin C", "50.00", 30)
        order(qty = 1, unit = "50.00", fee = "8.00", arrived = true)
        order(qty = 1, unit = "50.00", fee = "8.00", canceled = true)
        order(qty = 1, unit = "50.00", fee = "8.00")

        call(HttpMethod.GET, "/api/shop/dashboard/orders?range=LAST_7_DAYS&tz=UTC").andExpect {
            status { isOk() }
            jsonPath("$.data.points.length()") { value(7) }
            jsonPath("$.data.submitted.orders") { value(3) }
            jsonPath("$.data.completed.orders") { value(1) }
            jsonPath("$.data.canceled.orders") { value(1) }
            jsonPath("$.data.unpaidDeliveryOrders") { value(1) }
        }
        for (tz in listOf("UTC", "Asia/Tokyo", "America/New_York")) {
            call(HttpMethod.GET, "/api/shop/dashboard/sales?range=TODAY&tz=$tz").andExpect {
                jsonPath("$.data.turnover") { value(100.0) }
                jsonPath("$.data.orders") { value(2) }
            }
            call(HttpMethod.GET, "/api/admin/dashboard?range=TODAY&tz=$tz", user = 9, roles = "ADMIN", acting = null).andExpect {
                status { isOk() }
                jsonPath("$.data.orderStats.submitted.orders") { value(3) }
                jsonPath("$.data.salesStats.turnover") { value(100.0) }
                jsonPath("$.data.topShops[0].shopId") { value(shop) }
            }
        }
        call(HttpMethod.GET, "/api/shop/dashboard/sales?range=TODAY&tz=Not/AZone").andExpect { status { isBadRequest() } }
        call(HttpMethod.GET, "/api/shop/dashboard/orders").andExpect { status { isBadRequest() } }
        call(HttpMethod.GET, "/api/admin/dashboard?range=TODAY", acting = null).andExpect { status { isForbidden() } }
    }

    @Test
    fun `the admin dashboard adds what other services count, and does without them`() {
        product(10, "Vitamin C", "50.00", 30)
        order(qty = 1, unit = "50.00")
        sync("orders", mapOf("feedback" to listOf(mapOf("id" to 1, "shopId" to shop, "status" to "PENDING"), mapOf("id" to 2, "shopId" to shop, "status" to "APPROVED"))))
        sync("addresses", mapOf("userId" to 67, "addresses" to listOf(mapOf("id" to 1, "country" to "China", "city" to "Guangzhou"))))

        call(HttpMethod.GET, "/api/admin/dashboard?range=LAST_7_DAYS&tz=UTC&shopId=$shop", user = 9, roles = "OPERATOR", acting = null).andExpect {
            status { isOk() }
            jsonPath("$.data.shop.name") { value("Kangjian Pharmacy") }
            jsonPath("$.data.pendingMessages") { value(2) }
            jsonPath("$.data.pendingChanges") { value(1) }
            jsonPath("$.data.reviews.PENDING") { value(1) }
            jsonPath("$.data.users.total") { value(10) }
            jsonPath("$.data.addresses.buyerAddresses") { value(1) }
            jsonPath("$.data.listings.SELLING") { value(1) }
        }
        others.down = true
        call(HttpMethod.GET, "/api/admin/dashboard?range=LAST_30_DAYS&tz=UTC", user = 9, roles = "ADMIN", acting = null).andExpect {
            status { isOk() }
            jsonPath("$.data.pendingMessages") { value(0) }
            jsonPath("$.data.users.buyers") { value(1) }
        }
        call(HttpMethod.GET, "/api/admin/stats/shops?range=TODAY&tz=UTC", user = 9, roles = "ADMIN", acting = null).andExpect {
            status { isOk() }
            jsonPath("$.data.items[0].shopId") { value(shop) }
            jsonPath("$.data.items[0].submitted") { value(1) }
            jsonPath("$.data.totals.turnover") { value(50.0) }
        }
        call(HttpMethod.GET, "/api/admin/dashboard?range=TODAY&shopId=999", user = 9, roles = "ADMIN", acting = null).andExpect { status { isNotFound() } }
    }
}
