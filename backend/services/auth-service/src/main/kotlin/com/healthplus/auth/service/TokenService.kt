package com.healthplus.auth.service

import com.healthplus.auth.config.AuthProperties
import com.healthplus.auth.domain.Credential
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Service
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import java.util.Date

data class TokenPair(val accessToken: String, val refreshToken: String, val expiresIn: Long)

/**
 * Issues short-lived HS256 access tokens and opaque refresh tokens.
 * Refresh tokens live in Redis so they can be revoked and rotated.
 */
@Service
class TokenService(
    private val props: AuthProperties,
    private val redis: StringRedisTemplate,
) {
    private val key = Keys.hmacShaKeyFor(props.secret.toByteArray())
    private val random = SecureRandom()

    fun issue(credential: Credential): TokenPair {
        val now = Instant.now()
        val access = Jwts.builder()
            .issuer(props.issuer)
            .subject(credential.userId.toString())
            .claim("email", credential.email)
            .claim("cid", credential.cid)
            .claim("netId", credential.netId)
            .claim("roles", credential.roleList())
            .issuedAt(Date.from(now))
            .expiration(Date.from(now.plus(props.accessTtl)))
            .signWith(key, Jwts.SIG.HS256)
            .compact()

        val refresh = ByteArray(32).also(random::nextBytes).let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
        // "userId:generation": a password change raises the generation, which ends every earlier sign-in.
        redis.opsForValue().set(refreshKey(refresh), "${credential.userId}:${generation(credential.userId)}", props.refreshTtl)
        return TokenPair(access, refresh, props.accessTtl.seconds)
    }

    /**
     * Returns the user id and deletes the token (single use, rotated on every refresh); null when it expired or the
     * password changed since it was issued. Tokens from before generations existed hold the bare user id (generation 0).
     */
    fun consumeRefresh(refreshToken: String): Long? {
        val value = redis.opsForValue().getAndDelete(refreshKey(refreshToken)) ?: return null
        val userId = value.substringBefore(':').toLongOrNull() ?: return null
        val issuedAt = value.substringAfter(':', "0").toLongOrNull() ?: return null
        return userId.takeIf { issuedAt == generation(userId) }
    }

    /** Ends every sign-in of [userId] (their refresh tokens stop working; access tokens run out within their short lifetime). */
    fun endAllSessions(userId: Long) {
        redis.opsForValue().increment(generationKey(userId))
    }

    private fun generation(userId: Long): Long = redis.opsForValue().get(generationKey(userId))?.toLongOrNull() ?: 0L

    private fun generationKey(userId: Long) = "auth:generation:$userId"

    fun revoke(refreshToken: String) {
        redis.delete(refreshKey(refreshToken))
    }

    private fun refreshKey(token: String) = "auth:refresh:$token"
}
