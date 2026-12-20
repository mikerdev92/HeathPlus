package com.healthplus.shop.notify

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import com.healthplus.common.error.ApiException
import com.healthplus.shop.admin.utc
import com.healthplus.shop.domain.FeedbackRepository
import com.healthplus.shop.domain.OrderRepository
import com.healthplus.shop.domain.ProductRepository
import com.healthplus.shop.domain.ShopRepository
import com.healthplus.shop.support.AuditEvent
import com.healthplus.shop.support.Caller
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Configuration
import org.springframework.context.event.EventListener
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.io.Serializable
import java.time.Clock
import java.time.Duration
import java.time.Instant

enum class Audience { USER, SHOP, STAFF }

/** Who reads: an app user (their own and their shop's notifications) or a platform staff member. */
data class Reader(val userId: Long, val staff: Boolean, val shopId: Long?) {
    val key: String get() = (if (staff) "S:" else "U:") + userId
}

data class NotificationView(
    val id: Long,
    val audience: Audience,
    val type: String,
    val params: Map<String, String>,
    val linkId: String?,
    val shopId: Long?,
    val createdAt: Instant,
    val read: Boolean,
) : Serializable

data class NotificationPage(
    val items: List<NotificationView>,
    val total: Long,
    val page: Int,
    val size: Int,
    val unread: Long,
) : Serializable

data class UnreadView(val count: Long, val latestId: Long?) : Serializable

/**
 * Writes notifications. Called inside the business transaction, so a change that rolls back notifies nobody.
 * Without Service Bus the row is written in that transaction. With it, the notification is sent after the change
 * commits, off the request thread, and the listener writes it; if sending fails it is written directly.
 */
@Component
class Notifier(
    private val json: ObjectMapper,
    private val clock: Clock,
    private val store: com.healthplus.shop.events.EventStore,
    private val bus: org.springframework.beans.factory.ObjectProvider<com.healthplus.shop.events.EventBus>,
    @org.springframework.beans.factory.annotation.Qualifier("auditExecutor") private val executor: java.util.concurrent.Executor,
) {
    fun toUser(userId: Long, type: String, params: Map<String, Any?> = emptyMap(), linkId: Any? = null) =
        insert(Audience.USER, userId, null, type, params, linkId)

    fun toShop(shopId: Long, type: String, params: Map<String, Any?> = emptyMap(), linkId: Any? = null) =
        insert(Audience.SHOP, null, shopId, type, params, linkId)

    fun toStaff(type: String, params: Map<String, Any?> = emptyMap(), linkId: Any? = null, shopId: Long? = null) =
        insert(Audience.STAFF, null, shopId, type, params, linkId)

    private fun insert(audience: Audience, userId: Long?, shopId: Long?, type: String, params: Map<String, Any?>, linkId: Any?) {
        val clean = params.filterValues { it != null && it.toString().isNotBlank() }.mapValues { it.value.toString().take(300) }
        var text = if (clean.isEmpty()) null else json.writeValueAsString(clean)
        if (text != null && text.length > 1000) text = json.writeValueAsString(clean.mapValues { it.value.take(80) })
        val m = com.healthplus.shop.events.NotificationMessage(
            java.util.UUID.randomUUID().toString(), audience.name, userId, shopId, type, text, linkId?.toString()?.take(60), Instant.now(clock),
        )
        val b = bus.ifAvailable
        if (b == null) {
            store.notification(m)
            return
        }
        val publish = Runnable {
            if (!b.send(com.healthplus.shop.events.EventSubject.NOTIFICATION, m.eventId, m)) store.notificationNow(m)
        }
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            // Only once the change is saved; a rollback sends nothing.
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                object : org.springframework.transaction.support.TransactionSynchronization {
                    override fun afterCommit() = executor.execute(publish)
                },
            )
        } else {
            executor.execute(publish)
        }
    }
}

/**
 * Turns audited changes into notifications: a shop hears about decisions on its products, ads, requests, payments
 * and orders; a buyer about their orders; staff about new requests waiting for them. Runs in the change's
 * transaction; a failure here is logged and never fails the change.
 */
