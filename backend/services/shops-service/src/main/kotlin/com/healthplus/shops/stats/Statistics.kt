package com.healthplus.shops.stats

import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.shops.domain.Shop
import com.healthplus.shops.domain.ShopRepository
import org.hibernate.event.service.spi.EventListenerRegistry
import org.hibernate.event.spi.EventType
import org.hibernate.event.spi.PostDeleteEvent
import org.hibernate.event.spi.PostDeleteEventListener
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.internal.SessionFactoryImpl
import org.hibernate.persister.entity.EntityPersister
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.annotation.PostConstruct
import javax.persistence.EntityManagerFactory

/*
 * statistics-service owns the statistics (Analyze, the Home charts, the admin dashboard). shops-service sends it every
 * shop change for its copy (through the outbox below), answers what waits for the Administration Department, and asks
 * it for the visitors on the Home header.
 */

data class ShopSnapshot(
    val id: Long,
    val deleted: Boolean = false,
    val ownerUserId: Long? = null,
    val name: String? = null,
    val status: String? = null,
    val country: String? = null,
    val province: String? = null,
    val city: String? = null,
    val district: String? = null,
    val creditLevel: Int = 1,
    val creditScore: Int = 60,
    val creditUpdated: LocalDate? = null,
    val createdAt: Instant? = null,
    val version: Long = 0,
)

data class ShopSyncBatch(val shops: List<ShopSnapshot>)

data class VisitsDto(val wired: Int, val mobile: Int)

@FeignClient(name = "statistics-service", url = "\${healthplus.services.statistics-service}", primary = false)
interface StatisticsClient {
    @PostMapping("/internal/shops/sync")
    fun syncShops(@RequestBody batch: ShopSyncBatch)

    @GetMapping("/internal/visits")
    fun visits(@RequestParam shopId: Long, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) day: LocalDate): VisitsDto
}

@Component
class StatisticsLink(private val client: StatisticsClient) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** The shop's storefront visitors on [day] (wired, mobile); 0 while statistics-service cannot answer. */
    fun visits(shopId: Long, day: LocalDate): Pair<Int, Int> = try {
        client.visits(shopId, day).let { it.wired to it.mobile }
    } catch (e: Exception) {
        log.debug("statistics-service visits unavailable", e)
        0 to 0
    }
}

/**
 * Records every insert, update and delete of a shop in the outbox, in the same transaction (Hibernate calls it while
 * it flushes the change). All shop writes go through JPA.
 */
@Component
class ShopChangeRecorder(private val emf: EntityManagerFactory, private val json: ObjectMapper) :
    PostInsertEventListener, PostUpdateEventListener, PostDeleteEventListener {

    @PostConstruct
    fun register() {
        val registry = emf.unwrap(SessionFactoryImpl::class.java).serviceRegistry.getService(EventListenerRegistry::class.java)
        registry.appendListeners(EventType.POST_INSERT, this)
        registry.appendListeners(EventType.POST_UPDATE, this)
        registry.appendListeners(EventType.POST_DELETE, this)
    }

    override fun onPostInsert(event: PostInsertEvent) = record(event.entity, event.session, false)

    override fun onPostUpdate(event: PostUpdateEvent) = record(event.entity, event.session, false)

    override fun onPostDelete(event: PostDeleteEvent) = record(event.entity, event.session, true)

    override fun requiresPostCommitHanding(persister: EntityPersister): Boolean = false

    private fun record(entity: Any, session: org.hibernate.event.spi.EventSource, deleted: Boolean) {
        if (entity !is Shop) return
        val body = json.writeValueAsString(mapOf("id" to entity.id, "deleted" to deleted))
        session.doWork { c ->
            c.prepareStatement("INSERT INTO outbox_events (event_id, event_type, body, created_at) VALUES (?, ?, ?, ?)").use { ps ->
                ps.setString(1, UUID.randomUUID().toString())
                ps.setString(2, SHOP_SYNC)
                ps.setString(3, body)
                ps.setTimestamp(4, Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC)))
                ps.executeUpdate()
            }
        }
    }

    companion object {
        const val SHOP_SYNC = "SHOP_SYNC"
    }
}

/** Sends the shop changes in the outbox to statistics-service in order, at least once; stops at the first failure and retries later. */
@Component
class StatisticsRelay(
    private val jdbc: JdbcTemplate,
    private val shops: ShopRepository,
    private val client: StatisticsClient,
    private val json: ObjectMapper,
    private val tx: TransactionTemplate,
    @Value("\${healthplus.outbox.enabled:true}") private val enabled: Boolean,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val running = AtomicBoolean(false)

    private class Pending(val id: Long, val body: String)

    @Scheduled(fixedDelayString = "\${healthplus.outbox.interval-ms:2000}")
    fun relay() {
        if (!enabled || !running.compareAndSet(false, true)) return
        try {
            while (true) {
                val batch = jdbc.query(
                    "SELECT id, body FROM outbox_events WHERE sent_at IS NULL AND event_type = ? ORDER BY id FETCH FIRST 100 ROWS ONLY",
                    { rs, _ -> Pending(rs.getLong(1), rs.getString(2)) }, ShopChangeRecorder.SHOP_SYNC,
                )
                if (batch.isEmpty()) return
                try {
                    // A batch of changes goes as one call: each shop once, as it is now.
                    val ids = batch.map { json.readTree(it.body).path("id").asLong() }.distinct()
                    client.syncShops(ShopSyncBatch(tx.execute { snapshots(ids) }!!))
                } catch (e: Exception) {
                    log.warn("Shop changes for statistics-service not delivered yet: {}", e.message)
                    jdbc.update("UPDATE outbox_events SET attempts = attempts + 1 WHERE id = ?", batch.first().id)
                    return
                }
                val now = Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC))
                batch.chunked(500).forEach { c ->
                    jdbc.update("UPDATE outbox_events SET sent_at = ? WHERE id IN (${c.joinToString(",") { "?" }})", now, *c.map { it.id }.toTypedArray())
                }
            }
        } finally {
            running.set(false)
        }
    }

    /** The shops as they are now; one that is gone is sent as deleted. */
    fun snapshots(ids: Collection<Long>): List<ShopSnapshot> {
        val found = shops.findAllById(ids).associateBy { it.id!! }
        return ids.map { id ->
            found[id]?.let {
                ShopSnapshot(
                    id, false, it.ownerUserId, it.name, it.status.name, it.country, it.province, it.city, it.district, it.creditLevel,
                    it.creditScore, it.creditUpdated, it.createdAt, it.version,
                )
            } ?: ShopSnapshot(id, deleted = true)
        }
    }
}

data class PendingCounts(val messages: Long, val changes: Long)

/** Service-to-service API for statistics-service (not routed by the gateway). */
@RestController
@RequestMapping("/internal/admin")
class InternalStatisticsController(
    private val notifications: com.healthplus.shops.notify.NotificationClient,
    private val changes: com.healthplus.shops.change.ChangeRequestService,
) {
    /**
     * Suggestion Box messages (notification-service's; 503 when it cannot be asked) and change requests waiting for
     * review: one shop's, or all when [shopId] is null.
     */
    @GetMapping("/pending")
    fun pending(@RequestParam(required = false) shopId: Long?): PendingCounts {
        val messages = try {
            notifications.pendingMessages(shopId)
        } catch (e: Exception) {
            throw com.healthplus.common.error.ApiException(503, "NOTIFICATION_SERVICE_UNAVAILABLE", "The Suggestion Box cannot be read right now")
        }
        return PendingCounts(messages, changes.countPending(shopId))
    }
}
