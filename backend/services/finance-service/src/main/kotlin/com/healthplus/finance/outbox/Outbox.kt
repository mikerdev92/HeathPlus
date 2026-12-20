package com.healthplus.finance.outbox

import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.finance.domain.Bill
import com.healthplus.finance.domain.OutboxEvent
import com.healthplus.finance.domain.WalletDeposit
import com.healthplus.finance.domain.OutboxRepository
import com.healthplus.finance.domain.Wallet
import com.healthplus.finance.shop.AuditRecord
import com.healthplus.finance.shop.PromotionClient
import com.healthplus.finance.shop.ShopClient
import com.healthplus.finance.support.Caller
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.scheduling.annotation.Async
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

object EventType {
    /** A bill was paid and the platform has the money: shops-service updates what it paid for (an ad, a service). */
    const val BILL_SETTLED = "BILL_SETTLED"
    /** A wallet's balance changed: shops-service keeps a copy for its lists and the dashboard. */
    const val WALLET_CHANGED = "WALLET_CHANGED"
    /** An entry for the platform audit log, which shops-service keeps. */
    const val AUDIT = "AUDIT"
    /** A bill was issued or changed: shops-service keeps a copy for History -> Financial (the whole row, with its version). */
    const val BILL_CHANGED = "BILL_CHANGED"
    /** An unpaid bill was withdrawn: shops-service drops its copy. */
    const val BILL_DELETED = "BILL_DELETED"
    /** A deposit was requested or decided: shops-service keeps a copy for History -> Financial. */
    const val DEPOSIT_CHANGED = "DEPOSIT_CHANGED"
    /** BILL_SETTLED of an ad or the Lowest service: for promotion-service, sent in a lane of its own. */
    const val PROMOTION_BILL_SETTLED = "PROMOTION_BILL_SETTLED"

    /** Bill sources promotion-service owns. */
    val PROMOTION_SOURCES = setOf("AD", "LOWEST")
    val PROMOTION_TYPES = listOf(PROMOTION_BILL_SETTLED)
}

/** Kicks the relay once the transaction that wrote events commits, so they go out at once. */
object OutboxWritten

/**
 * Writes events in the caller's transaction (transactional outbox): they exist exactly when the change does, and
 * [OutboxRelay] delivers them to shops-service afterwards, at least once (shops-service skips repeats by event id).
 */
@Component
class Outbox(
    private val events: OutboxRepository,
    private val json: ObjectMapper,
    private val clock: Clock,
    private val publisher: org.springframework.context.ApplicationEventPublisher,
) {
    private fun add(type: String, body: Map<String, Any?>, bodyType: String = type) {
        val id = UUID.randomUUID().toString()
        events.save(OutboxEvent(id, type, json.writeValueAsString(body + ("eventId" to id) + ("type" to bodyType)), Instant.now(clock)))
        publisher.publishEvent(OutboxWritten)
    }

    /** To promotion-service for its ads and Lowest service bills, else to shops-service. */
    fun billSettled(shopId: Long, sourceType: String?, sourceId: Long?, billNo: String) = add(
        if (sourceType in EventType.PROMOTION_SOURCES) EventType.PROMOTION_BILL_SETTLED else EventType.BILL_SETTLED,
        mapOf("shopId" to shopId, "sourceType" to sourceType, "sourceId" to sourceId, "billNo" to billNo),
        EventType.BILL_SETTLED,
    )

    /** Call after the wallet changed and was flushed (its version is the new one). */
    fun walletChanged(w: Wallet) =
        add(EventType.WALLET_CHANGED, mapOf("shopId" to w.shopId, "balance" to w.balance, "walletUsd" to w.walletUsd, "version" to w.version))

    /** Call after the bill was flushed (its version is the new one). Times go as ISO-8601 UTC text. */
    fun billChanged(b: Bill) = add(
        EventType.BILL_CHANGED,
        mapOf(
            "shopId" to b.shopId, "id" to b.id, "billNo" to b.billNo, "kind" to b.kind.name, "status" to b.status.name, "amount" to b.amount,
            "issuedAt" to b.issuedAt.toString(), "dueDate" to b.dueDate.toString(), "paidAt" to b.paidAt?.toString(),
            "confirmedAt" to b.confirmedAt?.toString(), "payMethod" to b.payMethod?.name, "sourceType" to b.sourceType,
            "sourceId" to b.sourceId, "version" to b.version,
        ),
    )

    fun billDeleted(b: Bill) = add(EventType.BILL_DELETED, mapOf("shopId" to b.shopId, "id" to b.id, "billNo" to b.billNo))

    /** Call after the deposit was flushed (its version is the new one). */
    fun depositChanged(d: WalletDeposit) = add(
        EventType.DEPOSIT_CHANGED,
        mapOf(
            "shopId" to d.shopId, "id" to d.id, "amount" to d.amount, "currency" to d.currency.name, "method" to d.method.name,
            "collateral" to d.collateral, "status" to d.status.name, "requestedAt" to d.requestedAt.toString(),
            "decidedAt" to d.decidedAt?.toString(), "version" to d.version,
        ),
    )

    fun audit(actor: Caller, action: String, entityType: String, entityId: Any?, shopId: Long?, detail: String? = null) =
        add(
            EventType.AUDIT,
            mapOf(
                "actorId" to actor.userId, "actorRoles" to actor.rolesHeader, "action" to action, "entityType" to entityType,
                "entityId" to entityId?.toString()?.take(40), "detail" to detail?.take(1000), "shopId" to shopId,
            ),
        )
}

