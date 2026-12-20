package com.healthplus.seeder

import org.flywaydb.core.Flyway
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Properties
import kotlin.random.Random
import kotlin.system.exitProcess

/**
 * Fills the auth, users, notices, shop, finance, staff, products, orders and store schemas with linked, realistic sample data (see docs/seeding.md).
 *
 *   gradlew :tools:seeder:run --args="--yes"            migrate, wipe and seed (seed 20260101)
 *   gradlew :tools:seeder:run --args="--yes --seed 7"   another, equally repeatable data set
 *   gradlew :tools:seeder:run --args="--wipe --yes"     migrate and wipe only (empty database)
 *
 * The same seed gives the same rows (dates are relative to the day it runs). Connection settings are the
 * services' own: DB_HOST, DB_PORT, DB_SERVICE, DB_PASSWORD (or DB_<SCHEMA>_PASSWORD per schema).
 */
fun main(args: Array<String>) {
    val opts = Options.parse(args)
    val backend = File(System.getProperty("healthplus.backend") ?: ".").absoluteFile
    val accounts = Properties().apply {
        File(backend, "tools/seeder/seed-accounts.properties").reader(Charsets.UTF_8).use { load(it) }
    }
    val profile = System.getenv("SPRING_PROFILES_ACTIVE").orEmpty()
    if (profile.contains("prod")) {
        System.err.println("Refusing to seed: SPRING_PROFILES_ACTIVE=$profile. The seeder wipes data and is for dev/staging only.")
        exitProcess(2)
    }

    val db = Db()
    println("Database: ${db.url}")
    val schemas = listOf(
        Schema("healthplus_auth", "auth-service"),
        Schema("healthplus_users", "user-service"),
        Schema("healthplus_notices", "notice-service"),
        Schema("healthplus_shop", "shops-service"),
        Schema("healthplus_finance", "finance-service"),
        Schema("healthplus_staff", "staff-service"),
        Schema("healthplus_products", "products-service"),
        Schema("healthplus_orders", "order-service"),
        Schema("healthplus_store", "store-service"),
        Schema("healthplus_statistics", "statistics-service"),
        Schema("healthplus_admin", "admin-service"),
        Schema("healthplus_media", "media-service"),
        Schema("healthplus_promotion", "promotion-service"),
        Schema("healthplus_warehouse", "warehouse-service"),
        Schema("healthplus_notification", "notification-service"),
    )
    schemas.forEach { s ->
        val result = Flyway.configure()
            .dataSource(db.url, s.user, db.password(s.user))
            .locations("filesystem:" + File(backend, "services/${s.service}/src/main/resources/db/migration").path)
            // user-service's dev profile adds db/dev-seed; those rows are fine to leave in the history.
            .ignoreMigrationPatterns("*:missing")
            .load()
            .migrate()
        println("Migrated ${s.user}: ${result.migrationsExecuted} new migration(s)")
    }

    db.connect("healthplus_shop").use { shop ->
        val existing = shop.count("shops")
        if (existing > 0 && !opts.yes) {
            System.err.println("The database already has $existing shops. Run again with --yes to wipe and reseed.")
            exitProcess(3)
        }
    }

    val started = System.nanoTime()
    db.connect("healthplus_finance").use { FinanceSeed.wipe(it) }
    db.connect("healthplus_staff").use { StaffSeed.wipe(it) }
    db.connect("healthplus_products").use { ProductsSeed.wipe(it) }
    db.connect("healthplus_orders").use { OrdersSeed.wipe(it) }
    db.connect("healthplus_store").use { StoreSeed.wipe(it) }
    db.connect("healthplus_statistics").use { StatisticsSeed.wipe(it) }
    db.connect("healthplus_admin").use { AdminSeed.wipe(it) }
    db.connect("healthplus_media").use { MediaSeed.wipe(it) }
    db.connect("healthplus_promotion").use { PromotionSeed.wipe(it) }
    db.connect("healthplus_warehouse").use { WarehouseSeed.wipe(it) }
    db.connect("healthplus_notification").use { NotificationSeed.wipe(it) }
    db.connect("healthplus_shop").use { Wipe.shop(it) }
    db.connect("healthplus_notices").use { Wipe.notices(it) }
    db.connect("healthplus_users").use { Wipe.users(it) }
    db.connect("healthplus_auth").use { Wipe.auth(it) }
    println("Wiped seeded tables")
    if (opts.wipeOnly) return

    val now = Instant.now().truncatedTo(ChronoUnit.MINUTES)
    val rng = Random(opts.seed)
    val cfg = SeedConfig(accounts)
    println("Hashing passwords (BCrypt 12)…")
    val encoder = BCryptPasswordEncoder(12)
    val hashes = Hashes(
        admin = encoder.encode(cfg.adminPassword),
        operator = encoder.encode(cfg.operatorPassword),
        app = encoder.encode(cfg.appPassword),
        staff = encoder.encode(cfg.staffPassword),
    )

    val people = PeopleSeed(cfg, hashes, rng, now)
    db.connect("healthplus_users").use { people.users(it) }
    db.connect("healthplus_auth").use { people.credentials(it) }
    db.connect("healthplus_notices").use { NoticeSeed(rng, now).seed(it) }
    val counts = db.connect("healthplus_shop").use { c ->
        println("Uploading ${Catalog.upload(c)} product pictures…")
        val base = ShopSeed(cfg, people, hashes, rng, now).seed(c)
        println("Shop features…")
        base + FeatureSeed(rng, now).seed(c)
    }
    println("Moving wallets, bills and deposits to finance-service…")
    val finance = db.connect("healthplus_shop").use { shop -> db.connect("healthplus_finance").use { FinanceSeed.move(shop, it) } }

    val all = linkedMapOf<String, Long>()
    db.connect("healthplus_auth").use { all["credentials"] = it.count("credentials") }
    db.connect("healthplus_users").use {
        all["user_profiles"] = it.count("user_profiles"); all["issued_cids"] = it.count("issued_cids")
    }
    db.connect("healthplus_notices").use { all["notices"] = it.count("notices") }
    all.putAll(counts)
    all.putAll(finance)
    println("Moving roles and staff to staff-service…")
    all.putAll(db.connect("healthplus_shop").use { shop -> db.connect("healthplus_staff").use { StaffSeed.move(shop, it) } })
    println("Copying products to products-service…")
    all.putAll(db.connect("healthplus_shop").use { shop -> db.connect("healthplus_products").use { ProductsSeed.move(shop, it) } })
    println("Copying orders to order-service…")
    all.putAll(db.connect("healthplus_shop").use { shop -> db.connect("healthplus_orders").use { OrdersSeed.move(shop, it) } })
    println("Copying statistics to statistics-service…")
    all.putAll(db.connect("healthplus_shop").use { shop -> db.connect("healthplus_statistics").use { StatisticsSeed.move(shop, it) } })
    println("Copying pictures to media-service…")
    all.putAll(db.connect("healthplus_shop").use { shop -> db.connect("healthplus_media").use { MediaSeed.move(shop, it) } })
    println("Copying ads and promotions to promotion-service…")
    all.putAll(db.connect("healthplus_shop").use { shop -> db.connect("healthplus_promotion").use { PromotionSeed.move(shop, it) } })
    all.putAll(db.connect("healthplus_shop").use { shop -> db.connect("healthplus_notification").use { NotificationSeed.move(shop, it) } })
    println("Copying the audit trail to admin-service…")
    all.putAll(db.connect("healthplus_shop").use { shop -> db.connect("healthplus_admin").use { AdminSeed.move(shop, it) } })
    println()
    all.forEach { (t, n) -> println("  %-24s %,10d".format(t, n)) }
    println("  %-24s %,10d".format("TOTAL", all.values.sum()))
    println("Seeded in %.1f s (seed %d). Sign-in accounts: tools/seeder/seed-accounts.properties".format((System.nanoTime() - started) / 1e9, opts.seed))
    println("Cached reads (60 s TTL) may show old values briefly; restart shops-service and statistics-service or flush Redis to see them at once.")
}

