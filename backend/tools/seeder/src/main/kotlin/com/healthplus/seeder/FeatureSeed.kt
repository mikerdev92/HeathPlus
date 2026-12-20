package com.healthplus.seeder

import com.healthplus.seeder.Data.address
import com.healthplus.seeder.Data.building
import com.healthplus.seeder.Data.mobile
import com.healthplus.seeder.Data.pick
import com.healthplus.seeder.Data.weighted
import com.healthplus.shops.domain.AdClassification

import com.healthplus.shops.domain.CurrencySetting
import com.healthplus.shops.domain.DeliveryTime
import com.healthplus.shops.domain.LowestPosition
import com.healthplus.shops.domain.ProductKind
import com.healthplus.shops.domain.ShopOrderStatus
import com.healthplus.shops.domain.ShopPayMethod
import com.healthplus.shops.settings.ShopSettingsService
import java.math.BigDecimal
import java.math.RoundingMode
import java.sql.Connection
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.random.Random

/**
 * The shop features on top of [ShopSeed]'s rows: wallet, credit and bills, deposits, paid services (Lowest service,
 * notice news, image ads) and their bills, ad censorship, classification services, bundles, preferential, price
 * reductions, minimum price requests, photography requests, trash classifications, delivery and management
 * settings, the score history that follows the orders, and the statistics sources (product, hourly and search
 * visits, staff work). Orders get a currency, a region, a deliverer and the client's username.
 */
class FeatureSeed(private val rng: Random, private val now: Instant) {
    private class Item(val id: Long, val no: String, val name: String, val kind: String, val price: BigDecimal?, val minPrice: BigDecimal?, val selling: Boolean)
    private class OrderRow(
        val id: Long, val no: String, val status: String, val created: Instant, val accepted: Instant?, val arrived: Instant?, val canceled: Instant?,
        val sales: BigDecimal, val product: String,
    )

    private val today: LocalDate = now.atZone(CHINA).toLocalDate()
    private val ids = HashMap<String, Long>()
    private fun next(table: String): Long = ids.merge(table, 1L, Long::plus)!!

    private lateinit var c: Connection
    private val batches = LinkedHashMap<String, Batch>()
    private fun batch(table: String, sql: String) = batches.getOrPut(table) { Batch(c, sql, size = Int.MAX_VALUE) }

    fun seed(conn: Connection): Map<String, Long> {
        c = conn
        val shops = query("SELECT id FROM shops ORDER BY id") { it.getLong(1) }
        val classifications = query("SELECT id, kind FROM classifications ORDER BY id") { it.getLong(1) to it.getString(2) }

        // Columns added by V3 on the existing rows.
        c.exec(
            "UPDATE shops SET wallet_usd = MOD(id * 37, 400) + 25, credit_level = 1 + MOD(id * 7, 5), credit_score = 55 + MOD(id * 13, 45), " +
                "credit_updated = TRUNC(SYSDATE) - MOD(id, 20), trash_other_days = 30",
        )
        c.exec("UPDATE products SET cost_price = ROUND(price * (0.45 + MOD(id, 30) / 100), 2) WHERE price IS NOT NULL AND MOD(id, 5) <> 0")
        c.exec(
            "UPDATE staff SET affiliation = CASE MOD(id, 6) WHEN 0 THEN 'SF_EXPRESS' WHEN 1 THEN 'JD_LOGISTICS' WHEN 2 THEN 'DADA' " +
                "WHEN 3 THEN 'MEITUAN' ELSE 'SHOP' END WHERE kind = 'DELIVERER'",
        )
        c.commit()

        shops.forEachIndexed { i, shopId ->
            val busy = i == 0
            val items = query(
                "SELECT id, product_no, name, kind, price, min_price, listing_status FROM products WHERE shop_id = ? AND listing_status IS NOT NULL ORDER BY id", shopId,
            ) { Item(it.getLong(1), it.getString(2), it.getString(3), it.getString(4), it.getBigDecimal(5), it.getBigDecimal(6), it.getString(7) == "SELLING") }
            val selling = items.filter { it.selling && it.price != null }
            val deliverers = query("SELECT id FROM staff WHERE shop_id = ? AND kind = 'DELIVERER' AND status = 'ACTIVE' ORDER BY id", shopId) { it.getLong(1) }
            val employees = query("SELECT id FROM staff WHERE shop_id = ? AND kind = 'EMPLOYEE' ORDER BY id", shopId) { it.getLong(1) }
            val orders = query(
                "SELECT o.id, o.order_no, o.status, o.created_at, o.accepted_at, o.arrived_at, o.canceled_at, o.sales_price, " +
                    "(SELECT MIN(i.product_name) FROM order_items i WHERE i.order_id = o.id) FROM orders o WHERE o.shop_id = ? ORDER BY o.created_at", shopId,
            ) {
                OrderRow(it.getLong(1), it.getString(2), it.getString(3), it.instant(4)!!, it.instant(5), it.instant(6), it.instant(7), it.getBigDecimal(8), it.getString(9) ?: it.getString(2))
            }

            orderDetails(orders, deliverers)
            score(shopId, orders)
            money(shopId, selling, busy)
            ads(shopId, busy)
            classification(shopId, selling, classifications)
            promotions(shopId, selling)
            productExtras(shopId, items, busy)
            settings(shopId)
            statistics(shopId, items, employees, busy)
            batches.values.forEach { it.flush() }
            c.commit()
            if ((i + 1) % 20 == 0 || i + 1 == shops.size) println("  shop features ${i + 1}/${shops.size}")
        }
        batches.values.forEach { it.close() }
        IDENTITY_TABLES.forEach { Wipe.continueIdentity(c, it) }
        c.commit()
        return (IDENTITY_TABLES + PLAIN_TABLES).associateWith { c.count(it) }
    }