@Component
class OutboxRelay(
    private val events: OutboxRepository,
    private val shop: ShopClient,
    private val promotion: PromotionClient,
    private val json: ObjectMapper,
    private val tx: TransactionTemplate,
    private val clock: Clock,
    @Value("\${healthplus.outbox.enabled:true}") private val enabled: Boolean,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    /** One lane per destination: a service that is down holds back only its own events. */
    private val running = mapOf("shop" to AtomicBoolean(false), "promotion" to AtomicBoolean(false))

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun onWritten(@Suppress("UNUSED_PARAMETER") e: OutboxWritten) = relay()

    /** Retries what could not be sent (a service down); also covers events whose kick was lost. */
    @Scheduled(fixedDelayString = "\${healthplus.outbox.interval-ms:5000}")
    fun scheduled() = relay()

    fun relay() {
        relay("shop")
        relay("promotion")
    }

    /** Sends the lane's pending events in order; stops at the first failure so a later event never overtakes an earlier one. */
    private fun relay(lane: String) {
        val flag = running.getValue(lane)
        if (!enabled || !flag.compareAndSet(false, true)) return
        try {
            while (true) {
                val batch = tx.execute {
                    if (lane == "promotion") events.findTop100BySentAtIsNullAndEventTypeInOrderByIdAsc(EventType.PROMOTION_TYPES)
                    else events.findTop100BySentAtIsNullAndEventTypeNotInOrderByIdAsc(EventType.PROMOTION_TYPES)
                }.orEmpty()
                if (batch.isEmpty()) return
                for (e in batch) {
                    try {
                        send(e)
                    } catch (ex: Exception) {
                        log.warn("Outbox event {} ({}) not delivered yet: {}", e.eventId, e.eventType, ex.message)
                        tx.executeWithoutResult { events.findById(e.id!!).ifPresent { it.attempts += 1 } }
                        return
                    }
                    tx.executeWithoutResult { events.findById(e.id!!).ifPresent { it.sentAt = Instant.now(clock) } }
                }
            }
        } finally {
            flag.set(false)
        }
    }

    private fun send(e: OutboxEvent) {
        @Suppress("UNCHECKED_CAST")
        val body = json.readValue(e.body, Map::class.java) as Map<String, Any?>
        if (e.eventType == EventType.AUDIT) {
            shop.audit(
                AuditRecord(
                    (body["actorId"] as Number?)?.toLong(), body["actorRoles"] as String? ?: "", body["action"] as String,
                    body["entityType"] as String, body["entityId"] as String?, body["detail"] as String?, (body["shopId"] as Number?)?.toLong(),
                    e.eventId,
                ),
            )
        } else if (e.eventType in EventType.PROMOTION_TYPES) {
            promotion.financeEvent(body)
        } else {
            shop.financeEvent(body)
        }
    }
}
