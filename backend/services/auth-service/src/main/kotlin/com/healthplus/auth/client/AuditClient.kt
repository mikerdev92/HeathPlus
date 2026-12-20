package com.healthplus.auth.client

import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody

/** shops-service keeps the platform audit log (admin website → Audit log); internal API, not routed by the gateway. */
@FeignClient(name = "shops-service-audit", url = "\${healthplus.services.shops-service}")
interface AuditClient {
    @PostMapping("/internal/audit")
    fun record(@RequestBody entry: AuditRecord)
}

data class AuditRecord(
    val actorId: Long?,
    val actorRoles: String,
    val action: String,
    val entityType: String,
    val entityId: String?,
    val detail: String?,
)
