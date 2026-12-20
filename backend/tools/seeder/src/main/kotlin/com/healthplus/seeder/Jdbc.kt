package com.healthplus.seeder

import java.math.BigDecimal
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.Timestamp
import java.sql.Types
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** A typed SQL NULL: Oracle batches keep each column's bind type stable, so nulls carry the column type. */
class Null(val sqlType: Int)

val NULL_TS = Null(Types.TIMESTAMP)
val NULL_NUM = Null(Types.NUMERIC)
val NULL_STR = Null(Types.VARCHAR)
val NULL_DATE = Null(Types.DATE)

fun ts(v: Instant?): Any = v ?: NULL_TS
fun num(v: Number?): Any = v ?: NULL_NUM
fun str(v: String?): Any = v ?: NULL_STR
fun date(v: LocalDate?): Any = v ?: NULL_DATE

/**
 * Batched inserts through one prepared statement; flushes every [size] rows and on close.
 * [zone]: how TIMESTAMP columns are read back by the owning service. shops-service stores UTC
 * (hibernate.jdbc.time_zone); auth, user and notice services use the JVM's zone.
 */
class Batch(conn: Connection, sql: String, private val zone: ZoneId = ZoneOffset.UTC, private val size: Int = 1000) : AutoCloseable {
    private val ps: PreparedStatement = conn.prepareStatement(sql)
    private var pending = 0
    var rows = 0L
        private set

    fun add(vararg values: Any?) {
        values.forEachIndexed { i, v -> bind(ps, i + 1, v) }
        ps.addBatch()
        pending++
        rows++
        if (pending >= size) flush()
    }

    fun flush() {
        if (pending > 0) {
            ps.executeBatch()
            pending = 0
        }
    }

    override fun close() {
        flush()
        ps.close()
    }

    private fun bind(ps: PreparedStatement, i: Int, v: Any?) {
        when (v) {
            null -> ps.setNull(i, Types.VARCHAR)
            is Null -> ps.setNull(i, v.sqlType)
            is String -> ps.setString(i, v)
            is Int -> ps.setInt(i, v)
            is Long -> ps.setLong(i, v)
            is BigDecimal -> ps.setBigDecimal(i, v)
            is Boolean -> ps.setInt(i, if (v) 1 else 0)
            is Instant -> ps.setTimestamp(i, Timestamp.valueOf(LocalDateTime.ofInstant(v, zone)))
            is LocalDate -> ps.setDate(i, java.sql.Date.valueOf(v))
            else -> error("Unsupported bind value ${v::class}")
        }
    }
}

fun Connection.exec(sql: String) = createStatement().use { it.execute(sql) }

fun Connection.count(table: String): Long =
    createStatement().use { st -> st.executeQuery("SELECT COUNT(*) FROM $table").use { it.next(); it.getLong(1) } }