    // ---------- Orders: currency, region, deliverer, username ----------

    private fun orderDetails(orders: List<OrderRow>, deliverers: List<Long>) {
        val b = batch("order_details", "UPDATE orders SET currency = ?, region = ?, deliverer_id = ?, client_username = ? WHERE id = ?")
        val regions = ShopSettingsService.REGIONS
        orders.forEach { o ->
            val delivered = o.arrived != null || o.status == "PROGRESSING"
            b.add(
                if (rng.nextInt(100) < 6) "USD" else "RMB", regions[rng.weighted(30, 25, 5, 5, 10, 8, 8, 5, 4)],
                num(if (delivered && deliverers.isNotEmpty()) rng.pick(deliverers) else null), "u" + (100_000 + rng.nextInt(900_000)), o.id,
            )
        }
    }

    // ---------- Score: completed orders add, accepted-then-canceled orders take away ----------

    private fun score(shopId: Long, orders: List<OrderRow>) {
        val b = batch("score_entries", "INSERT INTO score_entries (id, shop_id, reason, product, order_no, amount, points, total, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")
        val events = orders.mapNotNull { o ->
            when {
                o.arrived != null -> Triple(o, "ORDER", o.arrived)
                o.canceled != null && o.accepted != null -> Triple(o, "CANCEL", o.canceled)
                else -> null
            }
        }.sortedBy { it.third }
        var total = 1000
        events.forEach { (o, reason, at) ->
            val points = if (reason == "ORDER") o.sales.divide(BigDecimal.TEN, 0, RoundingMode.HALF_UP).toInt().coerceAtLeast(1) else -5
            total += points
            b.add(next("score_entries"), shopId, reason, o.product.take(200), o.no, o.sales, points, total, at)
        }
    }

    // ---------- Bills, deposits and the Lowest service ----------

