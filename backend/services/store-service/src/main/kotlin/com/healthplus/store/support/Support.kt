package com.healthplus.store.support

import com.fasterxml.jackson.databind.JsonNode
import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.store.clients.CatalogProduct
import com.healthplus.store.clients.OrdersClient
import com.healthplus.store.clients.PlaceOrdersRequest
import com.healthplus.store.clients.ProductRating
import com.healthplus.store.clients.ProductsClient
import com.healthplus.store.clients.ReviewFacts
import com.healthplus.store.clients.ShopClient
import com.healthplus.store.clients.ShopInfo
import com.healthplus.store.clients.ShopState
import com.healthplus.store.clients.StaffClient
import com.healthplus.store.clients.UserClient
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

enum class ProductKind { VITAMIN, DEVICE, MASK, CARE, MEDICINE }

enum class PaymentMethod { WECHAT, ALIPAY, CARD, CASH_ON_DELIVERY }

enum class DeliveryMethod { EXPRESS, SAME_DAY, PICKUP }

/**
 * What the store reads from the services that own it: products (products-service), shops (shops-service), ratings and
 * orders (order-service), roles (staff-service) and names (user-service). What the store cannot do without answers
 * 503; what only decorates a page (ratings, reviews, roles) is left out when its service is down.
 */
@Component
class Sources(
    private val products: ProductsClient,
    private val shops: ShopClient,
    private val orders: OrdersClient,
    private val staff: StaffClient,
    private val warehouse: com.healthplus.store.clients.WarehouseClient,
    private val users: UserClient,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun openShopIds(): List<Long> = need("SHOP_SERVICE_UNAVAILABLE") { shops.openIds() }

    fun search(shopIds: List<Long>, q: String?, kind: ProductKind?, shopId: Long?, sort: String, page: Int, size: Int): PageResult<CatalogProduct> =
        need("PRODUCTS_SERVICE_UNAVAILABLE") { products.search(shopIds, q, kind?.name, shopId, sort, page, size) }

    /** Products by id (any state); a missing one is left out. */
    fun products(ids: Collection<Long>): Map<Long, CatalogProduct> =
        if (ids.isEmpty()) emptyMap() else need("PRODUCTS_SERVICE_UNAVAILABLE") { products.details(ids.distinct()) }.associateBy { it.id }

    fun shops(ids: Collection<Long>): Map<Long, ShopState> =
        if (ids.isEmpty()) emptyMap() else need("SHOP_SERVICE_UNAVAILABLE") { shops.states(ids.distinct()) }.associateBy { it.id }

    /** The user's own shop (whatever its status), or null. */
    fun ownShop(userId: Long): ShopInfo? = need("SHOP_SERVICE_UNAVAILABLE") { shops.ownedBy(listOf(userId)) }.firstOrNull()

    fun ratings(ids: Collection<Long>): Map<Long, ProductRating> =
        if (ids.isEmpty()) emptyMap() else optional(emptyList()) { orders.ratings(ids.distinct()) }.associateBy { it.productId }

    fun latestReviews(productId: Long): List<ReviewFacts> = optional(emptyList()) { orders.latestReviews(productId, 3) }

    fun orderCounts(userId: Long): Map<String, Long> = optional(emptyMap()) { orders.orderCounts(userId) }

    /** null: could not be checked right now. */
    fun staffRoles(userId: Long): List<JsonNode>? = optional(null) { staff.memberships(userId) }

    /** null: could not be checked right now. */
    fun consignments(userId: Long): List<JsonNode>? = optional(null) { warehouse.consignorMemberships(userId) }

    fun place(req: PlaceOrdersRequest): List<JsonNode> = need("ORDER_SERVICE_UNAVAILABLE") { orders.place(req) }

    fun buyerName(userId: Long): String = optional(null) { users.get(userId).displayName?.takeIf { it.isNotBlank() } }
        .let { it ?: "User $userId" }.take(100)

    private fun <T> need(code: String, block: () -> T): T = try {
        block()
    } catch (e: ApiException) {
        throw e
    } catch (e: Exception) {
        log.warn("{}: {}", code, e.message)
        throw ApiException(503, code, "The store cannot do this right now; try again")
    }

    private fun <T> optional(fallback: T, block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        log.warn("Left out of the page (service unavailable): {}", e.message)
        fallback
    }
}
