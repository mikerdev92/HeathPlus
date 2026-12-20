package com.healthplus.products.clients

import com.fasterxml.jackson.databind.JsonNode
import com.healthplus.products.sync.ProductSyncBatch
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import java.io.Serializable
import java.time.Instant

/** A shop as products-service needs it (shops-service owns shops). */
data class ShopInfo(val id: Long, val ownerUserId: Long, val name: String, val ownerName: String?, val status: String, val phone: String? = null) : Serializable

/**
 * A shop change waiting for the Administration Department's decision (shops-service's change requests). [payload] is
 * the request as submitted (JSON), so a form can show the values that wait for approval.
 */
data class PendingChange(
    val id: Long, val entityId: Long?, val kind: String, val summary: String?, val review: String,
    val payload: String? = null, val createdAt: Instant? = null,
) : Serializable

data class SubmitChange(
    val shopId: Long, val actorId: Long?, val actorRoles: String, val kind: String, val entityType: String, val entityId: Long?,
    val summary: String, val payload: JsonNode?,
)

data class AuditRecord(
    val actorId: Long?, val actorRoles: String, val action: String, val entityType: String, val entityId: String?,
    val detail: String?, val shopId: Long?, val eventId: String?,
)

/** A file in a shop's media (media-service owns media). */
data class MediaInfo(val key: String, val name: String?, val kind: String, val reviewStatus: String)

/** shops-service's internal API (not routed by the gateway). */
@FeignClient(name = "shops-service", url = "\${healthplus.services.shops-service}", primary = false)
interface ShopClient {
    @GetMapping("/internal/shops/{id}")
    fun shop(@PathVariable id: Long): ShopInfo

    @PostMapping("/internal/changes")
    fun submitChange(@RequestBody req: SubmitChange): PendingChange

    @GetMapping("/internal/changes/pending")
    fun pendingChanges(@RequestParam shopId: Long, @RequestParam entityType: String, @RequestParam ids: List<Long>): List<PendingChange>

    @PostMapping("/internal/audit")
    fun audit(@RequestBody entry: AuditRecord)

    /** shops-service's read copy of products (orders, the store and statistics read it). */
    @PostMapping("/internal/products/sync")
    fun syncProducts(@RequestBody batch: ProductSyncBatch)
}

/** media-service's internal API: the shops' files. */
@FeignClient(name = "media-service", url = "\${healthplus.services.media-service}", primary = false)
interface MediaClient {
    /** 404 when the shop has no such file. */
    @GetMapping("/internal/media/{shopId}/{key}")
    fun media(@PathVariable shopId: Long, @PathVariable key: String): MediaInfo
}

/** statistics-service's internal API: its copies get the same snapshots as shops-service's. */
@FeignClient(name = "statistics-service", url = "\${healthplus.services.statistics-service}", primary = false)
interface StatisticsClient {
    @PostMapping("/internal/products/sync")
    fun syncProducts(@RequestBody batch: ProductSyncBatch)
}
