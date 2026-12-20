package com.healthplus.warehouse.clients

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.kit.Caller
import com.healthplus.warehouse.domain.HistoryReason
import com.healthplus.warehouse.domain.MessageReview
import com.healthplus.warehouse.domain.ProductKind
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import java.io.Serializable
import java.math.BigDecimal
import java.time.Instant

private val log = LoggerFactory.getLogger("com.healthplus.warehouse.clients")

/** Runs [undo] if the caller's transaction rolls back (a stock move put back, a debit credited back). */
internal fun onRollback(what: String, undo: () -> Unit) {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) return
    TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
        override fun afterCompletion(status: Int) {
            if (status == TransactionSynchronization.STATUS_COMMITTED) return
            try {
                undo()
            } catch (e: Exception) {
                log.error("Could not {} after a rollback; check it by hand", what, e)
            }
        }
    })
}

private fun <T> call(service: String, code: String, message: String, block: () -> T): T = try {
    block()
} catch (e: ApiException) {
    throw e
} catch (e: Exception) {
    log.warn("{} call failed: {}", service, e.message)
    throw ApiException(503, code, message)
}

// ---- products-service ----

/** A listing as the Warehouse and Consignment pages show it. */
data class StockItem(
    val id: Long, val shopId: Long, val productNo: String, val inventoryId: String, val name: String, val kind: ProductKind,
    val imageUrl: String?, val stock: Int, val price: BigDecimal?, val minPrice: BigDecimal?, val sales: Int, val consignorId: Long?,
    val listed: Boolean, val hasOptions: Boolean, val updatedAt: Instant,
) : Serializable

data class StockSummary(val products: Long, val units: Long, val low: Long, val out: Long, val consigned: Long, val byConsignor: Map<Long, Long>)

data class StockLine(val productId: Long, val variantId: Long? = null, val delta: Int, val sales: Int = 0)

data class StockMoveRequest(val ref: String, val shopId: Long, val reason: HistoryReason, val note: String?, val lines: List<StockLine>)

data class StockMoveResult(val applied: Boolean)

data class PriceSetRequest(val shopId: Long, val price: BigDecimal, val reason: HistoryReason = HistoryReason.REQUEST, val note: String? = null)

data class ConsignorSetRequest(val shopId: Long, val consignorId: Long?)

@FeignClient(name = "products-service", url = "\${healthplus.services.products-service}", primary = false)
interface ProductsClient {
    @GetMapping("/internal/warehouse/summary")
    fun summary(@RequestParam shopId: Long, @RequestParam low: Int): StockSummary

    @GetMapping("/internal/warehouse/items")
    fun items(
        @RequestParam shopId: Long, @RequestParam filter: String, @RequestParam low: Int, @RequestParam(required = false) q: String?,
        @RequestParam page: Int, @RequestParam size: Int,
    ): PageResult<StockItem>

    @GetMapping("/internal/warehouse/consigned")
    fun consigned(
        @RequestParam shopId: Long, @RequestParam(required = false) consignorId: Long?, @RequestParam(required = false) q: String?,
        @RequestParam page: Int, @RequestParam size: Int,
    ): PageResult<StockItem>

    @GetMapping("/internal/warehouse/products")
    fun products(@RequestParam ids: List<Long>): List<StockItem>

    /** A repeated ref changes nothing. */
    @PostMapping("/internal/stock/moves")
    fun move(@RequestBody req: StockMoveRequest): StockMoveResult

    @PostMapping("/internal/stock/moves/actions/undo")
    fun undo(@RequestParam ref: String): StockMoveResult

    @PutMapping("/internal/products/{id}/price")
    fun setPrice(@PathVariable id: Long, @RequestBody req: PriceSetRequest): JsonNode

    @PutMapping("/internal/products/{id}/consignor")
    fun setConsignor(@PathVariable id: Long, @RequestBody req: ConsignorSetRequest): JsonNode
}

/** Listings, their stock, price and consignor; 503 PRODUCTS_SERVICE_UNAVAILABLE when products-service cannot answer. */
@Component
class Products(private val client: ProductsClient) {
    private fun <T> p(block: () -> T) = call("products-service", "PRODUCTS_SERVICE_UNAVAILABLE", "Products cannot be read or changed right now; try again", block)

    fun summary(shopId: Long, low: Int) = p { client.summary(shopId, low) }
    fun items(shopId: Long, filter: String, low: Int, q: String?, page: Int, size: Int) = p { client.items(shopId, filter, low, q, page, size) }
    fun consigned(shopId: Long, consignorId: Long?, q: String?, page: Int, size: Int) = p { client.consigned(shopId, consignorId, q, page, size) }

    /** Every listing of one consignor (their page; at most a thousand). */
    fun allConsigned(shopId: Long, consignorId: Long): List<StockItem> = consigned(shopId, consignorId, null, 1, 1000).items

    fun byIds(ids: Collection<Long>): Map<Long, StockItem> =
        if (ids.isEmpty()) emptyMap() else ids.distinct().chunked(200).flatMap { c -> p { client.products(c) } }.associateBy { it.id }

    /** A listing of the shop that is still listed (404 Listing otherwise). */
    fun listing(shopId: Long, id: Long): StockItem =
        byIds(listOf(id))[id]?.takeIf { it.shopId == shopId && it.listed } ?: throw ApiException.notFound("Listing")

    /** Moves stock; put back if the caller's transaction then rolls back. */
    fun move(ref: String, shopId: Long, reason: HistoryReason, note: String?, lines: List<StockLine>) {
        val result = p { client.move(StockMoveRequest(ref, shopId, reason, note?.take(200), lines)) }
        if (result.applied) onRollback("undo stock move $ref") { client.undo(ref) }
    }

