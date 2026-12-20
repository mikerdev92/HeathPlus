package com.healthplus.seeder

import java.sql.Connection

/** warehouse-service's schema: the seed has no receipts, held returns or consignors, so it is only emptied. */
object WarehouseSeed {
    private val TABLES = listOf("consign_entries", "consign_requests", "consignors", "order_returns", "stock_receipts", "applied_order_effects", "outbox_events")

    fun wipe(p: Connection) {
        TABLES.forEach { p.exec("DELETE FROM $it") }
        p.commit()
    }
}
