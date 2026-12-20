package com.healthplus.shops.finance

import com.healthplus.common.error.ApiException
import com.healthplus.shops.domain.BillKind
import com.healthplus.shops.domain.ShopRepository
import com.healthplus.shops.support.Caller
import org.slf4j.LoggerFactory
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.math.BigDecimal
import java.time.ZoneId

/*
 * The shop wallet, bills and deposits live in finance-service (its own schema). The app and the admin website reach
 * them through the gateway; this side keeps only what shops-service's own features need from finance.
 */

/** A bill was paid and the platform has the money (finance-service told us): listeners update what it paid for. */
data class BillSettled(val shopId: Long, val sourceType: String?, val sourceId: Long?)

data class FinanceBill(val number: String, val shopId: Long, val kind: BillKind, val status: String, val amount: BigDecimal)

data class FinanceWallet(val foreign: BigDecimal, val rmb: BigDecimal)

data class IssueBill(val shopId: Long, val kind: BillKind, val amount: BigDecimal, val sourceType: String, val sourceId: Long)

data class PayFromWallet(val shopId: Long, val actorId: Long?, val actorRoles: String)

data class WalletMove(val amount: BigDecimal, val ref: String, val reason: String)

/** finance-service's internal API (not routed by the gateway). */
// Not primary: tests replace it with a fake.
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

    @GetMapping("/internal/wallets/{shopId}")
    fun wallet(@PathVariable shopId: Long): FinanceWallet

    @PostMapping("/internal/wallets/{shopId}/actions/debit")
    fun debit(@PathVariable shopId: Long, @RequestBody req: WalletMove): FinanceWallet

    @PostMapping("/internal/wallets/{shopId}/actions/credit")
    fun credit(@PathVariable shopId: Long, @RequestBody req: WalletMove): FinanceWallet
}

/**
 * What shops-service's features ask of finance-service. Calls made inside a transaction are undone if that
 * transaction rolls back (an unpaid bill withdrawn, a debit credited back), so no bill or payout outlives the change
 * it belonged to. finance-service is idempotent per request, so a retry never charges twice.
 */
@Service
class FinanceService(private val client: FinanceClient) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** A paid service's bill, due in 7 days. */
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

    /** Pays [number] from the shop's RMB wallet at once (409 INSUFFICIENT_BALANCE). */
    fun payFromWallet(caller: Caller, shopId: Long, number: String): FinanceBill =
        call { client.payFromWallet(number, PayFromWallet(shopId, caller.userId, caller.rolesHeader)) }

    /** Takes [amount] RMB from the shop's wallet; [ref] identifies the payment (the same ref never debits twice). */
    fun debit(shopId: Long, amount: BigDecimal, ref: String, reason: String) {
        call { client.debit(shopId, WalletMove(amount, ref, reason)) }
        onRollback("credit back $ref") { client.credit(shopId, WalletMove(amount, "$ref-REVERSED", "REVERSAL")) }
    }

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

    companion object {
        val ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
    }
}

/**
 * Internal (finance-service → shops-service; not routed by the gateway). Delivered at least once and in order per
 * finance-service; each event is safe to apply twice.
 */
@RestController
class FinanceEventsController(
    private val shops: ShopRepository,
    private val events: ApplicationEventPublisher,
) {
    @PostMapping("/internal/finance-events")
    @Transactional
    fun receive(@RequestBody e: Map<String, Any?>) {
        val shopId = (e["shopId"] as Number?)?.toLong() ?: throw ApiException.badRequest("VALIDATION_FAILED", "shopId")
        when (e["type"]) {
            // Listeners act only on what still waits for payment, so a repeat changes nothing.
            "BILL_SETTLED" -> events.publishEvent(BillSettled(shopId, e["sourceType"] as String?, (e["sourceId"] as Number?)?.toLong()))
            // The copy shown in lists and on the dashboard; an older version than the one we have is ignored.
            "WALLET_CHANGED" -> {
                val version = (e["version"] as Number).toLong()
                shops.findById(shopId).ifPresent { s ->
                    if (version > s.walletVersion) {
                        s.balance = BigDecimal(e["balance"].toString())
                        s.walletUsd = BigDecimal(e["walletUsd"].toString())
                        s.walletVersion = version
                    }
                }
            }
            else -> throw ApiException.badRequest("UNKNOWN_EVENT", "Unknown finance event ${e["type"]}")
        }
    }
}
