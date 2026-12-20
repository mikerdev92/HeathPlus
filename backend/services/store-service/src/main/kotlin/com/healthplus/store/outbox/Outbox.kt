package com.healthplus.store.outbox

import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.store.clients.AddressRow
import com.healthplus.store.clients.AddressSyncBatch
import com.healthplus.store.clients.ShopClient
import com.healthplus.store.clients.StatisticsClient
import com.healthplus.store.store.BuyerAddressRepository
import com.healthplus.store.store.OutboxEvent
import com.healthplus.store.store.OutboxRepository
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.ApplicationEventPublisher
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
    /** A shopper's addresses changed: shops-service's read copy gets all of them as they are when the event goes out. */
    const val ADDRESSES = "ADDRESSES"

    /** The same, for statistics-service's copy. */
    const val STATS_ADDRESSES = "STATS_ADDRESSES"

    val SHOP_LANE = listOf(ADDRESSES)
    val STATISTICS_LANE = listOf(STATS_ADDRESSES)
}

/** Kicks the relay once the transaction that wrote events commits. */
object OutboxWritten

/** Writes events in the caller's transaction (transactional outbox); [OutboxRelay] delivers them afterwards, in order. */
@Component
class Outbox(
    private val events: OutboxRepository,
    private val json: ObjectMapper,
    private val clock: Clock,
    private val publisher: ApplicationEventPublisher,
) {
    fun addressesChanged(userId: Long) {
        val body = json.writeValueAsString(mapOf("userId" to userId))
        events.save(OutboxEvent(UUID.randomUUID().toString(), EventType.ADDRESSES, body, Instant.now(clock)))
        events.save(OutboxEvent(UUID.randomUUID().toString(), EventType.STATS_ADDRESSES, body, Instant.now(clock)))
        publisher.publishEvent(OutboxWritten)
    }
}

@Component
class OutboxRelay(
    private val events: OutboxRepository,
    private val addresses: BuyerAddressRepository,
    private val shop: ShopClient,
    private val statistics: StatisticsClient,
    private val json: ObjectMapper,
    private val tx: TransactionTemplate,
    private val clock: Clock,
    @Value("\${healthplus.outbox.enabled:true}") private val enabled: Boolean,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val shopLane = AtomicBoolean(false)
    private val statisticsLane = AtomicBoolean(false)

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun onWritten(@Suppress("UNUSED_PARAMETER") e: OutboxWritten) = relay()

    /** Retries what could not be sent (shops-service down); also covers events whose kick was lost. */
    @Scheduled(fixedDelayString = "\${healthplus.outbox.interval-ms:5000}")
    fun scheduled() = relay()

    /**
     * Sends pending events in order, one lane per destination (statistics-service being down never holds up
     * shops-service's events); a lane stops at its first failure so a later event never overtakes an earlier one.
     */
    fun relay() {
        if (!enabled) return
        lane(EventType.SHOP_LANE, shopLane)
        lane(EventType.STATISTICS_LANE, statisticsLane)
    }

    private fun lane(types: List<String>, running: AtomicBoolean) {
        if (!running.compareAndSet(false, true)) return
        try {
            while (true) {
                val batch = tx.execute { events.findTop100BySentAtIsNullAndEventTypeInOrderByIdAsc(types) }.orEmpty()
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
            running.set(false)
        }
    }

    private fun send(e: OutboxEvent) {
        when (e.eventType) {
            EventType.ADDRESSES, EventType.STATS_ADDRESSES -> {
                val userId = json.readTree(e.body).path("userId").asLong()
                val batch = tx.execute { batch(userId) }!!
                if (e.eventType == EventType.ADDRESSES) shop.syncAddresses(batch) else statistics.syncAddresses(batch)
            }
        }
    }

    /** The user's addresses as they are now. */
    fun batch(userId: Long) = AddressSyncBatch(
        userId,
        addresses.findByUserIdOrderByIsDefaultDescUpdatedAtDesc(userId).map {
            AddressRow(it.id!!, it.name, it.phone, it.address, it.country, it.province, it.city, it.district, it.building, it.isDefault, it.createdAt, it.updatedAt)
        },
    )
}
