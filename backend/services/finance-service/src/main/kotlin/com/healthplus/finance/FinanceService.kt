package com.healthplus.finance

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.finance.domain.Bill
import com.healthplus.finance.domain.BillKind
import com.healthplus.finance.domain.BillPayMethod
import com.healthplus.finance.domain.BillRepository
import com.healthplus.finance.domain.BillStatus
import com.healthplus.finance.domain.Currency
import com.healthplus.finance.domain.DepositMethod
import com.healthplus.finance.domain.DepositRepository
import com.healthplus.finance.domain.DepositStatus
import com.healthplus.finance.domain.Wallet
import com.healthplus.finance.domain.WalletDeposit
import com.healthplus.finance.domain.WalletMove
import com.healthplus.finance.domain.WalletMoveRepository
import com.healthplus.finance.domain.WalletRepository
import com.healthplus.finance.outbox.Outbox
import com.healthplus.finance.support.Caller
import com.healthplus.finance.support.MAX_PAGE_SIZE
import com.healthplus.finance.support.likePattern
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.domain.Specification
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
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Size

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


/** Internal: a paid service's bill (shops-service's ads and Lowest service). */
data class IssueBillRequest(
    @field:NotNull val shopId: Long?,
    @field:NotNull val kind: BillKind?,
    @field:NotNull @field:DecimalMin("0.00") @field:Digits(integer = 12, fraction = 2) val amount: BigDecimal?,
    @field:NotBlank @field:Size(max = 20) val sourceType: String?,
    @field:NotNull val sourceId: Long?,
)

/** Internal: a wallet payment made by a signed-in user through another service (an ad's Pay from wallet). */
data class InternalPayRequest(@field:NotNull val shopId: Long?, val actorId: Long?, val actorRoles: String = "")

/** Internal: take money from (or give it back to) a shop's wallet; [ref] makes it idempotent. */
data class WalletMoveRequest(
    @field:NotNull @field:DecimalMin("0.01") @field:Digits(integer = 12, fraction = 2) val amount: BigDecimal?,
    @field:NotBlank @field:Size(max = 64) val ref: String?,
    @field:NotBlank @field:Size(max = 40) val reason: String?,
)

/**
 * Shop wallet, bills and deposits. Bills come from the paid services (Notice news, image ads, Lowest service) and
 * from the platform (commission, delivery). Paying from the wallet takes the RMB balance at once; other methods wait
 * for the platform to confirm the payment. Shops live in shops-service: it is told about settled bills and wallet
 * changes through the outbox.
 */
