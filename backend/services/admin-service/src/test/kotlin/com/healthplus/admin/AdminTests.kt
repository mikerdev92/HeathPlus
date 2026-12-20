package com.healthplus.admin

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.request
import java.time.Instant
import kotlin.test.assertEquals

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminTests {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate

    @BeforeEach
    fun clean() {
        jdbc.execute("DELETE FROM audit_log")
        jdbc.update(
            "UPDATE platform_settings SET default_locale = 'zh-CN', maintenance_mode = 0, maintenance_message = NULL, low_stock_threshold = 5, " +
                "products_permitted_default = 500, order_process_hours = 24",
        )
    }

    private fun call(method: HttpMethod, path: String, user: Long? = 1, roles: String = "ADMIN", body: Any? = null): ResultActionsDsl =
        mvc.request(method, path) {
            user?.let { header("X-User-Id", it); header("X-User-Roles", roles) }
            body?.let { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(it) }
        }

    private val settings = mapOf(
        "defaultLocale" to "en", "maintenanceMode" to true, "maintenanceMessage" to " Back at 6 ", "lowStockThreshold" to 10,
        "productsPermittedDefault" to 300,
    )

    @Test
    fun `settings - staff read them, only admins change them, the app and the other services see them`() {
        call(HttpMethod.GET, "/api/admin/settings", roles = "OPERATOR").andExpect { status { isOk() }; jsonPath("$.data.orderProcessHours") { value(24) } }
        call(HttpMethod.GET, "/api/admin/settings", roles = "USER").andExpect { status { isForbidden() } }
        call(HttpMethod.PUT, "/api/admin/settings", 2, "OPERATOR", settings).andExpect { status { isForbidden() } }
        call(HttpMethod.PUT, "/api/admin/settings", body = settings + ("orderProcessHours" to 0)).andExpect { status { isBadRequest() } }
        call(HttpMethod.PUT, "/api/admin/settings", body = settings + ("defaultLocale" to "fr")).andExpect { status { isBadRequest() } }
        call(HttpMethod.PUT, "/api/admin/settings", body = settings + ("orderProcessHours" to 8)).andExpect {
            status { isOk() }
            jsonPath("$.data.maintenanceMode") { value(true) }
            jsonPath("$.data.maintenanceMessage") { value("Back at 6") }
            jsonPath("$.data.orderProcessHours") { value(8) }
            jsonPath("$.data.updatedBy") { value(1) }
        }
        // Left out, the processing hours stay as they are (older admin panels).
        call(HttpMethod.PUT, "/api/admin/settings", body = settings).andExpect { jsonPath("$.data.orderProcessHours") { value(8) } }

        call(HttpMethod.GET, "/api/shop/config", 5, "USER").andExpect {
            status { isOk() }
            jsonPath("$.data.defaultLocale") { value("en") }
            jsonPath("$.data.maintenanceMessage") { value("Back at 6") }
        }
        call(HttpMethod.GET, "/api/shop/config", null).andExpect { status { isUnauthorized() } }
        mvc.get("/internal/settings/maintenance").andExpect { status { isOk() }; jsonPath("$.success") { value(true) }; jsonPath("$.data") { value(true) } }
        mvc.get("/internal/settings").andExpect { jsonPath("$.data.lowStockThreshold") { value(10) }; jsonPath("$.data.productsPermittedDefault") { value(300) } }

        val actions = jdbc.queryForList("SELECT action FROM audit_log", String::class.java)
        assertEquals(listOf("SETTINGS_UPDATE", "SETTINGS_UPDATE"), actions)
    }

    @Test
    fun `FAQ - the app reads it, staff edit it, only admins delete`() {
        call(HttpMethod.GET, "/api/shop/faq", 5, "USER").andExpect { status { isOk() }; jsonPath("$.data.length()") { value(34) } }
        val body = mapOf("type" to "ACCOUNT", "question" to " How? ", "answer" to "Like this.", "link" to "SETTINGS", "position" to 9)
        call(HttpMethod.POST, "/api/admin/faq", 5, "USER", body).andExpect { status { isForbidden() } }
        call(HttpMethod.POST, "/api/admin/faq", body = body + ("link" to "NOWHERE")).andExpect { status { isBadRequest() } }
        val id = json.readTree(
            call(HttpMethod.POST, "/api/admin/faq", 2, "OPERATOR", body).andExpect { status { isCreated() } }.andReturn().response.contentAsString,
        )["data"]["id"].asLong()
        call(HttpMethod.GET, "/api/shop/faq", 5, "USER").andExpect {
            jsonPath("$.data.length()") { value(35) }
            jsonPath("$.data[?(@.id == $id)].question") { value("How?") }
        }
        call(HttpMethod.PUT, "/api/admin/faq/$id", 2, "OPERATOR", body + ("answer" to "Like that.")).andExpect { jsonPath("$.data.answer") { value("Like that.") } }
        call(HttpMethod.DELETE, "/api/admin/faq/$id", 2, "OPERATOR").andExpect { status { isForbidden() } }
        call(HttpMethod.DELETE, "/api/admin/faq/$id").andExpect { status { isOk() } }
        call(HttpMethod.DELETE, "/api/admin/faq/$id").andExpect { status { isNotFound() } }
        call(HttpMethod.GET, "/api/admin/faq", 2, "OPERATOR").andExpect { jsonPath("$.data.length()") { value(34) } }
        assertEquals(listOf("FAQ_SAVE", "FAQ_SAVE", "FAQ_DELETE"), jdbc.queryForList("SELECT action FROM audit_log ORDER BY id", String::class.java))
    }

    private fun entry(eventId: String, action: String, shopId: Long?, at: Instant, entityType: String = "Shop") = mapOf(
        "eventId" to eventId, "actorId" to 7, "actorRoles" to "USER", "actorName" to "Wang Fang", "action" to action, "entityType" to entityType,
        "entityId" to "3", "shopId" to shopId, "detail" to "SUSPENDED Licence", "requestId" to "r1", "createdAt" to at,
    )

    @Test
    fun `audit - entries from shops-service are written once, and staff search the trail`() {
        val t = Instant.parse("2026-12-20T01:00:00Z")
        val batch = mapOf("entries" to listOf(entry("e1", "SHOP_STATUS", 3, t), entry("e2", "shop_status", 3, t.plusSeconds(60)), entry("e1", "SHOP_STATUS", 3, t)))
        mvc.request(HttpMethod.POST, "/internal/audit/entries") { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(batch) }
            .andExpect { status { isOk() }; jsonPath("$.data.written") { value(2) } }
        // A retry of the same batch writes nothing new.
        mvc.request(HttpMethod.POST, "/internal/audit/entries") { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(batch) }
            .andExpect { jsonPath("$.data.written") { value(0) } }
        val other = mapOf("entries" to listOf(entry("e3", "ACCESS_CHANGED", null, t.plusSeconds(120), "Account")))
        mvc.request(HttpMethod.POST, "/internal/audit/entries") { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(other) }
            .andExpect { jsonPath("$.data.written") { value(1) } }
        val bad = mapOf("entries" to listOf(entry("e4", "", 3, t)))
        mvc.request(HttpMethod.POST, "/internal/audit/entries") { contentType = MediaType.APPLICATION_JSON; content = json.writeValueAsString(bad) }
            .andExpect { status { isBadRequest() } }

        call(HttpMethod.GET, "/api/admin/audit", roles = "OPERATOR").andExpect {
            jsonPath("$.data.total") { value(3) }
            jsonPath("$.data.items[0].action") { value("ACCESS_CHANGED") }
        }
        call(HttpMethod.GET, "/api/admin/audit?action=shop_status&shopId=3").andExpect { jsonPath("$.data.total") { value(2) } }
        call(HttpMethod.GET, "/api/admin/audit?entityType=Account").andExpect { jsonPath("$.data.total") { value(1) } }
        call(HttpMethod.GET, "/api/admin/audit?from=2026-12-20T01:00:30Z&to=2026-12-20T01:01:30Z").andExpect {
            jsonPath("$.data.total") { value(1) }
            jsonPath("$.data.items[0].at") { value("2026-12-20T01:01:00Z") }
        }
        call(HttpMethod.GET, "/api/admin/audit?size=500").andExpect { status { isBadRequest() } }
        call(HttpMethod.GET, "/api/admin/audit", 5, "USER").andExpect { status { isForbidden() } }
    }
}
