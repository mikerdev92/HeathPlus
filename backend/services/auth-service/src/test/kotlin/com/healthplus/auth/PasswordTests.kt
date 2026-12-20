package com.healthplus.auth

import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.auth.client.AuditClient
import com.healthplus.auth.client.AuditRecord
import com.healthplus.auth.client.UserClient
import com.healthplus.auth.client.UserDto
import com.healthplus.auth.domain.Credential
import com.healthplus.auth.domain.CredentialRepository
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.mock.mockito.MockBean
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.ValueOperations
import org.springframework.http.MediaType
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Password change (own) and reset (admin): the new password works, the old one and every other sign-in stop. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PasswordTests {

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var credentials: CredentialRepository
    @Autowired lateinit var encoder: PasswordEncoder
    @Autowired lateinit var json: ObjectMapper
    @MockBean lateinit var users: UserClient
    @MockBean lateinit var audit: AuditClient
    @MockBean lateinit var redis: StringRedisTemplate

    /** Redis, in memory. */
    private val store = mutableMapOf<String, String>()
    private val audited = mutableListOf<AuditRecord>()

    @BeforeEach
    fun setUp() {
        credentials.deleteAll()
        @Suppress("UNCHECKED_CAST")
        val ops = Mockito.mock(ValueOperations::class.java) as ValueOperations<String, String>
        Mockito.doReturn(ops).`when`(redis).opsForValue()
        Mockito.doAnswer { store[it.getArgument(0)] = it.getArgument(1); null }
            .`when`(ops).set(Mockito.anyString(), Mockito.anyString(), Mockito.any(Duration::class.java) ?: Duration.ZERO)
        Mockito.doAnswer { store[it.getArgument(0)] }.`when`(ops).get(Mockito.anyString())
        Mockito.doAnswer { store.remove(it.getArgument<String>(0)) }.`when`(ops).getAndDelete(Mockito.anyString())
        Mockito.doAnswer {
            val k = it.getArgument<String>(0)
            ((store[k]?.toLong() ?: 0L) + 1).also { n -> store[k] = n.toString() }
        }.`when`(ops).increment(Mockito.anyString())
        Mockito.doAnswer { UserDto(it.getArgument(0), null, null, null, "X", "en", "ACTIVE") }.`when`(users).get(Mockito.anyLong())
        Mockito.doAnswer { audited += it.getArgument<AuditRecord>(0); null }
            .`when`(audit).record(Mockito.any(AuditRecord::class.java) ?: AuditRecord(null, "", "", "", null, null))
        credentials.saveAndFlush(Credential(userId = 1, email = "root@hp.local", passwordHash = encoder.encode("admin-pass-1"), roles = "ADMIN"))
        credentials.saveAndFlush(Credential(userId = 30, cid = "P30", netId = "user30", passwordHash = encoder.encode("old-pass-1")))
    }

    @AfterEach
    fun cleanUp() = credentials.deleteAll()

    private fun login(password: String) = mvc.post("/api/auth/sessions") {
        contentType = MediaType.APPLICATION_JSON
        content = """{"cid":"P30","netId":"user30","password":"$password"}"""
    }

    private fun refreshToken(password: String): String =
        json.readTree(login(password).andExpect { status { isOk() } }.andReturn().response.contentAsString)["data"]["refreshToken"].asText()

    private fun refresh(token: String) = mvc.post("/api/auth/sessions/actions/refresh") {
        contentType = MediaType.APPLICATION_JSON
        content = """{"refreshToken":"$token"}"""
    }

    private fun change(current: String, next: String, confirm: String = next, userId: Long? = 30) = mvc.put("/api/auth/password") {
        userId?.let { header("X-User-Id", it.toString()) }
        header("X-User-Roles", "USER")
        contentType = MediaType.APPLICATION_JSON
        content = """{"currentPassword":"$current","newPassword":"$next","newPasswordConfirm":"$confirm"}"""
    }

    @Test
    fun `a user changes their own password and their other sign-ins end`() {
        val otherDevice = refreshToken("old-pass-1")
        change("wrong-pass", "new-pass-22").andExpect { status { isBadRequest() }; jsonPath("$.error.code") { value("WRONG_PASSWORD") } }
        change("old-pass-1", "old-pass-1").andExpect { jsonPath("$.error.code") { value("SAME_PASSWORD") } }
        change("old-pass-1", "short").andExpect { status { isBadRequest() } }
        change("old-pass-1", "new-pass-22", confirm = "new-pass-23").andExpect { status { isBadRequest() } }
        change("old-pass-1", "new-pass-22", userId = null).andExpect { status { isUnauthorized() } }

        val result = change("old-pass-1", "new-pass-22").andExpect { status { isOk() } }.andReturn().response.contentAsString
        val thisDevice = json.readTree(result)["data"]["refreshToken"].asText()

        login("old-pass-1").andExpect { status { isUnauthorized() } }
        login("new-pass-22").andExpect { status { isOk() } }
        refresh(otherDevice).andExpect { status { isUnauthorized() } }
        refresh(thisDevice).andExpect { status { isOk() } }
        assertEquals(listOf("PASSWORD_CHANGED"), audited.map { it.action })
    }

    @Test
    fun `only an admin resets someone's password`() {
        val signedIn = refreshToken("old-pass-1")
        fun reset(roles: String, password: String = "reset-pass-9") = mvc.put("/api/admin/access/30/password") {
            header("X-User-Id", "1")
            header("X-User-Roles", roles)
            contentType = MediaType.APPLICATION_JSON
            content = """{"password":"$password"}"""
        }
        reset("OPERATOR").andExpect { status { isForbidden() } }
        reset("ADMIN", "short").andExpect { status { isBadRequest() } }
        login("old-pass-1").andExpect { status { isOk() } }

        reset("ADMIN").andExpect { status { isOk() } }
        login("old-pass-1").andExpect { status { isUnauthorized() } }
        login("reset-pass-9").andExpect { status { isOk() } }
        refresh(signedIn).andExpect { status { isUnauthorized() } }
        val entry = audited.single()
        assertEquals("PASSWORD_RESET", entry.action)
        assertTrue(entry.detail.orEmpty().contains("administrator") && !entry.detail.orEmpty().contains("reset-pass-9"))
        mvc.put("/api/admin/access/999/password") {
            header("X-User-Roles", "ADMIN"); contentType = MediaType.APPLICATION_JSON; content = """{"password":"reset-pass-9"}"""
        }.andExpect { status { isNotFound() } }
    }
}
