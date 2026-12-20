package com.healthplus.store

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.store.clients.AddressSyncBatch
import com.healthplus.store.clients.CatalogProduct
import com.healthplus.store.clients.CatalogVariant
import com.healthplus.store.clients.OrdersClient
import com.healthplus.store.clients.PlaceOrdersRequest
import com.healthplus.store.clients.ProductRating
import com.healthplus.store.clients.ProductsClient
import com.healthplus.store.clients.ReviewFacts
import com.healthplus.store.clients.ShopClient
import com.healthplus.store.clients.ShopInfo
import com.healthplus.store.clients.ShopState
import com.healthplus.store.clients.StaffClient
import com.healthplus.store.clients.UserClient
import com.healthplus.store.clients.UserDto
import com.healthplus.store.outbox.OutboxRelay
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
import java.math.BigDecimal
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The services the store reads from, in memory: products, shops, orders, staff and users. */
class FakeWorld : ProductsClient, ShopClient, OrdersClient, StaffClient, UserClient, com.healthplus.store.clients.WarehouseClient {
    val products = linkedMapOf<Long, CatalogProduct>()
    val shops = linkedMapOf<Long, ShopInfo>()
    val ratings = mutableMapOf<Long, ProductRating>()
    val reviews = mutableMapOf<Long, List<ReviewFacts>>()
    val placed = mutableListOf<PlaceOrdersRequest>()
    val synced = mutableListOf<AddressSyncBatch>()
    var down = false
    private val json = ObjectMapper()

    fun reset() {
        products.clear(); shops.clear(); ratings.clear(); reviews.clear(); placed.clear(); synced.clear(); down = false
    }

    private fun check() { if (down) throw IllegalStateException("connection refused") }

    override fun search(shopIds: List<Long>, q: String?, kind: String?, shopId: Long?, sort: String, page: Int, size: Int): PageResult<CatalogProduct> {
        val all = products.values.filter {
            it.listingStatus == "SELLING" && it.price != null && it.shopId in shopIds && (kind == null || it.kind == kind) &&
                (shopId == null || it.shopId == shopId) && (q == null || it.name.contains(q, ignoreCase = true))
        }.let { l -> if (sort == "PRICE_ASC") l.sortedBy { it.price } else l.sortedByDescending { it.id } }
        return PageResult(all.drop((page - 1) * size).take(size), all.size.toLong(), page, size)
    }

    override fun details(ids: List<Long>): List<CatalogProduct> = ids.mapNotNull { products[it] }
    override fun openIds(): List<Long> { check(); return shops.values.filter { it.status == "ACTIVE" }.map { it.id } }
    override fun states(ids: List<Long>): List<ShopState> { check(); return ids.mapNotNull { shops[it] }.map { ShopState(it.id, it.name, it.status) } }
    override fun ownedBy(userIds: List<Long>): List<ShopInfo> { check(); return shops.values.filter { it.ownerUserId in userIds } }
    override fun consignorMemberships(userId: Long): List<JsonNode> { check(); return listOf(json.readTree("""{"consignorId":7,"shopId":1}""")) }
    override fun syncAddresses(batch: AddressSyncBatch) { synced += batch }
    override fun memberships(userId: Long): List<JsonNode> { check(); return listOf(json.readTree("""{"shopId":1,"kind":"EMPLOYEE"}""")) }
    override fun get(id: Long): UserDto = UserDto(id, "Dana Wu", null, "ACTIVE")
    override fun ratings(ids: List<Long>): List<ProductRating> { check(); return ids.mapNotNull { ratings[it] } }
    override fun latestReviews(productId: Long, limit: Int): List<ReviewFacts> { check(); return reviews[productId].orEmpty().take(limit) }
    override fun orderCounts(userId: Long): Map<String, Long> { check(); return mapOf("TO_PAY" to 1, "TO_SHIP" to 0) }

    override fun place(req: PlaceOrdersRequest): List<JsonNode> {
        // order-service takes the stock all or nothing.
        req.groups.flatMap { it.lines }.forEach { l ->
            if ((products[l.productId]?.stock ?: 0) < l.quantity) throw ApiException.conflict("NOT_ENOUGH_STOCK", "Not enough stock")
        }
        placed += req
        return req.groups.mapIndexed { i, g -> json.readTree("""{"id":${900 + i},"shopId":${g.shopId},"status":"NOT_PROCESSED"}""") }
    }
}

@TestConfiguration
class FakeWorldConfig {
    @Bean
    @Primary
    fun fakeWorld() = FakeWorld()
}

