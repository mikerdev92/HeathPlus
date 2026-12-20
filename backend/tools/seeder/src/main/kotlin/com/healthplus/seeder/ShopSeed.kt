package com.healthplus.seeder

import com.healthplus.seeder.Data.address
import com.healthplus.seeder.Data.building
import com.healthplus.seeder.Data.mobile
import com.healthplus.seeder.Data.personName
import com.healthplus.seeder.Data.pick
import com.healthplus.seeder.Data.weighted
import com.healthplus.kit.access.BuiltinRole
import com.healthplus.shops.domain.ProductKind
import com.healthplus.kit.access.Permissions
import java.math.BigDecimal
import java.math.RoundingMode
import java.sql.Connection
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.pow
import kotlin.random.Random

/**
 * The shop schema: shops (one per owner), their products with variants and history, orders with items and
 * events, reviews from delivered orders, questions, roles and staff, Suggestion Box threads, daily visits and
 * the audit trail of the platform's moderation. Everything a row points to exists, and times follow each other
 * (submitted → approved → ordered → delivered → reviewed).
 */
class ShopSeed(
    private val cfg: SeedConfig,
    private val people: PeopleSeed,
    private val hashes: Hashes,
    private val rng: Random,
    private val now: Instant,
) {
    private class Listing(
        val id: Long, val productNo: String, val name: String, val kind: ProductKind, val inventoryId: String,
        val price: BigDecimal, val approvedAt: Instant,
    )

    private class Customer(val name: String, val phone: String, val address: String, val province: String, val city: String, val district: String)

    private class Delivered(val orderNo: String, val client: String, val arrivedAt: Instant, val item: Listing, val quantity: Int, val unitPrice: BigDecimal)

    private var productId = 0L
    private var variantId = 0L
    private var invId = 0L
    private var priceId = 0L
    private var orderId = 0L
    private var itemId = 0L
    private var eventId = 0L
    private var feedbackId = 0L
    private var questionId = 0L
    private var roleId = 0L
    private var staffId = 0L
    private var threadId = 0L
    private var messageId = 0L
    private var auditId = 0L

    private val today: LocalDate = now.atZone(CHINA).toLocalDate()
    private val startOfToday: Instant = today.atStartOfDay(CHINA).toInstant()

    private lateinit var shops: Batch
    private lateinit var products: Batch
    private lateinit var variants: Batch
    private lateinit var inventory: Batch
    private lateinit var prices: Batch
    private lateinit var orders: Batch
    private lateinit var items: Batch
    private lateinit var events: Batch
    private lateinit var feedback: Batch
    private lateinit var questions: Batch
    private lateinit var roles: Batch
    private lateinit var staff: Batch
    private lateinit var threads: Batch
    private lateinit var messages: Batch
    private lateinit var visits: Batch
    private lateinit var audit: Batch

    fun seed(c: Connection): Map<String, Long> {
        // Batches are flushed by hand, parents before children, so foreign keys always resolve.
        val manual = Int.MAX_VALUE
        fun batch(sql: String) = Batch(c, sql, size = manual)
        shops = batch(
            "INSERT INTO shops (id, owner_user_id, name, owner_name, phone, address, country, province, city, district, hours, rating, balance, products_permitted, status, created_at, updated_at, version) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 0, ?, ?, ?, ?, 0)",
        )
        products = batch(
            "INSERT INTO products (id, shop_id, product_no, name, description, kind, image_url, review_status, listing_status, price, min_price, stock, sales, " +
                "inventory_id, currency, price_no, price_approval_no, price_approval_date, additional_info, recommended, no_duplication, collateral_date, " +
                "min_buy_count, search_words, ban_reason, reject_reason, scheduled_shipment, submitted_at, approved_at, created_at, updated_at, version) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)",
        )
        variants = batch("INSERT INTO product_variants (id, product_id, spec, swatch, price, stock, position, inventory_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")
        inventory = batch("INSERT INTO inventory_changes (id, shop_id, product_id, before_qty, after_qty, reason, note, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")
        prices = batch("INSERT INTO price_changes (id, shop_id, product_id, before_price, after_price, reason, note, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")
        orders = batch(
            "INSERT INTO orders (id, shop_id, order_no, status, badges, client_name, contact_name, contact_phone, contact_phone2, address, country, province, city, district, building, " +
                "admin_info, additional_info, reason, payment_method, paid, delivery_method, sales_price, delivery_fee, item_count, has_preferential, " +
                "has_bundle, created_at, updated_at, accepted_at, delivery_request_at, arrived_at, canceled_at, version) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)",
        )
        items = batch(
            "INSERT INTO order_items (id, order_id, product_id, product_no, product_name, kind, inventory_id, quantity, unit_price, preferential) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        )
        events = batch("INSERT INTO order_events (id, order_id, event_type, note, created_at) VALUES (?, ?, ?, ?, ?)")
        feedback = batch(
            "INSERT INTO feedback (id, shop_id, source, product_id, product_no, product_name, kind, order_no, user_name, rating, explain_score, " +
                "price_score, delivery_score, content, photos, paid_price, status, reject_reason, created_at, moderated_at, moderated_by) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        )
        questions = batch("INSERT INTO product_questions (id, shop_id, product_name, user_name, user_age, content, status, asked_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")
        roles = batch("INSERT INTO shop_roles (id, shop_id, role_no, builtin, name, permissions) VALUES (?, ?, ?, ?, ?, ?)")
        staff = batch(
            "INSERT INTO staff (id, shop_id, kind, name, username, role_no, status, phones, password_hash, device, join_device, last_joined_at, " +
                "deliveries, score, created_at, version) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)",
        )
        threads = batch(
            "INSERT INTO threads (id, shop_id, channel, status, title, counterpart_name, last_sender, last_sender_name, last_at, summary, " +
                "message_count, created_at, version) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)",
        )
        messages = batch(
            "INSERT INTO thread_messages (id, thread_id, shop_id, sender, sender_name, body, review, reviewed_by, reviewed_at, created_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        )
        visits = batch("INSERT INTO shop_daily_visits (shop_id, day, wired, mobile) VALUES (?, ?, ?, ?)")
        audit = batch(
            "INSERT INTO audit_log (id, actor_id, actor_roles, action, entity_type, entity_id, shop_id, detail, request_id, created_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, NULL, ?)",
        )
        val all = listOf(shops, products, variants, inventory, prices, orders, items, events, feedback, questions, roles, staff, threads, messages, visits, audit)

        val shopRows = people.owners.mapIndexed { i, owner -> shop(i + 1L, owner) }
        shops.flush()
        shopRows.forEachIndexed { i, (shopId, created) ->
            val busy = i == 0
            val listings = products(shopId, created, busy)
            products.flush(); variants.flush(); inventory.flush(); prices.flush()
            val delivered = orders(shopId, listings, busy)
            orders.flush(); items.flush(); events.flush()
            feedback(shopId, delivered)
            questions(shopId, listings, busy)
            staff(shopId, created, busy)
            threads(shopId, busy)
            visits(shopId, busy)
            all.forEach { it.flush() }
            c.commit()
            if ((i + 1) % 10 == 0 || i + 1 == shopRows.size) println("  shops ${i + 1}/${shopRows.size}")
        }
        all.forEach { it.close() }

        // Totals that follow from the rows above.
        c.exec(
            "UPDATE products p SET sales = (SELECT NVL(SUM(i.quantity), 0) FROM order_items i JOIN orders o ON o.id = i.order_id " +
                "WHERE i.product_id = p.id AND o.status <> 'CANCELED') WHERE p.listing_status IS NOT NULL",
        )
        c.exec(
            "UPDATE shops s SET rating = (SELECT NVL(ROUND(AVG(f.rating), 2), 0) FROM feedback f WHERE f.shop_id = s.id AND f.status = 'APPROVED'), " +
                "balance = (SELECT NVL(ROUND(SUM(o.sales_price + o.delivery_fee) * 0.95, 2), 0) FROM orders o WHERE o.shop_id = s.id " +
                "AND o.arrived_at IS NOT NULL AND o.paid = 1)",
        )
        c.commit()
        listOf("shops", "products", "product_variants", "inventory_changes", "price_changes", "orders", "order_items", "order_events", "feedback",
            "product_questions", "shop_roles", "staff", "threads", "thread_messages", "audit_log").forEach { Wipe.continueIdentity(c, it) }
        c.commit()
        // Fresh optimizer statistics after a bulk load, so the first queries use the indexes.
        runCatching { c.exec("BEGIN DBMS_STATS.GATHER_SCHEMA_STATS(USER); END;") }
            .onFailure { println("  (could not gather statistics: ${it.message})") }

        return listOf(
            "shops", "shop_daily_visits", "products", "product_variants", "inventory_changes", "price_changes", "orders", "order_items",
            "order_events", "feedback", "product_questions", "shop_roles", "staff", "threads", "thread_messages", "audit_log",
        ).associateWith { c.count(it) }
    }

    // ---------- Shops ----------

    private fun shop(id: Long, owner: Person): Pair<Long, Instant> {
        val created = owner.createdAt.plus(rng.nextLong(1, 10), ChronoUnit.DAYS)
        val status = if (id == 1L) "ACTIVE" else listOf("ACTIVE", "SUSPENDED", "CLOSED")[rng.weighted(90, 7, 3)]
        val city = rng.pick(Data.cities)
        val district = rng.pick(city.districts)
        val name = "${rng.pick(Data.shopPrefixes)} ${rng.pick(Data.shopSuffixes)} (${district})"
        val hours = rng.pick(listOf("08:00-22:00", "09:00-21:00", "00:00-24:00", "08:30-20:30"))
        shops.add(id, owner.id, name, owner.displayName, owner.mobile!!, rng.address(city), "China", city.province, city.name, district, hours, 500, status, created, created.plus(rng.nextLong(0, 100), ChronoUnit.DAYS).coerceAtMost(now))
        return id to created
    }

    // ---------- Products ----------

    private fun products(shopId: Long, shopCreated: Instant, busy: Boolean): List<Listing> {
        val count = if (busy) 180 else rng.nextInt(70, 131)
        val listings = ArrayList<Listing>()
        repeat(count) {
            val id = ++productId
            val kind = ProductKind.values()[rng.nextInt(ProductKind.values().size)]
            val item = rng.pick(Catalog.byKind.getValue(kind))
            val name = item.name
            val productNo = "P" + (10_000_000 + id)
            val inventoryId = "INV" + (10_000_000 + id)
            val isListing = rng.nextInt(100) < 72
            val submitted = if (isListing) between(shopCreated, now.minus(1, ChronoUnit.DAYS)) else between(maxOf(shopCreated, now.minus(45, ChronoUnit.DAYS)), now)
            val approved = if (isListing) submitted.plus(rng.nextLong(60, 3 * 24 * 60), ChronoUnit.MINUTES).coerceAtMost(now) else null
            val listingStatus = if (isListing) listOf("SELLING", "BANNED", "TRASH")[rng.weighted(85, 5, 10)] else null
            val reviewStatus = if (isListing) null else listOf("DRAFT", "REVIEWING", "REJECTED", "UPDATING", "TRASH")[rng.weighted(20, 40, 15, 15, 10)]
            val unpriced = reviewStatus == "DRAFT" && rng.nextInt(100) < 30

            // Variants: 55% of products come in 2–3 options, each with its own price and stock.
            // Around the product's usual price: shops differ by up to ±12%.
            val basePrice = money(maxOf(1.0, Math.round(item.price * (0.88 + rng.nextDouble() * 0.24)) - rng.pick(listOf(0.0, 0.1, 0.5))))
            val specs = if (!unpriced && rng.nextInt(100) < 55) Data.specs.getValue(kind).take(rng.nextInt(2, 4)) else emptyList()
            val sized = kind != ProductKind.DEVICE
            val variantRows = specs.mapIndexed { pos, (spec, swatch) ->
                val price = if (sized) money(basePrice.toDouble() * listOf(1.0, 1.8, 2.5)[pos]) else basePrice
                Triple(spec, swatch, price) to stockFor(listingStatus)
            }
            val price = if (unpriced) null else variantRows.minOfOrNull { it.first.third } ?: basePrice
            val stock = if (unpriced) null else if (variantRows.isEmpty()) stockFor(listingStatus) else variantRows.sumOf { it.second }
            val medicine = kind == ProductKind.MEDICINE
            val updated = maxOf(approved ?: submitted, submitted)

            products.add(
                id, shopId, productNo, name, item.description, kind.name, str(item.imageUrl),
                str(reviewStatus), str(listingStatus), num(price), num(price?.takeIf { rng.nextInt(100) < 70 }?.let { money(it.toDouble() * 0.8) }),
                num(stock), inventoryId, if (rng.nextInt(100) < 95) "RMB" else "USD",
                str(if (medicine) "PN-%05d".format(id) else null),
                str(if (medicine && rng.nextInt(100) < 80) "PA-%06d".format(rng.nextInt(1_000_000)) else null),
                date(if (medicine) submitted.atZone(CHINA).toLocalDate().minusDays(rng.nextLong(10, 300)) else null),
                str(if (rng.nextInt(100) < 20) "Imported. Bilingual instructions included." else null),
                rng.nextInt(100) < 15, rng.nextInt(100) < 10,
                date(if (kind == ProductKind.MEDICINE || kind == ProductKind.VITAMIN) today.plusDays(rng.nextLong(180, 900)) else null),
                if (rng.nextInt(100) < 5) 2 else 1, "${item.brand.lowercase()} ${name.lowercase()} ${kind.name.lowercase()}",
                str(if (listingStatus == "BANNED") rng.pick(Data.banReasons) else null),
                str(if (reviewStatus == "REJECTED" || (reviewStatus == "UPDATING" && rng.nextBoolean())) rng.pick(Data.rejectReasons) else null),
                rng.nextInt(100) < 10, submitted, ts(approved), submitted, updated,
            )
            variantRows.forEachIndexed { pos, (v, vStock) ->
                val vid = ++variantId
                variants.add(vid, id, v.first, num(v.second), v.third, vStock, pos, "INV" + (30_000_000 + vid))
            }

            if (approved != null) {
                history(shopId, id, approved, price!!, stock!!)
                val moderator = rng.pick(people.moderators)
                auditRow(moderator, "PRODUCT_APPROVE", "Product", id, shopId, name, approved)
                if (listingStatus == "BANNED") {
                    auditRow(rng.pick(people.moderators), "LISTING_BAN", "Product", id, shopId, name, between(approved, now))
                }
                listings += Listing(id, productNo, name, kind, inventoryId, price, approved)
            } else if (reviewStatus == "REJECTED") {
                auditRow(rng.pick(people.moderators), "PRODUCT_REJECT", "Product", id, shopId, name, submitted.plus(rng.nextLong(30, 2000), ChronoUnit.MINUTES).coerceAtMost(now))
            }
        }
        // Orders only buy what is on sale (banned and trashed listings may still appear in old orders).
        return listings
    }

    private fun stockFor(listingStatus: String?): Int = when {
        listingStatus == null -> rng.nextInt(10, 300)
        rng.nextInt(100) < 6 -> 0
        rng.nextInt(100) < 9 -> rng.nextInt(1, 6)
        else -> rng.nextInt(10, 500)
    }

    /** Inventory and price history: the stock and price set on approval, then changes ending at today's values. */
    private fun history(shopId: Long, productId: Long, approved: Instant, price: BigDecimal, stock: Int) {
        val stockSteps = rng.nextInt(0, 5)
        var qty = if (stockSteps == 0) stock else rng.nextInt(20, 400)
        inventory.add(++invId, shopId, productId, NULL_NUM, qty, "PRODUCT_ADD", NULL_STR, approved)
        times(approved, stockSteps).forEachIndexed { i, at ->
            val after = if (i == stockSteps - 1) stock else rng.nextInt(0, 450)
            val reason = listOf("REQUEST", "INVENTORY_UPGRADE", "SUMMATION", "ERROR")[rng.weighted(55, 15, 20, 10)]
            inventory.add(++invId, shopId, productId, qty, after, reason, rng.pick(Data.inventoryNotes.getValue(reason)), at)
            qty = after
        }
        val priceSteps = rng.weighted(50, 35, 15)
        var current = if (priceSteps == 0) price else money(price.toDouble() * (0.85 + rng.nextDouble() * 0.3))
        prices.add(++priceId, shopId, productId, NULL_NUM, current, "PRODUCT_ADD", NULL_STR, approved)
        times(approved, priceSteps).forEachIndexed { i, at ->
            val after = if (i == priceSteps - 1) price else money(price.toDouble() * (0.85 + rng.nextDouble() * 0.3))
            prices.add(++priceId, shopId, productId, current, after, "REQUEST", rng.pick(Data.priceNotes), at)
            current = after
        }
    }

    // ---------- Orders ----------

    private fun orders(shopId: Long, listings: List<Listing>, busy: Boolean): List<Delivered> {
        if (listings.isEmpty()) return emptyList()
        val count = if (busy) 900 else rng.nextInt(150, 301)
        val customers = List(if (busy) 220 else count / 2) {
            val city = rng.pick(Data.cities)
            Customer(rng.personName(), rng.mobile(), rng.address(city), city.province, city.name, rng.pick(city.districts))
        }
        val seen = HashSet<Customer>()
        val delivered = ArrayList<Delivered>()
        val times = List(count) { orderTime(busy) }.sorted()
        val byApproval = listings.sortedBy { it.approvedAt }

        for (created in times) {
            val id = ++orderId
            val orderNo = "O" + (10_000_000 + id)
            val customer = rng.pick(customers)
            val firstOrder = seen.add(customer)
            val age = Duration.between(created, now)
            val payment = listOf("WECHAT", "ALIPAY", "CARD", "CASH_ON_DELIVERY")[rng.weighted(40, 35, 15, 10)]
            val cod = payment == "CASH_ON_DELIVERY"
            val delivery = listOf("EXPRESS", "SAME_DAY", "PICKUP")[rng.weighted(60, 25, 15)]
            val deliveryRequest = created.plus(
                when (delivery) {
                    "SAME_DAY" -> rng.nextLong(180, 480)
                    "EXPRESS" -> rng.nextLong(24 * 60, 72 * 60)
                    else -> rng.nextLong(120, 24 * 60)
                },
                ChronoUnit.MINUTES,
            )

            // Where the order stands depends on its age: new orders wait, old ones are delivered or canceled.
            var status: String
            var arrived = false
            when {
                age.toHours() < 6 -> status = listOf("NOT_PROCESSED", "PAID", "ACCEPTED", "PROGRESSING", "REQUEST")[rng.weighted(35, 30, 20, 10, 5)]
                age.toDays() < 3 -> {
                    val k = rng.weighted(5, 15, 25, 40, 7, 8)
                    status = listOf("PAID", "ACCEPTED", "PROGRESSING", "PROGRESSING", "REQUEST", "CANCELED")[k]
                    arrived = k == 3
                }
                else -> {
                    val k = rng.weighted(86, 9, 5)
                    status = listOf("PROGRESSING", "CANCELED", "REQUEST")[k]
                    arrived = k == 0
                }
            }
            if (cod && status == "PAID") status = "ACCEPTED"
            val accepted = status in setOf("ACCEPTED", "PROGRESSING") || (status == "REQUEST" && rng.nextBoolean()) ||
                (status == "CANCELED" && rng.nextBoolean())
            val acceptedAt = if (accepted) created.plus(rng.nextLong(5, 240), ChronoUnit.MINUTES).coerceAtMost(now) else null
            val arrivedAt = if (arrived) {
                val target = deliveryRequest.plus(rng.nextLong(-12 * 60, 18 * 60), ChronoUnit.MINUTES)
                maxOf(target, (acceptedAt ?: created).plus(30, ChronoUnit.MINUTES)).coerceAtMost(now.minus(5, ChronoUnit.MINUTES))
            } else null
            val canceledAt = if (status == "CANCELED") (acceptedAt ?: created).plus(rng.nextLong(10, 600), ChronoUnit.MINUTES).coerceAtMost(now) else null
            val paid = when {
                status == "NOT_PROCESSED" -> false
                cod -> arrived
                status == "CANCELED" -> rng.nextBoolean()
                else -> true
            }

            // Items: what was on sale when the order was placed.
            val available = byApproval.takeWhile { !it.approvedAt.isAfter(created) }.ifEmpty { byApproval.take(1) }
            val lines = (1..rng.weighted(0, 55, 28, 12, 5)).map { rng.pick(available) }.distinctBy { it.id }
            var sales = BigDecimal.ZERO
            var quantityTotal = 0
            var preferentialAny = false
            lines.forEach { l ->
                val quantity = 1 + rng.weighted(70, 20, 10)
                val preferential = rng.nextInt(100) < 12
                val unit = if (preferential) money(l.price.toDouble() * 0.9) else l.price
                items.add(++itemId, id, l.id, l.productNo, l.name, l.kind.name, l.inventoryId, quantity, unit, preferential)
                sales += unit * BigDecimal(quantity)
                quantityTotal += quantity
                preferentialAny = preferentialAny || preferential
                if (arrivedAt != null && l == lines.first()) delivered += Delivered(orderNo, customer.name, arrivedAt, l, quantity, unit)
            }
            sales = sales.setScale(2, RoundingMode.HALF_UP)
            val fee = when (delivery) {
                "EXPRESS" -> if (sales >= BigDecimal(99)) BigDecimal.ZERO else BigDecimal("8.00")
                "SAME_DAY" -> BigDecimal("15.00")
                else -> BigDecimal.ZERO
            }

            val badges = buildList {
                if (rng.nextInt(100) < 2) add("EXCEPTION")
                if (delivery == "SAME_DAY" && !arrived && status != "CANCELED") add("URGENT")
                if (!arrived && status != "CANCELED" && deliveryRequest.isBefore(now)) add("OVERDUE")
                if (cod) add("CASH_ON_DELIVERY")
                if (firstOrder) add("FIRST_ORDER")
                // RETURN_REQUEST only comes with a shopper's real return request (seeded orders have no app buyer).
                if (status == "REQUEST") add("CANCEL_REQUEST")
            }
            val reason = when (status) {
                "REQUEST" -> rng.pick(Data.requestReasons)
                "CANCELED" -> rng.pick(Data.cancelReasons)
                else -> null
            }

            // Timeline.
            val timeline = ArrayList<Triple<String, String?, Instant>>()
            timeline += Triple("CREATED", null, created)
            if (paid && !cod) timeline += Triple("PAID", payment, created.plus(rng.nextLong(1, 20), ChronoUnit.MINUTES).coerceAtMost(now))
            if (acceptedAt != null) timeline += Triple("ACCEPTED", null, acceptedAt)
            if (status == "PROGRESSING" && acceptedAt != null) {
                timeline += Triple("AWAITING_SERVICE", null, acceptedAt.plus(rng.nextLong(10, 120), ChronoUnit.MINUTES).coerceAtMost(arrivedAt ?: now))
            }
            if (rng.nextInt(100) < 10) timeline += Triple("MESSAGE", rng.pick(Data.orderNotes.filterNotNull()), between(created, arrivedAt ?: now))
            if (status == "REQUEST") timeline += Triple("REQUESTED", reason, between(acceptedAt ?: created, now))
            if (arrivedAt != null) timeline += Triple("ARRIVED", null, arrivedAt)
            if (canceledAt != null) timeline += Triple("CANCELED", reason, canceledAt)
            timeline.sortBy { it.third }
            timeline.forEach { (type, note, at) -> events.add(++eventId, id, type, str(note), at) }

            val contactName = if (rng.nextInt(100) < 85) customer.name else rng.personName()
            orders.add(
                id, shopId, orderNo, status, str(badges.joinToString(",").ifEmpty { null }), customer.name, contactName, customer.phone,
                str(if (rng.nextInt(100) < 15) rng.mobile() else null), customer.address, "China", customer.province, customer.city, customer.district, str(if (rng.nextBoolean()) rng.building() else null),
                str(rng.pick(Data.adminInfo)), str(rng.pick(Data.orderNotes)), str(reason), payment, paid, delivery, sales, fee, quantityTotal,
                preferentialAny, rng.nextInt(100) < 5, created, timeline.last().third, ts(acceptedAt), deliveryRequest, ts(arrivedAt), ts(canceledAt),
            )
        }
        return delivered
    }

    private fun orderTime(busy: Boolean): Instant {
        if (rng.nextInt(100) < (if (busy) 8 else 4)) {
            val minutes = Duration.between(startOfToday, now).toMinutes()
            return if (minutes < 1) now.minus(1, ChronoUnit.MINUTES) else startOfToday.plus(rng.nextLong(minutes), ChronoUnit.MINUTES)
        }
        val daysAgo = 1 + (rng.nextDouble().pow(1.6) * 89).toLong()
        val hour = 8 + rng.weighted(3, 5, 6, 6, 5, 4, 4, 5, 6, 7, 8, 8, 7, 5, 3)
        return today.minusDays(daysAgo).atTime(hour, rng.nextInt(60)).atZone(CHINA).toInstant()
    }

    // ---------- Reviews and questions ----------

    private fun feedback(shopId: Long, delivered: List<Delivered>) {
        delivered.forEach { d ->
            if (rng.nextInt(100) < 80) review(shopId, d, "PRODUCT")
            if (rng.nextInt(100) < 25) review(shopId, d, "COMPANY")
        }
    }

    private fun review(shopId: Long, d: Delivered, source: String) {
        val created = d.arrivedAt.plus(rng.nextLong(60, 5 * 24 * 60), ChronoUnit.MINUTES)
        if (created.isAfter(now)) return
        val rating = 5 - rng.weighted(50, 28, 12, 6, 4)
        fun score() = (rating + rng.nextInt(-1, 2)).coerceIn(1, 5)
        val recent = Duration.between(created, now).toDays() < 2
        val status = if (recent && rng.nextInt(100) < 60) "UNDER_REVIEW" else listOf("APPROVED", "REJECTED", "UNDER_REVIEW")[rng.weighted(88, 4, 8)]
        val moderated = status != "UNDER_REVIEW"
        val moderatedAt = if (moderated) created.plus(rng.nextLong(10, 24 * 60), ChronoUnit.MINUTES).coerceAtMost(now) else null
        feedback.add(
            ++feedbackId, shopId, source, d.item.id, d.item.productNo, d.item.name, d.item.kind.name, d.orderNo, d.client, rating,
            score(), score(), score(), rng.pick(Data.reviews.getValue(rating)), if (rng.nextInt(100) < 30) rng.nextInt(1, 6) else 0,
            (d.unitPrice * BigDecimal(d.quantity)).setScale(2, RoundingMode.HALF_UP), status,
            str(if (status == "REJECTED") rng.pick(Data.reviewRejectReasons) else null), created, ts(moderatedAt),
            num(if (moderated) rng.pick(people.moderators).id else null),
        )
    }

    private fun questions(shopId: Long, listings: List<Listing>, busy: Boolean) {
        if (listings.isEmpty()) return
        repeat(if (busy) 60 else 25) {
            questions.add(
                ++questionId, shopId, rng.pick(listings).name, rng.personName(), rng.nextInt(18, 76), rng.pick(Data.questions),
                listOf("PENDING", "ACCEPTED", "DISCUSSING", "RESOLVED")[rng.weighted(30, 25, 20, 25)],
                now.minus(rng.nextLong(0, 30 * 24 * 60), ChronoUnit.MINUTES),
            )
        }
    }

    // ---------- Roles and staff ----------

    private fun staff(shopId: Long, shopCreated: Instant, busy: Boolean) {
        BuiltinRole.values().forEach { r ->
            roles.add(++roleId, shopId, r.roleNo, r.name, r.name, Permissions.defaultsFor(r).sorted().joinToString(","))
        }
        val custom = Data.customRoles.shuffled(rng).take(rng.nextInt(0, 3))
        custom.forEachIndexed { i, name ->
            val perms = Permissions.ALL.shuffled(rng).take(rng.nextInt(8, 30)).sorted()
            roles.add(++roleId, shopId, 100L + i, NULL_STR, name, perms.joinToString(","))
        }
        val employeeRoles = (1L..5L) + custom.indices.map { 100L + it }
        fun member(kind: String, n: Int, roleNo: Long) {
            val created = between(shopCreated, now.minus(1, ChronoUnit.DAYS))
            val status = listOf("ACTIVE", "INACTIVE", "DISABLED")[rng.weighted(80, 15, 5)]
            val joined = if (status == "ACTIVE" || rng.nextBoolean()) between(created, now) else null
            val deliverer = kind == "DELIVERER"
            val phones = if (rng.nextInt(100) < 20) "${rng.mobile()},${rng.mobile()}" else rng.mobile()
            staff.add(
                ++staffId, shopId, kind, rng.personName(), "s%03d.%s%02d".format(shopId, if (deliverer) "d" else "e", n), roleNo, status, phones,
                hashes.staff, str(if (joined != null) rng.pick(Data.devices) else null),
                str(if (joined != null) listOf("FIXED_NETWORK", "MOBILE_NETWORK", "PHONE_BROWSER")[rng.weighted(30, 55, 15)] else null),
                ts(joined), if (deliverer) rng.nextInt(0, 2500) else 0,
                if (deliverer) money(3.5 + rng.nextDouble() * 1.5) else BigDecimal.ZERO, created,
            )
        }
        repeat(if (busy) 16 else 10) { member("EMPLOYEE", it + 1, rng.pick(employeeRoles)) }
        repeat(if (busy) 8 else 5) { member("DELIVERER", it + 1, BuiltinRole.DELIVERER.roleNo) }
    }

    // ---------- Suggestion Box ----------

    private fun threads(shopId: Long, busy: Boolean) {
        repeat(if (busy) 40 else 20) {
            val channel = listOf("USERS", "ADMIN", "PETITION")[rng.weighted(50, 25, 25)]
            val reviewed = channel != "ADMIN"
            val status = when (channel) {
                "USERS" -> listOf("WAITING", "DISCUSSING", "MEASURES", "SOLVED", "COMPLETED")[rng.weighted(15, 30, 15, 20, 20)]
                "ADMIN" -> listOf("DISCUSSING", "SOLVED", "COMPLETED")[rng.weighted(50, 25, 25)]
                else -> listOf("DISCUSSING", "SOLVED", "COMPLETED")[rng.weighted(50, 20, 30)]
            }
            val title = rng.pick(
                when (channel) {
                    "USERS" -> Data.userThreadTitles
                    "ADMIN" -> Data.adminThreadTitles
                    else -> Data.petitionTitles
                },
            )
            val counterpart = if (channel == "ADMIN") ADMIN_DEPARTMENT else rng.personName()
            val id = ++threadId
            val count = rng.nextInt(2, 13)
            var at = now.minus(rng.nextLong(60, 60L * 24 * 60), ChronoUnit.MINUTES)
            val created = at
            var sender = if (channel == "ADMIN") (if (rng.nextInt(100) < 60) "SHOP" else "OTHER") else (if (rng.nextInt(100) < 70) "OTHER" else "SHOP")
            var lastBody = ""
            var lastSender = sender
            for (m in 1..count) {
                // Waiting = the shop's last message still waits for the Administration Department.
                if (m == count && status == "WAITING") sender = "SHOP"
                val body = rng.pick(if (sender == "SHOP") Data.shopLines else Data.otherLines)
                val review = when {
                    !reviewed -> "APPROVED"
                    m == count && status == "WAITING" -> "PENDING"
                    m == count && Duration.between(at, now).toHours() < 24 && rng.nextBoolean() -> "PENDING"
                    rng.nextInt(100) < 3 -> "REJECTED"
                    else -> "APPROVED"
                }
                val moderated = reviewed && review != "PENDING"
                messages.add(
                    ++messageId, id, shopId, sender, str(if (sender == "SHOP") null else counterpart), body, review,
                    num(if (moderated) rng.pick(people.moderators).id else null),
                    ts(if (moderated) at.plus(rng.nextLong(5, 120), ChronoUnit.MINUTES).coerceAtMost(now) else null), at,
                )
                lastBody = body
                lastSender = sender
                if (m < count) {
                    at = at.plus(rng.nextLong(10, 2 * 24 * 60), ChronoUnit.MINUTES).coerceAtMost(now)
                    sender = if (rng.nextInt(100) < 75) (if (sender == "SHOP") "OTHER" else "SHOP") else sender
                }
            }
            threads.add(
                id, shopId, channel, status, title, counterpart, lastSender, str(if (lastSender == "SHOP") null else counterpart), at,
                lastBody.take(300), count, created,
            )
        }
    }

    // ---------- Visits ----------

    private fun visits(shopId: Long, busy: Boolean) {
        val base = if (busy) 420 else rng.nextInt(40, 260)
        val dayFraction = Duration.between(startOfToday, now).toMinutes() / (24.0 * 60)
        for (back in 120 downTo 0) {
            val day = today.minusDays(back.toLong())
            val weekend = day.dayOfWeek.value >= 6
            val scale = (if (weekend) 1.2 else 1.0) * (0.75 + rng.nextDouble() * 0.5) * (if (back == 0) dayFraction else 1.0)
            visits.add(shopId, day, (base * 0.4 * scale).toInt(), (base * 0.6 * scale).toInt())
        }
    }

    // ---------- Helpers ----------

    private fun auditRow(actor: Person, action: String, entity: String, entityId: Long, shopId: Long, detail: String, at: Instant) {
        audit.add(++auditId, actor.id, actor.roles, action, entity, entityId.toString(), shopId, detail.take(1000), at)
    }

    private fun between(from: Instant, to: Instant): Instant {
        val span = Duration.between(from, to).toMinutes()
        return if (span <= 0) from else from.plus(rng.nextLong(span + 1), ChronoUnit.MINUTES)
    }

    /** [n] increasing times after [from], up to now. */
    private fun times(from: Instant, n: Int): List<Instant> = List(n) { between(from.plus(1, ChronoUnit.MINUTES), now) }.sorted()

    private fun money(v: Double): BigDecimal = BigDecimal(v).setScale(2, RoundingMode.HALF_UP)

    private fun money(v: Number): BigDecimal = money(v.toDouble())

    companion object {
        const val ADMIN_DEPARTMENT = "Administration Department"
    }
}
