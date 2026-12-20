package com.healthplus.shops

import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.shops.domain.ShopRepository
import com.healthplus.shops.domain.ShopStatus
import com.healthplus.shops.shop.UserClient
import com.healthplus.shops.shop.UserDto
import com.healthplus.shops.stats.StatisticsRelay
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.mock.mockito.MockBean
import org.springframework.cache.CacheManager
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.transaction.support.TransactionTemplate
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What shops-service gives statistics-service: every shop change through the outbox, and what waits for review. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StatisticsLinkTests {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var caches: CacheManager
    @Autowired lateinit var shops: ShopRepository
    @Autowired lateinit var relay: StatisticsRelay
    @Autowired lateinit var tx: TransactionTemplate

    @MockBean lateinit var users: UserClient
    @MockBean lateinit var notifications: com.healthplus.shops.notify.NotificationClient

    private val owner = 6201L

    @BeforeEach
    fun clean() {
        (WAREHOUSE_TABLES + FEATURE_TABLES + listOf("outbox_events", "audit_log", "staff", "shop_roles", "shops")).forEach { jdbc.execute("DELETE FROM $it") }
        caches.cacheNames.forEach { caches.getCache(it)?.clear() }
        `when`(users.get(anyLong())).thenAnswer { UserDto(it.getArgument(0), "Wang Fang", "19912345678", "ACTIVE") }
    }

    private fun shopIds(): List<Long> = jdbc.queryForList("SELECT body FROM outbox_events ORDER BY id", String::class.java)
        .map { json.readTree(it)["id"].asLong() }

    @Test
    fun `opening, changing and deleting a shop are recorded for statistics-service in the same transaction`() {
        val id = mvc.get("/api/shop/me") { header("X-User-Id", owner); header("X-User-Roles", "USER") }
            .andExpect { status { isOk() } }.andReturn().response.contentAsString.let { json.readTree(it)["data"]["id"].asLong() }
        assertEquals(listOf(id), shopIds())

        tx.executeWithoutResult { shops.findById(id).get().apply { name = "Renamed"; status = ShopStatus.SUSPENDED } }
        assertEquals(listOf(id, id), shopIds())
        val snapshot = tx.execute { relay.snapshots(listOf(id)) }!!.single()
        assertEquals("Renamed", snapshot.name)
        assertEquals("SUSPENDED", snapshot.status)
        assertEquals(owner, snapshot.ownerUserId)

        // A change that rolls back leaves nothing behind.
        runCatching { tx.executeWithoutResult { shops.findById(id).get().name = "Never"; shops.flush(); throw IllegalStateException("rollback") } }
        assertEquals(2, shopIds().size)

        tx.executeWithoutResult { shops.deleteById(id) }
        assertEquals(3, shopIds().size)
        assertTrue(tx.execute { relay.snapshots(listOf(id)) }!!.single().deleted)
    }

    @Test
    fun `statistics-service reads what waits for the Administration Department`() {
        // Suggestion Box messages are counted by notification-service, change requests here.
        `when`(notifications.pendingMessages(null)).thenReturn(4L)
        `when`(notifications.pendingMessages(1L)).thenReturn(1L)
        mvc.get("/internal/admin/pending").andExpect {
            status { isOk() }
            jsonPath("$.data.messages") { value(4) }
            jsonPath("$.data.changes") { value(0) }
        }
        mvc.get("/internal/admin/pending?shopId=1").andExpect { status { isOk() }; jsonPath("$.data.messages") { value(1) } }
        `when`(notifications.pendingMessages(1L)).thenThrow(RuntimeException("down"))
        mvc.get("/internal/admin/pending?shopId=1").andExpect { status { isServiceUnavailable() } }
    }
}
