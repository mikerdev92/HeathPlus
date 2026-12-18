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
import org.springframework.test.web.servlet.multipart
import org.springframework.test.web.servlet.request
import org.springframework.mock.web.MockMultipartFile
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.test.assertEquals

/** Files: upload pictures as drafts, submit for approval, use on a product, delete idle files. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FilesTests {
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
            "media_files", "notification_reads", "notification_marks", "notifications",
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

    /** Audit entries are written after commit on another thread: wait for [n] of them. */
    private fun awaitAudit(vararg actions: String) {
        val deadline = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < deadline) {
            val have = actions.all { (jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action = ?", Long::class.java, it) ?: 0L) > 0 }
            if (have) return
            Thread.sleep(50)
        }
        error("Audit entries not written: ${actions.toList()}")
    }

    private fun entries(type: String, query: String = "", user: Long = owner, shop: Long? = null): JsonNode =
        call(HttpMethod.GET, "/api/shop/history/$type$query", user, shop).andExpect { status { isOk() } }.data()

    private fun upload(name: String, type: String, bytes: ByteArray, user: Long = owner, shop: Long? = null) =
        mvc.multipart("/api/shop/files") {
            file(MockMultipartFile("file", name, type, bytes))
            header("X-User-Id", user); header("X-User-Roles", "USER")
            shop?.let { header("X-Shop-Id", it) }
        }

    @Test
    fun `files upload, submit for approval, use as product picture, idle delete, staff by permission`() {
        val shop = shopId()
        val png = upload("shelf.png", "image/png", byteArrayOf(1, 2, 3)).andExpect { status { isCreated() } }.data()
        val pngKey = png["key"].asText()
        assertEquals("IMAGE", png["kind"].asText()); assertEquals("Zhao Lei", png["uploader"].asText())
        assertEquals("DRAFT", png["reviewStatus"].asText())
        upload("notes.txt", "text/plain", byteArrayOf(1)).andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("BAD_TYPE") } }
        upload("licence.pdf", "application/pdf", "%PDF-1.4 test".toByteArray()).andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("BAD_TYPE") } }
        call(HttpMethod.GET, "/api/shop/files/summary").andExpect { jsonPath("$.data.files") { value(1) }; jsonPath("$.data.pdfs") { value(0) }; jsonPath("$.data.idle") { value(1) } }
        call(HttpMethod.GET, "/api/shop/media/$pngKey").andExpect { status { isOk() } }

        // Drafts stay off the admin queue; deciding one is refused until the shop submits.
        call(HttpMethod.GET, "/api/admin/media?status=PENDING", 1, roles = "OPERATOR").andExpect { jsonPath("$.data.total") { value(0) } }
        call(HttpMethod.POST, "/api/admin/media/$pngKey/decide", 1, roles = "OPERATOR", body = mapOf("approved" to true))
            .andExpect { status { isConflict() }; jsonPath("$.error.code") { value("NOT_UNDER_REVIEW") } }
        call(HttpMethod.POST, "/api/shop/files/$pngKey/submit").andExpect { status { isOk() }; jsonPath("$.data.reviewStatus") { value("PENDING") } }
        call(HttpMethod.GET, "/api/admin/media?status=PENDING", 1, roles = "OPERATOR").andExpect { jsonPath("$.data.total") { value(1) } }

        // A picture on a product is in use: it cannot be deleted until the product lets it go.
        val vit = listing("Vitamin C")
        call(HttpMethod.PUT, "/api/shop/listings/$vit/picture", body = mapOf("key" to pngKey))
            .andExpect { status { isConflict() }; jsonPath("$.error.code") { value("IMAGE_NOT_APPROVED") } }
        call(HttpMethod.POST, "/api/admin/media/$pngKey/decide", 1, roles = "OPERATOR", body = mapOf("approved" to true))
            .andExpect { status { isOk() }; jsonPath("$.data.reviewStatus") { value("APPROVED") } }
        call(HttpMethod.PUT, "/api/shop/listings/$vit/picture", body = mapOf("key" to pngKey)).andExpect { status { isOk() } }
        assertEquals("/api/shop/media/$pngKey", products.findById(vit).get().imageUrl)
        call(HttpMethod.GET, "/api/shop/files/$pngKey/products").andExpect { jsonPath("$.data[0].name") { value("Vitamin C") } }
        val idleKey = upload("menu.png", "image/png", byteArrayOf(9)).andExpect { status { isCreated() } }.data()["key"].asText()
        call(HttpMethod.GET, "/api/shop/files?idle=true").andExpect { jsonPath("$.data.total") { value(1) }; jsonPath("$.data.items[0].key") { value(idleKey) } }
        call(HttpMethod.DELETE, "/api/shop/files/$pngKey").andExpect { status { isConflict() }; jsonPath("$.error.code") { value("FILE_IN_USE") } }
        call(HttpMethod.DELETE, "/api/shop/listings/$vit/picture").andExpect { status { isOk() } }
        call(HttpMethod.DELETE, "/api/shop/files/$pngKey").andExpect { status { isOk() } }

        // Rename, search, kinds.
        call(HttpMethod.PATCH, "/api/shop/files/$idleKey", body = mapOf("name" to "Shelf photo.png")).andExpect { jsonPath("$.data.name") { value("Shelf photo.png") } }
        call(HttpMethod.GET, "/api/shop/files?q=shelf&kind=IMAGE").andExpect { jsonPath("$.data.total") { value(1) } }
        call(HttpMethod.GET, "/api/shop/files?kind=PDF").andExpect { jsonPath("$.data.total") { value(0) } }

        // Staff: customer service has no Files permission; a manager does.
        hire("cs.wang", BuiltinRole.CUSTOMER_SERVICE)
        call(HttpMethod.GET, "/api/shop/files", service, shop).andExpect { status { isForbidden() } }
        hire("pharm.li", BuiltinRole.MANAGER)
        upload("staff.png", "image/png", byteArrayOf(9), user = pharmacist, shop = shop).andExpect { status { isCreated() }; jsonPath("$.data.uploader") { value("Staff") } }

        // History → Files: remaining uploads, the rename and the delete.
        val deadline = System.currentTimeMillis() + 5000
        while ((jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action IN ('FILE_RENAME', 'FILE_DELETE')", Long::class.java) ?: 0L) < 2 && System.currentTimeMillis() < deadline) Thread.sleep(50)
        val kinds = call(HttpMethod.GET, "/api/shop/history/file").data()["items"].map { it["kind"].asText() }
        assertEquals(listOf("FILE_DELETE", "FILE_RENAME", "UPLOAD", "UPLOAD"), kinds.sorted())
    }

    @Test
    fun `product edit can set several pictures on one listing`() {
        shopId()
        val a = upload("a.png", "image/png", byteArrayOf(1, 2, 3)).andExpect { status { isCreated() } }.data()["key"].asText()
        val b = upload("b.png", "image/png", byteArrayOf(4, 5, 6)).andExpect { status { isCreated() } }.data()["key"].asText()
        listOf(a, b).forEach { key ->
            call(HttpMethod.POST, "/api/shop/files/$key/submit").andExpect { status { isOk() } }
            call(HttpMethod.POST, "/api/admin/media/$key/decide", 1, roles = "OPERATOR", body = mapOf("approved" to true))
                .andExpect { status { isOk() } }
        }
        val id = listing("Multi picture vitamin")
        call(HttpMethod.PUT, "/api/shop/listings/$id", body = mapOf(
            "currency" to "RMB", "price" to "100.00", "stock" to 20,
            "imageKeys" to listOf(a, b),
        )).andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/listings/$id").andExpect {
            jsonPath("$.data.product.images.length()") { value(2) }
            jsonPath("$.data.product.images[0]") { value("/api/shop/media/$a") }
            jsonPath("$.data.product.images[1]") { value("/api/shop/media/$b") }
            jsonPath("$.data.product.imageUrl") { value("/api/shop/media/$a") }
        }
    }

    @Test
    fun `media size=s is a smaller picture than the original`() {
        shopId()
        val png = pngBytes(640, 480)
        val key = upload("pack.png", "image/png", png).andExpect { status { isCreated() } }.data()["key"].asText()
        val original = mvc.request(HttpMethod.GET, "/api/shop/media/$key") { header("X-User-Id", owner); header("X-User-Roles", "USER") }
            .andExpect { status { isOk() } }.andReturn().response.contentAsByteArray
        val small = mvc.request(HttpMethod.GET, "/api/shop/media/$key") {
            header("X-User-Id", owner); header("X-User-Roles", "USER"); param("size", "s")
        }.andExpect { status { isOk() } }.andReturn().response.contentAsByteArray
        assertEquals(png.size, original.size)
        kotlin.test.assertTrue(small.size < original.size)
        val img = javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(small))
        kotlin.test.assertTrue(maxOf(img.width, img.height) <= com.healthplus.shop.media.MediaVariants.SMALL)
        // Unknown size and the original URL stay the stored file.
        val same = mvc.request(HttpMethod.GET, "/api/shop/media/$key") {
            header("X-User-Id", owner); header("X-User-Roles", "USER"); param("size", "l")
        }.andExpect { status { isOk() } }.andReturn().response.contentAsByteArray
        assertEquals(original.size, same.size)
    }
}

private fun pngBytes(w: Int, h: Int): ByteArray {
    val img = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
    val g = img.createGraphics()
    g.color = java.awt.Color.BLUE
    g.fillRect(0, 0, w, h)
    g.dispose()
    val out = java.io.ByteArrayOutputStream()
    javax.imageio.ImageIO.write(img, "png", out)
    return out.toByteArray()
}
