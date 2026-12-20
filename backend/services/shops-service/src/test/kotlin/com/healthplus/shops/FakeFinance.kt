package com.healthplus.shops

import com.healthplus.common.error.ApiException
import com.healthplus.shops.finance.FinanceBill
import com.healthplus.shops.finance.FinanceClient
import com.healthplus.shops.finance.FinanceWallet
import com.healthplus.shops.finance.IssueBill
import com.healthplus.shops.finance.PayFromWallet
import com.healthplus.shops.finance.WalletMove
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Primary
import org.springframework.http.HttpMethod
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.request
import java.math.BigDecimal
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * finance-service as shops-service's tests see it: wallets and bills in memory, with the same rules (idempotent
 * issue and debits, INSUFFICIENT_BALANCE). finance-service's own tests cover the real thing.
 */
class FakeFinance : FinanceClient {
    val bills = ConcurrentHashMap<String, FinanceBill>()
    private val sources = ConcurrentHashMap<String, String>()
    val wallets = ConcurrentHashMap<Long, BigDecimal>()
    private val refs = ConcurrentHashMap.newKeySet<String>()
    private val seq = AtomicLong()

    fun balance(shopId: Long): BigDecimal = wallets[shopId] ?: BigDecimal.ZERO
    fun setBalance(shopId: Long, amount: String) { wallets[shopId] = BigDecimal(amount) }
    fun billsOf(shopId: Long) = bills.values.filter { it.shopId == shopId }

    override fun issue(req: IssueBill): FinanceBill {
        val key = "${req.shopId}/${req.kind}/${req.sourceType}/${req.sourceId}"
        sources[key]?.let { return bills.getValue(it) }
        val b = FinanceBill("BL" + seq.incrementAndGet().toString().padStart(6, '0'), req.shopId, req.kind, "WAITING_PAYMENT", req.amount)
        bills[b.number] = b
        sources[key] = b.number
        sources["${req.shopId}/${req.sourceType}/${req.sourceId}"] = b.number
        return b
    }

    override fun bySource(shopId: Long, sourceType: String, sourceId: Long): FinanceBill =
        sources["$shopId/$sourceType/$sourceId"]?.let { bills[it] } ?: throw ApiException.notFound("Bill")

    override fun payFromWallet(number: String, req: PayFromWallet): FinanceBill {
        val b = bills[number]?.takeIf { it.shopId == req.shopId } ?: throw ApiException.notFound("Bill")
        if (b.status != "WAITING_PAYMENT") throw ApiException.conflict("BILL_ALREADY_PAID", "This bill is already paid")
        take(req.shopId!!, b.amount)
        return b.copy(status = "COMPLETED").also { bills[number] = it }
    }

    override fun cancelUnpaid(number: String, shopId: Long) {
        if (bills[number]?.status == "WAITING_PAYMENT") bills.remove(number)
    }

    override fun wallet(shopId: Long) = FinanceWallet(BigDecimal.ZERO, balance(shopId))

    override fun debit(shopId: Long, req: WalletMove): FinanceWallet {
        if (refs.add(req.ref)) {
            try { take(shopId, req.amount) } catch (e: ApiException) { refs.remove(req.ref); throw e }
        }
        return wallet(shopId)
    }

    override fun credit(shopId: Long, req: WalletMove): FinanceWallet {
        if (refs.add(req.ref)) wallets[shopId] = balance(shopId) + req.amount
        return wallet(shopId)
    }

    private fun take(shopId: Long, amount: BigDecimal) {
        if (balance(shopId) < amount) throw ApiException.conflict("INSUFFICIENT_BALANCE", "The shop wallet does not have enough money")
        wallets[shopId] = balance(shopId) - amount
    }
}

@Configuration
class FakeFinanceConfig {
    @Bean
    @Primary
    fun fakeFinance(): FakeFinance = FakeFinance()
}

/** The app's Financial pages are finance-service's; it asks shops-service who may open them. */
object FinancePaths {
    fun owns(path: String) = path == "/wallet" || listOf("/bills", "/deposits").any { path == it || path.startsWith("$it/") || path.startsWith("$it?") }
}

/**
 * The gateway's decision for [method] /api/shop[path] by [user] acting on [shop] (null: their own), as finance-service
 * then sees it. 200 with the X-Acting-* values, or the refusal (403 NOT_STAFF / PERMISSION_DENIED).
 */
fun MockMvc.shopAccess(user: Long, shop: Long?, method: HttpMethod, path: String): ResultActionsDsl =
    request(HttpMethod.GET, "/test/shop-access") {
        param("userId", user.toString())
        shop?.let { param("shopId", it.toString()) }
        param("method", method.name)
        param("path", path.substringBefore('?'))
    }