@Service
class FinanceService(
    private val wallets: WalletRepository,
    private val bills: BillRepository,
    private val deposits: DepositRepository,
    private val moves: WalletMoveRepository,
    private val outbox: Outbox,
    private val clock: Clock,
) {
    @Transactional(readOnly = true)
    fun wallet(shopId: Long): WalletView = wallets.findById(shopId).map { WalletView(it.walletUsd, it.balance) }
        .orElse(WalletView(BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2)))

    @Transactional(readOnly = true)
    fun bills(shopId: Long?, status: BillStatus?, q: String?, page: Int, size: Int): BillPageView {
        val text = q?.trim()?.takeIf { it.isNotEmpty() }
        val spec = Specification<Bill> { r, _, cb ->
            cb.and(
                *listOfNotNull(
                    shopId?.let { cb.equal(r.get<Long>("shopId"), it) },
                    text?.let { cb.like(cb.lower(r.get("billNo")), likePattern(it), '\\') },
                    status?.let { cb.equal(r.get<BillStatus>("status"), it) },
                ).toTypedArray(),
            )
        }
        val result = bills.findAll(spec, PageRequest.of((page - 1).coerceAtLeast(0), size.coerceIn(1, MAX_PAGE_SIZE), SORT_ISSUED))
        val byStatus = bills.countByStatus(shopId, text?.let(::likePattern)).associate { it.key to it.count }
        val counts = linkedMapOf("ALL" to byStatus.values.sum()) + BillStatus.values().associate { it.name to (byStatus[it.name] ?: 0L) }
        return BillPageView(PageResult(result.content.map { it.view() }, result.totalElements, result.number + 1, result.size), counts)
    }

    @Transactional(readOnly = true)
    fun bill(shopId: Long, number: String): BillView = (bills.findByBillNoAndShopId(number, shopId) ?: throw ApiException.notFound("Bill")).view()

    @Transactional(readOnly = true)
    fun billBySource(shopId: Long, sourceType: String, sourceId: Long): BillView =
        (bills.findFirstByShopIdAndSourceTypeAndSourceIdOrderByIdDesc(shopId, sourceType, sourceId) ?: throw ApiException.notFound("Bill")).view()

    @Transactional
    fun pay(caller: Caller, shopId: Long, number: String, method: BillPayMethod): BillView {
        val b = bills.findByBillNoAndShopId(number, shopId) ?: throw ApiException.notFound("Bill")
        if (b.status != BillStatus.WAITING_PAYMENT) throw ApiException.conflict("BILL_ALREADY_PAID", "This bill is already paid")
        val now = Instant.now(clock)
        b.payMethod = method
        b.paidAt = now
        if (method == BillPayMethod.SHOP_WALLET) {
            val w = wallets.lock(shopId)
            if (w == null || w.balance < b.amount) throw ApiException.conflict("INSUFFICIENT_BALANCE", "The shop wallet does not have enough money")
            w.balance = w.balance - b.amount
            w.updatedAt = now
            changed(w)
            // The platform takes wallet payments itself: nothing to confirm.
            b.status = BillStatus.COMPLETED
            b.confirmedAt = now
            outbox.billSettled(shopId, b.sourceType, b.sourceId, b.billNo)
        } else {
            b.status = BillStatus.WAITING_CONFIRM
        }
        changed(b)
        outbox.audit(caller, "BILL_PAY", "Bill", b.billNo, shopId, "$method ${b.amount}")
        return b.view()
    }

    /** Admin: the payment arrived. */
    @Transactional
    fun confirm(caller: Caller, number: String): BillView {
        val b = bills.findByBillNo(number) ?: throw ApiException.notFound("Bill")
        if (b.status != BillStatus.WAITING_CONFIRM) throw ApiException.conflict("INVALID_STATE", "Only paid bills can be confirmed")
        b.status = BillStatus.COMPLETED
        b.confirmedAt = Instant.now(clock)
        changed(b)
        outbox.billSettled(b.shopId, b.sourceType, b.sourceId, b.billNo)
        outbox.audit(caller, "BILL_CONFIRM", "Bill", b.billNo, b.shopId, null)
        return b.view()
    }

    /**
     * A new bill, due in 7 days. Idempotent per paid service ([sourceType], [sourceId], [kind]): asking again returns
     * the bill already issued, so a caller may retry after a timeout.
     */
    @Transactional
    fun issue(shopId: Long, kind: BillKind, amount: BigDecimal, sourceType: String, sourceId: Long): BillView {
        bills.findFirstByShopIdAndKindAndSourceTypeAndSourceId(shopId, kind, sourceType, sourceId)?.let { return it.view() }
        val now = Instant.now(clock)
        val day = LocalDate.ofInstant(now, ZONE)
        val b = bills.saveAndFlush(
            Bill(shopId, "BL-" + java.util.UUID.randomUUID().toString().replace("-", "").take(20), kind, BillStatus.WAITING_PAYMENT, amount, now,
                day.plusDays(7), sourceType = sourceType, sourceId = sourceId),
        )
        // Unique and readable once the id is known: issue day + id.
        b.billNo = "BL" + day.format(DateTimeFormatter.BASIC_ISO_DATE) + "%06d".format(b.id!! % 1_000_000)
        changed(b)
        return b.view()
    }

    /** Internal: withdraws an unpaid bill whose paid service was never created (the caller's transaction rolled back). */
    @Transactional
    fun cancelUnpaid(shopId: Long, number: String) {
        val b = bills.findByBillNoAndShopId(number, shopId) ?: return
        if (b.status == BillStatus.WAITING_PAYMENT) {
            bills.delete(b)
            outbox.billDeleted(b)
        }
    }

    @Transactional(readOnly = true)
    fun deposits(shopId: Long?, status: DepositStatus?, page: Int, size: Int): PageResult<DepositView> {
        val spec = Specification<WalletDeposit> { r, _, cb ->
            cb.and(
                *listOfNotNull(
                    shopId?.let { cb.equal(r.get<Long>("shopId"), it) },
                    status?.let { cb.equal(r.get<DepositStatus>("status"), it) },
                ).toTypedArray(),
            )
        }
        val result = deposits.findAll(spec, PageRequest.of((page - 1).coerceAtLeast(0), size.coerceIn(1, MAX_PAGE_SIZE), SORT_REQUESTED))
        return PageResult(result.content.map { it.view() }, result.totalElements, result.number + 1, result.size)
    }

    /** The balance changes only once the platform confirms the money arrived. */
    @Transactional
    fun requestDeposit(caller: Caller, shopId: Long, req: DepositRequest): DepositView {
        if (req.currency!! !in req.method!!.currencies) {
            throw ApiException.badRequest("METHOD_CURRENCY", "${req.method} does not take ${req.currency}")
        }
        val d = deposits.save(WalletDeposit(shopId, req.amount!!, req.currency, req.method, req.collateral, requestedAt = Instant.now(clock)))
        changed(d)
        outbox.audit(caller, "DEPOSIT_REQUEST", "WalletDeposit", d.id, shopId, "${d.amount} ${d.currency} ${d.method}")
        return d.view()
    }

    /** Admin: completes (adds to the wallet) or fails a pending deposit. */
    @Transactional
    fun decideDeposit(caller: Caller, id: Long, complete: Boolean): DepositView {
        val d = deposits.findById(id).orElseThrow { ApiException.notFound("Deposit") }
        if (d.status != DepositStatus.PENDING) throw ApiException.conflict("INVALID_STATE", "This deposit was already decided")
        val now = Instant.now(clock)
        d.status = if (complete) DepositStatus.COMPLETED else DepositStatus.FAILED
        d.decidedAt = now
        changed(d)
        if (complete) {
            val w = lockOrCreate(d.shopId, now)
            if (d.currency == Currency.USD) w.walletUsd = w.walletUsd + d.amount else w.balance = w.balance + d.amount
            w.updatedAt = now
            changed(w)
        }
        outbox.audit(caller, if (complete) "DEPOSIT_COMPLETE" else "DEPOSIT_FAIL", "WalletDeposit", id, d.shopId, "${d.amount} ${d.currency}")
        return d.view()
    }

    /**
     * Internal: takes [amount] RMB from the wallet (negative [credit] = false) or gives it back. The same ref twice
     * moves the money once and returns the wallet as it is.
     */
    @Transactional
    fun move(shopId: Long, req: WalletMoveRequest, credit: Boolean): WalletView {
        val ref = req.ref!!.trim()
        val now = Instant.now(clock)
        val w = lockOrCreate(shopId, now)
        if (moves.findByRef(ref) != null) return WalletView(w.walletUsd, w.balance)
        val amount = req.amount!!
        if (!credit && w.balance < amount) throw ApiException.conflict("INSUFFICIENT_BALANCE", "The shop wallet does not have enough money")
        w.balance = if (credit) w.balance + amount else w.balance - amount
        w.updatedAt = now
        moves.save(WalletMove(shopId, ref, if (credit) amount else amount.negate(), req.reason!!.trim(), now))
        changed(w)
        return WalletView(w.walletUsd, w.balance)
    }

    @Transactional(readOnly = true)
    fun billCounts(shopId: Long): Map<String, Long> {
        val byStatus = bills.countByStatus(shopId).associate { it.key to it.count }
        return BillStatus.values().associate { it.name to (byStatus[it.name] ?: 0L) }
    }

    private fun lockOrCreate(shopId: Long, now: Instant): Wallet =
        wallets.lock(shopId) ?: wallets.saveAndFlush(Wallet(shopId, updatedAt = now)).let { wallets.lock(shopId)!! }

    /** Flushes so the version is the new one, then tells shops-service. */
    private fun changed(w: Wallet) {
        wallets.saveAndFlush(w)
        outbox.walletChanged(w)
    }

    /** Flushes so the version is the new one, then sends shops-service its copy of the bill. */
    private fun changed(b: Bill) {
        bills.saveAndFlush(b)
        outbox.billChanged(b)
    }

    private fun changed(d: WalletDeposit) {
        deposits.saveAndFlush(d)
        outbox.depositChanged(d)
    }

    companion object {
        val ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
        private val SORT_ISSUED = Sort.by(Sort.Order.desc("issuedAt"), Sort.Order.desc("id"))
        private val SORT_REQUESTED = Sort.by(Sort.Order.desc("requestedAt"), Sort.Order.desc("id"))
    }
}

fun Bill.view() = BillView(billNo, shopId, kind, status, amount, issuedAt, dueDate, paidAt, confirmedAt, payMethod)

fun WalletDeposit.view() = DepositView(
    id!!, "DP" + LocalDate.ofInstant(requestedAt, FinanceService.ZONE).format(DateTimeFormatter.BASIC_ISO_DATE) + "-%04d".format(id % 10_000),
    shopId, amount, currency, method, collateral, requestedAt, status,
)
