package com.healthplus.app.domain

import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** A notice shown on the Notice board. [publishedAt] is ISO-8601 (sortable as text). */
data class Notice(
    val id: Long,
    val title: String,
    val body: String,
    val important: Boolean,
    val publishedAt: String,
    val read: Boolean,
) {
    /** Published date and time as "yyyy MM dd HH:mm" in the phone's time zone. */
    val publishedLabel: String get() = formatPublished(publishedAt)

    private companion object {
        fun formatPublished(iso: String): String {
            val trimmed = iso.removeSuffix("Z").let { t ->
                val dot = t.indexOf('.')
                if (dot >= 0) t.substring(0, dot) else t
            }
            val parsed = try {
                SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }.parse(trimmed)
            } catch (_: ParseException) {
                null
            }
            return parsed?.let {
                SimpleDateFormat("yyyy MM dd HH:mm", Locale.US).format(it)
            } ?: iso.take(16).replace('T', ' ').replace("-", " ")
        }
    }
}
