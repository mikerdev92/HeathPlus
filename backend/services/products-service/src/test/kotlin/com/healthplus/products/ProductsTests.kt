package com.healthplus.products

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.common.error.ApiException
import com.healthplus.products.clients.MediaInfo
import com.healthplus.products.clients.PendingChange
import com.healthplus.products.clients.ShopClient
import com.healthplus.products.clients.ShopInfo
import com.healthplus.products.domain.OutboxRepository
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.mock.mockito.MockBean
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.request
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * products-service: drafts through review to a listing, stock moves other services ask for, pictures, and the
 * snapshots that keep shop-service's read copy current. shop-service is mocked; the gateway's X-Acting-* headers are
 * sent by hand.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProductsTests {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var outbox: OutboxRepository

    @MockBean lateinit var shops: ShopClient

    private val shop = 70L
    private val owner = 4101L
    private val admin = 9001L
    private var shopStatus = "ACTIVE"

    @BeforeEach
    fun clean() {
        listOf("outbox_events", "product_moves", "min_price_requests", "photo_requests", "trash_settings", "trash_classes", "product_images", "inventory_changes", "price_changes", "product_variants", "products")
            .forEach { jdbc.execute("DELETE FROM $it") }
        shopStatus = "ACTIVE"
        `when`(shops.shop(anyLong())).thenAnswer {
            val id = it.getArgument<Long>(0)
            if (id == shop) ShopInfo(shop, owner, "Kang Pharmacy", "Gao Min", shopStatus, "19912345678") else throw ApiException.notFound("Shop")
        }
        `when`(shops.media(anyLong(), anyString())).thenAnswer {
            when (val key = it.getArgument<String>(1)) {
                "ok.jpg", "ok2.jpg" -> MediaInfo(key, "Box", "IMAGE", "APPROVED")
                "draft.jpg" -> MediaInfo(key, "Box", "IMAGE", "DRAFT")
                else -> throw feign.FeignException.NotFound("missing", feign.Request.create(feign.Request.HttpMethod.GET, "/", emptyMap(), null, null, null), null, null)
            }
        }
    }

    /** A call as the gateway forwards it: identity headers and the acting shop it resolved. */
    private fun call(method: HttpMethod, path: String, user: Long = owner, roles: String = "USER", acting: Long? = shop, body: Any? = null): ResultActionsDsl =
        mvc.request(method, path) {
            header("X-User-Id", user)
            header("X-User-Roles", roles)
            acting?.let {
                header("X-Acting-Shop-Id", it)
                header("X-Acting-Shop-Status", shopStatus)
            }
            body?.let { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(it) }
        }

    private fun internal(method: HttpMethod, path: String, body: Any? = null): ResultActionsDsl =
        mvc.request(method, path) { body?.let { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(it) } }

    private fun ResultActionsDsl.data(): JsonNode = json.readTree(andReturn().response.contentAsString).let { it["data"] ?: it }

    /** Draft → review → approved by the admin: a Selling listing with [stock] in stock. */
    private fun listing(name: String = "Vitamin C", stock: Int = 10): Long {
        val id = call(HttpMethod.POST, "/api/shop/submissions", body = mapOf(
            "name" to name, "kind" to "VITAMIN", "currency" to "RMB", "price" to 12.5, "stock" to stock,
        )).andExpect { status { isCreated() } }.data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/submissions/$id/submit").andExpect { status { isOk() } }
        call(HttpMethod.POST, "/api/admin/products/$id/approve", user = admin, roles = "ADMIN", acting = null)
            .andExpect { status { isOk() } }.data().also { assertEquals("SELLING", it["listingStatus"].asText()) }
        return id
    }

    private fun syncedIds(): Set<Long> = outbox.findAll().filter { it.eventType == "PRODUCT_SYNC" }
        .flatMap { json.readTree(it.body)["ids"].map { n -> n.asLong() } }.toSet()

    @Test
    fun `a draft goes through review to a listing, and every change is queued for shop-service's read copy`() {
        val id = listing()
        val detail = call(HttpMethod.GET, "/api/shop/listings/$id").andExpect { status { isOk() } }.data()
        assertEquals(10, detail["product"]["stock"].asInt())
        val history = call(HttpMethod.GET, "/api/shop/listings/$id/inventory-history").andExpect { status { isOk() } }.data()
        assertEquals("PRODUCT_ADD", history["entries"]["items"][0]["reason"].asText())
        assertTrue(id in syncedIds())
        assertTrue(outbox.findAll().any { it.eventType == "AUDIT" && it.body.contains("PRODUCT_APPROVE") })

        val snap = internal(HttpMethod.GET, "/internal/products/snapshots?ids=$id,999999").andExpect { status { isOk() } }.data()
        assertEquals("SELLING", snap[0]["listingStatus"].asText())
        assertEquals(shop, snap[0]["shopId"].asLong())
        assertTrue(snap[1]["deleted"].asBoolean())
    }

    @Test
    fun `stock moves are applied once, never below zero, and can be undone`() {
        val id = listing(stock = 5)
        val move = mapOf("ref" to "order:O1:place", "shopId" to shop, "reason" to "REQUEST", "note" to "Order O1",
            "lines" to listOf(mapOf("productId" to id, "delta" to -3, "sales" to 3)))
        val first = internal(HttpMethod.POST, "/internal/stock/moves", move).andExpect { status { isOk() } }.data()
        assertTrue(first["applied"].asBoolean())
        assertEquals(2, first["products"][0]["stock"].asInt())
        assertEquals(3, first["products"][0]["sales"].asInt())
        val again = internal(HttpMethod.POST, "/internal/stock/moves", move).andExpect { status { isOk() } }.data()
        assertFalse(again["applied"].asBoolean())
        assertEquals(2, again["products"][0]["stock"].asInt())

        internal(HttpMethod.POST, "/internal/stock/moves", move + ("ref" to "order:O2:place"))
            .andExpect { status { isConflict() }; jsonPath("$.error.code") { value("NOT_ENOUGH_STOCK") } }

        val undone = internal(HttpMethod.POST, "/internal/stock/moves/undo?ref=order:O1:place").andExpect { status { isOk() } }.data()
        assertEquals(5, undone["products"][0]["stock"].asInt())
        assertEquals(0, undone["products"][0]["sales"].asInt())
        assertFalse(internal(HttpMethod.POST, "/internal/stock/moves/undo?ref=order:O1:place").data()["applied"].asBoolean())
    }

    @Test
    fun `only approved pictures of the shop go on a listing`() {
        val id = listing()
        call(HttpMethod.PUT, "/api/shop/listings/$id/picture", body = mapOf("key" to "draft.jpg"))
            .andExpect { status { isConflict() }; jsonPath("$.error.code") { value("IMAGE_NOT_APPROVED") } }
        call(HttpMethod.PUT, "/api/shop/listings/$id/picture", body = mapOf("key" to "ok.jpg")).andExpect { status { isOk() } }
        val p = call(HttpMethod.PUT, "/api/shop/listings/$id/picture", body = mapOf("key" to "ok2.jpg")).andExpect { status { isOk() } }.data()
        assertEquals("/api/shop/media/ok.jpg", p["imageUrl"].asText())
        val snap = internal(HttpMethod.GET, "/internal/products/snapshots?ids=$id").data()[0]
        assertEquals(listOf("ok.jpg", "ok2.jpg"), snap["imageKeys"].map { it.asText() })
        val removed = call(HttpMethod.DELETE, "/api/shop/listings/$id/pictures/ok.jpg").andExpect { status { isOk() } }.data()
        assertEquals("/api/shop/media/ok2.jpg", removed["imageUrl"].asText())
    }

    @Test
    fun `a suspended shop can read its products but not change them, and a call needs an acting shop`() {
        val id = listing()
        shopStatus = "SUSPENDED"
        call(HttpMethod.GET, "/api/shop/listings").andExpect { status { isOk() } }
        call(HttpMethod.PATCH, "/api/shop/listings/$id/price", body = mapOf("price" to 20))
            .andExpect { status { isForbidden() }; jsonPath("$.error.code") { value("SHOP_SUSPENDED") } }
        call(HttpMethod.GET, "/api/shop/listings", acting = null)
            .andExpect { status { isForbidden() }; jsonPath("$.error.code") { value("NO_SHOP") } }
    }

    @Test
    fun `approved shop changes run here, and consignment sets the consignor and price`() {
        val id = listing()
        internal(HttpMethod.POST, "/internal/changes/apply", mapOf(
            "shopId" to shop, "kind" to "LISTING_PRICE", "entityId" to id, "payload" to mapOf("price" to 15), "actorId" to owner, "actorRoles" to "USER",
        )).andExpect { status { isOk() } }
        assertEquals(15.0, call(HttpMethod.GET, "/api/shop/listings/$id").data()["product"]["price"].asDouble())

        val consigned = internal(HttpMethod.PUT, "/internal/products/$id/consignor", mapOf("shopId" to shop, "consignorId" to 77))
            .andExpect { status { isOk() } }.data()
        assertEquals(77, consigned["consignorId"].asLong())
        val priced = internal(HttpMethod.POST, "/internal/products/$id/price", mapOf("shopId" to shop, "price" to 18, "note" to "Consignor request"))
            .andExpect { status { isOk() } }.data()
        assertEquals(18.0, priced["price"].asDouble())

        internal(HttpMethod.POST, "/internal/changes/apply", mapOf("shopId" to shop, "kind" to "ORDER_ACCEPT", "entityId" to 1))
            .andExpect { status { isBadRequest() } }
    }

    @Suppress("unused")
    @Test
    fun `price, inventory, their history, trash and delete`() {
        val id = listing(stock = 20)
        call(HttpMethod.GET, "/api/shop/listings").andExpect {
            jsonPath("$.data.page.total") { value(1) }
            jsonPath("$.data.counts.SELLING") { value(1) }
        }
        call(HttpMethod.PATCH, "/api/shop/listings/$id/price", body = mapOf(
            "price" to "9.50", "priceNumber" to "PN-2", "priceApprovalNumber" to "PA-8", "priceApprovalDate" to "2026-04-15",
        )).andExpect { status { isOk() }; jsonPath("$.data.price") { value(9.5) }; jsonPath("$.data.approvalNumber") { value("PA-8") } }
        call(HttpMethod.PATCH, "/api/shop/listings/$id/inventory", body = mapOf("stock" to 0, "reason" to "Stock count")).andExpect { status { isOk() } }
        call(HttpMethod.PATCH, "/api/shop/listings/$id/inventory", body = mapOf("stock" to 3, "reason" to "")).andExpect { status { isBadRequest() } }
        call(HttpMethod.GET, "/api/shop/listings?outOfStock=true").andExpect { jsonPath("$.data.page.total") { value(1) } }
        call(HttpMethod.GET, "/api/shop/listings/$id/inventory-history").andExpect {
            jsonPath("$.data.entries.total") { value(2) }
            jsonPath("$.data.entries.items[0].reason") { value("INVENTORY_UPGRADE") }
            jsonPath("$.data.current") { value(0) }
        }
        call(HttpMethod.GET, "/api/shop/listings/$id/price-history").andExpect { jsonPath("$.data.entries.total") { value(1) }; jsonPath("$.data.lowered") { value(1) } }
        // A price under the minimum is refused.
        jdbc.update("UPDATE products SET min_price = 8 WHERE id = ?", id)
        call(HttpMethod.PATCH, "/api/shop/listings/$id/price", body = mapOf("price" to "7.00")).andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("BELOW_MIN_PRICE") } }
        // Delete only from Trash.
        call(HttpMethod.DELETE, "/api/shop/listings/$id").andExpect { status { isConflict() }; jsonPath("$.error.code") { value("NOT_IN_TRASH") } }
        call(HttpMethod.POST, "/api/shop/listings/$id/trash").andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/listings").andExpect { jsonPath("$.data.counts.ALL") { value(0) }; jsonPath("$.data.counts.TRASH") { value(1) } }
        call(HttpMethod.DELETE, "/api/shop/listings/$id").andExpect { status { isOk() } }
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM products", Int::class.java))
        // The read copy hears of the delete too.
        assertTrue(id in syncedIds())
    }

    @Test
    fun `the store lists products on sale in the shops it names, and gets any product's details`() {
        val sold = listing("Fish oil")
        val draft = call(HttpMethod.POST, "/api/shop/submissions", body = mapOf("name" to "Fish gel", "kind" to "VITAMIN", "currency" to "RMB", "price" to 5))
            .andExpect { status { isCreated() } }.data()["id"].asLong()
        internal(HttpMethod.GET, "/internal/store/products?shopIds=$shop&q=fish").andExpect {
            jsonPath("$.total") { value(1) }
            jsonPath("$.items[0].id") { value(sold) }
            jsonPath("$.items[0].listingStatus") { value("SELLING") }
        }
        internal(HttpMethod.GET, "/internal/store/products?shopIds=999&q=fish").andExpect { jsonPath("$.total") { value(0) } }
        internal(HttpMethod.GET, "/internal/store/products/details?ids=$sold,$draft,999999").andExpect {
            jsonPath("$.length()") { value(2) }
            jsonPath("$[?(@.id == $draft)].listingStatus") { value(null as Any?) }
        }
    }

    @Test
    fun `a banned listing goes back on sale, and another shop cannot see it`() {
        val id = listing()
        call(HttpMethod.POST, "/api/shop/listings/$id/unban").andExpect { status { isConflict() }; jsonPath("$.error.code") { value("NOT_BANNED") } }
        call(HttpMethod.POST, "/api/admin/products/$id/ban", admin, "OPERATOR", null, mapOf("reason" to "Unsafe claim"))
            .andExpect { status { isOk() }; jsonPath("$.data.listingStatus") { value("BANNED") } }
        call(HttpMethod.POST, "/api/shop/listings/$id/unban").andExpect { status { isOk() }; jsonPath("$.data.listingStatus") { value("SELLING") } }
        call(HttpMethod.GET, "/api/shop/listings/$id", 4999, "USER", 71).andExpect { status { isNotFound() } }
        call(HttpMethod.PATCH, "/api/shop/listings/$id/price", 4999, "USER", 71, mapOf("price" to "1.00")).andExpect { status { isNotFound() } }
        call(HttpMethod.GET, "/api/shop/listings?sort=NOPE").andExpect { status { isBadRequest() } }
        call(HttpMethod.POST, "/api/shop/submissions", body = mapOf("name" to "", "kind" to "VITAMIN", "currency" to "RMB"))
            .andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("VALIDATION_FAILED") } }
    }

    @Test
    fun `options keep their own price, inventory and inventory id`() {
        val draft = call(HttpMethod.POST, "/api/shop/submissions", body = mapOf(
            "name" to "Vitamin C options", "kind" to "VITAMIN", "currency" to "RMB", "price" to "29.00", "stock" to 8,
            "variants" to listOf(mapOf("spec" to "60 tablets", "price" to "29.00", "stock" to 5), mapOf("spec" to "120 tablets", "price" to "49.00", "stock" to 3)),
        )).andExpect { status { isCreated() } }.data()
        assertEquals(2, draft["variants"].size())
        val a = draft["variants"][0]["inventoryId"].asText()
        val b = draft["variants"][1]["inventoryId"].asText()
        assertTrue(a.isNotBlank() && b.isNotBlank() && a != b && a != draft["inventoryId"].asText())

        val id = listing("Fish oil", stock = 20)
        call(HttpMethod.PUT, "/api/shop/listings/$id", body = mapOf(
            "currency" to "RMB", "price" to "59.00", "stock" to 20,
            "variants" to listOf(mapOf("spec" to "60 tablets", "price" to "59.00", "stock" to 20), mapOf("spec" to "120 tablets", "price" to "89.00", "stock" to 10)),
        )).andExpect { status { isOk() } }
        val p = call(HttpMethod.GET, "/api/shop/listings/$id").andExpect {
            jsonPath("$.data.product.variants.length()") { value(2) }
            jsonPath("$.data.product.price") { value(59.0) }
            jsonPath("$.data.product.stock") { value(30) }
        }.data()["product"]
        val v0 = p["variants"][0]["id"].asLong()
        val v1 = p["variants"][1]["id"].asLong()
        call(HttpMethod.PUT, "/api/shop/listings/$id", body = mapOf(
            "currency" to "RMB", "price" to "59.00", "stock" to 8,
            "variants" to listOf(mapOf("id" to v0, "price" to "31.00", "stock" to 6), mapOf("id" to v1, "price" to "55.00", "stock" to 4)),
        )).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/listings/$id").andExpect {
            jsonPath("$.data.product.price") { value(31.0) }
            jsonPath("$.data.product.stock") { value(10) }
            jsonPath("$.data.product.variants[1].price") { value(55.0) }
        }
        // A listing with options takes its price from them.
        internal(HttpMethod.POST, "/internal/products/$id/price", mapOf("shopId" to shop, "price" to "20.00"))
            .andExpect { status { isConflict() }; jsonPath("$.error.code") { value("HAS_OPTIONS") } }
    }

    @Test
    fun `featured, hints, reset and the product extras`() {
        val id = listing("Fish oil")
        outbox.deleteAll()
        call(HttpMethod.PUT, "/api/shop/listings/$id/featured", body = mapOf("featured" to true)).andExpect { status { isOk() }; jsonPath("$.data.featured") { value(true) } }
        // A change of one field (no history row) reaches the read copy too.
        assertTrue(id in syncedIds())
        call(HttpMethod.PUT, "/api/shop/listings/$id/hints", body = mapOf("hints" to listOf("Take after meals", " ", "Keep dry")))
            .andExpect { status { isOk() }; jsonPath("$.data.hints.length()") { value(2) } }
        call(HttpMethod.PUT, "/api/shop/listings/$id/hints", body = mapOf("hints" to List(6) { "h$it" })).andExpect { status { isBadRequest() } }
        call(HttpMethod.POST, "/api/shop/listings/$id/reset").andExpect { status { isConflict() }; jsonPath("$.error.code") { value("NOTHING_TO_RESET") } }

        // Trash classes.
        val cls = call(HttpMethod.POST, "/api/shop/trash-classes", body = mapOf("name" to "Seasonal", "days" to 60)).andExpect { jsonPath("$.data.length()") { value(2) } }
            .data().first { it["name"].asText() == "Seasonal" }["id"].asLong()
        call(HttpMethod.POST, "/api/shop/trash-classes", body = mapOf("name" to "seasonal", "days" to 10)).andExpect { status { isConflict() } }
        call(HttpMethod.PUT, "/api/shop/listings/$id/trash-class", body = mapOf("classId" to cls)).andExpect { jsonPath("$.data.trashClassId") { value(cls) } }
        call(HttpMethod.GET, "/api/shop/trash-classes").andExpect { jsonPath("$.data[0].productCount") { value(1) }; jsonPath("$.data[1].isOther") { value(true) } }
        call(HttpMethod.DELETE, "/api/shop/trash-classes/$cls").andExpect { jsonPath("$.data[0].isOther") { value(true) } }

        // Minimum price: request → approve → the product's min price and its history.
        call(HttpMethod.POST, "/api/shop/lowest-price/requests", body = mapOf("prices" to listOf(mapOf("productId" to id, "price" to "8.00")), "reason" to "Supplier cost"))
            .andExpect { jsonPath("$.data") { value(1) } }
        val req = call(HttpMethod.GET, "/api/admin/min-price-requests?status=SUBMITTED", admin, "ADMIN", null).data()["items"][0]["id"].asLong()
        call(HttpMethod.POST, "/api/admin/min-price-requests/$req/decide", admin, "ADMIN", null, mapOf("approve" to true)).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/lowest-price/$id").andExpect { jsonPath("$.data.minPrice") { value(8.0) } }
        call(HttpMethod.GET, "/api/shop/listings/$id/price-history?kind=MIN_PRICE").andExpect { jsonPath("$.data.entries.total") { value(1) } }

        // Photography.
        val photo = call(HttpMethod.POST, "/api/shop/photo-requests", body = mapOf(
            "kind" to "DEVICE", "productCount" to 3, "address" to "Beijing Chaoyang", "contact" to "19987654321",
        )).andExpect { jsonPath("$.data.status") { value("SUBMITTED") } }.data()["id"].asLong()
        call(HttpMethod.POST, "/api/admin/photo-requests/$photo/move", admin, "ADMIN", null, mapOf("status" to "ACCEPTED", "expectedDate" to java.time.LocalDate.now().plusDays(3).toString()))
            .andExpect { jsonPath("$.data.status") { value("ACCEPTED") } }
        call(HttpMethod.DELETE, "/api/shop/photo-requests/$photo").andExpect { status { isConflict() } }

        // Duplicates of another shop's product on sale.
        val theirs = listing("Digital thermometer")
        jdbc.update("UPDATE products SET shop_id = 71 WHERE id = ?", theirs)
        call(HttpMethod.GET, "/api/shop/catalogue?q=thermo").andExpect { jsonPath("$.data.total") { value(1) } }
        call(HttpMethod.POST, "/api/shop/duplicates", body = mapOf("items" to listOf(mapOf("productId" to theirs))))
            .andExpect { jsonPath("$.data.created[0].reviewStatus") { value("REVIEWING") } }
        call(HttpMethod.GET, "/api/shop/product-menu").andExpect { jsonPath("$.data.duplicates") { value(1) }; jsonPath("$.data.photography") { value(1) } }
    }

    private fun pending(kind: String) = PendingChange(1, null, kind, null, "PENDING")
}