    fun setPrice(productId: Long, shopId: Long, price: BigDecimal, note: String?) {
        p { client.setPrice(productId, PriceSetRequest(shopId, price, HistoryReason.REQUEST, note)) }
    }

    fun setConsignor(productId: Long, shopId: Long, consignorId: Long?, previous: Long?) {
        p { client.setConsignor(productId, ConsignorSetRequest(shopId, consignorId)) }
        onRollback("put back the consignor of product $productId") { client.setConsignor(productId, ConsignorSetRequest(shopId, previous)) }
    }
}

// ---- shops-service ----

data class ShopInfo(val id: Long, val ownerUserId: Long, val name: String, val ownerName: String?, val status: String) : Serializable

data class ShopState(val id: Long, val name: String, val status: String) : Serializable

data class OrderSettings(val returnsManaged: Boolean)

data class AuditRecord(
    val actorId: Long?, val actorRoles: String, val action: String, val entityType: String, val entityId: String?,
    val detail: String?, val shopId: Long?, val eventId: String?,
)

/** A notification for shops-service to send, applied once per event id (its order-effects endpoint). */
data class NotifyEffect(
    val eventId: String, val kind: String, val at: Instant, val targetId: Long, val notice: String, val params: Map<String, String?>, val linkId: Long?,
)

data class SubmitChange(
    val shopId: Long, val actorId: Long?, val actorRoles: String, val kind: String, val entityType: String, val entityId: Long?,
    val summary: String, val payload: JsonNode?,
)

data class PendingChange(val id: Long, val entityId: Long?, val kind: String, val summary: String?, val review: String) : Serializable

@FeignClient(name = "shops-service", url = "\${healthplus.services.shops-service}", primary = false)
interface ShopClient {
    @GetMapping("/internal/shops/states")
    fun states(@RequestParam ids: List<Long>): List<ShopState>

    @GetMapping("/internal/shops/{id}/order-settings")
    fun orderSettings(@PathVariable id: Long): OrderSettings

    @PostMapping("/internal/changes")
    fun submitChange(@RequestBody req: SubmitChange): PendingChange

    @PostMapping("/internal/audit")
    fun audit(@RequestBody entry: AuditRecord)

    @PostMapping("/internal/order-effects")
    fun notify(@RequestBody effect: NotifyEffect)
}

@Component
class Shops(private val client: ShopClient) {
    private fun <T> s(block: () -> T) = call("shops-service", "SHOP_SERVICE_UNAVAILABLE", "The shop cannot be read right now; try again", block)

    fun states(ids: Collection<Long>): Map<Long, ShopState> = if (ids.isEmpty()) emptyMap() else s { client.states(ids.distinct()) }.associateBy { it.id }
    fun state(id: Long): ShopState = states(listOf(id))[id] ?: throw ApiException.notFound("Shop")
    fun returnsManaged(id: Long): Boolean = s { client.orderSettings(id) }.returnsManaged
}

/**
 * Shop live writes wait for the Administration Department: the change goes to the shared queue (shops-service) and
 * runs here when approved ([com.healthplus.warehouse.api.InternalWarehouseController.applyChange]). Tests turn it off.
 */
@Component
class ChangeGate(
    private val shops: ShopClient,
    private val json: ObjectMapper,
    @Value("\${healthplus.shop.changes.gate:true}") private val gate: Boolean,
) {
    fun shouldQueue(applyApproved: Boolean): Boolean = gate && !applyApproved

    fun submit(caller: Caller, shopId: Long, kind: String, entityType: String, entityId: Long?, summary: String, payload: Any?): MessageReview =
        call("shops-service", "SHOP_SERVICE_UNAVAILABLE", "Cannot send the change for approval right now; try again") {
            shops.submitChange(SubmitChange(shopId, caller.userId, caller.rolesHeader, kind, entityType, entityId, summary, payload?.let { json.valueToTree(it) }))
        }.let { MessageReview.valueOf(it.review) }
}

// ---- finance-service ----

data class WalletMove(val amount: BigDecimal, val ref: String, val reason: String)

@FeignClient(name = "finance-service", url = "\${healthplus.services.finance-service}", primary = false)
interface FinanceClient {
    @PostMapping("/internal/wallets/{shopId}/actions/debit")
    fun debit(@PathVariable shopId: Long, @RequestBody req: WalletMove): JsonNode

    @PostMapping("/internal/wallets/{shopId}/actions/credit")
    fun credit(@PathVariable shopId: Long, @RequestBody req: WalletMove): JsonNode
}

@Component
class Finance(private val client: FinanceClient) {
    /** Takes [amount] RMB from the shop's wallet (409 INSUFFICIENT_BALANCE); credited back if the caller rolls back. */
    fun debit(shopId: Long, amount: BigDecimal, ref: String, reason: String) {
        call("finance-service", "FINANCE_SERVICE_UNAVAILABLE", "Payments are not available right now; try again") { client.debit(shopId, WalletMove(amount, ref, reason)) }
        onRollback("credit back $ref") { client.credit(shopId, WalletMove(amount, "$ref-REVERSED", "REVERSAL")) }
    }
}

// ---- user-service ----

data class UserDto(val id: Long, val displayName: String?, val netId: String? = null)

@FeignClient(name = "user-service", url = "\${healthplus.services.user-service}", primary = false)
interface UserClient {
    @GetMapping("/internal/users/{id}")
    fun get(@PathVariable id: Long): UserDto
}