@Component
class NotificationRules(
    private val notifier: Notifier,
    private val orders: OrderRepository,
    private val products: ProductRepository,
    private val feedback: FeedbackRepository,
    private val shops: ShopRepository,
    txManager: org.springframework.transaction.PlatformTransactionManager,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val tx = org.springframework.transaction.support.TransactionTemplate(txManager)

    @EventListener
    fun on(e: AuditEvent) {
        try {
            // An entry from another service (/internal/audit) comes without a transaction: the rules still read the
            // order's history (lazy), so they get one of their own.
            if (org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) apply(e)
            else tx.executeWithoutResult { apply(e) }
        } catch (ex: Exception) {
            log.warn("Notification for {} {} {} not written", e.action, e.entityType, e.entityId, ex)
        }
    }

    private fun apply(e: AuditEvent) {
        val shopId = e.shopId
        val byPlatform = e.actor.isStaff || "SYSTEM" in e.actor.roles
        val id = e.entityId?.toString()
        when (e.action) {
            // ---- Orders: the buyer and the shop hear about each other's moves ----
            "STORE_ORDER_PLACE", "STORE_ORDER_PAY" -> order(id)?.let { o ->
                notifier.toShop(o.shopId, if (e.action == "STORE_ORDER_PLACE") "ORDER_NEW" else "ORDER_PAID",
                    mapOf("orderNo" to o.orderNo, "amount" to o.total.toPlainString(), "buyer" to o.clientName), o.id)
            }
            "ORDER_ACCEPT", "ORDER_AWAIT_SERVICE", "ORDER_ARRIVED", "ORDER_CANCEL" -> order(id)?.let { o ->
                val buyer = o.buyerUserId
                val reason = o.events.lastOrNull { it.type.name == "CANCELED" }?.note
                if (buyer != null && e.actor.userId == buyer) {
                    // The buyer canceled or confirmed receipt: tell the shop.
                    val type = if (e.action == "ORDER_CANCEL") "ORDER_CANCELED_BY_BUYER" else if (e.action == "ORDER_ARRIVED") "ORDER_RECEIVED" else null
                    type?.let { notifier.toShop(o.shopId, it, mapOf("orderNo" to o.orderNo, "reason" to reason?.removePrefix("Canceled by the buyer")?.removePrefix(": ")), o.id) }
                } else if (buyer != null) {
                    val type = when (e.action) {
                        "ORDER_ACCEPT" -> "ORDER_ACCEPTED"
                        "ORDER_AWAIT_SERVICE" -> "ORDER_SHIPPED"
                        "ORDER_ARRIVED" -> "ORDER_DELIVERED"
                        else -> "ORDER_CANCELED"
                    }
                    notifier.toUser(buyer, type, mapOf("orderNo" to o.orderNo, "shop" to shopName(o.shopId), "reason" to reason), o.id)
                }
            }

            // ---- Decisions the platform made about a shop's things ----
            "PRODUCT_APPROVE", "PRODUCT_REJECT", "LISTING_BAN", "LISTING_UNBAN" -> if (byPlatform && shopId != null) {
                val type = mapOf("PRODUCT_APPROVE" to "PRODUCT_APPROVED", "PRODUCT_REJECT" to "PRODUCT_REJECTED", "LISTING_BAN" to "LISTING_BANNED", "LISTING_UNBAN" to "LISTING_UNBANNED")[e.action]!!
                notifier.toShop(shopId, type, mapOf("product" to productName(id), "reason" to e.detail.takeIf { e.action == "PRODUCT_REJECT" || e.action == "LISTING_BAN" }), id)
            }
            "SHOP_STATUS" -> if (shopId != null) {
                val status = e.detail.orEmpty().substringBefore(' ')
                notifier.toShop(shopId, "SHOP_STATUS", mapOf("status" to status, "reason" to e.detail.orEmpty().substringAfter(' ', "")), shopId)
            }
            "SHOP_AUTO_STOP" -> if (shopId != null) {
                notifier.toShop(shopId, "SHOP_STOPPED", mapOf("orders" to e.detail?.substringBefore(' ')), shopId)
                notifier.toStaff("STAFF_SHOP_STOPPED", mapOf("shop" to shopName(shopId), "orders" to e.detail?.substringBefore(' ')), shopId, shopId)
            }
            "BILL_CONFIRM" -> if (shopId != null) notifier.toShop(shopId, "BILL_CONFIRMED", mapOf("number" to id), id)
            "DEPOSIT_COMPLETE", "DEPOSIT_FAIL" -> if (shopId != null) {
                notifier.toShop(shopId, if (e.action == "DEPOSIT_COMPLETE") "DEPOSIT_COMPLETED" else "DEPOSIT_FAILED", mapOf("amount" to e.detail), id)
            }
            "CLASS_PRODUCT_APPROVE", "CLASS_PRODUCT_REJECT", "PREFERENTIAL_APPROVE", "PREFERENTIAL_REJECT",
            "MIN_PRICE_APPROVE", "MIN_PRICE_REJECT" -> if (byPlatform && shopId != null) {
                val type = e.action.replace("CLASS_PRODUCT", "CLASSIFICATION").replace("_APPROVE", "_APPROVED").replace("_REJECT", "_REJECTED")
                notifier.toShop(shopId, type, mapOf("reason" to e.detail), id)
            }
            "MESSAGE_REPLY" -> if (byPlatform && shopId != null) notifier.toShop(shopId, "SUGGESTION_REPLY", emptyMap(), id)
            "REVIEW_APPROVED" -> if (shopId != null) {
                val f = id?.toLongOrNull()?.let { feedback.findById(it).orElse(null) }
                notifier.toShop(shopId, "REVIEW_PUBLISHED", mapOf("product" to f?.productName, "rating" to f?.rating), id)
            }

            // ---- New requests waiting for the platform ----
            "DEPOSIT_REQUEST" -> staff("STAFF_DEPOSIT", shopId, id, "amount" to e.detail?.substringBeforeLast(' '))
            "BILL_PAY" -> staff("STAFF_BILL_PAID", shopId, id, "number" to id)
            "CLASS_PRODUCTS_ADD" -> staff("STAFF_CLASSIFICATION", shopId, id, "count" to e.detail?.split(',')?.size)
            "PREFERENTIAL_ADD", "PREFERENTIAL_SET" -> staff("STAFF_PREFERENTIAL", shopId, null)
            "MIN_PRICE_REQUEST" -> staff("STAFF_MIN_PRICE", shopId, null, "count" to id?.split(',')?.size)
            "PHOTO_REQUEST_CREATE" -> staff("STAFF_PHOTO", shopId, id, "number" to e.detail)
            "FILE_UPLOAD" -> staff("STAFF_IMAGE", shopId, id, "name" to e.detail)
            "QUESTION_ASK" -> staff("STAFF_QUESTION", shopId, id, "product" to e.detail)
            "THREAD_CREATE" -> staff("STAFF_SUGGESTION", shopId, id, "title" to e.detail)
            else -> when {
                e.action == "AD_REQUEST" -> staff("STAFF_AD", shopId, id, "kind" to e.detail?.substringBefore(' '))
                e.action == "FILE_APPROVE" && shopId != null -> notifier.toShop(shopId, "IMAGE_APPROVED", mapOf("name" to e.detail), id)
                e.action == "FILE_REJECT" && shopId != null -> notifier.toShop(shopId, "IMAGE_REJECTED", mapOf("name" to e.detail), id)
                e.action.startsWith("AD_") && e.action != "AD_REMOVE" && byPlatform && shopId != null ->
                    notifier.toShop(shopId, "AD_STATUS", mapOf("status" to e.action.removePrefix("AD_"), "reason" to e.detail), id)
                e.action.startsWith("PHOTO_REQUEST_") && byPlatform && shopId != null && e.action.removePrefix("PHOTO_REQUEST_") in PHOTO_STATES ->
                    notifier.toShop(shopId, "PHOTO_STATUS", mapOf("status" to e.action.removePrefix("PHOTO_REQUEST_"), "date" to e.detail), id)
            }
        }
    }

    private fun staff(type: String, shopId: Long?, linkId: String?, vararg params: Pair<String, Any?>) =
        notifier.toStaff(type, mapOf("shop" to shopId?.let { shopName(it) }) + params, linkId, shopId)

    private fun order(id: String?) = id?.toLongOrNull()?.let { orders.findById(it).orElse(null) }
    private fun productName(id: String?) = id?.toLongOrNull()?.let { products.findById(it).orElse(null)?.name }
    private fun shopName(id: Long) = shops.findById(id).orElse(null)?.name

    companion object {
        private val PHOTO_STATES = setOf("ACCEPTED", "PROGRESSING")
    }
}

