package com.healthplus.media

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.media.clients.ActorName
import com.healthplus.media.clients.FileProductView
import com.healthplus.media.clients.MediaUsageRequest
import com.healthplus.media.clients.ProductsClient
import com.healthplus.media.clients.PromotionClient
import com.healthplus.media.clients.ShopClient
import com.healthplus.media.clients.ShopInfo
import com.healthplus.media.clients.ShopName
import com.healthplus.media.clients.StaffClient
import com.healthplus.media.files.MediaVariants
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyList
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
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.multipart
import org.springframework.test.web.servlet.request
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MediaTests {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate

    @MockBean lateinit var shops: ShopClient
    @MockBean lateinit var products: ProductsClient
    @MockBean lateinit var staff: StaffClient
    @MockBean lateinit var promotion: PromotionClient

    private val shop = 70L
    private val owner = 4101L
    private val clerk = 4102L
    /** Product and ad counts per key, as products-service and promotion-service would answer. */
    private val productUse = mutableMapOf<String, Int>()
    private val adUse = mutableMapOf<String, Int>()

    @BeforeEach
    fun clean() {
        jdbc.execute("DELETE FROM outbox_events")
        jdbc.execute("DELETE FROM media_files")
        productUse.clear(); adUse.clear()
        val info = ShopInfo(shop, owner, "Kang Pharmacy", "Gao Min", "ACTIVE")
        `when`(shops.shop(anyLong())).thenAnswer { if (it.getArgument<Long>(0) == shop) info else throw RuntimeException("404") }
        `when`(shops.ownedBy(anyList())).thenAnswer { if (it.getArgument<List<Long>>(0).contains(owner)) listOf(info) else emptyList() }
        `when`(shops.names(anyList())).thenReturn(listOf(ShopName(shop, "Kang Pharmacy")))
        `when`(staff.actorName(anyLong(), anyLong())).thenReturn(ActorName("Li Na"))
        `when`(products.mediaUsage(any() ?: MediaUsageRequest())).thenAnswer { usage(productUse, it.getArgument(0)) }
        `when`(promotion.mediaUsage(any() ?: MediaUsageRequest())).thenAnswer { usage(adUse, it.getArgument(0)) }
        `when`(products.mediaProducts(anyLong(), anyString())).thenAnswer {
            if ((productUse[it.getArgument(1)] ?: 0) > 0) listOf(FileProductView(1, "P001", "Vitamin C")) else emptyList()
        }
    }

    private fun usage(m: Map<String, Int>, req: MediaUsageRequest): Map<String, Int> =
        m.filterKeys { req.keys == null || it in req.keys!! }

    /** A call as the gateway forwards it: the acting shop resolved (null permissions = the owner). */
    private fun call(method: HttpMethod, path: String, user: Long = owner, roles: String = "USER", acting: Boolean = true, perms: String? = null, body: Any? = null) =
        mvc.request(method, path) {
            header("X-User-Id", user); header("X-User-Roles", roles)
            if (acting) { header("X-Acting-Shop-Id", shop); header("X-Acting-Shop-Status", "ACTIVE") }
            perms?.let { header("X-Acting-Permissions", it) }
            body?.let { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(it) }
        }

    private fun upload(name: String, type: String, bytes: ByteArray, user: Long = owner, perms: String? = null) =
        mvc.multipart("/api/shop/files") {
            file(MockMultipartFile("file", name, type, bytes))
            header("X-User-Id", user); header("X-User-Roles", "USER")
            header("X-Acting-Shop-Id", shop); header("X-Acting-Shop-Status", "ACTIVE")
            perms?.let { header("X-Acting-Permissions", it) }
        }

    private fun ResultActionsDsl.data(): JsonNode = json.readTree(andReturn().response.contentAsString).let { it["data"] ?: it }

    private fun audits(): List<String> = jdbc.queryForList("SELECT body FROM outbox_events ORDER BY id", String::class.java)
        .map { json.readTree(it)["action"].asText() }

    @Test
    fun `upload, submit, approve, in use by products or ads, rename, delete`() {
        val png = upload("shelf.png", "image/png", byteArrayOf(1, 2, 3)).andExpect { status { isCreated() } }.data()
        val key = png["key"].asText()
        assertEquals("IMAGE", png["kind"].asText()); assertEquals("Gao Min", png["uploader"].asText()); assertEquals("DRAFT", png["reviewStatus"].asText())
        assertTrue(key.length <= 40)
        upload("notes.txt", "text/plain", byteArrayOf(1)).andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("BAD_TYPE") } }
        call(HttpMethod.GET, "/api/shop/files/summary").andExpect { jsonPath("$.data.files") { value(1) }; jsonPath("$.data.idle") { value(1) } }
        mvc.get("/api/shop/media/$key").andExpect { status { isOk() } }
        call(HttpMethod.GET, "/api/shop/files", acting = false).andExpect { status { isForbidden() } }

        // Drafts stay off the admin queue until the shop submits them.
        call(HttpMethod.GET, "/api/admin/media?status=PENDING", 1, "OPERATOR", acting = false).andExpect { jsonPath("$.data.total") { value(0) } }
        call(HttpMethod.PUT, "/api/admin/media/$key/decision", 1, "OPERATOR", acting = false, body = mapOf("decision" to "APPROVED"))
            .andExpect { status { isConflict() }; jsonPath("$.error.code") { value("NOT_UNDER_REVIEW") } }
        call(HttpMethod.POST, "/api/shop/files/$key/actions/submit").andExpect { jsonPath("$.data.reviewStatus") { value("PENDING") } }
        call(HttpMethod.GET, "/api/admin/media?status=PENDING", 1, "OPERATOR", acting = false)
            .andExpect { jsonPath("$.data.total") { value(1) }; jsonPath("$.data.items[0].shopName") { value("Kang Pharmacy") } }
        call(HttpMethod.GET, "/api/admin/media", 2, "USER", acting = false).andExpect { status { isForbidden() } }

        // products-service and shops-service ask before they show a picture.
        mvc.get("/internal/media/$shop/$key").andExpect { status { isOk() }; jsonPath("$.data.reviewStatus") { value("PENDING") }; jsonPath("$.data.kind") { value("IMAGE") } }
        mvc.get("/internal/media/$shop/nope.png").andExpect { status { isNotFound() } }
        call(HttpMethod.PUT, "/api/admin/media/$key/decision", 1, "OPERATOR", acting = false, body = mapOf("decision" to "APPROVED"))
            .andExpect { jsonPath("$.data.reviewStatus") { value("APPROVED") } }

        // In use on a product: not deletable, and an approval cannot be taken back; an ad counts too.
        productUse[key] = 1
        call(HttpMethod.GET, "/api/shop/files/$key/products").andExpect { jsonPath("$.data[0].name") { value("Vitamin C") } }
        call(HttpMethod.DELETE, "/api/shop/files/$key").andExpect { status { isConflict() }; jsonPath("$.error.code") { value("FILE_IN_USE") } }
        call(HttpMethod.PUT, "/api/admin/media/$key/decision", 1, "OPERATOR", acting = false, body = mapOf("decision" to "REJECTED", "reason" to "Blurry"))
            .andExpect { status { isConflict() }; jsonPath("$.error.code") { value("FILE_IN_USE") } }
        productUse.clear(); adUse[key] = 2
        call(HttpMethod.GET, "/api/shop/files?idle=true").andExpect { jsonPath("$.data.total") { value(0) } }
        call(HttpMethod.GET, "/api/shop/files").andExpect { jsonPath("$.data.items[0].usedBy") { value(2) } }
        call(HttpMethod.DELETE, "/api/shop/files/$key").andExpect { status { isConflict() } }
        adUse.clear()

        // When products-service cannot answer, nothing is deleted.
        org.mockito.Mockito.doThrow(RuntimeException("down")).`when`(products).mediaUsage(any() ?: MediaUsageRequest())
        call(HttpMethod.DELETE, "/api/shop/files/$key").andExpect { status { isServiceUnavailable() }; jsonPath("$.error.code") { value("USAGE_UNAVAILABLE") } }
        org.mockito.Mockito.doAnswer { usage(productUse, it.getArgument(0)) }.`when`(products).mediaUsage(any() ?: MediaUsageRequest())

        call(HttpMethod.PUT, "/api/shop/files/$key/name", body = mapOf("name" to "Shelf photo.png")).andExpect { jsonPath("$.data.name") { value("Shelf photo.png") } }
        call(HttpMethod.GET, "/api/shop/files?q=photo&kind=IMAGE").andExpect { jsonPath("$.data.total") { value(1) } }
        call(HttpMethod.DELETE, "/api/shop/files/$key").andExpect { status { isOk() } }
        mvc.get("/api/shop/media/$key").andExpect { status { isNotFound() } }

        // A staff member's upload carries their name; the audit entries go to shops-service in order.
        upload("staff.png", "image/png", byteArrayOf(9), user = clerk, perms = "FILES_VIEW").andExpect { jsonPath("$.data.uploader") { value("Li Na") } }
        assertEquals(listOf("FILE_ADD", "FILE_UPLOAD", "FILE_APPROVE", "FILE_RENAME", "FILE_DELETE", "FILE_ADD"), audits())
        val add = json.readTree(jdbc.queryForObject("SELECT body FROM outbox_events ORDER BY id FETCH FIRST 1 ROWS ONLY", String::class.java))
        assertEquals("3 image/png shelf.png", add["detail"].asText()); assertEquals(shop, add["shopId"].asLong())
    }

    @Test
    fun `the open upload finds the caller's shop, and size=s is a smaller picture`() {
        val png = pngBytes(640, 480)
        val up = mvc.multipart("/api/shop/media") {
            file(MockMultipartFile("file", "pack.png", "image/png", png)); header("X-User-Id", owner); header("X-User-Roles", "USER")
        }.andExpect { status { isOk() } }.data()
        val key = up["key"].asText()
        assertEquals("/api/shop/media/$key", up["url"].asText())
        assertEquals(shop, jdbc.queryForObject("SELECT shop_id FROM media_files WHERE media_key = ?", Long::class.java, key))
        // Someone without a shop: stored, but in no shop's files.
        val other = mvc.multipart("/api/shop/media") {
            file(MockMultipartFile("file", "x.png", "image/png", byteArrayOf(1))); header("X-User-Id", 99); header("X-User-Roles", "USER")
            header("X-Shop-Id", shop)
        }.andExpect { status { isOk() } }.data()["key"].asText()
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM media_files WHERE media_key = ? AND shop_id IS NOT NULL", Int::class.java, other))
        mvc.multipart("/api/shop/media") { file(MockMultipartFile("file", "x.png", "image/png", byteArrayOf(1))) }.andExpect { status { isUnauthorized() } }

        val original = mvc.get("/api/shop/media/$key").andExpect { status { isOk() } }.andReturn().response.contentAsByteArray
        val small = mvc.get("/api/shop/media/$key?size=s").andExpect { status { isOk() } }.andReturn().response.contentAsByteArray
        assertEquals(png.size, original.size)
        assertTrue(small.size < original.size)
        val img = javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(small))
        assertTrue(maxOf(img.width, img.height) <= MediaVariants.SMALL)
        assertEquals(original.size, mvc.get("/api/shop/media/$key?size=l").andReturn().response.contentAsByteArray.size)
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