    private fun money(shopId: Long, selling: List<Item>, busy: Boolean) {
        val deposits = batch(
            "wallet_deposits",
            "INSERT INTO wallet_deposits (id, shop_id, amount, currency, method, collateral, status, requested_at, decided_at, version) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0)",
        )
        repeat(if (busy) 12 else rng.nextInt(2, 6)) {
            val at = now.minus(rng.nextLong(10, 120L * 24 * 60), ChronoUnit.MINUTES)
            val usd = rng.nextInt(100) < 30
            val method = if (usd) listOf("BANK_TRANSFER", "PAYPAL")[rng.nextInt(2)] else listOf("BANK_TRANSFER", "ALIPAY", "WECHAT_PAY")[rng.nextInt(3)]
            val status = if (at.isAfter(now.minus(2, ChronoUnit.DAYS))) "PENDING" else listOf("COMPLETED", "FAILED")[rng.weighted(92, 8)]
            deposits.add(
                next("wallet_deposits"), shopId, BigDecimal(listOf(100, 200, 500, 1000, 2000)[rng.nextInt(5)]), if (usd) "USD" else "RMB", method,
                rng.nextInt(100) < 10, status, at, ts(if (status == "PENDING") null else at.plus(rng.nextLong(30, 24 * 60), ChronoUnit.MINUTES)),
            )
        }

        // Monthly commission and delivery bills for the last four months; older ones are settled.
        for (back in 3 downTo 0) {
            val issued = today.withDayOfMonth(1).minusMonths(back.toLong()).atTime(9, 0).atZone(CHINA).toInstant().coerceAtMost(now)
            bill(shopId, "COMMISSION", BigDecimal(rng.nextInt(80, 900)) + BigDecimal("0.50"), issued, null, null)
            if (rng.nextBoolean()) bill(shopId, "DELIVERY", BigDecimal(rng.nextInt(20, 300)), issued.plus(1, ChronoUnit.HOURS).coerceAtMost(now), null, null)
        }

        if (selling.isEmpty()) return
        val lowest = batch(
            "lowest_requests",
            "INSERT INTO lowest_requests (id, shop_id, position, days, start_day, end_day, product_nos, amount, requested_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
        )
        repeat(if (busy) 8 else rng.nextInt(0, 4)) {
            val position = LowestPosition.values()[rng.weighted(75, 25)]
            val days = listOf(10, 15, 30, 60, 90)[rng.nextInt(5)]
            val start = today.minusDays(rng.nextLong(-5, 90))
            val at = minOf(start.minusDays(rng.nextLong(1, 4)).atTime(10 + rng.nextInt(8), rng.nextInt(60)).atZone(CHINA).toInstant(), now)
            val amount = position.perDay.multiply(BigDecimal(days))
            val id = next("lowest_requests")
            lowest.add(
                id, shopId, position.name, days, start, start.plusDays(days - 1L),
                selling.shuffled(rng).take(rng.nextInt(1, 6)).joinToString(",") { it.no }, amount, at,
            )
            bill(shopId, "LOWEST_SERVICE", amount, at, "LOWEST", id)
        }
    }

    private fun bill(shopId: Long, kind: String, amount: BigDecimal, issued: Instant, sourceType: String?, sourceId: Long?, forceSettled: Boolean = false) {
        val b = batch(
            "bills",
            "INSERT INTO bills (id, shop_id, bill_no, kind, status, amount, issued_at, due_date, paid_at, confirmed_at, pay_method, source_type, source_id, version) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)",
        )
        val id = next("bills")
        val day = issued.atZone(CHINA).toLocalDate()
        val age = ChronoUnit.DAYS.between(day, today)
        val status = when {
            forceSettled || age > 10 -> "COMPLETED"
            age > 2 -> listOf("COMPLETED", "WAITING_CONFIRM", "WAITING_PAYMENT")[rng.weighted(60, 20, 20)]
            else -> listOf("WAITING_PAYMENT", "WAITING_CONFIRM", "COMPLETED")[rng.weighted(60, 20, 20)]
        }
        val method = if (status == "WAITING_PAYMENT") null else BillPayMethod.values()[rng.nextInt(BillPayMethod.values().size)]
        val paidAt = if (method == null) null else issued.plus(rng.nextLong(30, 48 * 60), ChronoUnit.MINUTES).coerceAtMost(now)
        val confirmed = if (status == "COMPLETED") paidAt?.plus(if (method == BillPayMethod.SHOP_WALLET) 0 else rng.nextLong(30, 12 * 60), ChronoUnit.MINUTES)?.coerceAtMost(now) else null
        b.add(
            id, shopId, "BL" + day.format(DateTimeFormatter.BASIC_ISO_DATE) + "%06d".format(id), kind,
            if (status == "WAITING_CONFIRM" && method == BillPayMethod.SHOP_WALLET) "COMPLETED" else status,
            amount.setScale(2, RoundingMode.HALF_UP), issued, day.plusDays(7), ts(paidAt), ts(confirmed ?: if (method == BillPayMethod.SHOP_WALLET) paidAt else null),
            str(method?.name), str(sourceType), num(sourceId),
        )
    }

    // ---------- Notices, notice news, image ads and censorship ----------

