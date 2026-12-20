package com.healthplus.auth

import com.healthplus.auth.client.CreateUserRequest
import com.healthplus.auth.client.UserClient
import com.healthplus.auth.client.UserDto
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.ValueOperations
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import org.springframework.boot.test.mock.mockito.MockBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.assertEquals

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthControllerTests {

    @Autowired lateinit var mvc: MockMvc
    @MockBean lateinit var users: UserClient
    @MockBean lateinit var redis: StringRedisTemplate

    private val created = mutableListOf<CreateUserRequest>()

    @BeforeEach
    fun setUp() {
        @Suppress("UNCHECKED_CAST")
        val ops = Mockito.mock(ValueOperations::class.java) as ValueOperations<String, String>
        Mockito.doReturn(ops).`when`(redis).opsForValue()
        // Stands in for user-service and records what auth-service sent it.
        Mockito.doAnswer {
            val r = it.getArgument<CreateUserRequest>(0)
            created += r
            UserDto(ids.incrementAndGet(), null, r.cid, r.netId, r.displayName, "en", "ACTIVE")
        }.`when`(users).create(Mockito.any(CreateUserRequest::class.java) ?: CreateUserRequest(displayName = "", locale = null))
        Mockito.doAnswer { UserDto(it.getArgument(0), null, null, null, "Li Na", "en", if (it.getArgument<Long>(0) in disabled) "DISABLED" else "ACTIVE") }
            .`when`(users).get(Mockito.anyLong())
    }

    private val disabled = mutableSetOf<Long>()

    private fun registerBody(
        cid: String,
        netId: String,
        mobile: String = "19912345678",
        password: String = "Secret123",
        confirm: String = password,
    ) = """
        {"cid":"$cid","mobile":"$mobile","name":"Li Na","gender":"FEMALE","birthday":"1995-03-20",
         "job":"Nurse","netId":"$netId","password":"$password","passwordConfirm":"$confirm","locale":"zh-CN"}
    """.trimIndent()

    private fun register(body: String) = mvc.post("/api/auth/accounts") {
        contentType = MediaType.APPLICATION_JSON
        content = body
    }

    private fun login(body: String) = mvc.post("/api/auth/sessions") {
        contentType = MediaType.APPLICATION_JSON
        content = body
    }

    @Test
    fun `registers then logs in with CID, Net ID and password`() {
        register(registerBody("a100001", "lina")).andExpect {
            status { isCreated() }
            jsonPath("$.data.accessToken") { exists() }
        }
        val sent = created.single { it.netId == "lina" }
        assertEquals("A100001", sent.cid)
        assertEquals(LocalDate.of(1995, 3, 20), sent.birthday)

        login("""{"cid":"A100001","netId":"LiNa","password":"Secret123"}""").andExpect { status { isOk() } }
    }

    @Test
    fun `a user disabled by an admin cannot sign in`() {
        register(registerBody("A100009", "locked")).andExpect { status { isCreated() } }
        disabled += ids.get()

        login("""{"cid":"A100009","netId":"locked","password":"Secret123"}""").andExpect {
            status { isUnauthorized() }
            jsonPath("$.error.code") { value("ACCOUNT_DISABLED") }
        }
    }

    @Test
    fun `login fails when Net ID does not belong to the CID`() {
        register(registerBody("A100002", "owner")).andExpect { status { isCreated() } }

        login("""{"cid":"A100002","netId":"someoneelse","password":"Secret123"}""").andExpect {
            status { isUnauthorized() }
            jsonPath("$.error.code") { value("INVALID_CREDENTIALS") }
        }
        login("""{"cid":"A100002","netId":"owner","password":"wrong-pass"}""").andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `same CID cannot register twice`() {
        register(registerBody("A100003", "first")).andExpect { status { isCreated() } }
        register(registerBody("A100003", "second")).andExpect {
            status { isConflict() }
            jsonPath("$.error.code") { value("CID_ALREADY_REGISTERED") }
        }
    }

    @Test
    fun `mobile must start with 199 or 197 and have 11 digits`() {
        register(registerBody("A100004", "mob1", mobile = "19712345678")).andExpect { status { isCreated() } }
        listOf("18812345678", "1991234567", "199123456789", "19912345abc").forEach { bad ->
            register(registerBody("A100005", "mob2", mobile = bad)).andExpect {
                status { isBadRequest() }
                jsonPath("$.error.code") { value("VALIDATION_FAILED") }
            }
        }
    }

    @Test
    fun `password confirmation must match`() {
        register(registerBody("A100006", "pwuser", confirm = "Different1")).andExpect { status { isBadRequest() } }
    }

    private fun changeNetId(userId: Long, from: String, to: String) = mvc.put("/internal/credentials/$userId/net-id") {
        contentType = MediaType.APPLICATION_JSON
        content = """{"from":"$from","to":"$to"}"""
    }

    @Test
    fun `after an admin changes the Net ID only the new one signs in`() {
        register(registerBody("A100010", "oldnet")).andExpect { status { isCreated() } }
        val userId = ids.get()

        changeNetId(userId, "oldnet", "NewNet").andExpect { status { isOk() } }
        changeNetId(userId, "oldnet", "newnet").andExpect { status { isOk() } } // repeated: already done

        login("""{"cid":"A100010","netId":"newnet","password":"Secret123"}""").andExpect { status { isOk() } }
        login("""{"cid":"A100010","netId":"oldnet","password":"Secret123"}""").andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `a Net ID used by another account is refused`() {
        register(registerBody("A100011", "takenid")).andExpect { status { isCreated() } }
        register(registerBody("A100012", "otherid")).andExpect { status { isCreated() } }

        changeNetId(ids.get(), "otherid", "TAKENID").andExpect {
            status { isConflict() }
            jsonPath("$.error.code") { value("NET_ID_TAKEN") }
        }
        changeNetId(ids.get(), "wrongold", "fresh01").andExpect {
            status { isConflict() }
            jsonPath("$.error.code") { value("NET_ID_CHANGED") }
        }
        login("""{"cid":"A100012","netId":"otherid","password":"Secret123"}""").andExpect { status { isOk() } }
    }

    private companion object {
        /** User ids must stay unique across tests: the H2 database is shared by the Spring context. */
        val ids = AtomicLong(1000)
    }
}
