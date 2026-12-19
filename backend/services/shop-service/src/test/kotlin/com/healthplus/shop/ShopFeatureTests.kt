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
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The shop features of V3: finance, ads, classification, promotions, product extras, settings, score and statistics. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ShopFeatureTests {

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var caches: CacheManager
    @Autowired lateinit var shops: ShopRepository
    @Autowired lateinit var products: ProductRepository
    @Autowired lateinit var orders: OrderRepository

    @MockBean lateinit var users: UserClient

    private val owner = 2001L
    private val other = 2002L
    private val today: LocalDate = LocalDate.now(ZoneId.of("Asia/Shanghai"))

    @BeforeEach
    fun clean() {
        (FEATURE_TABLES + listOf(
            "audit_log", "thread_messages", "threads", "staff", "shop_roles", "product_questions", "feedback", "order_events",
            "order_items", "orders", "price_changes", "inventory_changes", "product_variants", "products", "shop_daily_visits", "shops",
        )).forEach { jdbc.execute("DELETE FROM $it") }
        jdbc.update("UPDATE platform_settings SET maintenance_mode = 0, maintenance_message = NULL")
        caches.cacheNames.forEach { caches.getCache(it)?.clear() }
        `when`(users.get(anyLong())).thenAnswer { UserDto(it.getArgument(0), "Wang Fang", "19912345678", "ACTIVE") }
    }

    private fun call(method: HttpMethod, path: String, user: Long? = owner, roles: String = "USER", body: Any? = null): ResultActionsDsl =
        mvc.request(method, path) {
            user?.let { header("X-User-Id", it) }
            header("X-User-Roles", roles)
            body?.let { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(it) }
        }

    private fun ResultActionsDsl.data(): JsonNode = json.readTree(andReturn().response.contentAsString)["data"]

    private fun shopId(user: Long = owner): Long = call(HttpMethod.GET, "/api/shop/me", user).andExpect { status { isOk() } }.data()["id"].asLong()

    private fun listing(name: String = "Vitamin C 1000mg", price: String = "100.00", stock: Int = 20, user: Long = owner): Long {
        shopId(user)
        val id = call(HttpMethod.POST, "/api/shop/submissions", user, body = mapOf("name" to name, "kind" to "VITAMIN", "currency" to "RMB", "price" to price, "stock" to stock))
            .andExpect { status { isCreated() } }.data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/submissions/$id/submit", user).andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/admin/products/$id/approve", 1, "OPERATOR").andExpect { status { isOk() } }
        return id
    }

    private fun admin(method: HttpMethod, path: String, body: Any? = null) = call(method, path, 1, "ADMIN", body)

    @Test
    fun `wallet, bills and deposits`() {
        val p = listing()
        val no = products.findById(p).get().productNo
        // A Lowest service request issues a bill: ¥1.80 × 10 days, once.
        call(HttpMethod.POST, "/api/shop/lowest-service", body = mapOf("position" to "CHOICE_1", "days" to 10, "start" to today.toString(), "numbers" to listOf(no.lowercase())))
            .andExpect { status { isOk() }; jsonPath("$.data.amount") { value(18.0) }; jsonPath("$.data.end") { value(today.plusDays(9).toString()) } }
        call(HttpMethod.POST, "/api/shop/lowest-service", body = mapOf("position" to "CHOICE_1", "days" to 10, "start" to today.toString(), "numbers" to listOf("P0")))
            .andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("UNKNOWN_PRODUCTS") } }
        call(HttpMethod.POST, "/api/shop/lowest-service", body = mapOf("position" to "CHOICE_1", "days" to 5, "start" to today.toString(), "numbers" to listOf(no)))
            .andExpect { status { isBadRequest() } }
        val bill = call(HttpMethod.GET, "/api/shop/bills?status=WAITING_PAYMENT").andExpect {
            jsonPath("$.data.page.total") { value(1) }
            jsonPath("$.data.counts.WAITING_PAYMENT") { value(1) }
            jsonPath("$.data.page.items[0].kind") { value("LOWEST_SERVICE") }
        }.data()["page"]["items"][0]["number"].asText()

        // Empty wallet.
        call(HttpMethod.POST, "/api/shop/bills/$bill/pay", body = mapOf("method" to "SHOP_WALLET")).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("INSUFFICIENT_BALANCE") } }
        // Deposit: Alipay takes RMB only; the balance changes once the platform completes it.
        call(HttpMethod.POST, "/api/shop/deposits", body = mapOf("amount" to "100.00", "currency" to "USD", "method" to "ALIPAY")).andExpect { status { isBadRequest() } }
        val dep = call(HttpMethod.POST, "/api/shop/deposits", body = mapOf("amount" to "100.00", "currency" to "RMB", "method" to "ALIPAY"))
            .andExpect { jsonPath("$.data.status") { value("PENDING") } }.data()["id"].asLong()
        call(HttpMethod.GET, "/api/shop/wallet").andExpect { jsonPath("$.data.rmb") { value(0.0) } }
        call(HttpMethod.POST, "/api/admin/deposits/$dep/decide", 1, "OPERATOR", mapOf("complete" to true)).andExpect { status { isForbidden() } }
        admin(HttpMethod.POST, "/api/admin/deposits/$dep/decide", mapOf("complete" to true)).andExpect { jsonPath("$.data.status") { value("COMPLETED") } }
        call(HttpMethod.GET, "/api/shop/wallet").andExpect { jsonPath("$.data.rmb") { value(100.0) } }

        call(HttpMethod.POST, "/api/shop/bills/$bill/pay", body = mapOf("method" to "SHOP_WALLET")).andExpect { jsonPath("$.data.status") { value("COMPLETED") } }
        call(HttpMethod.GET, "/api/shop/wallet").andExpect { jsonPath("$.data.rmb") { value(82.0) } }
        call(HttpMethod.POST, "/api/shop/bills/$bill/pay", body = mapOf("method" to "ALIPAY")).andExpect { status { isConflict() } }
        call(HttpMethod.GET, "/api/shop/deposits").andExpect { jsonPath("$.data.items[0].number") { value(org.hamcrest.Matchers.startsWith("DP")) } }
    }

    @Test
    fun `ads - paid requests wait for the payment, censorship requests for review`() {
        val shop = shopId()
        jdbc.update("INSERT INTO shop_notices (shop_id, image, title, content) VALUES (?, 0, 'Holiday hours', 'Open 9 to 21')", shop)
        val notice = call(HttpMethod.GET, "/api/shop/ads/notices?kind=NEWS").andExpect { jsonPath("$.data.length()") { value(1) } }.data()[0]["id"].asLong()
        call(HttpMethod.POST, "/api/shop/ads/requests", body = mapOf("kind" to "NEWS", "noticeId" to notice, "from" to today.minusDays(1).toString(), "to" to today.toString(), "classification" to "CHOICE_1_30"))
            .andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("PAST_START") } }
        val ad = call(HttpMethod.POST, "/api/shop/ads/requests", body = mapOf("kind" to "NEWS", "noticeId" to notice, "from" to today.toString(), "to" to today.plusDays(6).toString(), "classification" to "CHOICE_1_30"))
            .andExpect { jsonPath("$.data.status") { value("PAY_CONFIRM") }; jsonPath("$.data.paid") { value(30.0) } }.data()["id"].asLong()
        val bill = call(HttpMethod.GET, "/api/shop/bills").data()["page"]["items"][0]
        assertEquals("NOTICE_NEWS", bill["kind"].asText())
        // Paid by transfer → confirmed by the platform → the ad shows from today.
        call(HttpMethod.POST, "/api/shop/bills/${bill["number"].asText()}/pay", body = mapOf("method" to "BANK_TRANSFER")).andExpect { jsonPath("$.data.status") { value("WAITING_CONFIRM") } }
        admin(HttpMethod.POST, "/api/admin/bills/${bill["number"].asText()}/confirm").andExpect { jsonPath("$.data.status") { value("COMPLETED") } }
        call(HttpMethod.GET, "/api/shop/ads/$ad").andExpect { jsonPath("$.data.status") { value("DISPLAYING") } }
        call(HttpMethod.GET, "/api/shop/ads?kind=NEWS&status=DISPLAYING").andExpect { jsonPath("$.data.page.total") { value(1) }; jsonPath("$.data.counts.DISPLAYING") { value(1) } }
        call(HttpMethod.DELETE, "/api/shop/ads/$ad").andExpect { status { isConflict() } }

        val c = call(HttpMethod.POST, "/api/shop/ads/censor-news", body = mapOf("title" to "New store", "content" to "We moved")).andExpect { jsonPath("$.data.status") { value("SUBMITTED") } }.data()["id"].asLong()
        admin(HttpMethod.POST, "/api/admin/ads/$c/decide", mapOf("status" to "REJECTED")).andExpect { status { isBadRequest() } }
        admin(HttpMethod.POST, "/api/admin/ads/$c/decide", mapOf("status" to "REJECTED", "reason" to "Medical claim")).andExpect { jsonPath("$.data.rejectReason") { value("Medical claim") } }
        call(HttpMethod.DELETE, "/api/shop/ads/$c").andExpect { status { isOk() } }
        // Another shop cannot see it.
        call(HttpMethod.GET, "/api/shop/ads/$ad", other).andExpect { status { isNotFound() } }
    }

    @Test
    fun `classification services - catalogue, products wait for review`() {
        val p = listing()
        val themes = call(HttpMethod.GET, "/api/shop/classification/themes").andExpect { jsonPath("$.data.length()") { value(8) } }.data()
        val holiday = themes.first { it["name"].asText() == "For holiday" }
        assertEquals(6, holiday["classifications"].asInt())
        val services = call(HttpMethod.GET, "/api/shop/classification/themes/${holiday["id"].asLong()}/services").data()
        val vitC = services.first { it["name"].asText() == "Vitamin C" }["id"].asLong()
        call(HttpMethod.POST, "/api/shop/classification/services/$vitC/products", body = mapOf("productIds" to listOf(p))).andExpect { jsonPath("$.data") { value(1) } }
        call(HttpMethod.POST, "/api/shop/classification/services/$vitC/products", body = mapOf("productIds" to listOf(p))).andExpect { jsonPath("$.data") { value(0) } }
        call(HttpMethod.GET, "/api/shop/classification/services/$vitC").andExpect { jsonPath("$.data.products") { value(1) }; jsonPath("$.data.inService") { value(false) } }
        val entry = admin(HttpMethod.GET, "/api/admin/classification-products?status=SUBMITTED").data()["items"][0]["id"].asLong()
        admin(HttpMethod.POST, "/api/admin/classification-products/$entry/decide", mapOf("approve" to true)).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/classification/services/$vitC/products?status=APPROVED").andExpect { jsonPath("$.data.length()") { value(1) } }
        call(HttpMethod.POST, "/api/shop/classification/services/$vitC/products/remove", body = mapOf("productIds" to listOf(p))).andExpect { jsonPath("$.data") { value(1) } }
    }

    @Test
    fun `promotions - bundles, preferential and price reductions`() {
        val a = listing("Fish oil", "100.00")
        val b = listing("Calcium", "50.00")
        // Bundles.
        call(HttpMethod.POST, "/api/shop/bundles", body = mapOf("name" to "Family pack", "items" to listOf(mapOf("productId" to a, "reduction" to 95))))
            .andExpect { status { isBadRequest() } }
        val bundle = call(HttpMethod.POST, "/api/shop/bundles", body = mapOf("name" to "Family pack", "items" to listOf(mapOf("productId" to a, "count" to 2, "reduction" to 10), mapOf("productId" to b))))
            .andExpect { jsonPath("$.data.number") { value("BD-20481") }; jsonPath("$.data.items.length()") { value(2) } }.data()["id"].asLong()
        call(HttpMethod.PATCH, "/api/shop/bundles/$bundle/in-use", body = mapOf("inUse" to false)).andExpect { jsonPath("$.data.inUse") { value(false) } }
        call(HttpMethod.PUT, "/api/shop/bundles/$bundle", body = mapOf("name" to "Pack", "items" to listOf(mapOf("productId" to b)))).andExpect { jsonPath("$.data.items.length()") { value(1) } }
        call(HttpMethod.GET, "/api/shop/bundles?q=pack").andExpect { jsonPath("$.data.length()") { value(1) } }
        call(HttpMethod.DELETE, "/api/shop/bundles/$bundle").andExpect { status { isOk() } }

        // Preferential: at most 15 days, reviewed, one at a time per product.
        call(HttpMethod.POST, "/api/shop/preferentials", body = mapOf("ids" to listOf(a), "type" to "RATE", "value" to 10, "start" to today.toString(), "end" to today.plusDays(15).toString()))
            .andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("TOO_LONG") } }
        call(HttpMethod.POST, "/api/shop/preferentials", body = mapOf("ids" to listOf(a), "type" to "RATE", "value" to 91, "start" to today.toString(), "end" to today.toString()))
            .andExpect { status { isBadRequest() } }
        val entry = call(HttpMethod.POST, "/api/shop/preferentials", body = mapOf("ids" to listOf(a), "type" to "RATE", "value" to 10, "start" to today.toString(), "end" to today.plusDays(14).toString()))
            .andExpect { jsonPath("$.data[0].status") { value("WAITING_REQUEST") } }.data()[0]["id"].asLong()
        call(HttpMethod.POST, "/api/shop/preferentials", body = mapOf("ids" to listOf(a), "type" to "POINTS", "value" to 100, "start" to today.toString(), "end" to today.toString()))
            .andExpect { status { isConflict() } }
        admin(HttpMethod.POST, "/api/admin/preferentials/$entry/decide", mapOf("approve" to true)).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/preferentials").andExpect { jsonPath("$.data.counts.ACTIVE") { value(1) }; jsonPath("$.data.items[0].status") { value("ACTIVE") } }
        call(HttpMethod.PUT, "/api/shop/preferentials", body = mapOf("ids" to listOf(entry), "type" to "POINTS", "value" to 200, "start" to today.plusDays(1).toString(), "end" to today.plusDays(2).toString()))
            .andExpect { jsonPath("$.data[0].status") { value("WAITING_REQUEST") }; jsonPath("$.data[0].value") { value(200) } }

        // Price reductions: below the price, no overlap.
        call(HttpMethod.POST, "/api/shop/reductions", body = mapOf("productId" to b, "reducedPrice" to "50.00", "start" to today.toString(), "end" to today.toString()))
            .andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("PRICE") } }
        val r = call(HttpMethod.POST, "/api/shop/reductions", body = mapOf("productId" to b, "reducedPrice" to "45.00", "start" to today.toString(), "end" to today.plusDays(3).toString()))
            .andExpect { jsonPath("$.data.price") { value(50.0) } }.data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/reductions", body = mapOf("productId" to b, "reducedPrice" to "40.00", "start" to today.plusDays(3).toString(), "end" to today.plusDays(5).toString()))
            .andExpect { status { isConflict() }; jsonPath("$.error.code") { value("OVERLAP") } }
        call(HttpMethod.PATCH, "/api/shop/reductions/$r", body = mapOf("reducedPrice" to "39.90")).andExpect { jsonPath("$.data.reducedPrice") { value(39.9) } }
        call(HttpMethod.GET, "/api/shop/reductions").andExpect { jsonPath("$.data.length()") { value(1) } }
        call(HttpMethod.GET, "/api/shop/promo/candidates?q=calc").andExpect { jsonPath("$.data.total") { value(1) } }
    }

    @Test
    fun `product extras - trash classes, photography, minimum price, duplication, menu`() {
        val p = listing()
        // Trash classifications.
        val cls = call(HttpMethod.POST, "/api/shop/trash-classes", body = mapOf("name" to "Seasonal", "days" to 60)).andExpect { jsonPath("$.data.length()") { value(2) } }
            .data().first { it["name"].asText() == "Seasonal" }["id"].asLong()
        call(HttpMethod.POST, "/api/shop/trash-classes", body = mapOf("name" to "seasonal", "days" to 10)).andExpect { status { isConflict() } }
        call(HttpMethod.PUT, "/api/shop/listings/$p/trash-class", body = mapOf("classId" to cls)).andExpect { jsonPath("$.data.trashClassId") { value(cls) } }
        call(HttpMethod.GET, "/api/shop/trash-classes").andExpect { jsonPath("$.data[0].productCount") { value(1) }; jsonPath("$.data[1].isOther") { value(true) } }
        call(HttpMethod.DELETE, "/api/shop/trash-classes/0").andExpect { status { isConflict() } }
        call(HttpMethod.DELETE, "/api/shop/trash-classes/$cls").andExpect { jsonPath("$.data[0].productCount") { value(1) }; jsonPath("$.data[0].isOther") { value(true) } }

        // Photography.
        val photo = call(HttpMethod.POST, "/api/shop/photo-requests", body = mapOf(
            "kind" to "DEVICE", "productCount" to 3, "address" to "Beijing Chaoyang", "contact" to "19987654321",
        )).andExpect {
            jsonPath("$.data.status") { value("SUBMITTED") }
            jsonPath("$.data.contact") { value("19987654321") }
            jsonPath("$.data.productCount") { value(3) }
            jsonPath("$.data.quantity") { value(3) }
        }.data()["id"].asLong()
        admin(HttpMethod.POST, "/api/admin/photo-requests/$photo/move", mapOf("status" to "ACCEPTED", "expectedDate" to today.plusDays(3).toString())).andExpect { jsonPath("$.data.status") { value("ACCEPTED") } }
        call(HttpMethod.DELETE, "/api/shop/photo-requests/$photo").andExpect { status { isConflict() } }
        call(HttpMethod.GET, "/api/shop/photo-requests").andExpect { jsonPath("$.data.counts.ACCEPTED") { value(1) } }

        // Minimum price: request → approve → product min price and its history.
        call(HttpMethod.POST, "/api/shop/lowest-price/requests", body = mapOf("prices" to listOf(mapOf("productId" to p, "price" to "80.00")), "reason" to "Supplier cost"))
            .andExpect { jsonPath("$.data") { value(1) } }
        call(HttpMethod.GET, "/api/shop/lowest-price?requestsOnly=true").andExpect { jsonPath("$.data.requestCount") { value(1) }; jsonPath("$.data.page.items[0].request.reason") { value("Supplier cost") } }
        val req = admin(HttpMethod.GET, "/api/admin/min-price-requests?status=SUBMITTED").data()["items"][0]["id"].asLong()
        admin(HttpMethod.POST, "/api/admin/min-price-requests/$req/decide", mapOf("approve" to true)).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/lowest-price/$p").andExpect { jsonPath("$.data.minPrice") { value(80.0) }; jsonPath("$.data.request") { doesNotExist() } }
        call(HttpMethod.GET, "/api/shop/listings/$p/price-history?kind=MIN_PRICE").andExpect { jsonPath("$.data.entries.total") { value(1) }; jsonPath("$.data.current") { value(80.0) } }

        // Duplication: another shop's product on sale.
        val theirs = listing("Digital thermometer", "45.00", user = other)
        call(HttpMethod.GET, "/api/shop/catalogue?q=thermo").andExpect { jsonPath("$.data.total") { value(1) } }
        call(HttpMethod.GET, "/api/shop/catalogue?q=vitamin").andExpect { jsonPath("$.data.total") { value(0) } }
        call(HttpMethod.POST, "/api/shop/duplicates", body = mapOf("items" to listOf(mapOf("productId" to theirs))))
            .andExpect { jsonPath("$.data.created[0].reviewStatus") { value("REVIEWING") }; jsonPath("$.data.created[0].stock") { value(1) } }
        call(HttpMethod.POST, "/api/shop/duplicates", body = mapOf("items" to listOf(mapOf("productId" to p)))).andExpect { status { isBadRequest() } }
        call(HttpMethod.GET, "/api/shop/product-menu").andExpect {
            jsonPath("$.data.duplicates") { value(1) }; jsonPath("$.data.approved") { value(1) }; jsonPath("$.data.photography") { value(1) }; jsonPath("$.data.lowestPrice") { value(1) }
        }

        // Options: a price above the original's is refused; inventory not set becomes 1.
        products.findWithVariants(listOf(theirs)).first().let {
            it.variants.add(com.healthplus.shop.domain.ProductVariant("Blue", price = java.math.BigDecimal("45.00"), stock = 3, inventoryId = "INVBLUE1"))
            products.save(it)
        }
        val option = products.findWithVariants(listOf(theirs)).first().variants.first().id!!
        fun dup(price: Double, stock: Int) = call(HttpMethod.POST, "/api/shop/duplicates",
            body = mapOf("items" to listOf(mapOf("productId" to theirs, "variants" to listOf(mapOf("variantId" to option, "price" to price, "stock" to stock))))))
        dup(50.0, 2).andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("PRICE_ABOVE_ORIGINAL") } }
        val copyId = dup(40.0, 0).andExpect {
            jsonPath("$.data.created[0].variants[0].price") { value(40.0) }; jsonPath("$.data.created[0].variants[0].stock") { value(1) }
            jsonPath("$.data.created[0].variants[0].inventoryId") { exists() }
        }.data()["created"][0]["id"].asLong()
        val copied = products.findWithVariants(listOf(copyId)).first()
        val sourceInv = products.findWithVariants(listOf(theirs)).first().variants.first().inventoryId
        assertTrue(copied.variants[0].inventoryId.startsWith("INV"))
        assertTrue(copied.variants[0].inventoryId != sourceInv)
        assertTrue(copied.variants[0].inventoryId != copied.inventoryId)
    }

    @Test
    fun `settings - delivery method, regions, management information and FAQ`() {
        call(HttpMethod.GET, "/api/shop/delivery-settings").andExpect { jsonPath("$.data.currency") { value("RMB") } }
        val option = mapOf("fee" to "8.00", "companyFee" to "6.00", "days" to "NEXT_DAY", "by" to "18:00")
        val settings = mapOf("currency" to "RMB", "regions" to listOf("Beijing", "Shanghai"), "normal" to option, "outFee" to "2.00", "usePaid" to true,
            "paid" to option + ("days" to "SAME_DAY"), "freeShipping" to "CONDITIONAL", "freeFrom" to "99.00")
        call(HttpMethod.PUT, "/api/shop/delivery-settings", body = settings + ("regions" to listOf("Atlantis"))).andExpect { status { isBadRequest() } }
        call(HttpMethod.PUT, "/api/shop/delivery-settings", body = settings + ("normal" to option + ("by" to "25:00"))).andExpect { status { isBadRequest() } }
        call(HttpMethod.PUT, "/api/shop/delivery-settings", body = settings).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/delivery-settings").andExpect { jsonPath("$.data.regions.length()") { value(2) }; jsonPath("$.data.freeFrom") { value(99.0) } }

        val region = call(HttpMethod.POST, "/api/shop/region-services", body = mapOf("name" to "Major cities", "places" to listOf("Beijing"), "normal" to option))
            .andExpect { jsonPath("$.data.paid") { doesNotExist() } }.data()["id"].asLong()
        call(HttpMethod.PUT, "/api/shop/region-services/$region", body = mapOf("name" to "North", "places" to listOf("Beijing", "Tianjin"), "normal" to option, "paid" to option))
            .andExpect { jsonPath("$.data.places.length()") { value(2) }; jsonPath("$.data.paid.fee") { value(8.0) } }
        call(HttpMethod.DELETE, "/api/shop/region-services/$region").andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/region-services").andExpect { jsonPath("$.data.length()") { value(0) } }

        call(HttpMethod.GET, "/api/shop/management-info").andExpect { jsonPath("$.data.currency") { value("RMB_ONLY") } }
        val info = mapOf("productKinds" to listOf("MEDICINE"), "customTypes" to listOf("Herbal"), "selectedCustom" to listOf("Herbal"), "currency" to "USD_ONLY",
            "contactNumbers" to listOf("19912345678"), "orderStatuses" to listOf("SUBMITTED"), "payMethods" to listOf("WECHAT"), "maxInventoryValue" to 500000, "priceDiscussion" to true)
        call(HttpMethod.PUT, "/api/shop/management-info", body = info + ("contactNumbers" to listOf("123"))).andExpect { status { isBadRequest() } }
        // Any 11 digits starting with 1 used to pass here; only 199 / 197 mobile numbers do now.
        call(HttpMethod.PUT, "/api/shop/management-info", body = info + ("contactNumbers" to listOf("13800000000"))).andExpect { status { isBadRequest() } }
        call(HttpMethod.PUT, "/api/shop/management-info", body = info).andExpect { jsonPath("$.data.currency") { value("RMB_ONLY") } }
        call(HttpMethod.GET, "/api/shop/management-info").andExpect { jsonPath("$.data.customTypes[0]") { value("Herbal") }; jsonPath("$.data.priceDiscussion") { value(true) } }

        call(HttpMethod.GET, "/api/shop/faq").andExpect { jsonPath("$.data.length()") { value(34) } }
        val q = admin(HttpMethod.POST, "/api/admin/faq", mapOf("type" to "ACCOUNT", "question" to "How?", "answer" to "Like this.", "link" to "SETTINGS")).data()["id"].asLong()
        call(HttpMethod.GET, "/api/shop/faq").andExpect { jsonPath("$.data.length()") { value(35) } }
        call(HttpMethod.DELETE, "/api/admin/faq/$q", 1, "OPERATOR").andExpect { status { isForbidden() } }
        admin(HttpMethod.DELETE, "/api/admin/faq/$q").andExpect { status { isOk() } }
    }

    @Test
    fun `completed and cancelled orders change the score and the statistics`() {
        val p = listing(price = "59.00")
        val shop = shopId()
        fun order(no: String, currency: com.healthplus.shop.domain.Currency = com.healthplus.shop.domain.Currency.RMB): Long {
            val prod = products.findById(p).get()
            val o = Order(
                shopId = shop, orderNo = no, status = OrderStatus.PAID, clientName = "Zhang San", contactName = "Zhang San", contactPhone = "19700000001",
                address = "1 Nanjing Road", paymentMethod = PaymentMethod.ALIPAY, paid = true, deliveryMethod = DeliveryMethod.EXPRESS,
                salesPrice = BigDecimal("118.00"), itemCount = 2, deliveryRequestAt = Instant.now().plus(Duration.ofDays(1)), currency = currency, region = "Shanghai",
            )
            o.items += OrderItem(p, prod.productNo, prod.name, ProductKind.VITAMIN, prod.inventoryId, 2, BigDecimal("59.00"))
            o.events += OrderEvent(OrderEventType.CREATED)
            return orders.save(o).id!!
        }
        val a = order("O200001")
        val b = order("O200002")
        order("O200003", com.healthplus.shop.domain.Currency.USD)
        call(HttpMethod.POST, "/api/shop/orders/$a/accept")
        call(HttpMethod.POST, "/api/shop/orders/$a/await-service")
        call(HttpMethod.POST, "/api/shop/orders/$a/arrive").andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/shop/orders/$b/accept")
        call(HttpMethod.POST, "/api/shop/orders/$b/cancel").andExpect { status { isOk() } }

        call(HttpMethod.GET, "/api/shop/score?from=${today.minusDays(1)}&to=$today").andExpect {
            jsonPath("$.data.total") { value(2) }
            jsonPath("$.data.items[0].reason") { value("CANCEL") }
            jsonPath("$.data.items[0].total") { value(1007) }
            jsonPath("$.data.items[1].change") { value(12) }
        }
        call(HttpMethod.GET, "/api/shop/stats/sale-status?range=TODAY").andExpect {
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
        call(HttpMethod.GET, "/api/shop/stats/products?range=TODAY").andExpect { jsonPath("$.data[0].salesCount") { value(4) }; jsonPath("$.data[0].orders") { value(2) } }
        call(HttpMethod.GET, "/api/shop/stats/products/$p/orders?range=TODAY").andExpect { jsonPath("$.data.length()") { value(3) } }
        val history = call(HttpMethod.GET, "/api/shop/stats/products/$p/history?range=LAST_7_DAYS").data()
        assertEquals(7, history.size())
        assertTrue(history[0]["salesCount"].asInt() == 4)
        call(HttpMethod.GET, "/api/shop/stats/credit").andExpect { jsonPath("$.data.level") { value(1) } }
        call(HttpMethod.GET, "/api/shop/stats/visitors?range=TODAY").andExpect { jsonPath("$.data.previous.values.length()") { value(24) } }
        call(HttpMethod.GET, "/api/shop/stats/employees?range=LAST_30_DAYS").andExpect { jsonPath("$.data.inspections.length()") { value(0) } }
        call(HttpMethod.GET, "/api/shop/stats/search-words").andExpect { jsonPath("$.data.length()") { value(0) } }
        call(HttpMethod.GET, "/api/shop/stats/deliveries?range=TODAY").andExpect { jsonPath("$.data.records.length()") { value(0) } }
    }
}
