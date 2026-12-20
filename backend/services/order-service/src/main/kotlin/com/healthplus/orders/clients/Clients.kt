package com.healthplus.orders.clients

import com.fasterxml.jackson.databind.JsonNode
import com.healthplus.orders.domain.HistoryReason
import com.healthplus.orders.sync.OrderSyncBatch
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

/** A shop as order-service needs it (shops-service owns shops). */
data class ShopInfo(
    val id: Long, val ownerUserId: Long, val name: String, val ownerName: String?, val status: String, val phone: String? = null,
    val address: String? = null,
) : Serializable

data class ShopName(val id: Long, val name: String) : Serializable

/** A delivery region's company fees (the shop's delivery settings). */
data class RegionFee(val places: List<String>, val noDelivery: Boolean, val normalCompany: BigDecimal?, val paidCompany: BigDecimal?) : Serializable

/**
 * The shop settings orders follow: packing before delivery, returns waiting in the warehouse, and what delivery costs
 * the shop (the delivery company fees, per region or for the shop).
 */
data class OrderSettings(
    val packingRequired: Boolean = false,
    val returnsManaged: Boolean = false,
    val normalCompany: BigDecimal? = null,
    val paidCompany: BigDecimal? = null,
    val regions: List<RegionFee> = emptyList(),
) : Serializable

/** A shop change waiting for the Administration Department's decision (shops-service's change requests). */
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

/** An order item as the shop's side effects need it. */
data class EffectItem(
    val id: Long, val productId: Long?, val productNo: String, val productName: String, val kind: String, val quantity: Int,
    val unitPrice: BigDecimal,
)

data class OrderFacts(
    val id: Long, val shopId: Long, val orderNo: String, val salesPrice: BigDecimal, val buyerUserId: Long?, val items: List<EffectItem>,
)

/**
 * What an order change means for the shop, applied by shops-service once per [eventId]:
 * SCORE ([reason] ORDER, CANCEL, REVIEW, RETURN), CONSIGN_SALES, CONSIGN_REFUNDS, CONSIGN_RETURN ([lines]: item id →
 * quantity), HOLD_RETURNS ([lines], [reason]: the goods wait in the warehouse's Return processing), NOTIFY_USER /
 * NOTIFY_SHOP ([targetId], [notice], [params], [linkId]).
 */
data class OrderEffect(
    val eventId: String,
    val kind: String,
    val at: Instant,
    val order: OrderFacts? = null,
    val lines: Map<Long, Int>? = null,
    val reason: String? = null,
    val targetId: Long? = null,
    val notice: String? = null,
    val params: Map<String, String?>? = null,
    val linkId: Long? = null,
)

/** shops-service's internal API (not routed by the gateway). */
@FeignClient(name = "shops-service", url = "\${healthplus.services.shops-service}", primary = false)
interface ShopClient {
    @GetMapping("/internal/shops/{id}")
    fun shop(@PathVariable id: Long): ShopInfo

    @GetMapping("/internal/shops/names")
    fun names(@RequestParam ids: List<Long>): List<ShopName>

    @GetMapping("/internal/shops/{id}/order-settings")
    fun orderSettings(@PathVariable id: Long): OrderSettings

    @PostMapping("/internal/changes")
    fun submitChange(@RequestBody req: SubmitChange): PendingChange

    @GetMapping("/internal/changes/pending")
    fun pendingChanges(@RequestParam shopId: Long, @RequestParam entityType: String, @RequestParam ids: List<Long>): List<PendingChange>

    @PostMapping("/internal/audit")
    fun audit(@RequestBody entry: AuditRecord)

    /** shops-service's read copy of orders, refunds, return requests and reviews (statistics, Home, History read it). */
    @PostMapping("/internal/orders/sync")
    fun syncOrders(@RequestBody batch: OrderSyncBatch)

    @PostMapping("/internal/order-effects")
    fun orderEffect(@RequestBody effect: OrderEffect)
}

// ---- staff-service ----

data class StaffDto(
    val id: Long,
    val kind: String,
    val name: String,
    val username: String,
    val roleId: Long,
    val status: String,
    val phones: List<String> = emptyList(),
) : Serializable {
    val isActiveDeliverer: Boolean get() = kind == "DELIVERER" && status != "DISABLED"
}

data class ActorNameDto(val name: String?)

@FeignClient(name = "staff-service", url = "\${healthplus.services.staff-service}", primary = false)
interface StaffClient {
    @GetMapping("/internal/staff/{id}")
    fun member(@PathVariable id: Long, @RequestParam shopId: Long): StaffDto

    @GetMapping("/internal/staff")
    fun ofShop(@RequestParam shopId: Long, @RequestParam(required = false) kind: String?, @RequestParam all: Boolean = false): List<StaffDto>

    @GetMapping("/internal/actor-name")
    fun actorName(@RequestParam userId: Long, @RequestParam shopId: Long): ActorNameDto
}

// ---- products-service ----

/** One product's stock change; [sales] adds to its sales count (orders placed). */
data class StockLine(val productId: Long, val variantId: Long? = null, val delta: Int, val sales: Int = 0)

data class StockMoveRequest(val ref: String, val shopId: Long, val reason: HistoryReason, val note: String?, val lines: List<StockLine>)

data class StockMoveResult(val applied: Boolean)

/** The facts of a product order-service asks for (products-service sends more; the rest is ignored). */
data class ProductFacts(val id: Long, val listingStatus: String? = null, val deleted: Boolean = false)

@FeignClient(name = "products-service", url = "\${healthplus.services.products-service}", primary = false)
interface ProductsClient {
    /** Applied once per [StockMoveRequest.ref]; 409 NOT_ENOUGH_STOCK takes nothing. */
    @PostMapping("/internal/stock/moves")
    fun move(@RequestBody req: StockMoveRequest): StockMoveResult

    @PostMapping("/internal/stock/moves/actions/undo")
    fun undo(@RequestParam ref: String): StockMoveResult

    @GetMapping("/internal/products/snapshots")
    fun products(@RequestParam ids: List<Long>): List<ProductFacts>
}

/** warehouse-service's internal API: consignment sales and refunds, returns to hold (applied once per event id). */
@FeignClient(name = "warehouse-service", url = "\${healthplus.services.warehouse-service}", primary = false)
interface WarehouseClient {
    @PostMapping("/internal/order-effects")
    fun orderEffect(@RequestBody effect: OrderEffect)
}

/** statistics-service's internal API: its copies get the same snapshots as shops-service's. */
@FeignClient(name = "statistics-service", url = "\${healthplus.services.statistics-service}", primary = false)
interface StatisticsClient {
    @PostMapping("/internal/orders/sync")
    fun syncOrders(@RequestBody batch: OrderSyncBatch)
}
