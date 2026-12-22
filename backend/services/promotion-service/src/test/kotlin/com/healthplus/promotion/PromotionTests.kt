package com.healthplus.promotion

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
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
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(FakesConfig::class)
class PromotionTests {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var products: FakeProducts
    @Autowired lateinit var finance: FakeFinance
    @Autowired lateinit var shops: FakeShop

    private val shop = 70L
    private val otherShop = 71L
    private val owner = 2001L
    private val today: LocalDate = LocalDate.now(ZoneId.of("Asia/Shanghai"))

    @BeforeEach
    fun clean() {
        listOf("outbox_events", "lowest_requests", "ads", "classification_products", "shop_classifications", "bundle_items", "bundles", "preferentials", "price_reductions")
            .forEach { jdbc.execute("DELETE FROM $it") }
        products.items.clear(); finance.bills.clear(); finance.sources.clear(); finance.balances.clear(); shops.audits.clear()
    }

    /** A call as the gateway forwards it: the acting shop resolved (null permissions = the owner). */
    private fun call(
        method: HttpMethod, path: String, body: Any? = null, user: Long = owner, roles: String = "USER", acting: Long? = shop, perms: String? = null,
    ): ResultActionsDsl = mvc.request(method, path) {
        header("X-User-Id", user); header("X-User-Roles", roles)
        acting?.let { header("X-Acting-Shop-Id", it); header("X-Acting-Shop-Status", "ACTIVE") }
        perms?.let { header("X-Acting-Permissions", it) }
        body?.let { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(it) }
    }

    private fun admin(method: HttpMethod, path: String, body: Any? = null) = call(method, path, body, 1, "ADMIN", acting = null)

    private fun ResultActionsDsl.data(): JsonNode = json.readTree(andReturn().response.contentAsString).let { it["data"] ?: it }

    private fun audits(): List<String> = jdbc.queryForList("SELECT body FROM outbox_events ORDER BY id", String::class.java).map { json.readTree(it)["action"].asText() }

