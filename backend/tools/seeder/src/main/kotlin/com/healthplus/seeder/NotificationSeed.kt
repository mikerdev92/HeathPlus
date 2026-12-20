package com.healthplus.seeder

import java.sql.Connection

/**
 * notification-service's schema. The shop seed writes product questions and Suggestion Box conversations to
 * healthplus_shop (with the shop's ids); this copies them, ids kept. The seed has no notifications.
 */
object NotificationSeed {
    /** Copied in this order (conversations before their messages). */
    private val TABLES = linkedMapOf(
        "threads" to "id, shop_id, channel, status, title, counterpart_name, last_sender, last_sender_name, last_at, summary, message_count, created_at, version",
        "thread_messages" to "id, thread_id, shop_id, sender, sender_name, body, review, reviewed_by, reviewed_at, created_at",
        "product_questions" to "id, shop_id, product_name, user_name, user_age, content, status, asked_at, product_id, user_id, answer, answered_by, " +
            "answered_at, review, reject_reason, thread_message_id",
    )

    fun wipe(p: Connection) {
        (TABLES.keys.reversed() + listOf("notification_reads", "notification_marks", "notifications", "outbox_events")).forEach { p.exec("DELETE FROM $it") }
        p.commit()
    }

    fun move(shop: Connection, p: Connection): Map<String, Long> {
        TABLES.keys.reversed().forEach { p.exec("DELETE FROM $it") }
        TABLES.forEach { (table, columns) -> FinanceSeed.copy(shop, p, table, columns) }
        p.commit()
        TABLES.keys.forEach { Wipe.continueIdentity(p, it) }
        return TABLES.keys.associate { "$it (notification)" to p.count(it) }
    }
}
