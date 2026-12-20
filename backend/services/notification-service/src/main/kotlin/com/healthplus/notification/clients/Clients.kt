package com.healthplus.notification.clients

import com.healthplus.common.error.ApiException
import org.slf4j.LoggerFactory
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

private val log = LoggerFactory.getLogger("com.healthplus.notification.clients")

/** Another service's error is passed on as it is; one that cannot be reached is a 503 with [code]. */
private fun <T> call(service: String, code: String, message: String, block: () -> T): T = try {
    block()
} catch (e: ApiException) {
    throw e
} catch (e: Exception) {
    log.warn("{} call failed: {}", service, e.message)
    throw ApiException(503, code, message)
}

// ---- shops-service ----

data class ShopName(val id: Long, val name: String)

data class ShopInfo(val id: Long, val ownerUserId: Long, val name: String, val ownerName: String?, val status: String)

/** One audit entry as shops-service takes it (History, the notification rules, admin-service's trail). */
data class AuditRecord(
    val actorId: Long?, val actorRoles: String, val action: String, val entityType: String, val entityId: String?,
    val detail: String?, val shopId: Long?, val eventId: String?,
)

@FeignClient(name = "shops-service", url = "\${healthplus.services.shops-service}", primary = false)
interface ShopClient {
    @GetMapping("/internal/shops/names")
    fun names(@RequestParam ids: List<Long>): List<ShopName>

    /** Never opens a shop: a user without one gets an empty list. */
    @GetMapping("/internal/shops/owned-by")
    fun ownedBy(@RequestParam userIds: List<Long>): List<ShopInfo>

    @PostMapping("/internal/audit")
    fun audit(@RequestBody entry: AuditRecord)
}

@Component
class Shops(private val client: ShopClient) {
    private class Owned(val shopId: Long?, val at: Long)

    /** The bell polls often: whose shop a user owns is kept for a minute. */
    private val owned = ConcurrentHashMap<Long, Owned>()

    private fun <T> s(block: () -> T) = call("shops-service", "SHOP_SERVICE_UNAVAILABLE", "The shop cannot be read right now; try again", block)

    fun names(ids: Collection<Long>): Map<Long, String> =
        if (ids.isEmpty()) emptyMap() else runCatching { s { client.names(ids.distinct()) }.associate { it.id to it.name } }.getOrDefault(emptyMap())

    fun name(id: Long): String? = names(listOf(id))[id]

    /** The shop [userId] owns, or null. */
    fun ownedBy(userId: Long): Long? {
        val now = System.currentTimeMillis()
        owned[userId]?.takeIf { now - it.at < 60_000 }?.let { return it.shopId }
        val id = s { client.ownedBy(listOf(userId)) }.firstOrNull()?.id
        owned[userId] = Owned(id, now)
        return id
    }
}

// ---- products-service ----

/** The few facts of a product a question needs. */
data class ProductFacts(val id: Long, val deleted: Boolean = false, val shopId: Long? = null, val name: String? = null, val listingStatus: String? = null)

@FeignClient(name = "products-service", url = "\${healthplus.services.products-service}", primary = false)
interface ProductsClient {
    @GetMapping("/internal/products/snapshots")
    fun snapshots(@RequestParam ids: List<Long>): List<ProductFacts>
}

@Component
class Products(private val client: ProductsClient) {
    /** A product on sale, or null. */
    fun selling(id: Long): ProductFacts? =
        call("products-service", "PRODUCTS_SERVICE_UNAVAILABLE", "Products cannot be read right now; try again") { client.snapshots(listOf(id)) }
            .firstOrNull { it.id == id && !it.deleted && it.listingStatus == "SELLING" && it.shopId != null && it.name != null }
}

// ---- order-service ----

/** A product the customer of a conversation ordered: how many in all, in how many orders, and when last. */
data class CustomerItemView(val productId: Long?, val productNo: String, val name: String, val quantity: Int, val lastOrderedAt: Instant, val orders: Int)

@FeignClient(name = "order-service", url = "\${healthplus.services.order-service}", primary = false)
interface OrderClient {
    @GetMapping("/internal/orders/customer-items")
    fun customerItems(@RequestParam shopId: Long, @RequestParam clientName: String): List<CustomerItemView>
}

@Component
class Orders(private val client: OrderClient) {
    fun customerItems(shopId: Long, clientName: String): List<CustomerItemView> =
        call("order-service", "ORDER_SERVICE_UNAVAILABLE", "Orders cannot be read right now; try again") { client.customerItems(shopId, clientName) }
}

// ---- user-service ----

data class UserDto(val id: Long, val displayName: String?, val birthday: LocalDate? = null)

@FeignClient(name = "user-service", url = "\${healthplus.services.user-service}", primary = false)
interface UserClient {
    @GetMapping("/internal/users/{id}")
    fun get(@PathVariable id: Long): UserDto
}