    private fun ads(shopId: Long, busy: Boolean) {
        val notices = batch("shop_notices", "INSERT INTO shop_notices (id, shop_id, image, title, content) VALUES (?, ?, ?, ?, ?)")
        val ads = batch(
            "ads",
            "INSERT INTO ads (id, shop_id, kind, title, content, status, requested_at, display_from, display_to, today_visitors, total_visitors, visitors_day, " +
                "paid, classification, by_points, reject_reason, description, with_contact, with_images, additional_info, contact_info, version) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)",
        )
        NOTICES.forEach { (title, content) -> notices.add(next("shop_notices"), shopId, false, title, content) }
        IMAGE_POSITIONS.forEach { p -> notices.add(next("shop_notices"), shopId, true, "$p picture", "Picture prepared for the $p.") }

        fun paidAd(kind: String) {
            val title = if (kind == "NEWS") rng.pick(NOTICES).first else rng.pick(IMAGE_POSITIONS)
            val start = today.minusDays(rng.nextLong(-10, 60))
            val days = rng.nextLong(3, 30)
            val requested = minOf(start.minusDays(rng.nextLong(1, 5)).atTime(9 + rng.nextInt(9), rng.nextInt(60)).atZone(CHINA).toInstant(), now)
            val cls = AdClassification.values()[rng.nextInt(AdClassification.values().size)]
            val byPoints = rng.nextInt(100) < 10
            val waitingPay = !byPoints && ChronoUnit.DAYS.between(requested.atZone(CHINA).toLocalDate(), today) < 3 && rng.nextInt(100) < 50
            val rejected = !waitingPay && rng.nextInt(100) < 6
            val status = when { waitingPay -> "PAY_CONFIRM"; rejected -> "REJECTED"; else -> "WAITING_DISPLAY" }
            val shown = status == "WAITING_DISPLAY" && !start.isAfter(today)
            val shownDays = if (shown) ChronoUnit.DAYS.between(start, minOf(today, start.plusDays(days))) + 1 else 0
            val todayVisitors = if (shown && !start.plusDays(days).isBefore(today)) rng.nextInt(5, 120) else 0
            val id = next("ads")
            ads.add(
                id, shopId, kind, title, str(if (kind == "NEWS") NOTICES.first { it.first == title }.second else null), status, requested, start, start.plusDays(days),
                todayVisitors, shownDays * rng.nextInt(20, 90) + todayVisitors, date(if (shown) today else null), if (byPoints) BigDecimal.ZERO else cls.price,
                cls.name, byPoints, str(if (rejected) "The picture does not match the shop's products." else null), NULL_STR, false, kind == "IMAGE", NULL_STR, NULL_STR,
            )
            if (!byPoints) bill(shopId, if (kind == "NEWS") "NOTICE_NEWS" else "IMAGE_AD", cls.price, requested, AD_SOURCE, id, forceSettled = !waitingPay)
        }
        repeat(if (busy) 14 else rng.nextInt(1, 5)) { paidAd("NEWS") }
        repeat(if (busy) 8 else rng.nextInt(0, 3)) { paidAd("IMAGE") }

        repeat(if (busy) 10 else rng.nextInt(0, 4)) {
            val image = rng.nextBoolean()
            val requested = now.minus(rng.nextLong(30, 40L * 24 * 60), ChronoUnit.MINUTES)
            val status = listOf("SUBMITTED", "UNDER_REVIEW", "APPROVED", "REJECTED")[rng.weighted(25, 20, 45, 10)]
            val day = requested.atZone(CHINA).toLocalDate()
            ads.add(
                next("ads"), shopId, if (image) "CENSOR_IMAGE" else "CENSOR_NEWS", if (image) "Store front photo" else rng.pick(NOTICES).first,
                str(if (image) null else rng.pick(NOTICES).second), status, requested, day, day, 0, 0, NULL_DATE, BigDecimal.ZERO, NULL_STR, false,
                str(if (status == "REJECTED") "Medical claims are not allowed in shop notices." else null),
                str(if (image) "Photo of the shop's entrance for the store page." else null), rng.nextBoolean(), image,
                str(if (rng.nextInt(100) < 30) "Please publish before the weekend." else null), str(if (rng.nextBoolean()) rng.mobile() else null),
            )
        }
    }

    // ---------- Classification services ----------

    private fun classification(shopId: Long, selling: List<Item>, classifications: List<Pair<Long, String>>) {
        if (selling.isEmpty() || classifications.isEmpty()) return
        val services = batch("shop_classifications", "INSERT INTO shop_classifications (shop_id, classification_id, service_until) VALUES (?, ?, ?)")
        val products = batch(
            "classification_products",
            "INSERT INTO classification_products (id, shop_id, classification_id, product_id, status, reject_reason, added_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
        )
        classifications.shuffled(rng).take(rng.nextInt(1, 5)).forEach { (cls, kind) ->
            services.add(shopId, cls, today.plusDays(rng.nextLong(-20, 200)))
            val fitting = selling.filter { it.kind == kind }.ifEmpty { selling }
            fitting.shuffled(rng).take(rng.nextInt(1, 9)).forEach { p ->
                val status = listOf("APPROVED", "SUBMITTED", "REJECTED")[rng.weighted(70, 20, 10)]
                products.add(
                    next("classification_products"), shopId, cls, p.id, status, str(if (status == "REJECTED") "The product does not belong to this classification." else null),
                    now.minus(rng.nextLong(10, 60L * 24 * 60), ChronoUnit.MINUTES),
                )
            }
        }
    }

