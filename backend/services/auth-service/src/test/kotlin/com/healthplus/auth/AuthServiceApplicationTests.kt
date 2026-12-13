package com.healthplus.auth

import com.healthplus.auth.domain.Credential
import com.healthplus.auth.domain.CredentialRepository
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import kotlin.test.assertEquals

@SpringBootTest
@ActiveProfiles("test")
class AuthServiceApplicationTests {

    @Autowired
    lateinit var credentials: CredentialRepository

    @Test
    fun `stores and finds credentials case-insensitively`() {
        credentials.save(Credential(userId = 1, email = "carol@example.com", passwordHash = "x", roles = "USER,ADMIN"))

        val found = credentials.findByEmailIgnoreCase("CAROL@example.com")
        assertEquals(listOf("USER", "ADMIN"), found?.roleList())
    }
}
