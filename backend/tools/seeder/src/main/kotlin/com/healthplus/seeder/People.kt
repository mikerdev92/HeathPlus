package com.healthplus.seeder

import com.healthplus.seeder.Data.mobile
import com.healthplus.seeder.Data.personName
import com.healthplus.seeder.Data.pick
import java.sql.Connection
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.random.Random

/** One seeded account: a user-service profile plus its auth-service credential (same id). */
class Person(
    val id: Long,
    val displayName: String,
    val email: String?,
    val cid: String?,
    val netId: String?,
    val roles: String,
    val passwordHash: String,
    val enabled: Boolean,
    val mobile: String?,
    val createdAt: Instant,
)

/** Admin staff, operators and app users (the first [SeedConfig.shops] app users own the shops). */
class PeopleSeed(private val cfg: SeedConfig, hashes: Hashes, private val rng: Random, private val now: Instant) {
    val admin: Person
    val operators: List<Person>
    val appUsers: List<Person>

    /** Shop owners, shop index 0 first (user 1: the demo account). */
    val owners: List<Person> get() = appUsers.take(cfg.shops)

    /** Who moderates: admin and operators. */
    val moderators: List<Person> get() = listOf(admin) + operators

    init {
        var id = 0L
        val launched = now.minus(400, ChronoUnit.DAYS)
        admin = Person(++id, "Platform Admin", cfg.adminEmail.lowercase(), null, null, "ADMIN", hashes.admin, true, null, launched)
        operators = (1..cfg.operatorCount).map { n ->
            Person(++id, "Operator ${rng.personName()}", "operator$n@healthplus.local", null, null, "OPERATOR", hashes.operator, true, null,
                launched.plus(n.toLong(), ChronoUnit.DAYS))
        }
        appUsers = (1..cfg.appUsers).map { n ->
            val owner = n <= cfg.shops
            // Registered over the last year, owners earlier than most customers.
            val days = if (owner) rng.nextLong(200, 390) else rng.nextLong(0, 390)
            Person(
                ++id, rng.personName(), null, "HP" + n.toString().padStart(7, '0'), "user" + n.toString().padStart(5, '0'),
                "USER", hashes.app, enabled = owner || rng.nextInt(100) >= 2, mobile = rng.mobile(),
                createdAt = now.minus(days, ChronoUnit.DAYS).minus(rng.nextLong(0, 1440), ChronoUnit.MINUTES),
            )
        }
    }

    fun users(c: Connection) {
        val zone = ZoneId.systemDefault()
        Batch(
            c,
            "INSERT INTO user_profiles (id, email, display_name, locale, status, cid, net_id, mobile, gender, birthday, job, created_at, version) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)",
            zone,
        ).use { b ->
            (listOf(admin) + operators + appUsers).forEach { p ->
                val app = p.cid != null
                b.add(
                    p.id, str(p.email), p.displayName, if (rng.nextInt(100) < 60) "zh-CN" else "en", if (p.enabled) "ACTIVE" else "DISABLED",
                    str(p.cid), str(p.netId), str(p.mobile),
                    str(if (app) rng.pick(listOf("MALE", "FEMALE")) else null),
                    date(if (app) LocalDate.of(rng.nextInt(1950, 2005), rng.nextInt(1, 13), rng.nextInt(1, 29)) else null),
                    str(if (app) rng.pick(JOBS) else null), p.createdAt,
                )
            }
        }
        Batch(c, "INSERT INTO issued_cids (cid, status, issued_at, registered_at, user_id, version) VALUES (?, ?, ?, ?, ?, 0)", zone).use { b ->
            appUsers.forEach { p -> b.add(p.cid!!, "REGISTERED", p.createdAt.minus(rng.nextLong(1, 30), ChronoUnit.DAYS), p.createdAt, p.id) }
            (1..cfg.cidsAvailable).forEach { n ->
                b.add("HPR" + n.toString().padStart(7, '0'), "AVAILABLE", now.minus(rng.nextLong(0, 60), ChronoUnit.DAYS), NULL_TS, NULL_NUM)
            }
        }
        Wipe.continueIdentity(c, "user_profiles")
        c.commit()
    }

    fun credentials(c: Connection) {
        Batch(
            c,
            "INSERT INTO credentials (id, user_id, email, cid, net_id, password_hash, roles, enabled, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
            ZoneId.systemDefault(),
        ).use { b ->
            (listOf(admin) + operators + appUsers).forEach { p ->
                b.add(p.id, p.id, str(p.email), str(p.cid), str(p.netId), p.passwordHash, p.roles, p.enabled, p.createdAt)
            }
        }
        Wipe.continueIdentity(c, "credentials")
        c.commit()
    }

    companion object {
        val JOBS = listOf("Teacher", "Engineer", "Nurse", "Shop owner", "Accountant", "Driver", "Student", "Retired", "Designer", "Doctor", "Sales")
    }
}

/** Notices for the app's Notice pages: mostly published, some important, a few scheduled and drafts. */
class NoticeSeed(private val rng: Random, private val now: Instant) {
    fun seed(c: Connection) {
        Batch(
            c,
            "INSERT INTO notices (id, title, body, important, published_at, created_at, updated_at, version) VALUES (?, ?, ?, ?, ?, ?, ?, 0)",
            ZoneId.systemDefault(),
        ).use { b ->
            (1..COUNT).forEach { id ->
                val (title, body) = rng.pick(Data.notices)
                val created = now.minus(rng.nextLong(0, 365 * 24), ChronoUnit.HOURS)
                val published: Instant? = when (rng.nextInt(100)) {
                    in 0..3 -> null // draft
                    in 4..6 -> now.plus(rng.nextLong(1, 14 * 24), ChronoUnit.HOURS) // scheduled
                    else -> created.plus(rng.nextLong(0, 48), ChronoUnit.HOURS).let { if (it.isAfter(now)) now else it }
                }
                b.add(id.toLong(), "$title (#$id)", body, rng.nextInt(100) < 15, ts(published), created, published?.takeIf { !it.isAfter(now) } ?: created)
            }
        }
        Wipe.continueIdentity(c, "notices")
        c.commit()
    }

    companion object {
        const val COUNT = 150
    }
}