    // ---------- Bundles, preferential, price reductions ----------

    private fun promotions(shopId: Long, selling: List<Item>) {
        if (selling.size < 2) return
        val bundles = batch("bundles", "INSERT INTO bundles (id, shop_id, bundle_no, name, in_use, updated_at, version) VALUES (?, ?, ?, ?, ?, ?, 0)")
        val bundleItems = batch(
            "bundle_items", "INSERT INTO bundle_items (id, bundle_id, product_id, item_count, reduction, display, position) VALUES (?, ?, ?, ?, ?, ?, ?)",
        )
        repeat(rng.nextInt(1, 5)) { n ->
            val id = next("bundles")
            bundles.add(id, shopId, "BD-%05d".format(20481 + n), rng.pick(BUNDLE_NAMES), rng.nextInt(100) < 80, now.minus(rng.nextLong(60, 90L * 24 * 60), ChronoUnit.MINUTES))
            selling.shuffled(rng).take(rng.nextInt(2, 5)).forEachIndexed { pos, p ->
                bundleItems.add(next("bundle_items"), id, p.id, rng.nextInt(1, 4), listOf(0, 5, 10, 15, 20)[rng.nextInt(5)], rng.nextInt(100) < 90, pos)
            }
        }

        val prefs = batch(
            "preferentials",
            "INSERT INTO preferentials (id, shop_id, product_id, pref_type, value, start_day, end_day, review, reject_reason, added_at, version) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)",
        )
        selling.shuffled(rng).take(minOf(selling.size, rng.nextInt(2, 9))).forEach { p ->
            val start = today.minusDays(rng.nextLong(-10, 40))
            val end = start.plusDays(rng.nextLong(0, 15))
            val added = minOf(start.minusDays(rng.nextLong(1, 4)).atTime(11, rng.nextInt(60)).atZone(CHINA).toInstant(), now)
            val review = if (start.isAfter(today) && rng.nextBoolean()) "PENDING" else listOf("APPROVED", "REJECTED", "PENDING")[rng.weighted(80, 10, 10)]
            val rate = rng.nextBoolean()
            prefs.add(
                next("preferentials"), shopId, p.id, if (rate) "RATE" else "POINTS", if (rate) listOf(5, 10, 15, 20, 30)[rng.nextInt(5)] else rng.nextInt(10, 500),
                start, end, review, str(if (review == "REJECTED") "The rate is higher than the platform allows for this product." else null), added,
            )
        }

        val reductions = batch(
            "price_reductions",
            "INSERT INTO price_reductions (id, shop_id, product_id, reduced_price, start_day, end_day, created_at, version) VALUES (?, ?, ?, ?, ?, ?, ?, 0)",
        )
        selling.shuffled(rng).take(minOf(selling.size, rng.nextInt(1, 6))).forEach { p ->
            val start = today.minusDays(rng.nextLong(-7, 20))
            reductions.add(
                next("price_reductions"), shopId, p.id, (p.price!! * BigDecimal("0.85")).setScale(2, RoundingMode.HALF_UP).max(BigDecimal("0.01")),
                start, start.plusDays(rng.nextLong(1, 14)), minOf(start.atStartOfDay(CHINA).toInstant().minus(1, ChronoUnit.DAYS), now),
            )
        }
    }

    // ---------- Minimum price requests, photography, trash classifications, duplicates ----------

