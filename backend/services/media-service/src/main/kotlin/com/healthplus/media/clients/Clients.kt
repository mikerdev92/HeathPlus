package com.healthplus.media.clients

import com.healthplus.common.error.ApiException
import com.healthplus.kit.ActingShop
import org.slf4j.LoggerFactory
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import java.io.Serializable

/** A shop as media-service needs it (shops-service owns shops). */
data class ShopInfo(val id: Long, val ownerUserId: Long, val name: String, val ownerName: String?, val status: String) : Serializable

data class ShopName(val id: Long, val name: String) : Serializable

data class AuditRecord(
    val actorId: Long?, val actorRoles: String, val action: String, val entityType: String, val entityId: String?,
    val detail: String?, val shopId: Long?, val eventId: String?,
)

/**
 * Which pictures are in use: [keys] of [shopId] (any shop when null), or every key the shop uses when [keys] is null.
 * Answered by products-service (product galleries and options) and promotion-service (image ads).
 */
data class MediaUsageRequest(val shopId: Long? = null, val keys: List<String>? = null)

data class FileProductView(val id: Long, val productNo: String, val name: String) : Serializable

data class ActorName(val name: String?)

@FeignClient(name = "shops-service", url = "\${healthplus.services.shops-service}", primary = false)
interface ShopClient {
    @GetMapping("/internal/shops/{id}")
    fun shop(@PathVariable id: Long): ShopInfo

    @GetMapping("/internal/shops/names")
    fun names(@RequestParam ids: List<Long>): List<ShopName>

    @GetMapping("/internal/shops/owned-by")
    fun ownedBy(@RequestParam userIds: List<Long>): List<ShopInfo>

    @PostMapping("/internal/audit")
    fun audit(@RequestBody entry: AuditRecord)
}

@FeignClient(name = "promotion-service", url = "\${healthplus.services.promotion-service}", primary = false)
interface PromotionClient {
    /** Pictures image ads show. */
    @PostMapping("/internal/media/usage")
    fun mediaUsage(@RequestBody req: MediaUsageRequest): Map<String, Int>
}

@FeignClient(name = "products-service", url = "\${healthplus.services.products-service}", primary = false)
interface ProductsClient {
    /** Pictures product galleries and options show. */
    @PostMapping("/internal/media/usage")
    fun mediaUsage(@RequestBody req: MediaUsageRequest): Map<String, Int>

    @GetMapping("/internal/media/products")
    fun mediaProducts(@RequestParam shopId: Long, @RequestParam key: String): List<FileProductView>
}

@FeignClient(name = "staff-service", url = "\${healthplus.services.staff-service}", primary = false)
interface StaffClient {
    @GetMapping("/internal/actor-name")
    fun actorName(@RequestParam userId: Long, @RequestParam shopId: Long): ActorName
}

/** How many products and ads use each picture, asked from their owners. */
@Component
class MediaUsage(private val products: ProductsClient, private val promotion: PromotionClient) {
    /** Counts of the given keys; 503 when products-service or shops-service cannot answer. */
    fun of(keys: Collection<String>, shopId: Long? = null): Map<String, Int> {
        if (keys.isEmpty()) return emptyMap()
        val req = MediaUsageRequest(shopId, keys.distinct())
        return sum(call { products.mediaUsage(req) }, call { promotion.mediaUsage(req) })
    }

    /** Every key the shop's products and ads use, with counts. */
    fun ofShop(shopId: Long): Map<String, Int> {
        val req = MediaUsageRequest(shopId, null)
        return sum(call { products.mediaUsage(req) }, call { promotion.mediaUsage(req) })
    }

    fun products(shopId: Long, key: String): List<FileProductView> = call { products.mediaProducts(shopId, key) }

    private fun sum(a: Map<String, Int>, b: Map<String, Int>): Map<String, Int> =
        (a.keys + b.keys).associateWith { (a[it] ?: 0) + (b[it] ?: 0) }

    private fun <T> call(block: () -> T): T = try {
        block()
    } catch (e: ApiException) {
        throw e
    } catch (e: Exception) {
        throw ApiException(503, "USAGE_UNAVAILABLE", "Cannot check which products and ads use the files right now; try again")
    }
}

/** Shop names and the uploader's name (owner or staff member) for the files' lists. */
@Component
class People(private val shops: ShopClient, private val staff: StaffClient) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun shop(id: Long): ShopInfo? = try {
        shops.shop(id)
    } catch (e: Exception) {
        null
    }

    fun shopNames(ids: Collection<Long>): Map<Long, String> = if (ids.isEmpty()) emptyMap() else try {
        shops.names(ids.distinct()).associate { it.id to it.name }
    } catch (e: Exception) {
        log.debug("shop names unavailable", e)
        emptyMap()
    }

    /** The caller's own shop, if they have one (none is opened for them). */
    fun ownedBy(userId: Long): ShopInfo? = try {
        shops.ownedBy(listOf(userId)).firstOrNull()
    } catch (e: Exception) {
        null
    }

    /** The owner's name, or the staff member's name when they act on [shopId]; null when unknown. */
    fun actorName(userId: Long?, shopId: Long?): String? {
        if (userId == null || shopId == null) return null
        return try {
            val shop = shops.shop(shopId)
            if (shop.ownerUserId == userId) return shop.ownerName
            if (ActingShop.current()?.id != shopId) return null
            staff.actorName(userId, shopId).name
        } catch (e: Exception) {
            null
        }
    }
}