@SpringBootTest(classes = [StoreServiceApplication::class, FakeWorldConfig::class])
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StoreTests {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var world: FakeWorld
    @Autowired lateinit var relay: OutboxRelay

    private val buyer = 7001L
    private val owner = 7002L

    @BeforeEach
    fun clean() {
        listOf("outbox_events", "buyer_cart_items", "buyer_favorites", "buyer_addresses").forEach { jdbc.execute("DELETE FROM $it") }
        world.reset()
        world.shops[1] = ShopInfo(1, owner, "Green Leaf", "Li", "ACTIVE")
        world.shops[2] = ShopInfo(2, 7003, "Closed Corner", "Ma", "SUSPENDED")
        product(11, 1, "Fish oil", "59.00", stock = 10)
        product(12, 1, "Vitamin C", "20.00", stock = 3, minBuy = 2)
        product(13, 1, "Mask", "30.00", stock = 50, variants = listOf(CatalogVariant(131, "Large", BigDecimal("35.00"), 4, "INV-L")))
        product(14, 2, "Thermometer", "99.00", stock = 5)
        product(15, 1, "Draft gel", null, stock = 5, status = "UNLISTED")
    }

    private fun product(id: Long, shop: Long, name: String, price: String?, stock: Int, minBuy: Int = 1, variants: List<CatalogVariant> = emptyList(), status: String = "SELLING") {
        world.products[id] = CatalogProduct(
            id, shop, "P$id", name, "VITAMIN", "/api/shop/media/$id.jpg", price?.let(::BigDecimal), stock, 4, status, minBuy,
            "About $name", null, "INV$id", Instant.now(), listOf("Keep dry"), variants, listOf("/api/shop/media/$id-a.jpg", "/api/shop/media/$id-b.jpg"),
        )
    }

    private fun call(method: HttpMethod, path: String, user: Long = buyer, body: Any? = null, acting: Long? = null): ResultActionsDsl =
        mvc.request(method, path) {
            header("X-User-Id", user)
            header("X-User-Roles", "USER")
            acting?.let { header("X-Acting-Shop-Id", it); header("X-Acting-Shop-Status", "ACTIVE") }
            body?.let { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(it) }
        }

    private fun ResultActionsDsl.data(): JsonNode = json.readTree(andReturn().response.contentAsString)["data"]

    @Test
    fun `browse lists what open shops sell, with ratings, and the product page shows reviews masked`() {
        world.ratings[11] = ProductRating(11, 4.5, 2)
        world.reviews[11] = listOf(ReviewFacts("Zhang Wei", 5, "Good", Instant.now()))
        call(HttpMethod.GET, "/api/shop/store/products").andExpect {
            status { isOk() }
            jsonPath("$.data.total") { value(3) }
            jsonPath("$.data.items[?(@.id == 14)]") { isEmpty() }
            jsonPath("$.data.items[?(@.id == 11)].rating") { value(4.5) }
            jsonPath("$.data.items[?(@.id == 13)].price") { value(30.0) }
            jsonPath("$.data.items[0].shopName") { value("Green Leaf") }
        }
        call(HttpMethod.GET, "/api/shop/store/products/11").andExpect {
            jsonPath("$.data.product.reviews") { value(2) }
            jsonPath("$.data.latestReviews[0].userName") { value("Z***i") }
            jsonPath("$.data.images.length()") { value(2) }
            jsonPath("$.data.hints[0]") { value("Keep dry") }
            jsonPath("$.data.ownShop") { value(false) }
        }
        call(HttpMethod.GET, "/api/shop/store/products/11", owner).andExpect { jsonPath("$.data.ownShop") { value(true) } }
        call(HttpMethod.GET, "/api/shop/store/products/15").andExpect { status { isNotFound() } }
        // Ratings are decoration: without order-service the page still shows; without shops-service the store cannot sell.
        world.down = true
        call(HttpMethod.GET, "/api/shop/store/products").andExpect { status { isServiceUnavailable() }; jsonPath("$.error.code") { value("SHOP_SERVICE_UNAVAILABLE") } }
    }

    @Test
    fun `the cart checks stock, options, the shop and the buyer's own shop`() {
        call(HttpMethod.POST, "/api/shop/store/cart", body = mapOf("productId" to 11, "quantity" to 2)).andExpect { jsonPath("$.data.selectedCount") { value(2) } }
        call(HttpMethod.POST, "/api/shop/store/cart", body = mapOf("productId" to 11, "quantity" to 9)).andExpect { jsonPath("$.error.code") { value("OUT_OF_STOCK") } }
        call(HttpMethod.POST, "/api/shop/store/cart", body = mapOf("productId" to 13)).andExpect { jsonPath("$.error.code") { value("CHOOSE_OPTION") } }
        val cart = call(HttpMethod.POST, "/api/shop/store/cart", body = mapOf("productId" to 13, "variantId" to 131)).andExpect {
            jsonPath("$.data.lines.length()") { value(2) }
            jsonPath("$.data.selectedTotal") { value(153.0) }
        }.data()
        call(HttpMethod.POST, "/api/shop/store/cart", body = mapOf("productId" to 14)).andExpect { jsonPath("$.error.code") { value("NOT_AVAILABLE") } }
        call(HttpMethod.POST, "/api/shop/store/cart", owner, body = mapOf("productId" to 11)).andExpect { jsonPath("$.error.code") { value("OWN_SHOP") } }

        val fishLine = cart["lines"].single { it["productId"].asLong() == 11L }["id"].asLong()
        call(HttpMethod.PATCH, "/api/shop/store/cart/$fishLine", body = mapOf("quantity" to 11)).andExpect { status { isConflict() } }
        call(HttpMethod.PATCH, "/api/shop/store/cart/$fishLine", body = mapOf("selected" to false)).andExpect { jsonPath("$.data.selectedCount") { value(1) } }
        // A product taken off sale stays in the cart, unavailable and not selected.
        product(11, 1, "Fish oil", "59.00", stock = 10, status = "UNLISTED")
        call(HttpMethod.PUT, "/api/shop/store/cart/selection", body = mapOf("selected" to true)).andExpect {
            jsonPath("$.data.lines[?(@.productId == 11)].available") { value(false) }
            jsonPath("$.data.selectedCount") { value(1) }
        }
        call(HttpMethod.DELETE, "/api/shop/store/cart/$fishLine").andExpect { jsonPath("$.data.lines.length()") { value(1) } }
    }

    @Test
    fun `addresses keep one default and shops-service's copy follows`() {
        val first = call(HttpMethod.POST, "/api/shop/store/addresses", body = mapOf("name" to "Dana", "phone" to "19912345678", "address" to "8 Tianhe Road, Guangzhou"))
            .andExpect { jsonPath("$.data.isDefault") { value(true) }; jsonPath("$.data.city") { value("Guangzhou") } }.data()["id"].asLong()
        val second = call(HttpMethod.POST, "/api/shop/store/addresses", body = mapOf("name" to "Dana", "phone" to "19912345678", "address" to "Office", "isDefault" to true))
            .andExpect { jsonPath("$.data.isDefault") { value(true) } }.data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/store/addresses", body = mapOf("name" to "D", "phone" to "123", "address" to "x")).andExpect { status { isBadRequest() } }
        call(HttpMethod.GET, "/api/shop/store/addresses").andExpect { jsonPath("$.data[0].id") { value(second) }; jsonPath("$.data[1].isDefault") { value(false) } }
        call(HttpMethod.DELETE, "/api/shop/store/addresses/$second").andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/store/addresses").andExpect { jsonPath("$.data[0].id") { value(first) }; jsonPath("$.data[0].isDefault") { value(true) } }

        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events WHERE event_type = 'ADDRESSES'", Int::class.java))
        val batch = relay.batch(buyer)
        assertEquals(listOf(first), batch.addresses.map { it.id })
        assertEquals("Guangzhou", batch.addresses.single().city)
    }

    @Test
    fun `favourites list sold and no-longer-sold products`() {
        call(HttpMethod.PUT, "/api/shop/store/favorites/11").andExpect { jsonPath("$.data") { value(true) } }
        call(HttpMethod.PUT, "/api/shop/store/favorites/15").andExpect { status { isNotFound() } }
        call(HttpMethod.GET, "/api/shop/store/products?q=fish").andExpect { jsonPath("$.data.items[0].favorite") { value(true) } }
        product(11, 1, "Fish oil", "59.00", stock = 10, status = "UNLISTED")
        call(HttpMethod.GET, "/api/shop/store/favorites").andExpect { jsonPath("$.data.total") { value(1) }; jsonPath("$.data.items[0].stock") { value(0) } }
        call(HttpMethod.DELETE, "/api/shop/store/favorites/11").andExpect { jsonPath("$.data") { value(false) } }
        call(HttpMethod.GET, "/api/shop/store/favorites").andExpect { jsonPath("$.data.total") { value(0) } }
    }

    @Test
    fun `checkout quotes per shop and hands the orders to order-service, and ordered lines leave the cart`() {
        world.shops[3] = ShopInfo(3, 7004, "Blue Sky", "He", "ACTIVE")
        product(31, 3, "Bandage", "120.00", stock = 9)
        call(HttpMethod.POST, "/api/shop/store/cart", body = mapOf("productId" to 11, "quantity" to 1))
        call(HttpMethod.POST, "/api/shop/store/cart", body = mapOf("productId" to 31, "quantity" to 1))
        call(HttpMethod.POST, "/api/shop/store/quote", body = mapOf("deliveryMethod" to "EXPRESS")).andExpect {
            jsonPath("$.data.groups.length()") { value(2) }
            jsonPath("$.data.deliveryFee") { value(8.0) }
            jsonPath("$.data.total") { value(187.0) }
        }
        call(HttpMethod.POST, "/api/shop/store/quote", body = mapOf("items" to listOf(mapOf("productId" to 12, "quantity" to 1)))).andExpect {
            jsonPath("$.error.code") { value("BELOW_MIN_COUNT") }
        }
        val order = mapOf("addressId" to 999999, "deliveryMethod" to "EXPRESS", "paymentMethod" to "ALIPAY")
        call(HttpMethod.POST, "/api/shop/store/orders", body = order).andExpect { jsonPath("$.error.code") { value("NO_ADDRESS") } }
        val address = call(HttpMethod.POST, "/api/shop/store/addresses", body = mapOf("name" to "Dana", "phone" to "19912345678", "address" to "8 Tianhe Road, Guangzhou"))
            .data()["id"].asLong()
        call(HttpMethod.POST, "/api/shop/store/orders", body = order + ("addressId" to address) + ("note" to " Ring twice ")).andExpect {
            status { isCreated() }
            jsonPath("$.data.length()") { value(2) }
        }
        val req = world.placed.single()
        assertEquals("Dana Wu", req.buyerName)
        assertEquals("Ring twice", req.note)
        assertEquals("Guangzhou", req.address.city)
        assertEquals(setOf(1L, 3L), req.groups.map { it.shopId }.toSet())
        assertEquals("Green Leaf", req.groups.single { it.shopId == 1L }.shopName)
        call(HttpMethod.GET, "/api/shop/store/cart").andExpect { jsonPath("$.data.lines.length()") { value(0) } }

        // Stock sold since the line went into the cart: nothing is placed and the cart is kept.
        call(HttpMethod.POST, "/api/shop/store/cart", body = mapOf("productId" to 11, "quantity" to 3))
        world.products[11] = world.products[11]!!.copy(stock = 2)
        call(HttpMethod.POST, "/api/shop/store/orders", body = order + ("addressId" to address)).andExpect { jsonPath("$.error.code") { value("OUT_OF_STOCK") } }
        assertEquals(1, world.placed.size)
        call(HttpMethod.GET, "/api/shop/store/cart").andExpect { jsonPath("$.data.lines.length()") { value(1) } }
    }

    @Test
    fun `me counts the store and passes on roles, which are left out when they cannot be checked`() {
        call(HttpMethod.PUT, "/api/shop/store/favorites/11")
        call(HttpMethod.GET, "/api/shop/store/me").andExpect {
            jsonPath("$.data.hasShop") { value(false) }
            jsonPath("$.data.favoriteCount") { value(1) }
            jsonPath("$.data.orderCounts.TO_PAY") { value(1) }
            jsonPath("$.data.roles[0].kind") { value("EMPLOYEE") }
            jsonPath("$.data.consignments[0].consignorId") { value(7) }
        }
        call(HttpMethod.GET, "/api/shop/store/me", owner).andExpect { jsonPath("$.data.hasShop") { value(true) }; jsonPath("$.data.shopName") { value("Green Leaf") } }
    }

    @Test
    fun `the shop previews its own listing in any state, with a price`() {
        call(HttpMethod.GET, "/api/shop/listings/15/preview", owner, acting = 1).andExpect { jsonPath("$.error.code") { value("NO_PRICE") } }
        product(15, 1, "Draft gel", "12.00", stock = 5, status = "UNLISTED")
        call(HttpMethod.GET, "/api/shop/listings/15/preview", owner, acting = 1).andExpect {
            status { isOk() }
            jsonPath("$.data.ownShop") { value(true) }
            jsonPath("$.data.hints[0]") { value("Keep dry") }
        }
        call(HttpMethod.GET, "/api/shop/listings/14/preview", owner, acting = 1).andExpect { status { isNotFound() } }
        call(HttpMethod.GET, "/api/shop/listings/15/preview", owner).andExpect { status { isForbidden() }; jsonPath("$.error.code") { value("NO_SHOP") } }
        assertTrue(world.products.containsKey(15))
    }
}
