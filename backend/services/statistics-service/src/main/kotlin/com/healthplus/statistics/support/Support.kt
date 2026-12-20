package com.healthplus.statistics.support

import com.healthplus.common.error.ApiException
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** An Instant as the UTC wall-clock Timestamp stored in TIMESTAMP columns, for plain JDBC. */
fun utc(instant: Instant): Timestamp = Timestamp.valueOf(LocalDateTime.ofInstant(instant, ZoneOffset.UTC))

fun utcOrNull(instant: Instant?): Timestamp? = instant?.let(::utc)

/** A TIMESTAMP column (UTC wall clock) as an Instant, whatever the JVM's zone. */
fun ResultSet.instant(column: String): Instant? = getTimestamp(column)?.toLocalDateTime()?.toInstant(ZoneOffset.UTC)

fun ResultSet.instant(column: Int): Instant? = getTimestamp(column)?.toLocalDateTime()?.toInstant(ZoneOffset.UTC)

/** The tz request parameter. */
fun zone(tz: String): ZoneId = try {
    ZoneId.of(tz)
} catch (e: Exception) {
    throw ApiException.badRequest("VALIDATION_FAILED", "Unknown time zone: $tz")
}

const val DEFAULT_TZ = "Asia/Shanghai"

/**
 * CSV for downloads: UTF-8 with a BOM (so spreadsheets read Chinese), every field quoted, CRLF line ends. A field
 * starting with = + - @ gets a ' in front so spreadsheets do not run it as a formula.
 */
class Csv(header: List<String>) {
    private val out = StringBuilder("\uFEFF")

    init { row(header) }

    fun row(values: List<Any?>): Csv {
        out.append(values.joinToString(",") { cell(it) }).append("\r\n")
        return this
    }

    fun bytes(): ByteArray = out.toString().toByteArray(Charsets.UTF_8)

    companion object {
        /** [bytes] (a CSV) as a download named [fileName]. */
        fun download(bytes: ByteArray, fileName: String): ResponseEntity<ByteArray> = ResponseEntity.ok()
            .contentType(MediaType("text", "csv", Charsets.UTF_8))
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(fileName).build().toString())
            .body(bytes)

        fun cell(v: Any?): String {
            val s = when (v) {
                null -> ""
                is java.math.BigDecimal -> v.toPlainString()
                is Boolean -> if (v) "Y" else "N"
                else -> v.toString()
            }
            val safe = if (s.isNotEmpty() && s[0] in "=+-@") "'$s" else s
            return "\"" + safe.replace("\"", "\"\"") + "\""
        }
    }
}