data class Options(val seed: Long, val yes: Boolean, val wipeOnly: Boolean) {
    companion object {
        fun parse(args: Array<String>): Options {
            var seed = 20260101L
            var yes = false
            var wipe = false
            var i = 0
            while (i < args.size) {
                when (args[i]) {
                    "--seed" -> seed = args.getOrNull(++i)?.toLongOrNull() ?: usage()
                    "--yes" -> yes = true
                    "--wipe" -> wipe = true
                    else -> usage()
                }
                i++
            }
            return Options(seed, yes, wipe)
        }

        private fun usage(): Nothing {
            System.err.println("Usage: seeder [--seed <number>] [--yes] [--wipe]")
            exitProcess(1)
        }
    }
}

class Schema(val user: String, val service: String)

class Db {
    private val host = env("DB_HOST", "localhost")
    private val port = env("DB_PORT", "1521")
    private val service = env("DB_SERVICE", "FREEPDB1")
    val url = "jdbc:oracle:thin:@//$host:$port/$service"

    fun password(user: String): String =
        System.getenv("DB_${user.removePrefix("healthplus_").uppercase()}_PASSWORD")
            ?: System.getenv("DB_PASSWORD")
            ?: error("Set DB_PASSWORD (the schemas' password from infra/oracle/create-schemas.sql)")

