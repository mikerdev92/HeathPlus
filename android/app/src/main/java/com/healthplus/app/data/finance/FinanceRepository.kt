package com.healthplus.app.data.finance

import com.healthplus.app.domain.Bill
import com.healthplus.app.domain.BillKind
import com.healthplus.app.domain.BillPayMethod
import com.healthplus.app.domain.BillStatus
import com.healthplus.app.domain.DepositMethod
import com.healthplus.app.domain.DepositStatus
import com.healthplus.app.domain.SaleCurrency
import com.healthplus.app.domain.ShopWallet
import com.healthplus.app.domain.WalletDeposit
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Financial pages: example data until the finance service exists. */
@Singleton
class FinanceRepository @Inject constructor() {
    /** Shop wallet balances: foreign currency (USD) and RMB. */
    fun wallet(): ShopWallet = ShopWallet(foreign = 12_480.50, rmb = 86_325.00)

    /** Bill list: example bills of [status], newest first. */
    fun bills(status: BillStatus): List<Bill> = synchronized(bills) { bills.filter { it.status == status } }

    fun bill(number: String): Bill? = synchronized(bills) { bills.firstOrNull { it.number == number } }

    /** Marks an unpaid bill as paid today with [method]; it then waits for the platform to confirm it. */
    fun payBill(number: String, method: BillPayMethod): Boolean = synchronized(bills) {
        val i = bills.indexOfFirst { it.number == number && it.status == BillStatus.WAITING_PAYMENT }
        if (i < 0) return false
        bills[i] = bills[i].copy(status = BillStatus.WAITING_CONFIRM, payMethod = method,
            paidAt = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()))
        true
    }

    private val bills: MutableList<Bill> = run {
        val iso = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        fun day(off: Int) = iso.format(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, off) }.time)
        (0 until 120).map { i ->
            val k = i * 41 + 7
            val kind = BillKind.entries[k % BillKind.entries.size]
            val issued = -(i + k % 2)
            // The newest bills are not paid yet, the next ones wait for confirmation, the rest are done.
            val status = when { i < 24 -> BillStatus.WAITING_PAYMENT; i < 46 -> BillStatus.WAITING_CONFIRM; else -> BillStatus.COMPLETED }
            val base = when (kind) {
                BillKind.NOTICE_NEWS -> 300.0; BillKind.IMAGE_AD -> 800.0; BillKind.LOWEST_SERVICE -> 150.0
                BillKind.COMMISSION -> 2_000.0; BillKind.DELIVERY -> 600.0
            }
            // Paid and confirmed dates never lie in the future.
            val paid = if (status == BillStatus.WAITING_PAYMENT) null else day(minOf(0, issued + 1 + k % 4))
            val confirmed = if (status == BillStatus.COMPLETED) day(minOf(0, issued + 3 + k % 4)) else null
            Bill("BL" + day(issued).replace("-", "") + "%03d".format(i), kind, status, base + k % 37 * 25.5,
                day(issued), day(issued + 7), paid, confirmed, "%02d:%02d".format(8 + k % 11, k * 7 % 60),
                if (paid == null) null else BillPayMethod.entries[k % BillPayMethod.entries.size])
        }.toMutableList()
    }

    /** Example past deposits, then the requests sent from this app on top. */
    private val deposits = MutableList(18) { i ->
        val k = i * 37 + 11
        val currency = if (k % 3 == 0) SaleCurrency.USD else SaleCurrency.RMB
        val methods = DepositMethod.of(currency)
        val at = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, -(1 + i * 4 + k % 3))
            set(Calendar.HOUR_OF_DAY, 9 + k % 10)
            set(Calendar.MINUTE, k % 60)
        }
        val amount = (if (currency == SaleCurrency.USD) 500 + k % 20 * 250 else 2_000 + k % 30 * 1_000).toDouble()
        WalletDeposit((18 - i).toLong(), amount, currency, methods[k % methods.size], k % 5 == 0,
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(at.time),
            when { i < 2 -> DepositStatus.PENDING; k % 7 == 0 -> DepositStatus.FAILED; else -> DepositStatus.COMPLETED })
    }

    /** All deposit requests, newest first (for the History page). */
    fun deposits(): List<WalletDeposit> = synchronized(deposits) { deposits.toList() }

    /** Records a deposit request; the balance changes only once the payment is confirmed. */
    fun requestDeposit(amount: Double, currency: SaleCurrency, method: DepositMethod, collateral: Boolean): WalletDeposit =
        synchronized(deposits) {
            WalletDeposit((deposits.maxOfOrNull { it.id } ?: 0L) + 1, amount, currency, method, collateral,
                SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())).also { deposits.add(0, it) }
        }
}
