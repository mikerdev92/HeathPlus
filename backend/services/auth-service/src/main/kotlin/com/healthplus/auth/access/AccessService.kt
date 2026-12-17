package com.healthplus.auth.access

import com.healthplus.auth.client.AuditClient
import com.healthplus.auth.client.AuditRecord
import com.healthplus.auth.client.CreateUserRequest
import com.healthplus.auth.client.UserClient
import com.healthplus.auth.domain.Credential
import com.healthplus.auth.domain.CredentialRepository
import com.healthplus.auth.domain.Role
import com.healthplus.common.error.ApiException
import feign.FeignException
import org.slf4j.LoggerFactory
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** Admin-website access of an account: OPERATOR, ADMIN (which includes everything OPERATOR may do), or none. */
enum class AccessLevel { NONE, OPERATOR, ADMIN }

data class AccessView(
    val userId: Long,
    val email: String?,
    val cid: String?,
    val netId: String?,
    val level: AccessLevel,
    val enabled: Boolean,
) {
    companion object {
        fun of(c: Credential) = AccessView(c.userId, c.email, c.cid, c.netId, levelOf(c.roleList()), c.enabled)
    }
}

fun levelOf(roles: Collection<String>): AccessLevel = when {
    Role.ADMIN.name in roles -> AccessLevel.ADMIN
    Role.OPERATOR.name in roles -> AccessLevel.OPERATOR
    else -> AccessLevel.NONE
}

data class NewStaffAccount(val email: String, val displayName: String, val password: String, val level: AccessLevel, val locale: String?)

/**
 * Grants and removes admin-website access. Roles live only here (in the JWT from the next sign-in or token
 * refresh, so a change reaches a signed-in person within one access-token lifetime).
 */
@Service
class AccessService(
    private val credentials: CredentialRepository,
    private val users: UserClient,
    private val encoder: PasswordEncoder,
    private val audit: AuditClient,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional(readOnly = true)
    fun of(userIds: Collection<Long>): List<AccessView> =
        if (userIds.isEmpty()) emptyList() else credentials.findByUserIdIn(userIds).map(AccessView::of)

    @Transactional(readOnly = true)
    fun staff(): List<AccessView> = credentials.findStaff().map(AccessView::of)

    /** Sets [userId]'s access to [level]. Nobody changes their own; the last admin keeps theirs. */
    @Transactional
    fun set(actorId: Long?, userId: Long, level: AccessLevel): Pair<AccessView, AccessLevel> {
        if (actorId == userId) throw ApiException.conflict("OWN_ACCESS", "You cannot change your own access")
        val staff = credentials.lockStaff()
        val credential = staff.firstOrNull { it.userId == userId }
            ?: credentials.findByUserId(userId)
            ?: throw ApiException.notFound("Account")
        val before = levelOf(credential.roleList())
        if (before == level) return AccessView.of(credential) to before
        val otherAdmins = staff.count { it.userId != userId && it.enabled && levelOf(it.roleList()) == AccessLevel.ADMIN }
        if (before == AccessLevel.ADMIN && otherAdmins == 0) {
            throw ApiException.conflict("LAST_ADMIN", "At least one admin must remain")
        }
        credential.roles = rolesFor(credential, level)
        credentials.saveAndFlush(credential)
        log.info("Access of user {} changed {} -> {} by user {}", userId, before, level, actorId)
        return AccessView.of(credential) to before
    }

    /** A new staff account that signs in to the admin website with email + password. */
    @Transactional
    fun create(n: NewStaffAccount): AccessView {
        if (n.level == AccessLevel.NONE) throw ApiException.badRequest("VALIDATION_FAILED", "level must be OPERATOR or ADMIN")
        val email = n.email.trim().lowercase()
        if (credentials.findByEmailIgnoreCase(email) != null) throw ApiException.conflict("EMAIL_TAKEN", "Email already registered")
        val user = try {
            users.create(CreateUserRequest(email = email, displayName = n.displayName.trim(), locale = n.locale))
        } catch (e: RuntimeException) {
            // The Feign circuit breaker may wrap the HTTP error.
            val cause = generateSequence<Throwable>(e) { it.cause }.firstOrNull { it is FeignException } as FeignException?
            if (cause?.status() == 409) throw ApiException.conflict("EMAIL_TAKEN", "Email already registered")
            if (cause?.status() == 400) throw ApiException.badRequest("VALIDATION_FAILED", "The account details are not valid")
            throw ApiException(503, "SERVICE_UNAVAILABLE", "Cannot create the account right now; try again")
        }
        val saved = credentials.saveAndFlush(
            Credential(userId = user.id, email = email, passwordHash = encoder.encode(n.password), roles = n.level.name),
        )
        return AccessView.of(saved)
    }

    /** Best effort: the change is made either way; a missing audit line is logged. */
    fun record(actorId: Long?, actorRoles: String, action: String, userId: Long, detail: String) {
        try {
            audit.record(AuditRecord(actorId, actorRoles, action, "Account", userId.toString(), detail))
        } catch (e: Exception) {
            log.error("Audit write failed: {} user {} ({})", action, userId, detail, e)
        }
    }

    /** App users keep USER (their store side); email staff accounts have only their staff role, or USER without one. */
    private fun rolesFor(c: Credential, level: AccessLevel): String {
        val base = if (c.cid != null || Role.USER.name in c.roleList()) listOf(Role.USER.name) else emptyList()
        val staffRole = if (level == AccessLevel.NONE) emptyList() else listOf(level.name)
        return (base + staffRole).ifEmpty { listOf(Role.USER.name) }.joinToString(",")
    }
}
