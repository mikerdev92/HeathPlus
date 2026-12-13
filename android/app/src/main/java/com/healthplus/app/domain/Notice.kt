package com.healthplus.app.domain

/** A notice shown on the Notice board. [publishedAt] is ISO-8601 (sortable as text). */
data class Notice(
    val id: Long,
    val title: String,
    val body: String,
    val important: Boolean,
    val publishedAt: String,
    val read: Boolean,
) {
    /** "yyyy-MM-dd HH:mm" for display. */
    val publishedLabel: String get() = publishedAt.take(16).replace('T', ' ')
}
