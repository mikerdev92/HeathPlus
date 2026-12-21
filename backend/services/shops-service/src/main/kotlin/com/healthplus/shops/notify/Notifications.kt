package com.healthplus.shops.notify

import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.shops.admin.utc
import com.healthplus.shops.domain.FeedbackRepository
import com.healthplus.shops.domain.OrderRepository
import com.healthplus.shops.domain.ProductRepository
import com.healthplus.shops.domain.ShopRepository
import com.healthplus.shops.support.AuditEvent
import org.slf4j.LoggerFactory
import org.springframework.context.event.EventListener
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import java.time.Clock
import java.time.Instant

enum class Audience { USER, SHOP, STAFF }

/**
 * Sends notifications to notification-service, which keeps the inbox. Written to the outbox in the business
 * transaction, so a change that rolls back notifies nobody; [NotificationRelay] sends them on after it commits.
 */
@Component
class Notifier(
    private val jdbc: JdbcTemplate,
    private val json: ObjectMapper,
    private val clock: Clock,
    private val publisher: org.springframework.context.ApplicationEventPublisher,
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
        forward(
            com.healthplus.shops.events.NotificationMessage(
                java.util.UUID.randomUUID().toString(), audience.name, userId, shopId, type, text, linkId?.toString()?.take(60), Instant.now(clock),
            ),
        )
    }

    /** Queues [m] for notification-service (also one that arrived through Service Bus from an older instance). */
    fun forward(m: com.healthplus.shops.events.NotificationMessage) {
        jdbc.update(
            "INSERT INTO outbox_events (event_id, event_type, body, created_at) VALUES (?, ?, ?, ?)",
            "notice-${m.eventId}".take(64), NotificationRelay.TYPE, json.writeValueAsString(m), utc(Instant.now(clock)),
        )
        publisher.publishEvent(NotificationRelay.Written)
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
            "MIN_PRICE_APPROVE", "MIN_PRICE_REJECT", "LOWEST_APPROVE", "LOWEST_REJECT" -> if (byPlatform && shopId != null) {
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
            // Recommended service ("Lowest service" in the code): detail is "<position> <days>d <amount>".
            "LOWEST_REQUEST" -> staff("STAFF_LOWEST", shopId, id, "days" to e.detail?.split(' ')?.getOrNull(1)?.removeSuffix("d"),
                "amount" to e.detail?.split(' ')?.getOrNull(2))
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

@FeignClient(name = "notification-service", url = "\${healthplus.services.notification-service}", primary = false)
interface NotificationClient {
    @PostMapping("/internal/notifications")
    fun send(@RequestBody batch: List<com.healthplus.shops.events.NotificationMessage>): Map<String, Int>

    /** Suggestion Box messages waiting for review: one shop's, or all. */
    @GetMapping("/internal/threads/pending")
    fun pendingMessages(@RequestParam(required = false) shopId: Long?): Long

    /** A shop's product questions asked in [from, to) (History → Comment). */
    @GetMapping("/internal/questions/history")
    fun questionHistory(
        @RequestParam shopId: Long, @RequestParam from: Instant, @RequestParam to: Instant, @RequestParam(required = false) q: String?,
        @RequestParam page: Int, @RequestParam size: Int,
    ): com.healthplus.common.api.PageResult<QuestionHistoryRow>
}

/** One product question as History → Comment shows it. */
data class QuestionHistoryRow(val id: Long, val askedAt: Instant, val productName: String, val content: String, val status: String, val userName: String)

/** Sends queued notifications to notification-service in order, at least once; stops at the first failure and retries later. */
@Component
class NotificationRelay(
    private val jdbc: JdbcTemplate,
    private val client: NotificationClient,
    private val json: ObjectMapper,
    @org.springframework.beans.factory.annotation.Value("\${healthplus.outbox.enabled:true}") private val enabled: Boolean,
) {
    object Written

    private val log = LoggerFactory.getLogger(javaClass)
    private val running = java.util.concurrent.atomic.AtomicBoolean(false)

    private class Pending(val id: Long, val body: String)

    @org.springframework.scheduling.annotation.Async
    @org.springframework.transaction.event.TransactionalEventListener(phase = org.springframework.transaction.event.TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    fun onWritten(@Suppress("UNUSED_PARAMETER") e: Written) = relay()

    @Scheduled(fixedDelayString = "\${healthplus.outbox.interval-ms:2000}")
    fun relay() {
        if (!enabled || !running.compareAndSet(false, true)) return
        try {
            while (true) {
                val batch = jdbc.query(
                    "SELECT id, body FROM outbox_events WHERE sent_at IS NULL AND event_type = ? ORDER BY id FETCH FIRST 100 ROWS ONLY",
                    { rs, _ -> Pending(rs.getLong(1), rs.getString(2)) }, TYPE,
                )
                if (batch.isEmpty()) return
                try {
                    client.send(batch.map { json.readValue(it.body, com.healthplus.shops.events.NotificationMessage::class.java) })
                } catch (e: Exception) {
                    log.warn("Notifications for notification-service not delivered yet: {}", e.message)
                    jdbc.update("UPDATE outbox_events SET attempts = attempts + 1 WHERE id = ?", batch.first().id)
                    return
                }
                val now = utc(Instant.now())
                jdbc.update("UPDATE outbox_events SET sent_at = ? WHERE id IN (${batch.joinToString(",") { "?" }})", now, *batch.map { it.id }.toTypedArray())
            }
        } finally {
            running.set(false)
        }
    }

    companion object {
        const val TYPE = "NOTIFICATION"
    }
}
