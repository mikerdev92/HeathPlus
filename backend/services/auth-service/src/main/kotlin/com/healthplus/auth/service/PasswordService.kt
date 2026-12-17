package com.healthplus.auth.service

import com.healthplus.auth.access.AccessService
import com.healthplus.auth.domain.CredentialRepository
import com.healthplus.common.error.ApiException
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * Changing passwords: a signed-in user changes their own (current password required), an ADMIN resets anyone's.
 * Either way every other sign-in of that account ends, so a leaked password stops working everywhere.
 */
@Service
class PasswordService(
    private val credentials: CredentialRepository,
    private val encoder: PasswordEncoder,
    private val tokens: TokenService,
    private val access: AccessService,
) {
    /** The user's own change. Returns a fresh sign-in for the device that made it (the others are signed out). */
    @Transactional
    fun change(userId: Long, roles: String, current: String, next: String): TokenPair {
        val credential = credentials.findByUserId(userId)?.takeIf { it.enabled } ?: throw ApiException.unauthorized("Account disabled")
        if (!encoder.matches(current, credential.passwordHash)) {
            throw ApiException.badRequest("WRONG_PASSWORD", "The current password is wrong")
        }
        if (current == next) throw ApiException.badRequest("SAME_PASSWORD", "The new password must differ from the current one")
        credential.passwordHash = encoder.encode(next)
        credentials.saveAndFlush(credential)
        tokens.endAllSessions(userId)
        access.record(userId, roles, "PASSWORD_CHANGED", userId, "by the account holder")
        return tokens.issue(credential)
    }

    /** An admin sets a new password for [userId] (they forgot theirs, or it leaked). */
    @Transactional
    fun reset(actorId: Long?, actorRoles: String, userId: Long, next: String) {
        val credential = credentials.findByUserId(userId) ?: throw ApiException.notFound("Account")
        credential.passwordHash = encoder.encode(next)
        credentials.saveAndFlush(credential)
        tokens.endAllSessions(userId)
        // Never the password itself.
        access.record(actorId, actorRoles, "PASSWORD_RESET", userId, "by an administrator; signed out everywhere")
    }
}
