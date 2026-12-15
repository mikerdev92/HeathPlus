package com.healthplus.auth.service

import com.healthplus.auth.client.CreateUserRequest
import com.healthplus.auth.client.UserClient
import com.healthplus.auth.domain.Credential
import com.healthplus.auth.domain.CredentialRepository
import com.healthplus.common.error.ApiException
import org.springframework.security.crypto.password.PasswordEncoder
import feign.FeignException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate

data class Registration(
    val cid: String,
    val mobile: String,
    val name: String,
    val gender: String,
    val birthday: LocalDate,
    val job: String,
    val netId: String,
    val password: String,
    val locale: String?,
)

@Service
class AuthService(
    private val credentials: CredentialRepository,
    private val users: UserClient,
    private val encoder: PasswordEncoder,
    private val tokens: TokenService,
) {
    // Hash of a random password: lets failed lookups cost the same as a wrong password (no account probing by timing).
    private val dummyHash = encoder.encode("dummy-password-for-timing")

    @Transactional
    fun register(r: Registration): TokenPair {
        val cid = r.cid.uppercase()
        val netId = r.netId.lowercase()
        if (credentials.existsByCid(cid)) {
            throw ApiException.conflict("CID_ALREADY_REGISTERED", "An account already exists for this CID")
        }
        if (credentials.existsByNetIdIgnoreCase(netId)) {
            throw ApiException.conflict("NET_ID_TAKEN", "This Net ID is already in use")
        }
        // Profile lives in user-service, which also checks the CID was issued and marks it used.
        val user = users.create(
            CreateUserRequest(
                displayName = r.name, locale = r.locale, cid = cid, netId = netId, mobile = r.mobile,
                gender = r.gender, birthday = r.birthday, job = r.job,
            ),
        )
        val credential = credentials.save(
            Credential(userId = user.id, cid = cid, netId = netId, passwordHash = encoder.encode(r.password)),
        )
        return tokens.issue(credential)
    }

    /** App sign-in: the CID, the Net ID registered with it and the password must all match. */
    @Transactional(readOnly = true)
    fun loginWithCid(cid: String, netId: String, password: String): TokenPair {
        val credential = credentials.findByCid(cid.uppercase())?.takeIf { it.netId.equals(netId, ignoreCase = true) }
        return verify(credential, password, "Invalid CID, Net ID or password")
    }

    /** Staff sign-in (admin panel). */
    @Transactional(readOnly = true)
    fun login(email: String, password: String): TokenPair =
        verify(credentials.findByEmailIgnoreCase(email), password, "Invalid email or password")

    private fun verify(credential: Credential?, password: String, message: String): TokenPair {
        val matches = encoder.matches(password, credential?.passwordHash ?: dummyHash)
        if (credential == null || !credential.enabled || !matches) {
            throw ApiException(401, "INVALID_CREDENTIALS", message)
        }
        ensureActive(credential.userId)
        return tokens.issue(credential)
    }

    /**
     * Admins disable accounts in user-service (the profile's status). Sign-in and token refresh check it, so a
     * disabled user is locked out at their next sign-in or refresh (at most one access-token lifetime).
     */
    private fun ensureActive(userId: Long) {
        val status = try {
            users.get(userId).status
        } catch (e: FeignException.NotFound) {
            null
        } catch (e: FeignException) {
            throw ApiException(503, "SERVICE_UNAVAILABLE", "Sign-in is temporarily unavailable. Please try again.")
        }
        if (status != "ACTIVE") throw ApiException(401, "ACCOUNT_DISABLED", "This account is disabled")
    }

    @Transactional(readOnly = true)
    fun refresh(refreshToken: String): TokenPair {
        val userId = tokens.consumeRefresh(refreshToken) ?: throw ApiException.unauthorized("Refresh token expired")
        val credential = credentials.findByUserId(userId)
            ?.takeIf { it.enabled }
            ?: throw ApiException.unauthorized("Account disabled")
        ensureActive(credential.userId)
        return tokens.issue(credential)
    }

    fun logout(refreshToken: String) = tokens.revoke(refreshToken)
}
