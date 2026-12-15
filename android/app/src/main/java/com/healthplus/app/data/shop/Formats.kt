package com.healthplus.app.data.shop

import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Money as the app shows it ("¥12,480.50"). */
internal object Money {
    fun yuan(v: Double): String = "¥" + String.format(Locale.ROOT, "%,.2f", v)
    fun rating(v: Double): String = String.format(Locale.ROOT, "%.1f", v)
}

/**
 * ISO-8601 instants from the backend ("2026-12-15T08:30:00Z", optionally with fractions). java.time needs
 * API 26 and the app runs on 19, so this uses SimpleDateFormat (one per call: it is not thread-safe).
 */
internal object IsoTime {
    fun parse(iso: String): Date? {
        val trimmed = iso.replace(Regex("\\.\\d+"), "").removeSuffix("Z")
        return try {
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(trimmed)
        } catch (e: ParseException) {
            null
        }
    }

    /** "yyyy-MM-dd HH:mm" in the phone's time zone; the raw text if it cannot be parsed. */
    fun localMinute(iso: String?): String = iso?.let { parse(it) }?.let { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(it) } ?: iso.orEmpty()

    /** "yyyy-MM-dd" in the phone's time zone. */
    fun localDay(iso: String?): String = iso?.let { parse(it) }?.let { SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(it) } ?: iso.orEmpty()

    /** "yyyy-MM-dd HH:mm" in the phone's time zone as an ISO-8601 UTC instant, or null if it cannot be parsed. */
    fun fromLocalMinute(local: String): String? = try {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).parse(local)?.let {
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(it)
        }
    } catch (e: ParseException) {
        null
    }
}
