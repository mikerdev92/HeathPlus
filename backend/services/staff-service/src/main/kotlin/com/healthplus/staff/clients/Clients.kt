package com.healthplus.staff.clients

import com.fasterxml.jackson.databind.JsonNode
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import java.io.Serializable

/** A shop as staff-service needs it (shops-service owns shops). */
data class ShopInfo(val id: Long, val ownerUserId: Long, val name: String, val ownerName: String?, val status: String) : Serializable

/** A shop change waiting for the Administration Department's decision (shops-service's change requests). */
data class PendingChange(val id: Long, val entityId: Long?, val kind: String, val summary: String?, val review: String) : Serializable

data class SubmitChange(
    val shopId: Long, val actorId: Long?, val actorRoles: String, val kind: String, val entityType: String, val entityId: Long?,
    val summary: String, val payload: JsonNode?,
)

data class AuditRecord(
    val actorId: Long?, val actorRoles: String, val action: String, val entityType: String, val entityId: String?,
    val detail: String?, val shopId: Long?, val eventId: String?,
)

/** shops-service's internal API (not routed by the gateway). */
@FeignClient(name = "shops-service", url = "\${healthplus.services.shops-service}")
interface ShopClient {
    @GetMapping("/internal/shops/{id}")
    fun shop(@PathVariable id: Long): ShopInfo

    /** The user's own shop; shops-service opens one for a user who has none yet. 403 SHOP_CLOSED for a closed shop. */
    @GetMapping("/internal/shops/owned")
    fun owned(@RequestParam userId: Long): ShopInfo

    @GetMapping("/internal/shops/owned-by")
    fun ownedBy(@RequestParam userIds: List<Long>): List<ShopInfo>

    @PostMapping("/internal/changes")
    fun submitChange(@RequestBody req: SubmitChange): PendingChange

    @GetMapping("/internal/changes/pending")
    fun pendingChanges(@RequestParam shopId: Long, @RequestParam entityType: String, @RequestParam ids: List<Long>): List<PendingChange>

    @PostMapping("/internal/audit")
    fun audit(@RequestBody entry: AuditRecord)
}

/** admin-service's internal API: the platform settings. */
@FeignClient(name = "admin-service", url = "\${healthplus.services.admin-service}")
interface AdminClient {
    @GetMapping("/internal/settings/maintenance")
    fun maintenance(): Boolean
}

data class UserDto(val id: Long, val displayName: String?, val netId: String? = null)

@FeignClient(name = "user-service", url = "\${healthplus.services.user-service}")
interface UserClient {
    @GetMapping("/internal/users/{id}")
    fun get(@PathVariable id: Long): UserDto
}