    fun connect(user: String): Connection {
        val props = Properties().apply {
            setProperty("user", user)
            setProperty("password", password(user))
            // Bind strings as NVARCHAR so names keep any character whatever the database character set.
            setProperty("oracle.jdbc.defaultNChar", "true")
        }
        return DriverManager.getConnection(url, props).apply { autoCommit = false }
    }

    private fun env(name: String, default: String) = System.getenv(name)?.takeIf { it.isNotBlank() } ?: default
}

class SeedConfig(p: Properties) {
    val adminEmail: String = p.getProperty("admin.email")
    val adminPassword: String = p.getProperty("admin.password")
    val operatorCount = p.getProperty("operator.count").toInt()
    val operatorPassword: String = p.getProperty("operator.password")
    val appPassword: String = p.getProperty("app.password")
    val appUsers = p.getProperty("app.users").toInt()
    val shops = p.getProperty("shops").toInt()
    val cidsAvailable = p.getProperty("cids.available").toInt()
    val staffPassword: String = p.getProperty("staff.password")

    init {
        require(shops in 1..appUsers) { "shops must be between 1 and app.users" }
        listOf(adminPassword, operatorPassword, appPassword, staffPassword).forEach { require(it.length >= 8) { "Passwords need at least 8 characters" } }
    }
}

class Hashes(val admin: String, val operator: String, val app: String, val staff: String)

/** Deletes seeded data child tables first; identities restart so ids are the same on every run. */
object Wipe {
    private val shopTables = listOf(
        "audit_log", "thread_messages", "threads", "staff", "shop_roles", "product_questions", "feedback",
        "order_events", "order_items", "orders", "price_changes", "inventory_changes", "product_variants", "products",
        "shop_daily_visits", "shops",
    )

    fun shop(c: Connection) {
        // Buyer data (V7) points at products and users; it is not seeded, only cleared.
        // Shoppers' return requests (V16) point at orders; like the other buyer data they are only cleared.
        listOf("buyer_cart_items", "buyer_favorites", "buyer_addresses", "return_requests").forEach { c.exec("DELETE FROM $it") }
        c.commit()
        resetIdentity(c, "buyer_cart_items")
        resetIdentity(c, "buyer_addresses")
        c.exec("UPDATE products SET trash_class_id = NULL, duplicated_from = NULL")
        FeatureSeed.WIPE_ORDER.forEach { c.exec("DELETE FROM $it") }
        c.commit()
        FeatureSeed.IDENTITY_TABLES.forEach { resetIdentity(c, it) }
        shopTables.forEach { c.exec("DELETE FROM $it") }
        c.commit()
        shopTables.filter { it != "shop_daily_visits" }.forEach { resetIdentity(c, it) }
    }

    fun notices(c: Connection) {
        c.exec("DELETE FROM notices"); c.commit(); resetIdentity(c, "notices")
    }

    fun users(c: Connection) {
        c.exec("DELETE FROM user_profiles")
        // Keep user-service's dev-only CIDs (DEV…), free again since their users are gone.
        c.exec("DELETE FROM issued_cids WHERE cid NOT LIKE 'DEV%'")
        c.exec("UPDATE issued_cids SET status = 'AVAILABLE', registered_at = NULL, user_id = NULL")
        c.commit()
        resetIdentity(c, "user_profiles")
    }

    fun auth(c: Connection) {
        c.exec("DELETE FROM credentials"); c.commit(); resetIdentity(c, "credentials")
    }

    private fun resetIdentity(c: Connection, table: String) =
        c.exec("ALTER TABLE $table MODIFY id GENERATED BY DEFAULT AS IDENTITY (START WITH 1)")

    /** After explicit ids were inserted, new rows from the API continue above them. */
    fun continueIdentity(c: Connection, table: String) =
        c.exec("ALTER TABLE $table MODIFY id GENERATED BY DEFAULT AS IDENTITY (START WITH LIMIT VALUE)")
}

/** Display zone of the sample shops (the app's default). Day boundaries for visits and "today". */
val CHINA: ZoneId = ZoneId.of("Asia/Shanghai")
