package com.healthplus.shops.support

import org.flywaydb.core.api.FlywayException
import org.flywaydb.core.api.callback.Callback
import org.flywaydb.core.api.callback.Context
import org.flywaydb.core.api.callback.Event
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.sql.Connection
import java.sql.SQLException

/**
 * Stops V32 (which drops the tables other services took over) from running on a database whose data was never moved.
 *
 * Before the migrations run: if V32 is still to come and any of those tables still holds rows, startup stops unless
 * `healthplus.shop.old-tables-moved` (`SHOP_OLD_TABLES_MOVED`) is true, which says `infra/oracle/move-*-data.sql`
 * ran on this database. A new database (the tables are empty or not there yet) and one where V32 already ran pass
 * without it. See docs/service-split.md, "Cleanup".
 */
@Component
class MovedTablesGuard(@Value("\${healthplus.shop.old-tables-moved:false}") private val confirmed: Boolean) : Callback {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun supports(event: Event, context: Context?) = event == Event.BEFORE_MIGRATE
    override fun canHandleInTransaction(event: Event, context: Context?) = true
    override fun getCallbackName() = "MovedTablesGuard"

    override fun handle(event: Event, context: Context) = check(context.connection)

    fun check(connection: Connection) {
        if (dropAlreadyRan(connection)) return
        val withRows = MOVED_TABLES.filter { rows(connection, it) > 0 }
        if (withRows.isEmpty()) return
        if (confirmed) {
            log.warn("V32 drops {} tables that still hold rows; SHOP_OLD_TABLES_MOVED says their data was moved: {}", withRows.size, withRows)
            return
        }
        throw FlywayException(
            "Migration V32 would drop ${withRows.size} tables that still hold data (${withRows.joinToString(", ")}). " +
                "Run every infra/oracle/move-*-data.sql on this database first (the other services must have started once " +
                "so their tables exist), then start shops-service with SHOP_OLD_TABLES_MOVED=true. See docs/service-split.md.",
        )
    }

    private fun dropAlreadyRan(c: Connection): Boolean = try {
        c.createStatement().use { s ->
            s.executeQuery("SELECT COUNT(*) FROM \"flyway_schema_history\" WHERE \"version\" = '$DROP_VERSION'").use { it.next() && it.getLong(1) > 0 }
        }
    } catch (e: SQLException) {
        false // no history yet: a new database
    }

    /** Rows in [table], or 0 when it does not exist (already dropped, or not created yet). */
    private fun rows(c: Connection, table: String): Long = try {
        c.createStatement().use { s -> s.executeQuery("SELECT COUNT(*) FROM $table").use { if (it.next()) it.getLong(1) else 0 } }
    } catch (e: SQLException) {
        0
    }

    companion object {
        const val DROP_VERSION = "32"

        /** The tables V32__drop_moved_tables.sql drops. */
        val MOVED_TABLES = listOf(
            "bundle_items", "bundles", "class_theme_items", "class_themes", "classification_products", "shop_classifications",
            "classifications", "lowest_requests", "preferentials", "price_reductions", "ads",
            "buyer_cart_items", "buyer_favorites",
            "consign_entries", "consign_requests", "consignors", "order_returns", "stock_receipts",
            "faq_items", "platform_settings",
            "media_files",
            "notification_reads", "notification_marks", "notifications", "thread_messages", "threads", "product_questions",
            "product_daily_visits", "product_hourly_visits", "shop_daily_visits", "shop_hourly_visits", "staff_daily_work",
            "staff", "shop_roles",
            "min_price_requests", "photo_requests", "trash_classes",
        )
    }
}
