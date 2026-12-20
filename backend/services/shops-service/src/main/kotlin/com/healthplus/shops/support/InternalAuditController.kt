package com.healthplus.shops.support

import javax.validation.Valid
import javax.validation.constraints.NotBlank
import javax.validation.constraints.Size
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

data class InternalAuditEntry(
    val actorId: Long?,
    @field:Size(max = 200) val actorRoles: String = "",
    @field:NotBlank @field:Size(max = 64) val action: String,
    @field:NotBlank @field:Size(max = 64) val entityType: String,
    @field:Size(max = 64) val entityId: String? = null,
    @field:Size(max = 1000) val detail: String? = null,
    val shopId: Long? = null,
    /** The sender's id for this entry: sent twice (a retry), it is written once. */
    @field:Size(max = 40) val eventId: String? = null,
)

/**
 * Internal (other services → shops-service; not routed by the gateway): changes made elsewhere, such as an
 * account's admin-website access in auth-service or a bill paid in finance-service, go into the same audit log as the shop's.
 */
@RestController
class InternalAuditController(private val auditor: Auditor) {
    @PostMapping("/internal/audit")
    fun record(@Valid @RequestBody e: InternalAuditEntry) {
        val roles = e.actorRoles.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        auditor.record(Caller(e.actorId, roles), e.action, e.entityType, e.entityId, e.shopId, e.detail, e.eventId)
    }
}
