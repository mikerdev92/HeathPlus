package com.healthplus.app.domain

/** Financial → Shop wallet: the shop's balances, one per currency. */
data class ShopWallet(val foreign: Double, val rmb: Double)

/**
 * Sales report → product details: one order of the product. Times are "yyyy-MM-dd HH:mm"; [completedAt] is null
 * while the order is not completed. [cost] and [price] are per unit (¥); [refundCount] units were refunded for
 * [refundAmount].
 */
data class ProductSaleOrder(val number: String, val inventoryId: String, val productName: String, val createdAt: String,
                            val completedAt: String?, val cost: Double, val price: Double, val quantity: Int,
                            val refundCount: Int, val refundAmount: Double)

/** Wallet deposit: how the money is sent. Foreign currency (USD) and RMB each have their own methods. */
enum class DepositMethod(val currencies: Set<SaleCurrency>) {
    BANK_TRANSFER(setOf(SaleCurrency.USD, SaleCurrency.RMB)),
    ALIPAY(setOf(SaleCurrency.RMB)),
    WECHAT_PAY(setOf(SaleCurrency.RMB)),
    PAYPAL(setOf(SaleCurrency.USD)),
    ;

    companion object {
        fun of(currency: SaleCurrency): List<DepositMethod> = entries.filter { currency in it.currencies }
    }
}

/** Where a deposit request is: waiting for the payment, in the wallet, or not received. */
enum class DepositStatus { PENDING, COMPLETED, FAILED }

/** A deposit request; it waits for the payment to be confirmed before it reaches the wallet. */
data class WalletDeposit(val id: Long, val amount: Double, val currency: SaleCurrency, val method: DepositMethod,
                         val collateral: Boolean, val requestedAt: String, val status: DepositStatus = DepositStatus.PENDING) {
    /** Shown on the History page, e.g. "DP20261215-0021". */
    val number: String get() = "DP" + requestedAt.take(10).replace("-", "") + "-%04d".format(id)
}

/** Bill list tabs: not paid yet, paid and waiting for the platform to confirm, confirmed. */
enum class BillStatus { WAITING_PAYMENT, WAITING_CONFIRM, COMPLETED }

/** What a bill charges the shop for. */
enum class BillKind { NOTICE_NEWS, IMAGE_AD, LOWEST_SERVICE, COMMISSION, DELIVERY }

/** How a bill is paid. */
enum class BillPayMethod { SHOP_WALLET, ALIPAY, WECHAT_PAY, BANK_TRANSFER }

/**
 * A bill to the shop (¥). Dates are "yyyy-MM-dd"; [sentTime] is "HH:mm" on [issuedAt]. [dueDate] is when payment
 * is due; [paidAt] / [confirmedAt] are set once paid / confirmed, and [payMethod] once paid.
 */
data class Bill(val number: String, val kind: BillKind, val status: BillStatus, val amount: Double, val issuedAt: String,
                val dueDate: String, val paidAt: String?, val confirmedAt: String?, val sentTime: String = "09:00",
                val payMethod: BillPayMethod? = null)
