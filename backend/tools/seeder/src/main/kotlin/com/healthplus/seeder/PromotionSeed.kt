package com.healthplus.seeder

import java.sql.Connection

/**
 * promotion-service's schema. The feature seed writes ads, classification services and promotions to
 * healthplus_shop (with the shop's ids); this copies them, ids kept, with the classification catalogue they point at.
 */
object PromotionSeed {
    /** Copied in this order (the catalogue before what points at it). */
    private val TABLES = linkedMapOf(
        "class_themes" to "id, name, description, icon, position",
        "classifications" to "id, group_name, name, kind, position",
        "class_theme_items" to "theme_id, classification_id, position",
        "shop_classifications" to "shop_id, classification_id, service_until",
        "classification_products" to "id, shop_id, classification_id, product_id, status, reject_reason, added_at",
        "lowest_requests" to "id, shop_id, position, days, start_day, end_day, product_nos, amount, requested_at",
        "ads" to "id, shop_id, kind, title, content, status, requested_at, display_from, display_to, today_visitors, total_visitors, visitors_day, " +
            "paid, classification, by_points, reject_reason, description, with_contact, with_images, additional_info, contact_info, version, image_url",
        "bundles" to "id, shop_id, bundle_no, name, in_use, updated_at, version",
        "bundle_items" to "id, bundle_id, product_id, item_count, reduction, display, position",
        "preferentials" to "id, shop_id, product_id, pref_type, value, start_day, end_day, review, reject_reason, added_at, version",
        "price_reductions" to "id, shop_id, product_id, reduced_price, start_day, end_day, created_at, version",
    )
    private val IDENTITY = listOf(
        "class_themes", "classifications", "classification_products", "lowest_requests", "ads", "bundles", "bundle_items", "preferentials", "price_reductions",
    )

    fun wipe(p: Connection) {
        TABLES.keys.reversed().forEach { p.exec("DELETE FROM $it") }
        p.exec("DELETE FROM outbox_events")
        p.commit()
    }

    fun move(shop: Connection, p: Connection): Map<String, Long> {
        // The catalogue the migration wrote is replaced by shops-service's, so the ids match.
        TABLES.keys.reversed().forEach { p.exec("DELETE FROM $it") }
        TABLES.forEach { (table, columns) -> FinanceSeed.copy(shop, p, table, columns) }
        p.commit()
        IDENTITY.forEach { Wipe.continueIdentity(p, it) }
        return TABLES.keys.filter { it in listOf("ads", "classification_products", "bundles", "preferentials", "price_reductions", "lowest_requests") }
            .associate { "$it (promotion)" to p.count(it) }
    }
}