/** The inbox: list, unread count, mark read. App users see their own and their shop's notifications; staff, STAFF ones. */
@Service
class NotificationService(
    private val jdbc: JdbcTemplate,
    private val json: ObjectMapper,
    private val shops: ShopRepository,
    private val clock: Clock,
) {
    fun appReader(caller: Caller): Reader {
        val userId = caller.requireUser()
        return Reader(userId, false, shops.findByOwnerUserId(userId)?.id)
    }

    fun staffReader(caller: Caller): Reader = Reader(caller.requireStaff().requireUser(), true, null)

    /** Visibility filter (and its arguments) for [r], optionally one audience only. */
    private fun visible(r: Reader, audience: Audience? = null): Pair<String, List<Any>> = when {
        r.staff -> "n.audience = 'STAFF'" to emptyList()
        audience == Audience.USER -> "(n.audience = 'USER' AND n.user_id = ?)" to listOf(r.userId)
        audience == Audience.SHOP -> "(n.audience = 'SHOP' AND n.shop_id = ?)" to listOf(r.shopId ?: -1L)
        else -> "((n.audience = 'USER' AND n.user_id = ?) OR (n.audience = 'SHOP' AND n.shop_id = ?))" to listOf(r.userId, r.shopId ?: -1L)
    }

    private val unreadSql = """
        n.id > NVL((SELECT m.read_up_to FROM notification_marks m WHERE m.reader = ?), 0)
        AND NOT EXISTS (SELECT 1 FROM notification_reads x WHERE x.reader = ? AND x.notification_id = n.id)
    """.trimIndent()

    @Transactional(readOnly = true)
    fun list(r: Reader, audience: Audience?, unreadOnly: Boolean, page: Int, size: Int): NotificationPage {
        val (where, args) = visible(r, audience)
        val filter = if (unreadOnly) "$where AND $unreadSql" else where
        val filterArgs = if (unreadOnly) args + listOf(r.key, r.key) else args
        val safeSize = size.coerceIn(1, 100)
        val safePage = page.coerceAtLeast(1)
        val total = jdbc.queryForObject("SELECT COUNT(*) FROM notifications n WHERE $filter", Long::class.java, *filterArgs.toTypedArray())!!
        val items = jdbc.query(
            """
            SELECT n.id, n.audience, n.type, n.params, n.link_id, n.shop_id, n.created_at,
                   CASE WHEN $unreadSql THEN 0 ELSE 1 END AS is_read
            FROM notifications n WHERE $filter
            ORDER BY n.id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY
            """.trimIndent(),
            { rs, _ ->
                NotificationView(
                    rs.getLong(1), Audience.valueOf(rs.getString(2)), rs.getString(3),
                    rs.getString(4)?.let { runCatching { json.readValue<Map<String, String>>(it) }.getOrNull() } ?: emptyMap(),
                    rs.getString(5), rs.getLong(6).takeIf { !rs.wasNull() },
                    rs.getTimestamp(7).toLocalDateTime().toInstant(java.time.ZoneOffset.UTC), rs.getInt(8) == 1,
                )
            },
            *(listOf<Any>(r.key, r.key) + filterArgs + listOf((safePage - 1) * safeSize, safeSize)).toTypedArray(),
        )
        return NotificationPage(items, total, safePage, safeSize, unread(r).count)
    }

    @Transactional(readOnly = true)
    fun unread(r: Reader): UnreadView {
        val (where, args) = visible(r)
        return jdbc.queryForObject(
            "SELECT COUNT(CASE WHEN $unreadSql THEN 1 END), MAX(n.id) FROM notifications n WHERE $where",
            { rs, _ -> UnreadView(rs.getLong(1), rs.getLong(2).takeIf { !rs.wasNull() }) },
            *(listOf<Any>(r.key, r.key) + args).toTypedArray(),
        )!!
    }

    @Transactional
    fun markRead(r: Reader, ids: List<Long>): UnreadView {
        val (where, args) = visible(r)
        val now = utc(Instant.now(clock))
        ids.distinct().take(200).forEach { id ->
            val seen = jdbc.queryForObject("SELECT COUNT(*) FROM notifications n WHERE n.id = ? AND $where", Long::class.java, *(listOf<Any>(id) + args).toTypedArray())!!
            if (seen == 0L) throw ApiException.notFound("Notification")
            jdbc.update(
                """
                MERGE INTO notification_reads x USING (SELECT CAST(? AS VARCHAR2(30)) AS reader, CAST(? AS NUMBER(19)) AS nid FROM dual) s
                ON (x.reader = s.reader AND x.notification_id = s.nid)
                WHEN NOT MATCHED THEN INSERT (reader, notification_id, read_at) VALUES (s.reader, s.nid, ?)
                """.trimIndent(),
                r.key, id, now,
            )
        }
        return unread(r)
    }

    /**
     * Everything visible now (or up to [upTo]: what the user saw, e.g. when the mark was made offline) is read;
     * single read marks below the new mark are no longer needed.
     */
    @Transactional
    fun markAllRead(r: Reader, upTo: Long? = null): UnreadView {
        val newest = unread(r).latestId ?: return UnreadView(0, null)
        val latest = if (upTo != null && upTo > 0) minOf(newest, upTo) else newest
        val now = utc(Instant.now(clock))
        jdbc.update(
            """
            MERGE INTO notification_marks m USING (SELECT CAST(? AS VARCHAR2(30)) AS reader FROM dual) s ON (m.reader = s.reader)
            WHEN MATCHED THEN UPDATE SET m.read_up_to = GREATEST(m.read_up_to, ?), m.updated_at = ?
            WHEN NOT MATCHED THEN INSERT (reader, read_up_to, updated_at) VALUES (s.reader, ?, ?)
            """.trimIndent(),
            r.key, latest, now, latest, now,
        )
        jdbc.update("DELETE FROM notification_reads WHERE reader = ? AND notification_id <= ?", r.key, latest)
        return unread(r)
    }

    /** Notifications are kept for [KEEP]; older ones and their read marks are removed. */
    @Transactional
    fun purge(): Int {
        val cutoff = utc(Instant.now(clock).minus(KEEP))
        jdbc.update("DELETE FROM notification_reads x WHERE x.notification_id IN (SELECT n.id FROM notifications n WHERE n.created_at < ?)", cutoff)
        return jdbc.update("DELETE FROM notifications WHERE created_at < ?", cutoff)
    }

    companion object {
        val KEEP: Duration = Duration.ofDays(90)
    }
}

@Configuration
@EnableScheduling
@ConditionalOnProperty(name = ["healthplus.notifications.purge"], havingValue = "true", matchIfMissing = true)
class NotificationPurge(private val service: NotificationService) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(initialDelayString = "PT10M", fixedDelayString = "PT6H")
    fun run() {
        try {
            val n = service.purge()
            if (n > 0) log.info("Removed {} notifications older than {}", n, NotificationService.KEEP)
        } catch (e: Exception) {
            log.error("Notification purge failed", e)
        }
    }
}