    private fun productExtras(shopId: Long, items: List<Item>, busy: Boolean) {
        val minPrices = batch(
            "min_price_requests",
            "INSERT INTO min_price_requests (id, shop_id, product_id, price, status, reason, reject_reason, requested_at, version) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0)",
        )
        val priced = items.filter { it.price != null }
        priced.shuffled(rng).take(minOf(priced.size, if (busy) 12 else rng.nextInt(0, 4))).forEach { p ->
            val rejected = rng.nextInt(100) < 25
            minPrices.add(
                next("min_price_requests"), shopId, p.id, (p.price!! * BigDecimal("0.75")).setScale(2, RoundingMode.HALF_UP), if (rejected) "REJECTED" else "SUBMITTED",
                str(rng.pick(listOf("Supplier lowered the cost.", "Competing shops sell lower.", "Clearance before the expiry date.", null))),
                str(if (rejected) "The price is below the platform's floor for this product." else null), now.minus(rng.nextLong(10, 30L * 24 * 60), ChronoUnit.MINUTES),
            )
        }

        val photos = batch(
            "photo_requests",
            "INSERT INTO photo_requests (id, shop_id, request_no, status, kind, product_count, quantity, address, building, way, note, contact, expected_date, requested_at, version) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)",
        )
        repeat(if (busy) 9 else rng.nextInt(0, 3)) {
            val id = next("photo_requests")
            val status = listOf("SUBMITTED", "ACCEPTED", "PROGRESSING")[rng.weighted(40, 35, 25)]
            photos.add(
                id, shopId, "PH-%06d".format(id), status, ProductKind.values()[rng.nextInt(ProductKind.values().size)].name, rng.nextInt(1, 20), rng.nextInt(1, 40),
                rng.address(), str(if (rng.nextBoolean()) rng.building() else null), str(if (rng.nextBoolean()) "Enter from the north gate; the courier desk is on the left." else null),
                str(if (rng.nextInt(100) < 40) "White background, front and back of each box." else null), rng.mobile(),
                date(if (status == "SUBMITTED") null else today.plusDays(rng.nextLong(0, 10))), now.minus(rng.nextLong(10, 20L * 24 * 60), ChronoUnit.MINUTES),
            )
        }

        val trash = batch("trash_classes", "INSERT INTO trash_classes (id, shop_id, name, days) VALUES (?, ?, ?, ?)")
        val classIds = TRASH_CLASSES.take(rng.nextInt(1, TRASH_CLASSES.size + 1)).map { (name, days) ->
            next("trash_classes").also { trash.add(it, shopId, name, days) }
        }
        batches.getValue("trash_classes").flush()
        c.prepareStatement("UPDATE products SET trash_class_id = ? WHERE shop_id = ? AND MOD(id, ?) = 0").use { ps ->
            classIds.forEachIndexed { i, id -> ps.setLong(1, id); ps.setLong(2, shopId); ps.setInt(3, 5 + i * 2); ps.executeUpdate() }
        }
    }

    // ---------- Delivery method, region services, management information ----------

    private fun settings(shopId: Long) {
        val regions = ShopSettingsService.REGIONS
        val chosen = regions.shuffled(rng).take(rng.nextInt(3, 12))
        val delivery = batch(
            "delivery_settings",
            "INSERT INTO delivery_settings (shop_id, currency, regions, normal_fee, normal_company, normal_days, normal_by, out_fee, use_paid, paid_fee, paid_company, " +
                "paid_days, paid_by, free_shipping, free_from, updated_at, version) VALUES (?, 'RMB', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)",
        )
        val conditional = rng.nextInt(100) < 85
        delivery.add(
            shopId, chosen.joinToString(","), BigDecimal("8.00"), BigDecimal("6.00"), listOf(DeliveryTime.NEXT_DAY, DeliveryTime.DAYS_2, DeliveryTime.DAYS_3)[rng.nextInt(3)].name, "18:00",
            num(if (rng.nextBoolean()) BigDecimal("3.00") else null), rng.nextInt(100) < 60, BigDecimal("15.00"), BigDecimal("12.00"), DeliveryTime.SAME_DAY.name, "21:00",
            if (conditional) "CONDITIONAL" else "ALWAYS", num(if (conditional) BigDecimal("99.00") else null), now.minus(rng.nextLong(1, 60), ChronoUnit.DAYS),
        )
        val region = batch(
            "delivery_regions",
            "INSERT INTO delivery_regions (id, shop_id, name, places, normal_fee, normal_company, normal_days, normal_by, paid_fee, paid_company, paid_days, paid_by, no_delivery, version) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)",
        )
        listOf("Remote areas" to listOf("Tibet", "Xinjiang", "Qinghai"), "Islands" to listOf("Hainan")).take(rng.nextInt(0, 3)).forEach { (name, places) ->
            val none = name == "Remote areas" && rng.nextInt(100) < 30
            region.add(
                next("delivery_regions"), shopId, name, places.joinToString(","), BigDecimal("20.00"), BigDecimal("16.00"), DeliveryTime.DAYS_5.name, "15:00",
                num(if (none) null else BigDecimal("35.00")), NULL_NUM, str(if (none) null else DeliveryTime.DAYS_3.name), str(if (none) null else "12:00"), none,
            )
        }
        val info = batch(
            "management_info",
            "INSERT INTO management_info (shop_id, product_kinds, custom_types, selected_custom, currency, contact_numbers, order_statuses, pay_methods, max_inventory, " +
                "price_discussion, exceed_capacity, storage_managed, returns_managed, updated_at, version) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)",
        )
        val custom = listOf("Herbal", "Imported", "Cold chain", "Elderly care").shuffled(rng).take(rng.nextInt(0, 3))
        info.add(
            shopId, ProductKind.values().toList().shuffled(rng).take(rng.nextInt(2, ProductKind.values().size + 1)).joinToString(",") { it.name },
            str(custom.joinToString(",").ifEmpty { null }), str(custom.take(1).joinToString(",").ifEmpty { null }), CurrencySetting.RMB_ONLY.name,
            List(rng.nextInt(1, 3)) { rng.mobile() }.joinToString(","), ShopOrderStatus.values().toList().shuffled(rng).take(rng.nextInt(2, 6)).joinToString(",") { it.name },
            ShopPayMethod.values().toList().shuffled(rng).take(rng.nextInt(2, 5)).joinToString(",") { it.name }, rng.nextInt(10, 100) * 10_000L,
            rng.nextBoolean(), rng.nextInt(100) < 20, rng.nextBoolean(), rng.nextBoolean(), now.minus(rng.nextLong(1, 90), ChronoUnit.DAYS),
        )
    }

