package com.healthplus.shop.finance

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.shop.domain.Bill
import com.healthplus.shop.domain.BillKind
import com.healthplus.shop.domain.BillPayMethod
import com.healthplus.shop.domain.BillRepository
import com.healthplus.shop.domain.BillStatus
import com.healthplus.shop.domain.Currency
import com.healthplus.shop.domain.DepositMethod
import com.healthplus.shop.domain.DepositRepository
import com.healthplus.shop.domain.DepositStatus
import com.healthplus.shop.domain.ShopRepository
import com.healthplus.shop.domain.WalletDeposit
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import com.healthplus.shop.support.Queries
import com.healthplus.shop.support.SortBy
import com.healthplus.shop.support.Where
import com.healthplus.shop.support.containsAny
import com.healthplus.shop.support.counts
import com.healthplus.shop.support.pageRequest
import com.healthplus.shop.support.toResult
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.validation.constraints.DecimalMax
import javax.validation.constraints.DecimalMin
import javax.validation.constraints.Digits
import javax.validation.constraints.NotNull

/** A bill was paid and the platform has the money; published inside the transaction (listeners update what it paid for). */
data class BillSettled(val shopId: Long, val sourceType: String?, val sourceId: Long?)

data class WalletView(val foreign: BigDecimal, val rmb: BigDecimal)

/** android domain Bill: [number] is the id the app uses. */
data class BillView(
    val number: String, val shopId: Long, val kind: BillKind, val status: BillStatus, val amount: BigDecimal, val issuedAt: Instant,
    val dueDate: LocalDate, val paidAt: Instant?, val confirmedAt: Instant?, val payMethod: BillPayMethod?,
)

data class BillPageView(val page: PageResult<BillView>, val counts: Map<String, Long>)

data class PayBillRequest(@field:NotNull val method: BillPayMethod?)

data class DepositView(
    val id: Long, val number: String, val shopId: Long, val amount: BigDecimal, val currency: Currency, val method: DepositMethod,
    val collateral: Boolean, val requestedAt: Instant, val status: DepositStatus,
)

data class DepositRequest(
    @field:NotNull @field:DecimalMin("1.00") @field:DecimalMax("1000000.00") @field:Digits(integer = 7, fraction = 2) val amount: BigDecimal?,
    @field:NotNull val currency: Currency?,
    @field:NotNull val method: DepositMethod?,
    val collateral: Boolean = false,
)

/**
 * Shop wallet, bills and deposits. Bills come from the paid services (Notice news, image ads, Lowest service) and
 * from the platform (commission, delivery). Paying from the wallet takes the RMB balance at once; other methods wait
 * for the platform to confirm the payment.
 */
