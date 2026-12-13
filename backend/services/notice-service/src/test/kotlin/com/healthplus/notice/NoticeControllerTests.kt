package com.healthplus.notice

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.cache.CacheManager
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.test.assertEquals

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class NoticeControllerTests {

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var repository: NoticeRepository
    @Autowired lateinit var caches: CacheManager

    private val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)

    @BeforeEach
    fun clean() {
        repository.deleteAll()
        caches.getCache(NoticeService.CACHE)?.clear()
    }

    private fun create(title: String, publishedAt: Instant?, important: Boolean = false, roles: String = "ADMIN"): Long {
        val body = json.writeValueAsString(NoticeRequest(title, "Body of $title", important, publishedAt))
        val res = mvc.post("/api/admin/notices") {
            header("X-User-Roles", roles)
            contentType = MediaType.APPLICATION_JSON
            content = body
        }.andExpect { status { isCreated() } }.andReturn()
        return json.readTree(res.response.contentAsString)["data"]["id"].asLong()
    }

    @Test
    fun `app gets only published notices, newest first`() {
        create("Old", now.minus(2, ChronoUnit.DAYS))
        create("New", now.minus(1, ChronoUnit.HOURS), important = true)
        create("Draft", null)
        create("Scheduled", now.plus(1, ChronoUnit.DAYS))

        mvc.get("/api/notices").andExpect {
            status { isOk() }
            jsonPath("$.success") { value(true) }
            jsonPath("$.data.length()") { value(2) }
            jsonPath("$.data[0].title") { value("New") }
            jsonPath("$.data[0].important") { value(true) }
            jsonPath("$.data[0].publishedAt") { value(now.minus(1, ChronoUnit.HOURS).toString()) }
            jsonPath("$.data[1].title") { value("Old") }
        }
    }

    @Test
    fun `admin changes evict the cached list`() {
        val id = create("First", now.minus(1, ChronoUnit.HOURS))
        mvc.get("/api/notices").andExpect { jsonPath("$.data.length()") { value(1) } }

        create("Second", now.minus(1, ChronoUnit.MINUTES))
        mvc.get("/api/notices").andExpect { jsonPath("$.data.length()") { value(2) } }

        mvc.put("/api/admin/notices/$id") {
            header("X-User-Roles", "OPERATOR")
            contentType = MediaType.APPLICATION_JSON
            content = json.writeValueAsString(NoticeRequest("First (edited)", "x", true, now.minus(1, ChronoUnit.HOURS)))
        }.andExpect { status { isOk() }; jsonPath("$.data.status") { value("PUBLISHED") } }
        mvc.get("/api/notices").andExpect { jsonPath("$.data[1].title") { value("First (edited)") } }

        mvc.delete("/api/admin/notices/$id") { header("X-User-Roles", "ADMIN") }.andExpect { status { isOk() } }
        mvc.get("/api/notices").andExpect { jsonPath("$.data.length()") { value(1) } }
    }

    @Test
    fun `admin list shows drafts and scheduled with status`() {
        create("Draft", null)
        create("Scheduled", now.plus(1, ChronoUnit.DAYS))
        mvc.get("/api/admin/notices") { header("X-User-Roles", "OPERATOR") }.andExpect {
            status { isOk() }
            jsonPath("$.data.total") { value(2) }
            jsonPath("$.data.items[0].status") { value("SCHEDULED") }
            jsonPath("$.data.items[1].status") { value("DRAFT") }
        }
    }

    @Test
    fun `admin endpoints need ADMIN or OPERATOR`() {
        mvc.post("/api/admin/notices") {
            header("X-User-Roles", "USER")
            contentType = MediaType.APPLICATION_JSON
            content = json.writeValueAsString(NoticeRequest("t", "b"))
        }.andExpect { status { isForbidden() } }
        mvc.delete("/api/admin/notices/1").andExpect { status { isForbidden() } }
        assertEquals(0, repository.count())
    }

    @Test
    fun `validation and missing notices`() {
        mvc.post("/api/admin/notices") {
            header("X-User-Roles", "ADMIN")
            contentType = MediaType.APPLICATION_JSON
            content = """{"title":"","body":"b"}"""
        }.andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("VALIDATION_FAILED") } }
        mvc.delete("/api/admin/notices/999999") { header("X-User-Roles", "ADMIN") }
            .andExpect { status { isNotFound() } }
    }
}