    // ---------- Statistics sources ----------

    private fun statistics(shopId: Long, items: List<Item>, employees: List<Long>, busy: Boolean) {
        val productDaily = batch("product_daily_visits", "INSERT INTO product_daily_visits (product_id, day, shop_id, visitors) VALUES (?, ?, ?, ?)")
        val selling = items.filter { it.selling }
        val tracked = if (busy) selling else selling.shuffled(rng).take(minOf(selling.size, 15))
        val days = if (busy) 90 else 35
        tracked.forEach { p ->
            val base = rng.nextInt(3, 60)
            for (back in days downTo 0) {
                val v = (base * (0.6 + rng.nextDouble() * 0.8) * (if (back == 0) dayFraction() else 1.0)).toInt()
                if (v > 0) productDaily.add(p.id, today.minusDays(back.toLong()), shopId, v)
            }
        }

        // Hourly visits: today and yesterday (the Today / Yesterday charts), shop-wide and per tracked product.
        val shopHourly = batch("shop_hourly_visits", "INSERT INTO shop_hourly_visits (shop_id, hour_at, wired, mobile) VALUES (?, ?, ?, ?)")
        val productHourly = batch("product_hourly_visits", "INSERT INTO product_hourly_visits (product_id, hour_at, shop_id, visitors) VALUES (?, ?, ?, ?)")
        val base = if (busy) 40 else rng.nextInt(3, 25)
        for (back in 1 downTo 0) {
            val day = today.minusDays(back.toLong())
            for (h in 0 until 24) {
                val start = day.atTime(h, 0).atZone(CHINA).toInstant()
                if (!start.isBefore(now)) break
                val load = HOUR_LOAD[h]
                shopHourly.add(shopId, utcHour(start), (base * 0.4 * load * (0.7 + rng.nextDouble() * 0.6)).toInt(), (base * 0.6 * load * (0.7 + rng.nextDouble() * 0.6)).toInt())
                tracked.take(if (busy) 40 else 5).forEach { p ->
                    val v = (rng.nextInt(0, 6) * load).toInt()
                    if (v > 0) productHourly.add(p.id, utcHour(start), shopId, v)
                }
            }
        }

        val words = batch("search_words", "INSERT INTO search_words (shop_id, day, word, hits) VALUES (?, ?, ?, ?)")
        val vocabulary = (items.flatMap { it.name.lowercase().split(' ') } + SEARCH_WORDS).filter { it.length > 2 }.distinct().shuffled(rng).take(if (busy) 40 else 15)
        for (back in 29 downTo 0) {
            vocabulary.forEachIndexed { i, w ->
                if (rng.nextInt(100) < 60) words.add(shopId, today.minusDays(back.toLong()), w.take(60), 1 + (rng.nextInt(1, 30) * (1.0 / (1 + i * 0.15))).toInt())
            }
        }

        val work = batch(
            "staff_daily_work",
            "INSERT INTO staff_daily_work (staff_id, day, shop_id, reviews, inventory, products, kinds, look_success, look_fail, work_minutes, refunds, used_seconds, " +
                "packages, check_success, check_fail) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        )
        employees.forEach { e ->
            for (back in (if (busy) 60 else 30) downTo 1) {
                val day = today.minusDays(back.toLong())
                if (day.dayOfWeek.value == 7 || rng.nextInt(100) < 10) continue
                val looks = rng.nextInt(0, 40)
                val checks = rng.nextInt(0, 30)
                work.add(
                    e, day, shopId, rng.nextInt(0, 15), rng.nextInt(0, 25), rng.nextInt(0, 60),
                    ProductKind.values().toList().shuffled(rng).take(rng.nextInt(1, 4)).joinToString(",") { it.name },
                    looks, rng.nextInt(0, 1 + looks / 8), rng.nextInt(240, 560), rng.nextInt(0, 3), rng.nextInt(600, 9000), rng.nextInt(0, 50), checks, rng.nextInt(0, 1 + checks / 10),
                )
            }
        }
    }

    // ---------- Helpers ----------

    private fun dayFraction(): Double = ChronoUnit.MINUTES.between(today.atStartOfDay(CHINA).toInstant(), now) / (24.0 * 60)

    /** shops-service stores UTC wall-clock time; [Batch] writes Instants in UTC already. */
    private fun utcHour(i: Instant): Instant = i.truncatedTo(ChronoUnit.HOURS)

    private fun <T> query(sql: String, vararg params: Any, map: (ResultSet) -> T): List<T> =
        c.prepareStatement(sql).use { ps ->
            params.forEachIndexed { i, p -> if (p is Long) ps.setLong(i + 1, p) else ps.setObject(i + 1, p) }
            ps.executeQuery().use { rs -> buildList { while (rs.next()) add(map(rs)) } }
        }

    private fun ResultSet.instant(i: Int): Instant? = getTimestamp(i)?.toLocalDateTime()?.toInstant(ZoneOffset.UTC)

    private fun minOf(a: Instant, b: Instant) = if (a.isBefore(b)) a else b

    companion object {
        val IDENTITY_TABLES = listOf(
            "score_entries", "wallet_deposits", "bills", "lowest_requests", "shop_notices", "ads", "classification_products", "bundles", "bundle_items",
            "preferentials", "price_reductions", "min_price_requests", "photo_requests", "trash_classes", "delivery_regions",
        )
        val PLAIN_TABLES = listOf(
            "shop_classifications", "delivery_settings", "management_info", "product_daily_visits", "shop_hourly_visits", "product_hourly_visits",
            "search_words", "staff_daily_work",
        )

        /** Child tables first. Classification and FAQ catalogues come from the migrations and stay. */
        val WIPE_ORDER = listOf(
            "score_entries", "bills", "wallet_deposits", "lowest_requests", "ads", "shop_notices", "classification_products", "shop_classifications",
            "bundle_items", "bundles", "preferentials", "price_reductions", "min_price_requests", "photo_requests", "trash_classes", "delivery_regions",
            "delivery_settings", "management_info", "product_daily_visits", "shop_hourly_visits", "product_hourly_visits", "search_words", "staff_daily_work",
        )

        private val HOUR_LOAD = doubleArrayOf(0.2, 0.1, 0.1, 0.1, 0.1, 0.2, 0.4, 0.7, 1.0, 1.2, 1.3, 1.2, 1.1, 1.0, 1.0, 1.1, 1.2, 1.3, 1.4, 1.5, 1.6, 1.4, 1.0, 0.5)

        private val NOTICES = listOf(
            "Holiday opening hours" to "We stay open every day of the Spring Festival from 9:00 to 18:00.",
            "Free blood pressure checks" to "Every Saturday morning our pharmacist checks blood pressure for free.",
            "New vitamin range" to "A new range of imported vitamins has arrived. Ask our staff for advice.",
            "Same-day delivery" to "Orders placed before 15:00 are delivered the same day within the city.",
            "Member points" to "Every ¥10 spent earns one point; 100 points take ¥5 off your next order.",
            "Flu season reminder" to "Flu medicine and masks are in stock. Wash your hands and stay warm.",
        )

        private val BUNDLE_NAMES = listOf("Family care pack", "Winter immunity set", "Travel kit", "Elderly daily care", "Student study pack", "First aid set")

        private val TRASH_CLASSES = listOf("Expired" to 7, "Seasonal" to 60, "Recalled" to 3)

        private val SEARCH_WORDS = listOf("vitamin", "mask", "thermometer", "cold", "fever", "calcium", "fish oil", "blood pressure", "glucose", "bandage", "eye drops", "probiotic")
    }
}


/** finance-service's bill payment methods (its schema's pay_method values). */
private enum class BillPayMethod { SHOP_WALLET, ALIPAY, WECHAT_PAY, BANK_TRANSFER }

/** promotion-service's image ad positions and the bill source of ads (the seeder writes shops-service's copies first). */
private val IMAGE_POSITIONS = listOf("Home banner", "Category banner", "Search banner", "Pop-up")
private const val AD_SOURCE = "AD"