@Service
class FinanceService(
    private val bills: BillRepository,
    private val deposits: DepositRepository,
    private val shops: ShopRepository,
    private val queries: Queries,
    private val audit: Auditor,
    private val events: org.springframework.context.ApplicationEventPublisher,
    private val clock: Clock,
) {
    @Transactional(readOnly = true)
    fun wallet(shopId: Long): WalletView {
        val s = shops.findById(shopId).orElseThrow { ApiException.notFound("Shop") }
        return WalletView(s.walletUsd, s.balance)
    }

    @Transactional(readOnly = true)
    fun bills(shopId: Long?, status: BillStatus?, q: String?, page: Int, size: Int): BillPageView {
        val base: Where<Bill> = { r, _, cb ->
            listOfNotNull(shopId?.let { cb.equal(r.get<Long>("shopId"), it) }, q?.takeIf { it.isNotBlank() }?.let { cb.containsAny(r, it, "billNo") })
        }
        val tab: Where<Bill> = { r, cq, cb -> base(r, cq, cb) + listOfNotNull(status?.let { cb.equal(r.get<BillStatus>("status"), it) }) }
        val result = queries.page(Bill::class.java, tab, listOf(SortBy("issuedAt", false), SortBy("id", false)), pageRequest(page, size))
        val byStatus = queries.countBy(Bill::class.java, "status", base)
        val c = linkedMapOf("ALL" to byStatus.values.sum()) + BillStatus.values().associate { it.name to (byStatus[it.name] ?: 0L) }
        return BillPageView(result.toResult { it.view() }, c)
    }

    @Transactional(readOnly = true)
    fun bill(shopId: Long, number: String): BillView = (bills.findByBillNoAndShopId(number, shopId) ?: throw ApiException.notFound("Bill")).view()

    @Transactional
    fun pay(caller: Caller, shopId: Long, number: String, method: BillPayMethod): BillView {
        val b = bills.findByBillNoAndShopId(number, shopId) ?: throw ApiException.notFound("Bill")
        if (b.status != BillStatus.WAITING_PAYMENT) throw ApiException.conflict("BILL_ALREADY_PAID", "This bill is already paid")
        val now = Instant.now(clock)
        b.payMethod = method
        b.paidAt = now
        if (method == BillPayMethod.SHOP_WALLET) {
            val s = shops.findById(shopId).orElseThrow { ApiException.notFound("Shop") }
            if (s.balance < b.amount) throw ApiException.conflict("INSUFFICIENT_BALANCE", "The shop wallet does not have enough money")
            s.balance = s.balance - b.amount
            // The platform takes wallet payments itself: nothing to confirm.
            b.status = BillStatus.COMPLETED
            b.confirmedAt = now
            events.publishEvent(BillSettled(shopId, b.sourceType, b.sourceId))
        } else {
            b.status = BillStatus.WAITING_CONFIRM
        }
        audit.record(caller, "BILL_PAY", "Bill", b.billNo, shopId, "$method ${b.amount}")
        return b.view()
    }

    /** Admin: the payment arrived. */
    @Transactional
    fun confirm(caller: Caller, number: String): BillView {
        val b = bills.findByBillNo(number) ?: throw ApiException.notFound("Bill")
        if (b.status != BillStatus.WAITING_CONFIRM) throw ApiException.conflict("INVALID_STATE", "Only paid bills can be confirmed")
        b.status = BillStatus.COMPLETED
        b.confirmedAt = Instant.now(clock)
        events.publishEvent(BillSettled(b.shopId, b.sourceType, b.sourceId))
        audit.record(caller, "BILL_CONFIRM", "Bill", b.billNo, b.shopId, null)
        return b.view()
    }

    /** A new bill (paid services, or the platform's commission and delivery bills), due in 7 days. */
    @Transactional
    fun issue(shopId: Long, kind: BillKind, amount: BigDecimal, sourceType: String?, sourceId: Long?): Bill {
        val now = Instant.now(clock)
        val day = LocalDate.ofInstant(now, ZONE)
        val b = bills.save(
            Bill(shopId, "BL-" + java.util.UUID.randomUUID().toString().replace("-", "").take(20), kind, BillStatus.WAITING_PAYMENT, amount, now,
                day.plusDays(7), sourceType = sourceType, sourceId = sourceId),
        )
        // Unique and readable once the id is known: issue day + id (flushed with the transaction).
        b.billNo = "BL" + day.format(DateTimeFormatter.BASIC_ISO_DATE) + "%06d".format(b.id!! % 1_000_000)
        return b
    }

    @Transactional(readOnly = true)
    fun deposits(shopId: Long?, status: DepositStatus?, page: Int, size: Int): PageResult<DepositView> {
        val where: Where<WalletDeposit> = { r, _, cb ->
            listOfNotNull(shopId?.let { cb.equal(r.get<Long>("shopId"), it) }, status?.let { cb.equal(r.get<DepositStatus>("status"), it) })
        }
        return queries.page(WalletDeposit::class.java, where, listOf(SortBy("requestedAt", false), SortBy("id", false)), pageRequest(page, size))
            .toResult { it.view() }
    }

    /** The balance changes only once the platform confirms the money arrived. */
    @Transactional
    fun requestDeposit(caller: Caller, shopId: Long, req: DepositRequest): DepositView {
        if (req.currency!! !in req.method!!.currencies) {
            throw ApiException.badRequest("METHOD_CURRENCY", "${req.method} does not take ${req.currency}")
        }
        val d = deposits.save(WalletDeposit(shopId, req.amount!!, req.currency, req.method, req.collateral, requestedAt = Instant.now(clock)))
        audit.record(caller, "DEPOSIT_REQUEST", "WalletDeposit", d.id, shopId, "${d.amount} ${d.currency} ${d.method}")
        return d.view()
    }

    /** Admin: completes (adds to the wallet) or fails a pending deposit. */
    @Transactional
    fun decideDeposit(caller: Caller, id: Long, complete: Boolean): DepositView {
        val d = deposits.findById(id).orElseThrow { ApiException.notFound("Deposit") }
        if (d.status != DepositStatus.PENDING) throw ApiException.conflict("INVALID_STATE", "This deposit was already decided")
        d.status = if (complete) DepositStatus.COMPLETED else DepositStatus.FAILED
        d.decidedAt = Instant.now(clock)
        if (complete) {
            val s = shops.findById(d.shopId).orElseThrow { ApiException.notFound("Shop") }
            if (d.currency == Currency.USD) s.walletUsd = s.walletUsd + d.amount else s.balance = s.balance + d.amount
        }
        audit.record(caller, if (complete) "DEPOSIT_COMPLETE" else "DEPOSIT_FAIL", "WalletDeposit", id, d.shopId, "${d.amount} ${d.currency}")
        return d.view()
    }

    @Transactional(readOnly = true)
    fun billCounts(shopId: Long): Map<BillStatus, Long> = counts(BillStatus.values().asList(), bills.countByStatus(shopId)) { it.name }

    companion object {
        val ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
    }
}

fun Bill.view() = BillView(billNo, shopId, kind, status, amount, issuedAt, dueDate, paidAt, confirmedAt, payMethod)

fun WalletDeposit.view() = DepositView(
    id!!, "DP" + LocalDate.ofInstant(requestedAt, FinanceService.ZONE).format(DateTimeFormatter.BASIC_ISO_DATE) + "-%04d".format(id % 10_000),
    shopId, amount, currency, method, collateral, requestedAt, status,
)
