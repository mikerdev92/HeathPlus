package com.healthplus.auth

import com.healthplus.auth.client.AuditClient
import com.healthplus.auth.client.AuditRecord
import com.healthplus.auth.client.CreateUserRequest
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
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Admin website → Users / Roles: granting and removing ADMIN / OPERATOR. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminAccessTests {

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var credentials: CredentialRepository
    @MockBean lateinit var users: UserClient
    @MockBean lateinit var audit: AuditClient
    @MockBean lateinit var redis: StringRedisTemplate

    private val ids = AtomicLong(5000)
    private val audited = mutableListOf<AuditRecord>()

    @BeforeEach
    fun setUp() {
        credentials.deleteAll()
        @Suppress("UNCHECKED_CAST")
        val ops = Mockito.mock(ValueOperations::class.java) as ValueOperations<String, String>
        Mockito.doReturn(ops).`when`(redis).opsForValue()
        Mockito.doAnswer {
            val r = it.getArgument<CreateUserRequest>(0)
            UserDto(ids.incrementAndGet(), r.email, null, null, r.displayName, "en", "ACTIVE")
        }.`when`(users).create(Mockito.any(CreateUserRequest::class.java) ?: CreateUserRequest(displayName = "", locale = null))
        Mockito.doAnswer { UserDto(it.getArgument(0), null, null, null, "X", "en", "ACTIVE") }.`when`(users).get(Mockito.anyLong())
        Mockito.doAnswer { audited += it.getArgument<AuditRecord>(0); null }
            .`when`(audit).record(Mockito.any(AuditRecord::class.java) ?: AuditRecord(null, "", "", "", null, null))
    }

    /** The in-memory database is shared with the other test classes. */
    @AfterEach
    fun cleanUp() = credentials.deleteAll()

    private fun account(userId: Long, roles: String, cid: String? = null, email: String? = null) =
        credentials.saveAndFlush(Credential(userId = userId, email = email, cid = cid, netId = cid?.lowercase(), passwordHash = "x", roles = roles))

    private fun setAccess(userId: Long, level: String, actor: Long = 1, roles: String = "ADMIN") = mvc.put("/api/admin/access/$userId") {
        header("X-User-Id", actor.toString())
        header("X-User-Roles", roles)
        contentType = MediaType.APPLICATION_JSON
        content = """{"level":"$level"}"""
    }

    @Test
    fun `an admin makes an app user an operator and takes it back`() {
        account(1, "ADMIN", email = "root@hp.local")
        account(20, "USER", cid = "A20")
        setAccess(20, "OPERATOR").andExpect { status { isOk() }; jsonPath("$.data.level") { value("OPERATOR") } }
        assertEquals("USER,OPERATOR", credentials.findByUserId(20)!!.roles)
        setAccess(20, "ADMIN").andExpect { jsonPath("$.data.level") { value("ADMIN") } }
        assertEquals("USER,ADMIN", credentials.findByUserId(20)!!.roles)
        setAccess(20, "NONE").andExpect { jsonPath("$.data.level") { value("NONE") } }
        assertEquals("USER", credentials.findByUserId(20)!!.roles)
        assertEquals(listOf("NONE -> OPERATOR", "OPERATOR -> ADMIN", "ADMIN -> NONE"), audited.map { it.detail })
        assertTrue(audited.all { it.action == "ACCESS_CHANGED" && it.entityId == "20" && it.actorId == 1L })
    }

    @Test
    fun `operators may look but not change access`() {
        account(1, "ADMIN", email = "root@hp.local")
        account(2, "OPERATOR", email = "op@hp.local")
        account(20, "USER", cid = "A20")
        mvc.get("/api/admin/access?userIds=1,2,20") { header("X-User-Roles", "OPERATOR") }.andExpect {
            status { isOk() }
            jsonPath("$.data.length()") { value(3) }
        }
        mvc.get("/api/admin/access/staff") { header("X-User-Roles", "OPERATOR") }.andExpect { jsonPath("$.data.length()") { value(2) } }
        setAccess(20, "OPERATOR", actor = 2, roles = "OPERATOR").andExpect { status { isForbidden() } }
        mvc.get("/api/admin/access/staff") { header("X-User-Roles", "USER") }.andExpect { status { isForbidden() } }
    }

    @Test
    fun `nobody changes their own access and the last admin stays`() {
        account(1, "ADMIN", email = "root@hp.local")
        account(2, "ADMIN", email = "second@hp.local")
        setAccess(1, "NONE", actor = 1).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("OWN_ACCESS") } }
        setAccess(2, "OPERATOR", actor = 1).andExpect { status { isOk() } }
        // Only user 1 is an admin now: another admin-role caller cannot remove it.
        setAccess(1, "OPERATOR", actor = 99).andExpect { status { isConflict() }; jsonPath("$.error.code") { value("LAST_ADMIN") } }
        assertEquals("ADMIN", credentials.findByUserId(1)!!.roles)
    }

    @Test
    fun `an admin creates a staff account that signs in with email`() {
        account(1, "ADMIN", email = "root@hp.local")
        val body = """{"email":"New.Op@HP.local","displayName":"New Operator","password":"Secret123","level":"OPERATOR","locale":"zh-CN"}"""
        mvc.post("/api/admin/access/accounts") {
            header("X-User-Id", "1"); header("X-User-Roles", "ADMIN")
            contentType = MediaType.APPLICATION_JSON; content = body
        }.andExpect { status { isCreated() }; jsonPath("$.data.level") { value("OPERATOR") }; jsonPath("$.data.email") { value("new.op@hp.local") } }
        mvc.post("/api/auth/sessions") {
            contentType = MediaType.APPLICATION_JSON; content = """{"email":"new.op@hp.local","password":"Secret123"}"""
        }.andExpect { status { isOk() }; jsonPath("$.data.accessToken") { exists() } }
        mvc.post("/api/admin/access/accounts") {
            header("X-User-Id", "1"); header("X-User-Roles", "ADMIN")
            contentType = MediaType.APPLICATION_JSON; content = body
        }.andExpect { status { isConflict() }; jsonPath("$.error.code") { value("EMAIL_TAKEN") } }
        mvc.post("/api/admin/access/accounts") {
            header("X-User-Id", "1"); header("X-User-Roles", "OPERATOR")
            contentType = MediaType.APPLICATION_JSON; content = body.replace("New.Op", "other")
        }.andExpect { status { isForbidden() } }
        assertEquals("STAFF_ACCOUNT_CREATED", audited.single().action)
    }

    @Test
    fun `the change works even when the audit log is unreachable`() {
        account(1, "ADMIN", email = "root@hp.local")
        account(20, "USER", cid = "A20")
        Mockito.doThrow(RuntimeException("down")).`when`(audit).record(Mockito.any(AuditRecord::class.java) ?: AuditRecord(null, "", "", "", null, null))
        setAccess(20, "OPERATOR").andExpect { status { isOk() } }
    }
}
