package com.healthplus.app.data.finance

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Synced
import com.healthplus.app.data.remote.shop.BillDto
import com.healthplus.app.data.remote.shop.DepositBody
import com.healthplus.app.data.remote.shop.DepositDto
import com.healthplus.app.data.remote.shop.PAGE_SIZE
import com.healthplus.app.data.remote.shop.PayBillBody
import com.healthplus.app.data.remote.shop.ShopFeatureApi
import com.healthplus.app.data.remote.shop.WalletDto
import com.healthplus.app.data.remote.shop.allPages
import com.healthplus.app.data.remote.shop.enumOr
import com.healthplus.app.data.remote.shop.enumOrNull
import com.healthplus.app.data.remote.shop.map
import com.healthplus.app.data.remote.shop.mapData
import com.healthplus.app.data.remote.write
import com.healthplus.app.data.shop.IsoTime
import com.healthplus.app.domain.Bill
import com.healthplus.app.domain.BillKind
import com.healthplus.app.domain.BillPayMethod
import com.healthplus.app.domain.BillStatus
import com.healthplus.app.domain.DepositMethod
import com.healthplus.app.domain.DepositStatus
import com.healthplus.app.domain.SaleCurrency
import com.healthplus.app.domain.ShopWallet
import com.healthplus.app.domain.WalletDeposit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Financial pages from shops-service: wallet balances, bills (paid services, commission, delivery) and wallet
 * deposits. Saved for offline viewing; paying and depositing need the network. A bill paid from the shop wallet is
 * settled at once (the wallet must cover it); other methods wait for the platform to confirm the payment.
 */
@Singleton
class FinanceRepository @Inject constructor(private val api: ShopFeatureApi, cached: CachedCall) {
    val walletSync = Synced(ShopWallet(0.0, 0.0)) {
        cached.get("finance.wallet", WalletDto.serializer()) { api.wallet() }.map { ShopWallet(it.foreign, it.rmb) }
    }

    val billSync = Synced(emptyList<Bill>()) {
        cached.allPages("finance.bills", BillDto.serializer()) { api.bills(null, it, PAGE_SIZE).mapData { p -> p.page } }.map { l -> l.map { it.toBill() } }
    }

    val depositSync = Synced(emptyList<WalletDeposit>()) {
        cached.allPages("finance.deposits", DepositDto.serializer()) { api.deposits(it, PAGE_SIZE) }.map { l -> l.map { it.toDeposit() } }
    }

    /** Shop wallet balances: foreign currency (USD) and RMB. */
    fun wallet(): ShopWallet = walletSync.current

    /** Bills of [status], newest first. */
    fun bills(status: BillStatus): List<Bill> = billSync.current.filter { it.status == status }

    fun bill(number: String): Bill? = billSync.current.firstOrNull { it.number == number }

    /** Pays an unpaid bill with [method]; the bills and the wallet reload. */
    suspend fun payBill(number: String, method: BillPayMethod): ApiResult<*> =
        billSync.write(walletSync) { api.payBill(number, PayBillBody(method.name)) }

    /** All deposit requests, newest first (for the History page). */
    fun deposits(): List<WalletDeposit> = depositSync.current

    /** Sends a deposit request; the balance changes only once the platform confirms the payment. */
    suspend fun requestDeposit(amount: Double, currency: SaleCurrency, method: DepositMethod, collateral: Boolean): ApiResult<*> =
        depositSync.write(walletSync) { api.deposit(DepositBody(amount, currency.name, method.name, collateral)) }
}

private fun BillDto.toBill(): Bill {
    val issued = IsoTime.localMinute(issuedAt)
    return Bill(
        number = number, kind = enumOr(kind, BillKind.COMMISSION), status = enumOr(status, BillStatus.WAITING_PAYMENT), amount = amount,
        issuedAt = issued.take(10), dueDate = dueDate, paidAt = paidAt?.let(IsoTime::localDay), confirmedAt = confirmedAt?.let(IsoTime::localDay),
        sentTime = issued.drop(11).ifEmpty { "00:00" }, payMethod = enumOrNull<BillPayMethod>(payMethod),
    )
}

private fun DepositDto.toDeposit() = WalletDeposit(
    id = id, amount = amount, currency = enumOr(currency, SaleCurrency.RMB), method = enumOr(method, DepositMethod.BANK_TRANSFER),
    collateral = collateral, requestedAt = IsoTime.localMinute(requestedAt), status = enumOr(status, DepositStatus.PENDING), number = number,
)
