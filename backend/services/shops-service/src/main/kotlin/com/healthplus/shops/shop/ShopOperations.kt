package com.healthplus.shops.shop

import com.healthplus.common.error.ApiException
import com.healthplus.shops.domain.OrderRepository
import com.healthplus.shops.domain.OrderStatus
import com.healthplus.shops.domain.ShopRepository
import com.healthplus.shops.domain.ShopStatus
import com.healthplus.shops.settings.SettingsService
import com.healthplus.shops.support.Auditor
import com.healthplus.shops.support.Caller
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.io.Serializable
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * The shop's operation state for the Orders page.
 * [overdueOrders]: waiting to be accepted for longer than [processHours]; while any are left the shop cannot return
 * to operations, and a running shop is stopped at the next check. [dueSoon]: become overdue within the next 2 hours.
 */
data class OperationView(
    val running: Boolean,
    val stoppedAt: Instant?,
    val stoppedWithOrders: Int?,
    val resumedAt: Instant?,
    val overdueOrders: Long,
    val dueSoon: Long,
    val processHours: Int,
    val suspended: Boolean,
) : Serializable

/**
 * Shop operations. Orders that stay Not processed or Paid (not accepted) longer than the platform's order
 * processing hours are overdue; a running shop with overdue orders is stopped automatically
 * ([OperationsSweep], every few minutes). The shop returns to operations itself (Return to Operations) once it has
 * accepted or cancelled every overdue order. Stopping and returning are audited; an admin suspension is separate
 * and only the admin website lifts it.
 */
@Service
class ShopOperationService(
    private val shops: ShopRepository,
    private val orders: OrderRepository,
    private val settings: SettingsService,
    private val audit: Auditor,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional(readOnly = true)
    fun state(shopId: Long): OperationView {
        val shop = shops.findById(shopId).orElseThrow { ApiException.notFound("Shop") }
        val hours = settings.current().orderProcessHours
        val now = Instant.now(clock)
        val overdueBefore = now.minus(Duration.ofHours(hours.toLong()))
        val overdue = orders.countWaitingSince(shopId, WAITING, overdueBefore)
        val soon = orders.countWaitingSince(shopId, WAITING, overdueBefore.plus(DUE_SOON)) - overdue
        return OperationView(
            running = shop.operationStoppedAt == null, stoppedAt = shop.operationStoppedAt, stoppedWithOrders = shop.operationStopOrders,
            resumedAt = shop.operationResumedAt, overdueOrders = overdue, dueSoon = soon, processHours = hours,
            suspended = shop.status != ShopStatus.ACTIVE,
        )
    }

    /** Return to Operations. A running shop is left as it is; overdue orders must be handled first. */
    @Transactional
    fun resume(caller: Caller, shopId: Long): OperationView {
        val shop = shops.findById(shopId).orElseThrow { ApiException.notFound("Shop") }
        if (shop.operationStoppedAt == null) return state(shopId)
        val hours = settings.current().orderProcessHours
        val overdue = orders.countWaitingSince(shopId, WAITING, Instant.now(clock).minus(Duration.ofHours(hours.toLong())))
        if (overdue > 0) {
            throw ApiException(409, "ORDERS_OVERDUE", "Accept or cancel the $overdue overdue orders first, then return to operations")
        }
        val now = Instant.now(clock)
        shop.operationStoppedAt = null
        shop.operationStopOrders = null
        shop.operationResumedAt = now
        shop.updatedAt = now
        audit.record(caller, "SHOP_RESUME", "Shop", shopId, shopId, null)
        return state(shopId)
    }

    /**
     * Stops every running, active shop that has overdue orders. Each stop is its own conditional update, so several
     * service instances can run this at once and a shop is stopped (and audited) only once.
     */
    fun stopOverdueShops(tx: TransactionTemplate): Int {
        val hours = settings.current().orderProcessHours
        val now = Instant.now(clock)
        val waiting = orders.shopsWaitingSince(WAITING, now.minus(Duration.ofHours(hours.toLong())))
        var stopped = 0
        waiting.forEach { w ->
            val changed = tx.execute { shops.stopOperation(w.key, now, w.count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) } ?: 0
            if (changed == 1) {
                stopped++
                audit.record(SYSTEM, "SHOP_AUTO_STOP", "Shop", w.key, w.key, "${w.count} orders not accepted within $hours h")
            }
        }
        if (stopped > 0) log.info("Stopped {} shops with orders not accepted within {} h", stopped, hours)
        return stopped
    }

    companion object {
        /** Orders the shop still has to accept or cancel. */
        val WAITING = listOf(OrderStatus.NOT_PROCESSED, OrderStatus.PAID)
        val DUE_SOON: Duration = Duration.ofHours(2)
        /** The platform itself, for audit entries written by scheduled work. */
        val SYSTEM = Caller(null, setOf("SYSTEM"))
    }
}

/** Runs the automatic stop every few minutes (off in tests, which call it directly). */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = ["healthplus.operations.auto-stop"], havingValue = "true", matchIfMissing = true)
class OperationsSweep(private val operations: ShopOperationService, private val tx: TransactionTemplate) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(initialDelayString = "\${healthplus.operations.first-check:PT1M}", fixedDelayString = "\${healthplus.operations.check-every:PT5M}")
    fun run() {
        try {
            operations.stopOverdueShops(tx)
        } catch (e: Exception) {
            log.error("Automatic shop stop failed; retrying at the next check", e)
        }
    }
}
