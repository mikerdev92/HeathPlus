package com.healthplus.auth.api

import com.healthplus.auth.domain.CredentialRepository
import com.healthplus.common.error.ApiException
import com.healthplus.common.validation.Patterns
import javax.validation.Valid
import javax.validation.constraints.NotBlank
import javax.validation.constraints.Pattern
import org.slf4j.LoggerFactory
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

data class NetIdChange(
    @field:NotBlank @field:Pattern(regexp = Patterns.NET_ID) val from: String,
    @field:NotBlank @field:Pattern(regexp = Patterns.NET_ID) val to: String,
)

/** Internal (user-service → auth-service; not routed by the gateway). */
@RestController
class InternalCredentialController(private val credentials: CredentialRepository) {

    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * An admin changed an app user's Net ID: sign-in uses the new one from now on. Repeating the call is harmless
     * (already [NetIdChange.to] = done). 409 when another account has it or this one's Net ID is not [NetIdChange.from].
     */
    @PutMapping("/internal/credentials/{userId}/net-id")
    @Transactional
    fun changeNetId(@PathVariable userId: Long, @Valid @RequestBody req: NetIdChange) {
        val credential = credentials.findByUserId(userId) ?: throw ApiException.notFound("Credential")
        val to = req.to.lowercase()
        if (credential.netId.equals(to, ignoreCase = true)) return
        if (!credential.netId.equals(req.from, ignoreCase = true)) {
            throw ApiException.conflict("NET_ID_CHANGED", "The Net ID was changed meanwhile")
        }
        credentials.findByNetIdIgnoreCase(to)?.takeIf { it.userId != userId }?.let {
            throw ApiException.conflict("NET_ID_TAKEN", "This Net ID is already in use")
        }
        credential.netId = to
        credentials.saveAndFlush(credential)
        log.info("Net ID of user {} changed for sign-in", userId)
    }
}
