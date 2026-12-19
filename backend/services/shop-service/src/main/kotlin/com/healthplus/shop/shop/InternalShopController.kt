package com.healthplus.shop.shop

import com.fasterxml.jackson.databind.JsonNode
import com.healthplus.common.error.ApiException
import com.healthplus.shop.change.ChangeKind
import com.healthplus.shop.change.ChangeRequestService
import com.healthplus.shop.change.ShopChangeRequest
import com.healthplus.shop.domain.Shop
import com.healthplus.shop.domain.ShopRepository
import com.healthplus.shop.settings.SettingsService
import com.healthplus.shop.support.Caller
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/** A shop as other services need it. */
data class ShopInfo(val id: Long, val ownerUserId: Long, val name: String, val ownerName: String?, val status: String, val phone: String? = null)

data class SubmitChangeRequest(
    val shopId: Long, val actorId: Long?, val actorRoles: String = "", val kind: ChangeKind, val entityType: String,
    val entityId: Long?, val summary: String, val payload: JsonNode?,
)

/** [payload]: the request as submitted (JSON), so a form can show the values that wait for approval. */
data class PendingChangeView(
    val id: Long, val entityId: Long?, val kind: String, val summary: String?, val review: String,
    val payload: String? = null, val createdAt: java.time.Instant? = null,
)

/** A file of a shop's media, for products-service's picture checks. */
data class MediaInfo(val key: String, val name: String?, val kind: String, val reviewStatus: String)

/** Internal API about shops, for the other shop-side services (not routed by the gateway). */
@RestController
@RequestMapping("/internal")
class InternalShopController(
    private val shops: ShopRepository,
    private val context: ShopContext,
    private val settings: SettingsService,
    private val changes: ChangeRequestService,
    private val files: com.healthplus.shop.media.FileService,
    private val replica: com.healthplus.shop.catalog.ProductReplica,
) {
    @GetMapping("/shops/{id}")
    fun shop(@PathVariable id: Long): ShopInfo = shops.findById(id).orElse(null)?.info() ?: throw ApiException.notFound("Shop")

    /** The user's own shop; one is opened for a user who has none yet. 403 SHOP_CLOSED for a closed shop. */
    @GetMapping("/shops/owned")
    fun owned(@RequestParam userId: Long): ShopInfo {
        val ref = context.owned(Caller(userId, emptySet()))
        return shops.findById(ref.id).orElseThrow { ApiException.notFound("Shop") }.info()
    }

    @GetMapping("/shops/owned-by")
    fun ownedBy(@RequestParam userIds: List<Long>): List<ShopInfo> =
        if (userIds.isEmpty()) emptyList() else shops.findByOwnerUserIdIn(userIds).map { it.info() }

    @GetMapping("/settings/maintenance")
    fun maintenance(): Boolean = settings.current().maintenanceMode

    /** Another service queues a shop change for the Administration Department (the change gate). */
    @PostMapping("/changes")
    @Transactional
    fun submitChange(@RequestBody req: SubmitChangeRequest): PendingChangeView {
        val caller = Caller(req.actorId, req.actorRoles.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet())
        return changes.submit(caller, req.shopId, req.kind, req.entityType, req.entityId, req.summary, req.payload).view()
    }

    @GetMapping("/changes/pending")
    fun pending(@RequestParam shopId: Long, @RequestParam entityType: String, @RequestParam ids: List<Long>): List<PendingChangeView> =
        changes.pendingRows(shopId, entityType, ids).map { it.view() }

    /** 404 when the shop has no such file. */
    @GetMapping("/media/{shopId}/{key}")
    fun media(@PathVariable shopId: Long, @PathVariable key: String): MediaInfo =
        files.file(shopId, key).let { MediaInfo(it.key, it.name, it.kind.name, it.reviewStatus.name) }

    /** products-service keeps this read copy of products (and their history rows) current. */
    @PostMapping("/products/sync")
    fun syncProducts(@RequestBody batch: com.healthplus.shop.catalog.ProductSyncBatch) = replica.apply(batch)

    private fun Shop.info() = ShopInfo(id!!, ownerUserId, name, ownerName, status.name, phone)

    private fun ShopChangeRequest.view() = PendingChangeView(id!!, entityId, kind.name, summary, review.name, payload, createdAt)
}
