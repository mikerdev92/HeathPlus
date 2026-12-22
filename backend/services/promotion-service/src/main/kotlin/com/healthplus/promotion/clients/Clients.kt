package com.healthplus.promotion.clients

import com.fasterxml.jackson.databind.node.ObjectNode
import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.kit.Caller
import com.healthplus.promotion.domain.BillKind
import com.healthplus.promotion.domain.ListingStatus
import com.healthplus.promotion.domain.ProductKind
import feign.FeignException
import org.slf4j.LoggerFactory
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import java.math.BigDecimal

// ---- products-service ----

/** products-service's internal API for promotions: product views as the shop's product lists show them. */
@FeignClient(name = "products-service", url = "\${healthplus.services.products-service}", primary = false)
interface ProductsClient {
    /** The products that still exist, any shop, without options. */
    @GetMapping("/internal/promo/products")
    fun products(@RequestParam ids: List<Long>): List<ObjectNode>

    /** The shop's products on sale with a price, newest first. */
    @GetMapping("/internal/promo/candidates")
    fun candidates(@RequestParam shopId: Long, @RequestParam(required = false) q: String?, @RequestParam page: Int, @RequestParam size: Int): PageResult<ObjectNode>

    /** Which of [numbers] (product numbers, upper case) are the shop's products on sale. */
    @GetMapping("/internal/promo/selling-numbers")
    fun sellingNumbers(@RequestParam shopId: Long, @RequestParam numbers: List<String>): List<String>
}

/** A product as products-service shows it ([view] goes out unchanged), with the fields promotions check. */
class Product(val view: ObjectNode) {
    private fun text(f: String): String? = view[f]?.takeUnless { it.isNull }?.asText()
    private fun decimal(f: String): BigDecimal? = view[f]?.takeUnless { it.isNull }?.decimalValue()

    val id: Long get() = view["id"].asLong()
    val shopId: Long get() = view["shopId"].asLong()
    val number: String get() = text("number").orEmpty()
    val name: String get() = text("name").orEmpty()
    val kind: ProductKind? get() = text("kind")?.let { runCatching { ProductKind.valueOf(it) }.getOrNull() }
    val inventoryId: String get() = text("inventoryId").orEmpty()
    val listingStatus: ListingStatus? get() = text("listingStatus")?.let { runCatching { ListingStatus.valueOf(it) }.getOrNull() }
    val price: BigDecimal? get() = decimal("price")
    val costPrice: BigDecimal? get() = decimal("costPrice")
    val stock: Int? get() = view["stock"]?.takeUnless { it.isNull }?.asInt()
    val selling: Boolean get() = listingStatus == ListingStatus.SELLING
}

/** Product lookups; 503 PRODUCTS_SERVICE_UNAVAILABLE when products-service cannot answer. */
@Component
class Products(private val client: ProductsClient) {
    fun byIds(ids: Collection<Long>): Map<Long, Product> {
        val distinct = ids.distinct()
        if (distinct.isEmpty()) return emptyMap()
        return distinct.chunked(500).flatMap { c -> call { client.products(c) } }.map { Product(it) }.associateBy { it.id }
    }

    fun candidates(shopId: Long, q: String?, page: Int, size: Int): PageResult<ObjectNode> = call { client.candidates(shopId, q, page, size) }

    fun sellingNumbers(shopId: Long, numbers: List<String>): Set<String> =
        if (numbers.isEmpty()) emptySet() else call { client.sellingNumbers(shopId, numbers) }.map { it.uppercase() }.toSet()

    /** The shop's priced products on sale among [ids]; UNKNOWN_PRODUCTS names the others. */
    fun onSale(shopId: Long, ids: Collection<Long>): Map<Long, Product> {
        val found = byIds(ids).filterValues { it.shopId == shopId && it.selling && it.price != null }
        val missing = ids.distinct() - found.keys
        if (missing.isNotEmpty()) throw ApiException.badRequest("UNKNOWN_PRODUCTS", "Not priced products on sale in this shop: ${missing.joinToString(",")}")
        return found
    }

    private fun <T> call(block: () -> T): T = try {
        block()
    } catch (e: ApiException) {
        throw e
    } catch (e: Exception) {
        throw ApiException(503, "PRODUCTS_SERVICE_UNAVAILABLE", "Products cannot be read right now; try again")
    }
}

// ---- shops-service ----

/**
 * What an ad can be made from: an approved Publication censorship notice (with [requestedAt] and [description]), or
 * an approved Publication censorship image ad with its picture ([imageKey], the shop's media key) and [position].
 */
data class ShopNoticeView(
    val id: Long, val title: String, val content: String, val imageKey: String? = null, val position: String? = null,
    val requestedAt: java.time.Instant? = null, val description: String? = null,
    val withContact: Boolean = false, val withImages: Boolean = false,
    /** Image ads (a Publication censorship image ad): its additional and contact info, and the picture's path. */
    val additionalInfo: String? = null, val contactInfo: String? = null, val imageUrl: String? = null,
)

data class AuditRecord(
    val actorId: Long?, val actorRoles: String, val action: String, val entityType: String, val entityId: String?,
    val detail: String?, val shopId: Long?, val eventId: String?,
)