    @Test
    fun `the Lowest service issues one bill per request in finance-service`() {
        products.add(1, shop, "P000001", "Vitamin C", "100.00")
        // ¥1.80 × 10 days, once.
        val bill = call(HttpMethod.POST, "/api/shop/lowest-service", mapOf("position" to "CHOICE_1", "days" to 10, "start" to today.toString(), "numbers" to listOf("p000001")))
            .andExpect { status { isCreated() }; jsonPath("$.data.amount") { value(18.0) }; jsonPath("$.data.end") { value(today.plusDays(9).toString()) } }
            .data()["billNumber"].asText()
        call(HttpMethod.POST, "/api/shop/lowest-service", mapOf("position" to "CHOICE_1", "days" to 10, "start" to today.toString(), "numbers" to listOf("P0")))
            .andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("UNKNOWN_PRODUCTS") } }
        call(HttpMethod.POST, "/api/shop/lowest-service", mapOf("position" to "CHOICE_1", "days" to 5, "start" to today.toString(), "numbers" to listOf("P000001")))
            .andExpect { status { isBadRequest() } }
        assertEquals(listOf(bill), finance.bills.map { it.number })
        assertEquals("LOWEST_SERVICE", finance.bills.single().kind.name)
        assertEquals(0, BigDecimal("18.00").compareTo(finance.bills.single().amount))
        call(HttpMethod.GET, "/api/shop/lowest-service").andExpect { jsonPath("$.data.total") { value(1) } }
    }

    @Test
    fun `ads - paid requests wait for the payment, censorship requests for review`() {
        // Notice news is made from a Publication censorship notice once the admin approved it.
        val pending = call(HttpMethod.POST, "/api/shop/ads/censor-news", mapOf("title" to "Holiday hours", "content" to "Open 9 to 21", "description" to "For the holidays"))
            .data()["id"].asLong()
        call(HttpMethod.GET, "/api/shop/ads/notices?kind=NEWS").andExpect { jsonPath("$.data.length()") { value(0) } }
        call(HttpMethod.POST, "/api/shop/ads/requests", mapOf("kind" to "NEWS", "noticeId" to pending, "from" to today.toString(), "to" to today.toString(), "classification" to "CHOICE_1_30"))
            .andExpect { status { isNotFound() } }
        admin(HttpMethod.PUT, "/api/admin/ads/$pending/status", mapOf("status" to "APPROVED")).andExpect { status { isOk() } }
        val notice = call(HttpMethod.GET, "/api/shop/ads/notices?kind=NEWS").andExpect {
            jsonPath("$.data.length()") { value(1) }; jsonPath("$.data[0].title") { value("Holiday hours") }; jsonPath("$.data[0].description") { value("For the holidays") }
        }.data()[0]["id"].asLong()
        call(HttpMethod.GET, "/api/shop/ads/notices?kind=NEWS", acting = otherShop).andExpect { jsonPath("$.data.length()") { value(0) } }
        call(HttpMethod.POST, "/api/shop/ads/requests", mapOf("kind" to "NEWS", "noticeId" to notice, "from" to today.minusDays(1).toString(), "to" to today.toString(), "classification" to "CHOICE_1_30"))
            .andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("PAST_START") } }
        call(HttpMethod.POST, "/api/shop/ads/requests", mapOf("kind" to "NEWS", "noticeId" to 6, "from" to today.toString(), "to" to today.toString(), "classification" to "CHOICE_1_30"))
            .andExpect { status { isNotFound() } }
        val ad = call(HttpMethod.POST, "/api/shop/ads/requests", mapOf("kind" to "NEWS", "noticeId" to notice, "from" to today.toString(), "to" to today.plusDays(6).toString(), "classification" to "CHOICE_1_30"))
            .andExpect { jsonPath("$.data.status") { value("PAY_CONFIRM") }; jsonPath("$.data.paid") { value(30.0) } }.data()["id"].asLong()
        val bill = finance.bills.single()
        assertEquals("NOTICE_NEWS", bill.kind.name)
        // Paid by transfer and confirmed in finance-service, which then says so → the ad shows from today.
        val settled = mapOf("type" to "BILL_SETTLED", "eventId" to "settle-1", "shopId" to shop, "sourceType" to "AD", "sourceId" to ad, "billNo" to bill.number)
        repeat(2) { call(HttpMethod.POST, "/internal/finance-events", settled, acting = null).andExpect { status { isOk() } } } // delivered at least once
        call(HttpMethod.GET, "/api/shop/ads/$ad").andExpect { jsonPath("$.data.status") { value("DISPLAYING") } }
        call(HttpMethod.POST, "/api/shop/ads/$ad/actions/pay-wallet").andExpect { status { isConflict() }; jsonPath("$.error.code") { value("NOTHING_TO_PAY") } }

        // Paid from the wallet: settled at once (refused while the wallet is short).
        val ad2 = call(HttpMethod.POST, "/api/shop/ads/requests", mapOf("kind" to "NEWS", "noticeId" to notice, "from" to today.plusDays(1).toString(), "to" to today.plusDays(2).toString(), "classification" to "CHOICE_1_30"))
            .data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/ads/$ad2/actions/pay-wallet").andExpect { status { isConflict() }; jsonPath("$.error.code") { value("INSUFFICIENT_BALANCE") } }
        finance.balances[shop] = BigDecimal("40")
        call(HttpMethod.POST, "/api/shop/ads/$ad2/actions/pay-wallet").andExpect { jsonPath("$.data.status") { value("WAITING_DISPLAY") } }
        assertEquals(0, BigDecimal("10").compareTo(finance.balances[shop]))
        call(HttpMethod.GET, "/api/shop/ads?kind=NEWS&status=DISPLAYING").andExpect { jsonPath("$.data.page.total") { value(1) }; jsonPath("$.data.counts.DISPLAYING") { value(1) } }
        call(HttpMethod.DELETE, "/api/shop/ads/$ad").andExpect { status { isConflict() } }

        // Image ads are made from a Publication censorship image ad once the admin approved it (an approved picture of the shop).
        val censorImage = { key: String -> call(HttpMethod.POST, "/api/shop/ads/censor-images",
            mapOf("positionName" to "Top", "additional" to "20% off", "contact" to "Front desk", "description" to "Winter sale", "imageKey" to key)) }
        censorImage("draft.png").andExpect { status { isConflict() }; jsonPath("$.error.code") { value("IMAGE_NOT_APPROVED") } }
        val img = censorImage("ok.png").andExpect { jsonPath("$.data.status") { value("SUBMITTED") } }.data()["id"].asLong()
        call(HttpMethod.GET, "/api/shop/ads/notices?kind=IMAGE").andExpect { jsonPath("$.data.length()") { value(0) } }
        call(HttpMethod.POST, "/api/shop/ads/requests", mapOf("kind" to "IMAGE", "noticeId" to img, "from" to today.toString(), "to" to today.toString(), "classification" to "CHOICE_2_15"))
            .andExpect { status { isNotFound() } }
        admin(HttpMethod.PUT, "/api/admin/ads/$img/status", mapOf("status" to "APPROVED")).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/ads/notices?kind=IMAGE").andExpect {
            jsonPath("$.data.length()") { value(1) }; jsonPath("$.data[0].position") { value("Top") }; jsonPath("$.data[0].imageKey") { value("ok.png") }
            jsonPath("$.data[0].contactInfo") { value("Front desk") }; jsonPath("$.data[0].imageUrl") { value("/api/shop/media/ok.png") }
        }
        call(HttpMethod.GET, "/api/shop/ads/notices?kind=IMAGE", acting = otherShop).andExpect { jsonPath("$.data.length()") { value(0) } }
        // Its picture and position win over anything the request sends.
        call(HttpMethod.POST, "/api/shop/ads/requests", mapOf("kind" to "IMAGE", "noticeId" to img, "from" to today.toString(), "to" to today.toString(),
            "classification" to "CHOICE_2_15", "position" to "Home banner", "imageKey" to "draft.png"))
            .andExpect { jsonPath("$.data.imageUrl") { value("/api/shop/media/ok.png") }; jsonPath("$.data.title") { value("Top: Winter sale") } }
        // media-service learns which pictures ads show (the censorship image ad and the image ad).
        call(HttpMethod.POST, "/internal/media/usage", mapOf("shopId" to shop), acting = null).andExpect { jsonPath("$.data['ok.png']") { value(2) } }
        call(HttpMethod.POST, "/internal/media/usage", mapOf("keys" to listOf("ok.png", "x.png")), acting = null).andExpect { jsonPath("$.data['ok.png']") { value(2) }; jsonPath("$.data['x.png']") { doesNotExist() } }
        call(HttpMethod.POST, "/internal/media/usage", mapOf("shopId" to otherShop, "keys" to listOf("ok.png")), acting = null).andExpect { jsonPath("$.data['ok.png']") { doesNotExist() } }
        call(HttpMethod.POST, "/internal/media/usage", emptyMap<String, Any>(), acting = null).andExpect { status { isBadRequest() } }

        val c = call(HttpMethod.POST, "/api/shop/ads/censor-news", mapOf("title" to "New store", "content" to "We moved")).andExpect { jsonPath("$.data.status") { value("SUBMITTED") } }.data()["id"].asLong()
        admin(HttpMethod.PUT, "/api/admin/ads/$c/status", mapOf("status" to "REJECTED")).andExpect { status { isBadRequest() } }
        admin(HttpMethod.PUT, "/api/admin/ads/$c/status", mapOf("status" to "REJECTED", "reason" to "Medical claim")).andExpect { jsonPath("$.data.rejectReason") { value("Medical claim") } }
        call(HttpMethod.GET, "/api/admin/ads", acting = null).andExpect { status { isForbidden() } }
        call(HttpMethod.DELETE, "/api/shop/ads/$c").andExpect { status { isOk() } }
        // Another shop cannot see it; a staff member with only the wallet permission may pay but not remove.
        call(HttpMethod.GET, "/api/shop/ads/$ad", acting = otherShop).andExpect { status { isNotFound() } }
        call(HttpMethod.DELETE, "/api/shop/ads/999999", user = 3001, perms = "AD_WALLET").andExpect { status { isForbidden() } }
        call(HttpMethod.POST, "/api/shop/ads/999999/actions/pay-wallet", user = 3001, perms = "AD_WALLET").andExpect { status { isNotFound() } }

        // The audit entries reach shops-service (History, notifications) through the outbox: the censorship notice
        // (requested, approved), the two news ads, the censorship image ad (requested, approved), the image ad, then
        // the rejected and removed censorship notice.
        assertEquals(listOf("AD_REQUEST", "AD_APPROVED", "AD_REQUEST", "AD_REQUEST", "AD_REQUEST", "AD_APPROVED", "AD_REQUEST", "AD_REQUEST", "AD_REJECTED", "AD_REMOVE"), audits())
    }

    @Test
    fun `classification services - catalogue, products wait for review`() {
        products.add(1, shop, "P000001", "Vitamin C 1000mg", "100.00")
        products.add(2, shop, "P000002", "Banned", "10.00", status = "BANNED")
        val themes = call(HttpMethod.GET, "/api/shop/classification/themes").andExpect { jsonPath("$.data.length()") { value(8) } }.data()
        val holiday = themes.first { it["name"].asText() == "For holiday" }
        assertEquals(6, holiday["classifications"].asInt())
        val services = call(HttpMethod.GET, "/api/shop/classification/themes/${holiday["id"].asLong()}/services").data()
        val vitC = services.first { it["name"].asText() == "Vitamin C" }["id"].asLong()
        call(HttpMethod.POST, "/api/shop/classification/services/$vitC/products", mapOf("productIds" to listOf(2))).andExpect { status { isBadRequest() } }
        call(HttpMethod.POST, "/api/shop/classification/services/$vitC/products", mapOf("productIds" to listOf(1))).andExpect { jsonPath("$.data") { value(1) } }
        call(HttpMethod.POST, "/api/shop/classification/services/$vitC/products", mapOf("productIds" to listOf(1))).andExpect { jsonPath("$.data") { value(0) } }
        call(HttpMethod.GET, "/api/shop/classification/services/$vitC").andExpect { jsonPath("$.data.products") { value(1) }; jsonPath("$.data.inService") { value(false) } }
        val entry = admin(HttpMethod.GET, "/api/admin/classification-products?status=SUBMITTED").andExpect { jsonPath("$.data.items[0].productNo") { value("P000001") } }.data()["items"][0]["id"].asLong()
        admin(HttpMethod.PUT, "/api/admin/classification-products/$entry/decision", mapOf("decision" to "APPROVED")).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/classification/services/$vitC/products?status=APPROVED")
            .andExpect { jsonPath("$.data.length()") { value(1) }; jsonPath("$.data[0].listing.name") { value("Vitamin C 1000mg") } }
        call(HttpMethod.POST, "/api/shop/classification/services/$vitC/products/actions/remove", mapOf("productIds" to listOf(1))).andExpect { jsonPath("$.data") { value(1) } }
    }

    @Test
    fun `promotions - bundles, preferential and price reductions`() {
        products.add(1, shop, "P000001", "Fish oil", "100.00")
        products.add(2, shop, "P000002", "Calcium", "50.00")
        products.add(3, otherShop, "P000003", "Other shop", "50.00")
        val a = 1L
        val b = 2L
        call(HttpMethod.POST, "/api/shop/bundles", mapOf("name" to "Family pack", "items" to listOf(mapOf("productId" to a, "reduction" to 95)))).andExpect { status { isBadRequest() } }
        call(HttpMethod.POST, "/api/shop/bundles", mapOf("name" to "Other", "items" to listOf(mapOf("productId" to 3)))).andExpect { jsonPath("$.error.code") { value("UNKNOWN_PRODUCTS") } }
        val bundle = call(HttpMethod.POST, "/api/shop/bundles", mapOf("name" to "Family pack", "items" to listOf(mapOf("productId" to a, "count" to 2, "reduction" to 10), mapOf("productId" to b))))
            .andExpect { jsonPath("$.data.number") { value("BD-20481") }; jsonPath("$.data.items.length()") { value(2) }; jsonPath("$.data.items[0].product.name") { value("Fish oil") } }
            .data()["id"].asLong()
        call(HttpMethod.PUT, "/api/shop/bundles/$bundle/in-use", mapOf("inUse" to false)).andExpect { jsonPath("$.data.inUse") { value(false) } }
        call(HttpMethod.PUT, "/api/shop/bundles/$bundle", mapOf("name" to "Pack", "items" to listOf(mapOf("productId" to b)))).andExpect { jsonPath("$.data.items.length()") { value(1) } }
        call(HttpMethod.GET, "/api/shop/bundles?q=pack").andExpect { jsonPath("$.data.length()") { value(1) } }
        call(HttpMethod.DELETE, "/api/shop/bundles/$bundle").andExpect { status { isOk() } }

        // Preferential: at most 15 days, reviewed, one at a time per product.
        call(HttpMethod.POST, "/api/shop/preferentials", mapOf("ids" to listOf(a), "type" to "RATE", "value" to 10, "start" to today.toString(), "end" to today.plusDays(15).toString()))
            .andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("TOO_LONG") } }
        call(HttpMethod.POST, "/api/shop/preferentials", mapOf("ids" to listOf(a), "type" to "RATE", "value" to 91, "start" to today.toString(), "end" to today.toString()))
            .andExpect { status { isBadRequest() } }
        val entry = call(HttpMethod.POST, "/api/shop/preferentials", mapOf("ids" to listOf(a), "type" to "RATE", "value" to 10, "start" to today.toString(), "end" to today.plusDays(14).toString()))
            .andExpect { jsonPath("$.data[0].status") { value("WAITING_REQUEST") } }.data()[0]["id"].asLong()
        call(HttpMethod.POST, "/api/shop/preferentials", mapOf("ids" to listOf(a), "type" to "POINTS", "value" to 100, "start" to today.toString(), "end" to today.toString()))
            .andExpect { status { isConflict() } }
        admin(HttpMethod.GET, "/api/admin/preferentials?review=PENDING").andExpect { jsonPath("$.data.total") { value(1) } }
        admin(HttpMethod.PUT, "/api/admin/preferentials/$entry/decision", mapOf("decision" to "APPROVED")).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/preferentials").andExpect { jsonPath("$.data.counts.ACTIVE") { value(1) }; jsonPath("$.data.items[0].status") { value("ACTIVE") } }
        call(HttpMethod.PUT, "/api/shop/preferentials", mapOf("ids" to listOf(entry), "type" to "POINTS", "value" to 200, "start" to today.plusDays(1).toString(), "end" to today.plusDays(2).toString()))
            .andExpect { jsonPath("$.data[0].status") { value("WAITING_REQUEST") }; jsonPath("$.data[0].value") { value(200) } }

        // Price reductions: below the price, no overlap.
        call(HttpMethod.POST, "/api/shop/reductions", mapOf("productId" to b, "reducedPrice" to "50.00", "start" to today.toString(), "end" to today.toString()))
            .andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("PRICE") } }
        val r = call(HttpMethod.POST, "/api/shop/reductions", mapOf("productId" to b, "reducedPrice" to "45.00", "start" to today.toString(), "end" to today.plusDays(3).toString()))
            .andExpect { jsonPath("$.data.price") { value(50.0) } }.data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/reductions", mapOf("productId" to b, "reducedPrice" to "40.00", "start" to today.plusDays(3).toString(), "end" to today.plusDays(5).toString()))
            .andExpect { status { isConflict() }; jsonPath("$.error.code") { value("OVERLAP") } }
        call(HttpMethod.PUT, "/api/shop/reductions/$r/reduced-price", mapOf("reducedPrice" to "39.90")).andExpect { jsonPath("$.data.reducedPrice") { value(39.9) } }
        call(HttpMethod.GET, "/api/shop/reductions").andExpect { jsonPath("$.data.length()") { value(1) } }
        call(HttpMethod.GET, "/api/shop/promo/candidates?q=calc").andExpect { jsonPath("$.data.total") { value(1) } }

        // A product deleted in products-service drops out of the lists instead of failing them.
        products.items.remove(b)
        call(HttpMethod.GET, "/api/shop/reductions").andExpect { jsonPath("$.data.length()") { value(0) } }
        // Suspended shops read but do not change.
        mvc.request(HttpMethod.POST, "/api/shop/bundles") {
            header("X-User-Id", owner); header("X-User-Roles", "USER"); header("X-Acting-Shop-Id", shop); header("X-Acting-Shop-Status", "SUSPENDED")
            contentType = MediaType.APPLICATION_JSON; content = "{\"name\":\"x\",\"items\":[{\"productId\":1}]}"
        }.andExpect { status { isForbidden() }; jsonPath("$.error.code") { value("SHOP_SUSPENDED") } }
        assertTrue("PREFERENTIAL_APPROVE" in audits())
    }
}
