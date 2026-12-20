package com.healthplus.shop.shop

import com.fasterxml.jackson.databind.JsonNode
import com.healthplus.common.error.ApiException
import com.healthplus.shop.change.ChangeKind
import com.healthplus.shop.change.ChangeRequestService
import com.healthplus.shop.change.ShopChangeRequest
import com.healthplus.shop.domain.Shop
import com.healthplus.shop.domain.ShopRepository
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
data class ShopInfo(
    val id: Long, val ownerUserId: Long, val name: String, val ownerName: String?, val status: String, val phone: String? = null,
    val address: String? = null,
)

data class ShopName(val id: Long, val name: String)

/** A shop's name and status (store-service shows and sells from open shops only). */
data class ShopState(val id: Long, val name: String, val status: String)

/** One of a shopper's delivery addresses, as store-service keeps it (shop-service keeps a read copy for statistics). */
data class AddressRow(
    val id: Long, val name: String, val phone: String, val address: String, val country: String, val province: String?, val city: String?,
    val district: String?, val building: String?, val isDefault: Boolean, val createdAt: java.time.Instant, val updatedAt: java.time.Instant,
)

/** All addresses [userId] has now (none left: an empty list). */
data class AddressSyncBatch(val userId: Long, val addresses: List<AddressRow>)

data class RegionFee(val places: List<String>, val noDelivery: Boolean, val normalCompany: java.math.BigDecimal?, val paidCompany: java.math.BigDecimal?)

/** The shop settings orders follow (order-service asks). */
data class OrderSettings(
    val packingRequired: Boolean, val returnsManaged: Boolean, val normalCompany: java.math.BigDecimal?, val paidCompany: java.math.BigDecimal?,
    val regions: List<RegionFee>,
)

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
    private val changes: ChangeRequestService,
    private val files: com.healthplus.shop.media.FileService,
    private val replica: com.healthplus.shop.catalog.ProductReplica,
    private val orderReplica: com.healthplus.shop.order.OrderReplica,
    private val orderEffects: com.healthplus.shop.order.OrderEffects,
    private val management: com.healthplus.shop.domain.ManagementInfoRepository,
    private val delivery: com.healthplus.shop.domain.DeliverySettingsRepository,
    private val regions: com.healthplus.shop.domain.DeliveryRegionRepository,
    private val consignment: com.healthplus.shop.consign.ConsignmentService,
    private val jdbc: org.springframework.jdbc.core.JdbcTemplate,
) {
    /** The shops that sell now (the store lists their products only). */
    @GetMapping("/shops/open-ids")
    fun openIds(): List<Long> = shops.findAll().filter { it.status == com.healthplus.shop.domain.ShopStatus.ACTIVE }.mapNotNull { it.id }

    @GetMapping("/shops/states")
    fun states(@RequestParam ids: List<Long>): List<ShopState> =
        if (ids.isEmpty()) emptyList() else shops.findAllById(ids.distinct()).map { ShopState(it.id!!, it.name, it.status.name) }

    /** The shops [userId] consigns goods to ("To my consignor page"); 503 when the user's Net ID cannot be checked now. */
    @GetMapping("/consignors/memberships")
    @Transactional
    fun consignorMemberships(@RequestParam userId: Long): List<com.healthplus.shop.consign.ConsignorMembershipView> =
        consignment.memberships(userId) ?: throw ApiException(503, "USER_SERVICE_UNAVAILABLE", "Cannot check the account right now")

    /** store-service's addresses of one shopper, replacing the read copy's (statistics count buyers by city). */
    @PostMapping("/addresses/sync")
    @Transactional
    fun syncAddresses(@RequestBody batch: AddressSyncBatch) {
        jdbc.update("DELETE FROM buyer_addresses WHERE user_id = ?", batch.userId)
        batch.addresses.forEach { a ->
            jdbc.update(
                "INSERT INTO buyer_addresses (id, user_id, name, phone, address, country, province, city, district, building, is_default, created_at, updated_at) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                a.id, batch.userId, a.name, a.phone, a.address, a.country, a.province, a.city, a.district, a.building, if (a.isDefault) 1 else 0,
                java.sql.Timestamp.from(a.createdAt), java.sql.Timestamp.from(a.updatedAt),
            )
        }
    }

    @GetMapping("/shops/{id}")
    fun shop(@PathVariable id: Long): ShopInfo = shops.findById(id).orElse(null)?.info() ?: throw ApiException.notFound("Shop")

    /** The user's own shop; one is opened for a user who has none yet. 403 SHOP_CLOSED for a closed shop. */
    @GetMapping("/shops/names")
    fun names(@RequestParam ids: List<Long>): List<ShopName> = shops.findAllById(ids.distinct()).map { ShopName(it.id!!, it.name) }

    @GetMapping("/shops/{id}/order-settings")
    fun orderSettings(@PathVariable id: Long): OrderSettings {
        val m = management.findById(id).orElse(null)
        val d = delivery.findById(id).orElse(null)
        return OrderSettings(
            m?.packingRequired ?: false, m?.returnsManaged ?: false, d?.normalCompany, d?.paidCompany,
            regions.findByShopIdOrderById(id).map { r ->
                RegionFee(r.places.split(',').map { it.trim() }.filter { it.isNotEmpty() }, r.noDelivery, r.normalCompany, r.paidCompany)
            },
        )
    }

    /** order-service's snapshots for the read copy of orders, refunds, return requests and reviews. */
    @PostMapping("/orders/sync")
    fun syncOrders(@RequestBody batch: com.healthplus.shop.order.OrderSyncBatch) = orderReplica.apply(batch)

    /** What an order change means for the shop, applied once per event id. */
    @PostMapping("/order-effects")
    fun orderEffect(@RequestBody effect: com.healthplus.shop.order.OrderEffect) = orderEffects.apply(effect)

    @GetMapping("/shops/owned")
    fun owned(@RequestParam userId: Long): ShopInfo {
        val ref = context.owned(Caller(userId, emptySet()))
        return shops.findById(ref.id).orElseThrow { ApiException.notFound("Shop") }.info()
    }

    @GetMapping("/shops/owned-by")
    fun ownedBy(@RequestParam userIds: List<Long>): List<ShopInfo> =
        if (userIds.isEmpty()) emptyList() else shops.findByOwnerUserIdIn(userIds).map { it.info() }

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

    private fun Shop.info() = ShopInfo(id!!, ownerUserId, name, ownerName, status.name, phone, address)

    private fun ShopChangeRequest.view() = PendingChangeView(id!!, entityId, kind.name, summary, review.name, payload, createdAt)
}
