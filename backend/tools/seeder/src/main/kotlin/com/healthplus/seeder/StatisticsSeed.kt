package com.healthplus.seeder

import java.sql.Connection

/**
 * statistics-service's schema. The shop seed still writes shops, products, orders, visitors, search words and
 * employees' work next to each other in healthplus_shop; this copies what statistics-service keeps, ids kept (like
 * infra/oracle/move-statistics-data.sql does on a real database). From then on the owners' outboxes keep the copies
 * current.
 */
object StatisticsSeed {
    private val copied = linkedMapOf(
        "shops" to "id, owner_user_id, name, status, country, province, city, district, credit_level, credit_score, credit_updated, created_at, version",
        "products" to "id, shop_id, product_no, name, description, kind, image_url, review_status, listing_status, price, min_price, cost_price, stock, sales, inventory_id, currency, price_no, price_approval_no, price_approval_date, recommended, ban_reason, reject_reason, scheduled_shipment, trash_class_id, hints, submitted_at, approved_at, version",
        "price_changes" to "id, shop_id, product_id, created_at",
        "orders" to "id, shop_id, order_no, status, client_name, contact_phone, client_username, address, region, country, province, city, district, currency, sales_price, delivery_fee, shipping_cost, refunded_amount, item_count, paid, has_preferential, buyer_user_id, deliverer_id, created_at, delivery_request_at, arrived_at, canceled_at, version",
        "order_items" to "id, order_id, product_id, product_name, inventory_id, kind, quantity, unit_price",
        "feedback" to "id, shop_id, status",
        "return_requests" to "id, shop_id, order_id, status, created_at",
        "buyer_addresses" to "id, user_id, country, province, city, district",
        "shop_daily_visits" to "shop_id, day, wired, mobile",
        "shop_hourly_visits" to "shop_id, hour_at, wired, mobile",
        "product_daily_visits" to "product_id, day, shop_id, visitors",
        "product_hourly_visits" to "product_id, hour_at, shop_id, visitors",
        "search_words" to "shop_id, day, word, hits",
        "staff_daily_work" to "staff_id, day, shop_id, reviews, inventory, products, kinds, look_success, look_fail, work_minutes, refunds, used_seconds, packages, check_success, check_fail",
    )

    fun wipe(s: Connection) {
        copied.keys.reversed().forEach { s.exec("DELETE FROM $it") }
        s.commit()
    }

    fun move(shop: Connection, s: Connection): Map<String, Long> {
        copied.forEach { (table, columns) -> FinanceSeed.copy(shop, s, table, columns) }
        s.commit()
        return linkedMapOf(
            "orders (statistics)" to s.count("orders"),
            "products (statistics)" to s.count("products"),
            "visits (statistics)" to s.count("shop_daily_visits") + s.count("product_daily_visits"),
        )
    }
}