@FeignClient(name = "shops-service", url = "\${healthplus.services.shops-service}", primary = false)
interface ShopClient {
    @PostMapping("/internal/audit")
    fun audit(@RequestBody entry: AuditRecord)
}

// ---- media-service ----

data class MediaInfo(val key: String, val name: String?, val kind: String, val reviewStatus: String)

@FeignClient(name = "media-service", url = "\${healthplus.services.media-service}", primary = false)
interface MediaClient {
    /** 404 when the shop has no such file. */
    @GetMapping("/internal/media/{shopId}/{key}")
    fun media(@PathVariable shopId: Long, @PathVariable key: String): MediaInfo
}

/** Image ads may show only pictures of the shop that the platform approved. */
@Component
class Pictures(private val media: MediaClient) {
    /** The picture's public path, or 404 File / BAD_TYPE / IMAGE_NOT_APPROVED; 503 when media-service is down. */
    fun requireApproved(shopId: Long, key: String): String {
        val f = try {
            media.media(shopId, key)
        } catch (e: FeignException.NotFound) {
            throw ApiException.notFound("File")
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException(503, "MEDIA_SERVICE_UNAVAILABLE", "Cannot check the picture right now; try again")
        }
        if (f.kind != "IMAGE") throw ApiException.badRequest("BAD_TYPE", "Only a picture can be used here")
        if (f.reviewStatus != "APPROVED") {
            throw ApiException.conflict("IMAGE_NOT_APPROVED", "Only pictures the admin has approved can be used on products and ads")
        }
        return PATH + f.key
    }

    companion object {
        const val PATH = "/api/shop/media/"
    }
}

// ---- finance-service ----

data class FinanceBill(val number: String, val shopId: Long, val kind: BillKind, val status: String, val amount: BigDecimal)

data class IssueBill(val shopId: Long, val kind: BillKind, val amount: BigDecimal, val sourceType: String, val sourceId: Long)

data class PayFromWallet(val shopId: Long, val actorId: Long?, val actorRoles: String)

@FeignClient(name = "finance-service", url = "\${healthplus.services.finance-service}", primary = false)
interface FinanceClient {
    @PostMapping("/internal/bills")
    fun issue(@RequestBody req: IssueBill): FinanceBill

    @GetMapping("/internal/bills/by-source")
    fun bySource(@RequestParam shopId: Long, @RequestParam sourceType: String, @RequestParam sourceId: Long): FinanceBill

    @PostMapping("/internal/bills/{number}/actions/pay-wallet")
    fun payFromWallet(@PathVariable number: String, @RequestBody req: PayFromWallet): FinanceBill

    @DeleteMapping("/internal/bills/{number}")
    fun cancelUnpaid(@PathVariable number: String, @RequestParam shopId: Long)
}

/**
 * Bills of the paid services (Notice news, image ads, Lowest service). A bill issued inside a transaction is withdrawn
 * if that transaction rolls back, so no bill outlives the request it belonged to.
 */
@Component
class Finance(private val client: FinanceClient) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun issue(shopId: Long, kind: BillKind, amount: BigDecimal, sourceType: String, sourceId: Long): FinanceBill {
        val bill = call { client.issue(IssueBill(shopId, kind, amount, sourceType, sourceId)) }
        onRollback("withdraw bill ${bill.number}") { client.cancelUnpaid(bill.number, shopId) }
        return bill
    }

    /** The latest bill of a paid service, or null. */
    fun billOf(shopId: Long, sourceType: String, sourceId: Long): FinanceBill? = try {
        call { client.bySource(shopId, sourceType, sourceId) }
    } catch (e: ApiException) {
        if (e.status == 404) null else throw e
    }

    /** Withdraws the latest bill of a paid service while it still waits for payment; a paid bill is left alone. */
    fun withdrawUnpaid(shopId: Long, sourceType: String, sourceId: Long) {
        val bill = billOf(shopId, sourceType, sourceId)?.takeIf { it.status == "WAITING_PAYMENT" } ?: return
        call { client.cancelUnpaid(bill.number, shopId) }
    }

    /** Pays [number] from the shop's RMB wallet at once (409 INSUFFICIENT_BALANCE). */
    fun payFromWallet(caller: Caller, shopId: Long, number: String): FinanceBill =
        call { client.payFromWallet(number, PayFromWallet(shopId, caller.userId, caller.rolesHeader)) }

    private fun <T> call(block: () -> T): T = try {
        block()
    } catch (e: ApiException) {
        throw e
    } catch (e: Exception) {
        log.warn("finance-service call failed: {}", e.message)
        throw ApiException(503, "FINANCE_SERVICE_UNAVAILABLE", "Payments are not available right now; try again")
    }

    private fun onRollback(what: String, undo: () -> Unit) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return
        TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
            override fun afterCompletion(status: Int) {
                if (status != TransactionSynchronization.STATUS_ROLLED_BACK) return
                try {
                    undo()
                } catch (e: Exception) {
                    log.error("Could not {} after a rollback; fix it in finance-service", what, e)
                }
            }
        })
    }
}
