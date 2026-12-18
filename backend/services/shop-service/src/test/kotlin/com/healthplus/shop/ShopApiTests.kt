package com.healthplus.shop

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.shop.domain.AuditRepository
import com.healthplus.shop.domain.DeliveryMethod
import com.healthplus.shop.domain.Feedback
import com.healthplus.shop.domain.FeedbackRepository
import com.healthplus.shop.domain.FeedbackSource
import com.healthplus.shop.domain.FeedbackStatus
import com.healthplus.shop.domain.MessageReview
import com.healthplus.shop.domain.MessageSender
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
import com.healthplus.shop.domain.SuggestionThread
import com.healthplus.shop.domain.ThreadChannel
import com.healthplus.shop.domain.ThreadMessage
import com.healthplus.shop.domain.ThreadMessageRepository
import com.healthplus.shop.domain.ThreadRepository
import com.healthplus.shop.domain.ThreadStatus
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
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.request
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Tables of V3 that point at shops, products or staff: emptied first. */
val FEATURE_TABLES = listOf(
    "product_images", "bills", "wallet_deposits", "lowest_requests", "min_price_requests", "photo_requests", "trash_classes", "ads", "shop_notices",
    "classification_products", "shop_classifications", "bundle_items", "bundles", "preferentials", "price_reductions", "score_entries",
    "delivery_settings", "delivery_regions", "management_info", "product_daily_visits", "product_hourly_visits", "search_words",
    "staff_daily_work", "shop_hourly_visits", "shop_change_requests",
)

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ShopApiTests {

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var caches: CacheManager
    @Autowired lateinit var shops: ShopRepository
    @Autowired lateinit var products: ProductRepository
    @Autowired lateinit var orders: OrderRepository
    @Autowired lateinit var feedback: FeedbackRepository
    @Autowired lateinit var threads: ThreadRepository
    @Autowired lateinit var messages: ThreadMessageRepository
    @Autowired lateinit var audit: AuditRepository

    @MockBean lateinit var users: UserClient

    private val owner = 1001L
    private val other = 1002L

    @BeforeEach
    fun clean() {
        (FEATURE_TABLES + listOf(
            "audit_log", "thread_messages", "threads", "staff", "shop_roles", "product_questions", "feedback", "order_events",
            "order_items", "orders", "price_changes", "inventory_changes", "product_variants", "products", "shop_daily_visits", "shops",
        )).forEach { jdbc.execute("DELETE FROM $it") }
        jdbc.update("UPDATE platform_settings SET maintenance_mode = 0, maintenance_message = NULL, low_stock_threshold = 5, products_permitted_default = 500")
        caches.cacheNames.forEach { caches.getCache(it)?.clear() }
        `when`(users.get(anyLong())).thenAnswer { UserDto(it.getArgument(0), "Li Wei", "19912345678", "ACTIVE") }
    }

    // ---- helpers ----

    private fun call(method: HttpMethod, path: String, user: Long? = owner, roles: String = "USER", body: Any? = null): ResultActionsDsl =
        mvc.request(method, path) {
            user?.let { header("X-User-Id", it) }
            header("X-User-Roles", roles)
            body?.let { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(it) }
        }

    private fun ResultActionsDsl.data(): JsonNode = json.readTree(andReturn().response.contentAsString)["data"]

    private fun shopId(user: Long = owner): Long = call(HttpMethod.GET, "/api/shop/me", user).andExpect { status { isOk() } }.data()["id"].asLong()

    /** Draft → submit → approve: a Selling listing with [stock]. */
    private fun approvedListing(name: String = "Vitamin C 1000mg", price: String = "59.00", stock: Int = 20, user: Long = owner): Long {
        shopId(user)
        val id = call(HttpMethod.POST, "/api/shop/submissions", user, body = mapOf("name" to name, "kind" to "VITAMIN", "currency" to "RMB", "price" to price, "stock" to stock))
            .andExpect { status { isCreated() } }.data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/submissions/$id/submit", user).andExpect { status { isOk() }; jsonPath("$.data.reviewStatus") { value("REVIEWING") } }
        call(HttpMethod.POST, "/api/admin/products/$id/approve", 1, "OPERATOR").andExpect { status { isOk() }; jsonPath("$.data.listingStatus") { value("SELLING") } }
        return id
    }

    // ---- tests ----

    @Test
    fun `a new user gets a shop named after their profile, with the built-in roles`() {
        call(HttpMethod.GET, "/api/shop/me").andExpect {
            status { isOk() }
            jsonPath("$.data.name") { value("Li Wei's shop") }
            jsonPath("$.data.productsCurrent") { value(0) }
        }
        call(HttpMethod.GET, "/api/shop/roles").andExpect { jsonPath("$.data.length()") { value(6) }; jsonPath("$.data[0].builtIn") { value("MANAGER") } }
        assertEquals(1, shops.count())
    }

    @Test
    fun `under review can change price and inventory and move to trash`() {
        shopId()
        val id = call(HttpMethod.POST, "/api/shop/submissions", body = mapOf(
            "name" to "Draft vitamin", "kind" to "VITAMIN", "currency" to "RMB", "price" to "39.00", "stock" to 10,
        )).andExpect { status { isCreated() } }.data()["id"].asLong()
        call(HttpMethod.PATCH, "/api/shop/submissions/$id/price", body = mapOf(
            "price" to "45.00", "priceNumber" to "PN-1", "priceApprovalNumber" to "PA-9", "priceApprovalDate" to "2026-03-01",
        )).andExpect {
            status { isOk() }
            jsonPath("$.data.price") { value(45.0) }
            jsonPath("$.data.priceNumber") { value("PN-1") }
            jsonPath("$.data.approvalNumber") { value("PA-9") }
            jsonPath("$.data.priceApprovalDate") { value("2026-03-01") }
        }
        call(HttpMethod.PATCH, "/api/shop/submissions/$id/inventory", body = mapOf("stock" to 8, "reason" to "Count"))
            .andExpect { status { isOk() }; jsonPath("$.data.stock") { value(8) } }
        call(HttpMethod.POST, "/api/shop/submissions/$id/trash").andExpect { jsonPath("$.data.reviewStatus") { value("TRASH") } }
        call(HttpMethod.POST, "/api/shop/submissions/$id/restore").andExpect { jsonPath("$.data.reviewStatus") { value("DRAFT") } }
        call(HttpMethod.POST, "/api/shop/submissions/$id/submit").andExpect { jsonPath("$.data.reviewStatus") { value("REVIEWING") } }
    }

    @Test
    fun `product lifecycle - review, approve, price, inventory, history, trash, delete`() {
        val id = approvedListing()
        call(HttpMethod.GET, "/api/shop/listings").andExpect {
            jsonPath("$.data.page.total") { value(1) }
            jsonPath("$.data.counts.ALL") { value(1) }
            jsonPath("$.data.counts.SELLING") { value(1) }
            jsonPath("$.data.page.items[0].stock") { value(20) }
        }
        call(HttpMethod.PATCH, "/api/shop/listings/$id/price", body = mapOf(
            "price" to "49.50", "priceNumber" to "PN-2", "priceApprovalNumber" to "PA-8", "priceApprovalDate" to "2026-04-15",
        )).andExpect {
            status { isOk() }
            jsonPath("$.data.price") { value(49.5) }
            jsonPath("$.data.priceNumber") { value("PN-2") }
            jsonPath("$.data.approvalNumber") { value("PA-8") }
            jsonPath("$.data.priceApprovalDate") { value("2026-04-15") }
        }
        call(HttpMethod.PATCH, "/api/shop/listings/$id/inventory", body = mapOf("stock" to 0, "reason" to "Stock count")).andExpect { status { isOk() } }
        // A reason is required for inventory changes.
        call(HttpMethod.PATCH, "/api/shop/listings/$id/inventory", body = mapOf("stock" to 3, "reason" to "")).andExpect { status { isBadRequest() } }

        call(HttpMethod.GET, "/api/shop/listings?outOfStock=true").andExpect { jsonPath("$.data.page.total") { value(1) } }
        call(HttpMethod.GET, "/api/shop/listings/$id/inventory-history").andExpect {
            jsonPath("$.data.entries.total") { value(2) }
            jsonPath("$.data.entries.items[0].reason") { value("INVENTORY_UPGRADE") }
            jsonPath("$.data.inboundReturn") { value(20) }
            jsonPath("$.data.current") { value(0) }
        }
        call(HttpMethod.GET, "/api/shop/listings/$id/price-history").andExpect {
            jsonPath("$.data.entries.total") { value(1) }
            jsonPath("$.data.lowered") { value(1) }
        }
        // Delete only from Trash.
        call(HttpMethod.DELETE, "/api/shop/listings/$id").andExpect { status { isConflict() }; jsonPath("$.error.code") { value("NOT_IN_TRASH") } }
        call(HttpMethod.POST, "/api/shop/listings/$id/trash").andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/listings").andExpect { jsonPath("$.data.counts.ALL") { value(0) }; jsonPath("$.data.counts.TRASH") { value(1) } }
        call(HttpMethod.DELETE, "/api/shop/listings/$id").andExpect { status { isOk() } }
        assertEquals(0, products.count())
    }

    @Test
    fun `a banned listing can be put back on sale`() {
        val id = approvedListing()
        call(HttpMethod.POST, "/api/shop/listings/$id/unban").andExpect {
            status { isConflict() }
            jsonPath("$.error.code") { value("NOT_BANNED") }
        }
        call(HttpMethod.POST, "/api/admin/products/$id/ban", 1, "OPERATOR", body = mapOf("reason" to "Unsafe claim"))
            .andExpect { status { isOk() }; jsonPath("$.data.listingStatus") { value("BANNED") } }
        call(HttpMethod.POST, "/api/shop/listings/$id/unban").andExpect {
            status { isOk() }
            jsonPath("$.data.listingStatus") { value("SELLING") }
        }
        call(HttpMethod.GET, "/api/shop/listings/$id").andExpect {
            jsonPath("$.data.product.listingStatus") { value("SELLING") }
        }
    }

    @Test
    fun `each option of a listing has its own unique inventory id`() {
        val id = approvedListing()
        val p = products.findWithVariants(listOf(id)).first()
        p.variants.add(com.healthplus.shop.domain.ProductVariant("60 tablets", price = BigDecimal("29.00"), stock = 5, position = 0, inventoryId = "INV-OPT-60"))
        p.variants.add(com.healthplus.shop.domain.ProductVariant("120 tablets", price = BigDecimal("49.00"), stock = 3, position = 1, inventoryId = "INV-OPT-120"))
        products.save(p)
        val body = call(HttpMethod.GET, "/api/shop/listings/$id").andExpect {
            jsonPath("$.data.product.variants[0].inventoryId") { value("INV-OPT-60") }
            jsonPath("$.data.product.variants[1].inventoryId") { value("INV-OPT-120") }
        }.data()
        val productInv = body["product"]["inventoryId"].asText()
        val a = body["product"]["variants"][0]["inventoryId"].asText()
        val b = body["product"]["variants"][1]["inventoryId"].asText()
        assertTrue(a != b)
        assertTrue(a != productInv && b != productInv)
    }

    @Test
    fun `product edit saves each option's price and inventory`() {
        val id = approvedListing()
        val p = products.findWithVariants(listOf(id)).first()
        p.variants.add(com.healthplus.shop.domain.ProductVariant("60 tablets", price = BigDecimal("29.00"), stock = 5, position = 0, inventoryId = "INV-A"))
        p.variants.add(com.healthplus.shop.domain.ProductVariant("120 tablets", price = BigDecimal("49.00"), stock = 3, position = 1, inventoryId = "INV-B"))
        products.save(p)
        val loaded = products.findWithVariants(listOf(id)).first()
        val a = loaded.variants[0].id!!
        val b = loaded.variants[1].id!!
        call(HttpMethod.PUT, "/api/shop/listings/$id", body = mapOf(
            "currency" to "RMB",
            "price" to "29.00",
            "stock" to 8,
            "variants" to listOf(
                mapOf("id" to a, "price" to "31.00", "stock" to 6),
                mapOf("id" to b, "price" to "55.00", "stock" to 4),
            ),
        )).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/listings/$id").andExpect {
            jsonPath("$.data.product.price") { value(31.0) }
            jsonPath("$.data.product.stock") { value(10) }
            jsonPath("$.data.product.variants[0].price") { value(31.0) }
            jsonPath("$.data.product.variants[0].stock") { value(6) }
            jsonPath("$.data.product.variants[1].price") { value(55.0) }
            jsonPath("$.data.product.variants[1].stock") { value(4) }
        }
    }

    @Test
    fun `product edit can add a similar option to a listing`() {
        val id = approvedListing()
        call(HttpMethod.PUT, "/api/shop/listings/$id", body = mapOf(
            "currency" to "RMB",
            "price" to "59.00",
            "stock" to 20,
            "variants" to listOf(
                mapOf("spec" to "60 tablets", "price" to "59.00", "stock" to 20),
                mapOf("spec" to "120 tablets", "price" to "89.00", "stock" to 10),
            ),
        )).andExpect { status { isOk() } }
        val body = call(HttpMethod.GET, "/api/shop/listings/$id").andExpect {
            jsonPath("$.data.product.variants.length()") { value(2) }
            jsonPath("$.data.product.variants[0].spec") { value("60 tablets") }
            jsonPath("$.data.product.variants[1].spec") { value("120 tablets") }
            jsonPath("$.data.product.price") { value(59.0) }
            jsonPath("$.data.product.stock") { value(30) }
        }.data()
        val a = body["product"]["variants"][0]["inventoryId"].asText()
        val b = body["product"]["variants"][1]["inventoryId"].asText()
        assertTrue(a.isNotBlank() && b.isNotBlank() && a != b)
    }

    @Test
    fun `create draft with options stores each option's price and inventory`() {
        shopId()
        val body = call(HttpMethod.POST, "/api/shop/submissions", body = mapOf(
            "name" to "Vitamin C options",
            "kind" to "VITAMIN",
            "currency" to "RMB",
            "price" to "29.00",
            "stock" to 8,
            "variants" to listOf(
                mapOf("spec" to "60 tablets", "price" to "29.00", "stock" to 5),
                mapOf("spec" to "120 tablets", "price" to "49.00", "stock" to 3),
            ),
        )).andExpect { status { isCreated() } }.data()
        assertEquals(2, body["variants"].size())
        assertEquals("60 tablets", body["variants"][0]["spec"].asText())
        assertEquals(29.0, body["variants"][0]["price"].asDouble())
        assertEquals(5, body["variants"][0]["stock"].asInt())
        assertEquals("120 tablets", body["variants"][1]["spec"].asText())
        assertEquals(49.0, body["variants"][1]["price"].asDouble())
        assertEquals(3, body["variants"][1]["stock"].asInt())
        assertEquals(29.0, body["price"].asDouble())
        assertEquals(8, body["stock"].asInt())
        val a = body["variants"][0]["inventoryId"].asText()
        val b = body["variants"][1]["inventoryId"].asText()
        val productInv = body["inventoryId"].asText()
        assertTrue(a.isNotBlank() && b.isNotBlank())
        assertTrue(a != b)
        assertTrue(a != productInv && b != productInv)
    }

    @Test
    fun `price below the minimum price is refused`() {
        val id = approvedListing()
        products.findById(id).get().also { it.minPrice = BigDecimal("50.00"); products.save(it) }
        call(HttpMethod.PATCH, "/api/shop/listings/$id/price", body = mapOf("price" to "40.00")).andExpect {
            status { isBadRequest() }
            jsonPath("$.error.code") { value("BELOW_MIN_PRICE") }
        }
    }

    @Test
    fun `a shop cannot see or change another shop's data`() {
        val id = approvedListing()
        shopId(other)
        call(HttpMethod.GET, "/api/shop/listings/$id", other).andExpect { status { isNotFound() } }
        call(HttpMethod.PATCH, "/api/shop/listings/$id/price", other, body = mapOf("price" to "1.00")).andExpect { status { isNotFound() } }
        call(HttpMethod.GET, "/api/shop/listings", other).andExpect { jsonPath("$.data.page.total") { value(0) } }
    }

    @Test
    fun `admin endpoints need staff roles, shop endpoints need a signed-in user`() {
        call(HttpMethod.GET, "/api/admin/shops", roles = "USER").andExpect { status { isForbidden() } }
        call(HttpMethod.GET, "/api/admin/shops", roles = "").andExpect { status { isForbidden() } }
        call(HttpMethod.GET, "/api/admin/shops", roles = "OPERATOR").andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/me", user = null).andExpect { status { isUnauthorized() } }
        // Shop status changes are ADMIN only.
        val shop = shopId()
        call(HttpMethod.PATCH, "/api/admin/shops/$shop/status", 9, "OPERATOR", mapOf("status" to "SUSPENDED")).andExpect { status { isForbidden() } }
    }

    @Test
    fun `a suspended shop can read but not change`() {
        val id = approvedListing()
        val shop = shopId()
        call(HttpMethod.PATCH, "/api/admin/shops/$shop/status", 9, "ADMIN", mapOf("status" to "SUSPENDED", "reason" to "Licence check")).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/listings").andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/listings/$id/trash").andExpect { status { isForbidden() }; jsonPath("$.error.code") { value("SHOP_SUSPENDED") } }
    }

    @Test
    fun `order flow - accept, deliver, arrive - and cancel puts stock back`() {
        val productId = approvedListing(stock = 10)
        val shop = shopId()
        fun newOrder(no: String): Long {
            val p = products.findById(productId).get()
            val o = Order(
                shopId = shop, orderNo = no, status = OrderStatus.PAID, clientName = "Zhang San", contactName = "Zhang San",
                contactPhone = "19700000001", address = "1 Nanjing Road, Shanghai", paymentMethod = PaymentMethod.ALIPAY, paid = true,
                deliveryMethod = DeliveryMethod.EXPRESS, salesPrice = BigDecimal("118.00"), itemCount = 2,
                deliveryRequestAt = Instant.now().plus(Duration.ofDays(1)),
            )
            o.items += OrderItem(productId, p.productNo, p.name, ProductKind.VITAMIN, p.inventoryId, 2, BigDecimal("59.00"))
            o.events += OrderEvent(OrderEventType.CREATED)
            return orders.save(o).id!!
        }
        val a = newOrder("O100001")
        val b = newOrder("O100002")

        call(HttpMethod.GET, "/api/shop/orders?status=PAID").andExpect {
            jsonPath("$.data.page.total") { value(2) }
            jsonPath("$.data.counts.PAID") { value(2) }
            jsonPath("$.data.page.items[0].items[0].quantity") { value(2) }
        }
        call(HttpMethod.GET, "/api/shop/orders?status=PAID&product=vitamin").andExpect { jsonPath("$.data.page.total") { value(2) } }
        call(HttpMethod.GET, "/api/shop/orders?status=PAID&product=nothing-like-this").andExpect { jsonPath("$.data.page.total") { value(0) } }

        call(HttpMethod.POST, "/api/shop/orders/$a/accept").andExpect { jsonPath("$.data.status") { value("ACCEPTED") } }
        call(HttpMethod.POST, "/api/shop/orders/$a/await-service").andExpect { jsonPath("$.data.status") { value("PROGRESSING") } }
        call(HttpMethod.POST, "/api/shop/orders/$a/arrive").andExpect { jsonPath("$.data.arrivedAt") { exists() } }
        call(HttpMethod.POST, "/api/shop/orders/$a/cancel").andExpect { status { isConflict() } }
        call(HttpMethod.GET, "/api/shop/deliveries?stage=COMPLETED").andExpect { jsonPath("$.data.total") { value(1) } }

        call(HttpMethod.POST, "/api/shop/orders/$b/cancel", body = mapOf("reason" to "Customer asked")).andExpect { jsonPath("$.data.status") { value("CANCELED") } }
        assertEquals(12, products.findById(productId).get().stock)
        call(HttpMethod.GET, "/api/shop/listings/$productId/inventory-history?reason=CANCEL").andExpect { jsonPath("$.data.entries.total") { value(1) } }
        // Canceled orders leave the tabs.
        call(HttpMethod.GET, "/api/shop/orders?status=PAID").andExpect { jsonPath("$.data.page.total") { value(0) } }

        // Delivery fee follows the method: express under ¥99 costs ¥8 (here ¥118 → free).
        val c = newOrder("O100003")
        call(HttpMethod.PUT, "/api/shop/orders/$c", body = mapOf("deliveryMethod" to "SAME_DAY")).andExpect { jsonPath("$.data.deliveryFee") { value(15.0) } }
        call(HttpMethod.PUT, "/api/shop/orders/$c/delivery-info", body = mapOf("name" to "Li", "address" to "x", "phone" to "13800000000")).andExpect { status { isBadRequest() } }
        call(HttpMethod.GET, "/api/shop/orders/$c").andExpect { jsonPath("$.data.history.length()") { value(2) } }
    }

    @Test
    fun `dashboard charts count submitted, completed and canceled orders`() {
        val shop = shopId()
        repeat(3) { i ->
            val o = Order(
                shopId = shop, orderNo = "O20000$i", status = if (i == 2) OrderStatus.CANCELED else OrderStatus.PAID, clientName = "A", contactName = "A",
                contactPhone = "19700000001", address = "x", paymentMethod = PaymentMethod.CARD, deliveryMethod = DeliveryMethod.EXPRESS,
                salesPrice = BigDecimal("50.00"), deliveryFee = BigDecimal("8.00"), itemCount = 1, deliveryRequestAt = Instant.now(),
                canceledAt = if (i == 2) Instant.now() else null, arrivedAt = if (i == 0) Instant.now() else null,
            )
            orders.save(o)
        }
        call(HttpMethod.GET, "/api/shop/dashboard/orders?range=LAST_7_DAYS&tz=UTC").andExpect {
            status { isOk() }
            jsonPath("$.data.points.length()") { value(7) }
            jsonPath("$.data.submitted.orders") { value(3) }
            jsonPath("$.data.completed.orders") { value(1) }
            jsonPath("$.data.canceled.orders") { value(1) }
            jsonPath("$.data.unpaidDeliveryOrders") { value(1) }
        }
        call(HttpMethod.GET, "/api/shop/dashboard/sales?range=TODAY&tz=UTC").andExpect {
            jsonPath("$.data.turnover") { value(100.0) }
            jsonPath("$.data.orders") { value(2) }
        }
        call(HttpMethod.GET, "/api/shop/dashboard/sales?range=TODAY&tz=Not/AZone").andExpect { status { isBadRequest() } }
        call(HttpMethod.GET, "/api/admin/dashboard?range=TODAY&tz=UTC", 9, "ADMIN").andExpect {
            status { isOk() }
            jsonPath("$.data.orderStats.submitted.orders") { value(3) }
            jsonPath("$.data.topShops[0].shopId") { value(shop) }
        }
    }

    @Test
    fun `reviews - summary for the app, moderation for the admin`() {
        val shop = shopId()
        listOf(5 to FeedbackStatus.APPROVED, 3 to FeedbackStatus.APPROVED, 1 to FeedbackStatus.UNDER_REVIEW).forEachIndexed { i, (stars, status) ->
            feedback.save(
                Feedback(
                    shopId = shop, source = FeedbackSource.PRODUCT, productId = null, productNo = "P1", productName = "Mask", kind = ProductKind.MASK,
                    orderNo = "O$i", userName = "User $i", rating = stars, explainScore = stars, priceScore = stars, deliveryScore = stars,
                    content = "Review $i", paidPrice = BigDecimal("10.00"), status = status,
                ),
            )
        }
        call(HttpMethod.GET, "/api/shop/feedback?status=APPROVED").andExpect {
            jsonPath("$.data.page.total") { value(2) }
            jsonPath("$.data.counts.ALL") { value(3) }
            jsonPath("$.data.counts.UNDER_REVIEW") { value(1) }
            jsonPath("$.data.summary.average") { value(4.0) }
            jsonPath("$.data.summary.byStar.5") { value(1) }
        }
        val pending = feedback.findAll().first { it.status == FeedbackStatus.UNDER_REVIEW }.id
        call(HttpMethod.POST, "/api/admin/reviews/$pending/reject", 9, "OPERATOR", mapOf("reason" to "Offensive language")).andExpect {
            jsonPath("$.data.status") { value("REJECTED") }
            jsonPath("$.data.rejectReason") { value("Offensive language") }
        }
        call(HttpMethod.POST, "/api/admin/reviews/bulk/approve", 9, "OPERATOR", mapOf("ids" to listOf(pending, 99999))).andExpect {
            jsonPath("$.data.succeeded.length()") { value(1) }
            jsonPath("$.data.failed.99999") { value("NOT_FOUND") }
        }
    }

    @Test
    fun `staff and roles`() {
        shopId()
        val add = mapOf("kind" to "EMPLOYEE", "username" to "wang.fang", "roleId" to 2, "password" to "secret-pass-1", "phones" to listOf("19911112222"))
        val id = call(HttpMethod.POST, "/api/shop/staff", body = add).andExpect { status { isCreated() } }.data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/staff", body = add).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("USERNAME_TAKEN") } }
        call(HttpMethod.POST, "/api/shop/staff", body = add + ("username" to "x.y") + ("phones" to listOf("12345"))).andExpect { status { isBadRequest() } }
        call(HttpMethod.GET, "/api/shop/employees?q=wang").andExpect { jsonPath("$.data.total") { value(1) } }

        call(HttpMethod.POST, "/api/shop/roles", body = mapOf("name" to "Night shift", "permissions" to listOf("ORDER_PROGRESS", "ORDER_DETAILS")))
            .andExpect { status { isCreated() }; jsonPath("$.data.id") { value(100) } }
        call(HttpMethod.POST, "/api/shop/roles", body = mapOf("name" to "night SHIFT", "permissions" to listOf("ORDER_PROGRESS"))).andExpect { status { isConflict() } }
        call(HttpMethod.POST, "/api/shop/roles", body = mapOf("name" to "Bad", "permissions" to listOf("NOT_A_PERMISSION"))).andExpect { status { isBadRequest() } }
        call(HttpMethod.PUT, "/api/shop/staff/$id", body = mapOf("roleId" to 100, "phones" to listOf("19911112222", "19733334444"))).andExpect {
            jsonPath("$.data.roleId") { value(100) }
            jsonPath("$.data.phones.length()") { value(2) }
        }
        call(HttpMethod.DELETE, "/api/shop/roles/100").andExpect { status { isConflict() }; jsonPath("$.error.code") { value("ROLE_IN_USE") } }
        call(HttpMethod.DELETE, "/api/shop/staff/$id").andExpect { status { isOk() } }
        call(HttpMethod.DELETE, "/api/shop/roles/100").andExpect { status { isOk() } }
    }

    @Test
    fun `suggestion box - reviewed messages wait for the administration department`() {
        val shop = shopId()
        val now = Instant.now()
        val t = threads.save(
            SuggestionThread(shop, ThreadChannel.USERS, ThreadStatus.DISCUSSING, "Late delivery", "Chen Jing", MessageSender.OTHER, "Chen Jing", now, "Where is my order?", 1, now),
        )
        messages.save(ThreadMessage(t.id!!, shop, MessageSender.OTHER, "Chen Jing", "Where is my order?", MessageReview.APPROVED, createdAt = now))
        messages.save(ThreadMessage(t.id!!, shop, MessageSender.OTHER, "Chen Jing", "Hello??", MessageReview.PENDING, createdAt = now))

        // The other side's pending message is hidden from the shop.
        call(HttpMethod.GET, "/api/shop/threads/${t.id}/messages").andExpect { jsonPath("$.data.length()") { value(1) } }

        val sent = call(HttpMethod.POST, "/api/shop/threads/${t.id}/messages", body = mapOf("text" to "It ships today.")).andExpect {
            status { isCreated() }
            jsonPath("$.data.review") { value("PENDING") }
        }.data()["id"].asLong()
        call(HttpMethod.GET, "/api/shop/threads/${t.id}").andExpect { jsonPath("$.data.status") { value("WAITING") } }
        call(HttpMethod.GET, "/api/shop/threads?channel=USERS").andExpect { jsonPath("$.data.counts.WAITING") { value(1) } }

        call(HttpMethod.GET, "/api/admin/messages", 9, "OPERATOR").andExpect { jsonPath("$.data.total") { value(2) } }
        call(HttpMethod.POST, "/api/admin/messages/bulk/approve", 9, "OPERATOR", mapOf("ids" to messages.findAll().filter { it.review == MessageReview.PENDING }.map { it.id }))
            .andExpect { jsonPath("$.data.succeeded.length()") { value(2) } }
        call(HttpMethod.POST, "/api/admin/messages/$sent/approve", 9, "OPERATOR").andExpect { status { isConflict() } }
        call(HttpMethod.GET, "/api/shop/threads/${t.id}").andExpect { jsonPath("$.data.status") { value("DISCUSSING") } }
        call(HttpMethod.GET, "/api/shop/threads/${t.id}/messages").andExpect { jsonPath("$.data.length()") { value(3) } }

        // Company ↔ Administration Department: delivered at once; the department replies.
        val admin = call(HttpMethod.POST, "/api/shop/threads", body = mapOf("purpose" to "Fee question", "content" to "Why the new fee?")).andExpect { status { isCreated() } }.data()["id"].asLong()
        call(HttpMethod.POST, "/api/admin/threads/$admin/messages", 9, "OPERATOR", mapOf("text" to "It covers packaging.")).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/threads/$admin/messages").andExpect { jsonPath("$.data.length()") { value(2) } }
        call(HttpMethod.PATCH, "/api/admin/threads/$admin/status", 9, "OPERATOR", mapOf("status" to "COMPLETED")).andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/threads/$admin/messages", body = mapOf("text" to "Thanks")).andExpect { status { isConflict() } }

        // A shop-started Users ↔ Company conversation: Waiting, and its first message awaits approval.
        val started = call(HttpMethod.POST, "/api/shop/threads", body = mapOf("purpose" to "Delivery delay", "content" to "Orders ship Monday.", "channel" to "USERS"))
            .andExpect { status { isCreated() }; jsonPath("$.data.status") { value("WAITING") }; jsonPath("$.data.channel") { value("USERS") } }
            .data()["id"].asLong()
        call(HttpMethod.GET, "/api/shop/threads/$started/messages").andExpect {
            jsonPath("$.data.length()") { value(1) }
            jsonPath("$.data[0].approved") { value(false) }
        }
    }

    @Test
    fun `changes are written to the audit trail`() {
        approvedListing()
        // Audit writes are asynchronous (after commit); wait briefly.
        val deadline = System.currentTimeMillis() + 5_000
        while (audit.count() < 3 && System.currentTimeMillis() < deadline) Thread.sleep(50)
        val actions = audit.findAll().map { it.action }.toSet()
        assertTrue(actions.containsAll(setOf("DRAFT_CREATE", "SUBMIT", "PRODUCT_APPROVE")), "audit actions: $actions")
        call(HttpMethod.GET, "/api/admin/audit?action=product_approve", 9, "ADMIN").andExpect { jsonPath("$.data.total") { value(1) } }
        assertNotNull(audit.findAll().first { it.action == "PRODUCT_APPROVE" }.actorRoles)
    }

    @Test
    fun `other services write account changes to the same audit trail`() {
        mvc.post("/internal/audit") {
            contentType = org.springframework.http.MediaType.APPLICATION_JSON
            content = """{"actorId":1,"actorRoles":"ADMIN","action":"ACCESS_CHANGED","entityType":"Account","entityId":"20","detail":"NONE -> OPERATOR"}"""
        }.andExpect { status { isOk() } }
        val deadline = System.currentTimeMillis() + 5_000
        while (audit.findAll().none { it.action == "ACCESS_CHANGED" } && System.currentTimeMillis() < deadline) Thread.sleep(50)
        val entry = audit.findAll().single { it.action == "ACCESS_CHANGED" }
        assertEquals("Account", entry.entityType)
        assertEquals("NONE -> OPERATOR", entry.detail)
        call(HttpMethod.GET, "/api/admin/audit?entityType=Account", 9, "ADMIN").andExpect { jsonPath("$.data.total") { value(1) } }
        mvc.post("/internal/audit") {
            contentType = org.springframework.http.MediaType.APPLICATION_JSON
            content = """{"actorId":1,"action":"","entityType":"Account"}"""
        }.andExpect { status { isBadRequest() } }
    }

    @Test
    fun `invalid input is rejected with the standard error envelope`() {
        shopId()
        call(HttpMethod.GET, "/api/shop/listings?sort=NOPE").andExpect { status { isBadRequest() }; jsonPath("$.success") { value(false) } }
        call(HttpMethod.GET, "/api/shop/listings?size=500").andExpect { status { isBadRequest() } }
        call(HttpMethod.POST, "/api/shop/submissions", body = mapOf("name" to "", "kind" to "VITAMIN", "currency" to "RMB")).andExpect {
            status { isBadRequest() }
            jsonPath("$.error.code") { value("VALIDATION_FAILED") }
        }
        call(HttpMethod.GET, "/api/shop/dashboard/orders").andExpect { status { isBadRequest() } }
        // LIKE wildcards in a search are matched literally.
        approvedListing(name = "Plain mask")
        call(HttpMethod.GET, "/api/shop/listings?q=%25").andExpect { jsonPath("$.data.page.total") { value(0) } }
    }

    @Test
    fun `settings - only admins change them, maintenance blocks shop changes but not reads`() {
        shopId()
        val body = mapOf("defaultLocale" to "en", "maintenanceMode" to true, "maintenanceMessage" to "Back at 6", "lowStockThreshold" to 10, "productsPermittedDefault" to 300)
        call(HttpMethod.PUT, "/api/admin/settings", 2, "OPERATOR", body).andExpect { status { isForbidden() } }
        call(HttpMethod.PUT, "/api/admin/settings", 1, "ADMIN", body).andExpect { status { isOk() }; jsonPath("$.data.maintenanceMode") { value(true) } }

        call(HttpMethod.GET, "/api/shop/config").andExpect { status { isOk() }; jsonPath("$.data.maintenanceMessage") { value("Back at 6") } }
        call(HttpMethod.GET, "/api/shop/me").andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/submissions", body = mapOf("name" to "Zinc", "kind" to "VITAMIN", "currency" to "RMB"))
            .andExpect { status { isServiceUnavailable() }; jsonPath("$.error.code") { value("MAINTENANCE") } }

        // New shops get the configured product allowance.
        call(HttpMethod.GET, "/api/shop/me", other).andExpect { status { isOk() }; jsonPath("$.data.productsPermitted") { value(300) } }
        call(HttpMethod.PUT, "/api/admin/settings", 1, "ADMIN", body + ("maintenanceMode" to false)).andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/submissions", body = mapOf("name" to "Zinc", "kind" to "VITAMIN", "currency" to "RMB")).andExpect { status { isCreated() } }
        // The audit trail is written asynchronously after commit.
        val deadline = System.currentTimeMillis() + 5000
        while (audit.findAll().none { it.action == "SETTINGS_UPDATE" } && System.currentTimeMillis() < deadline) Thread.sleep(50)
        assertTrue(audit.findAll().any { it.action == "SETTINGS_UPDATE" })
    }
}
