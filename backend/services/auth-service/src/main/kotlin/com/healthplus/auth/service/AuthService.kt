package com.healthplus.auth.service

import com.healthplus.auth.client.CreateUserRequest
import com.healthplus.auth.client.UserClient
import com.healthplus.auth.domain.Credential
import com.healthplus.auth.domain.CredentialRepository
import com.healthplus.common.error.ApiException
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class AuthService(
    private val credentials: CredentialRepository,
    private val users: UserClient,
    private val encoder: PasswordEncoder,
    private val tokens: TokenService,
) {

    @Transactional
    fun register(email: String, password: String, displayName: String, locale: String?): TokenPair {
        if (credentials.findByEmailIgnoreCase(email) != null) {
            throw ApiException.conflict("EMAIL_TAKEN", "Email already registered")
        }
        // Profile lives in user-service; credentials stay here (separate data ownership).
        val user = users.create(CreateUserRequest(email, displayName, locale))
        val credential = credentials.save(
            Credential(userId = user.id, email = email.lowercase(), passwordHash = encoder.encode(password)),
        )
        return tokens.issue(credential)
    }

    @Transactional(readOnly = true)
    fun login(email: String, password: String): TokenPair {
        val credential = credentials.findByEmailIgnoreCase(email)
        if (credential == null || !credential.enabled || !encoder.matches(password, credential.passwordHash)) {
            throw ApiException.unauthorized("Invalid email or password")
        }
        return tokens.issue(credential)
    }

    @Transactional(readOnly = true)
    fun refresh(refreshToken: String): TokenPair {
        val userId = tokens.consumeRefresh(refreshToken) ?: throw ApiException.unauthorized("Refresh token expired")
        val credential = credentials.findByUserId(userId)
            ?.takeIf { it.enabled }
            ?: throw ApiException.unauthorized("Account disabled")
        return tokens.issue(credential)
    }

    fun logout(refreshToken: String) = tokens.revoke(refreshToken)
}
