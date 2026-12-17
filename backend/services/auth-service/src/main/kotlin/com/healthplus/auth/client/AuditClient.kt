package com.healthplus.auth.client

import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody

/** shop-service keeps the platform audit log (admin website → Audit log); internal API, not routed by the gateway. */
@FeignClient(name = "shop-service-audit", url = "\${healthplus.services.shop-service}")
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
