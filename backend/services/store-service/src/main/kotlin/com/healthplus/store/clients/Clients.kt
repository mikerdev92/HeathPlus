package com.healthplus.store.clients

import com.fasterxml.jackson.databind.JsonNode
import com.healthplus.common.api.PageResult
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import java.io.Serializable
import java.math.BigDecimal
import java.time.Instant

// ---- shops-service ----

data class ShopInfo(val id: Long, val ownerUserId: Long, val name: String, val ownerName: String?, val status: String) : Serializable

/** A shop's name and status: the store sells from ACTIVE shops only. */
data class ShopState(val id: Long, val name: String, val status: String) : Serializable {
    val open: Boolean get() = status == "ACTIVE"
}

data class AddressRow(
    val id: Long, val name: String, val phone: String, val address: String, val country: String, val province: String?, val city: String?,
    val district: String?, val building: String?, val isDefault: Boolean, val createdAt: Instant, val updatedAt: Instant,
)

data class AddressSyncBatch(val userId: Long, val addresses: List<AddressRow>)

/** shops-service's internal API (not routed by the gateway). */
@FeignClient(name = "shops-service", url = "\${healthplus.services.shops-service}", primary = false)
interface ShopClient {
    @GetMapping("/internal/shops/open-ids")
    fun openIds(): List<Long>

    @GetMapping("/internal/shops/states")
    fun states(@RequestParam ids: List<Long>): List<ShopState>

    @GetMapping("/internal/shops/owned-by")
    fun ownedBy(@RequestParam userIds: List<Long>): List<ShopInfo>

    /** shops-service's read copy of addresses (the admin statistics count buyers by city). */
    @PostMapping("/internal/addresses/sync")
    fun syncAddresses(@RequestBody batch: AddressSyncBatch)
}

// ---- warehouse-service ----

@FeignClient(name = "warehouse-service", url = "\${healthplus.services.warehouse-service}", primary = false)
interface WarehouseClient {
    /** The shops the user consigns goods to ("To my consignor page"), as warehouse-service shows them. */
    @GetMapping("/internal/consignors/memberships")
    fun consignorMemberships(@RequestParam userId: Long): List<JsonNode>
}

// ---- staff-service ----

@FeignClient(name = "staff-service", url = "\${healthplus.services.staff-service}", primary = false)
interface StaffClient {
    /** The shops the user works for ("To my role page"), as staff-service shows them. */
    @GetMapping("/internal/memberships")
    fun memberships(@RequestParam userId: Long): List<JsonNode>
}

// ---- products-service ----

data class CatalogVariant(val id: Long, val spec: String, val price: BigDecimal?, val stock: Int?, val inventoryId: String) : Serializable

/** A product as products-service gives it to the store. [images] only in details. */
data class CatalogProduct(
    val id: Long,
    val shopId: Long,
    val productNo: String,
    val name: String,
    val kind: String,
    val imageUrl: String?,
    val price: BigDecimal?,
    val stock: Int?,
    val sales: Int,
    val listingStatus: String?,
    val minBuyCount: Int,
    val description: String?,
    val additionalInfo: String?,
    val inventoryId: String,
    val approvedAt: Instant?,
    val hints: List<String> = emptyList(),
    val variants: List<CatalogVariant> = emptyList(),
    val images: List<String> = emptyList(),
) : Serializable

@FeignClient(name = "products-service", url = "\${healthplus.services.products-service}", primary = false)
interface ProductsClient {
    @GetMapping("/internal/store/products")
    fun search(
        @RequestParam shopIds: List<Long>,
        @RequestParam(required = false) q: String?,
        @RequestParam(required = false) kind: String?,
        @RequestParam(required = false) shopId: Long?,
        @RequestParam sort: String,
        @RequestParam page: Int,
        @RequestParam size: Int,
    ): PageResult<CatalogProduct>

    /** Products in any state (a missing id is left out). */
    @GetMapping("/internal/store/products/details")
    fun details(@RequestParam ids: List<Long>): List<CatalogProduct>
}

// ---- order-service ----

data class PlaceLine(
    val productId: Long, val variantId: Long?, val productNo: String, val productName: String, val kind: String,
    val inventoryId: String, val quantity: Int, val unitPrice: BigDecimal,
)

data class PlaceGroup(val shopId: Long, val shopName: String, val lines: List<PlaceLine>)

data class PlaceAddress(
    val name: String, val phone: String, val address: String, val country: String, val province: String?, val city: String?,
    val district: String?, val building: String?,
)

data class PlaceOrdersRequest(
    val buyerUserId: Long, val buyerRoles: String, val buyerName: String, val address: PlaceAddress, val deliveryMethod: String,
    val paymentMethod: String, val note: String?, val groups: List<PlaceGroup>,
)

data class ProductRating(val productId: Long, val average: Double?, val total: Long) : Serializable

data class ReviewFacts(val userName: String, val rating: Int, val content: String, val createdAt: Instant) : Serializable

@FeignClient(name = "order-service", url = "\${healthplus.services.order-service}", primary = false)
interface OrdersClient {
    /** One order per shop; stock is taken (all or nothing). 409 NOT_ENOUGH_STOCK places nothing. Returns My orders views. */
    @PostMapping("/internal/orders")
    fun place(@RequestBody req: PlaceOrdersRequest): List<JsonNode>

    /** The My orders tab counts. */
    @GetMapping("/internal/orders/counts")
    fun orderCounts(@RequestParam("buyerId") userId: Long): Map<String, Long>

    @GetMapping("/internal/reviews/ratings")
    fun ratings(@RequestParam ids: List<Long>): List<ProductRating>

    @GetMapping("/internal/reviews/latest")
    fun latestReviews(@RequestParam productId: Long, @RequestParam limit: Int): List<ReviewFacts>
}

// ---- user-service ----

data class UserDto(val id: Long, val displayName: String?, val mobile: String?, val status: String?, val netId: String? = null)

@FeignClient(name = "user-service", url = "\${healthplus.services.user-service}", primary = false)
interface UserClient {
    @GetMapping("/internal/users/{id}")
    fun get(@PathVariable id: Long): UserDto
}

/** statistics-service's internal API: its copies get the same snapshots as shops-service's. */
@FeignClient(name = "statistics-service", url = "\${healthplus.services.statistics-service}", primary = false)
interface StatisticsClient {
    @PostMapping("/internal/addresses/sync")
    fun syncAddresses(@RequestBody batch: AddressSyncBatch)
}
