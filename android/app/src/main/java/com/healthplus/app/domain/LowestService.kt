package com.healthplus.app.domain

/** Where products in the Lowest service are shown, and its price per day (in yuan). */
enum class LowestPosition(val perDay: Double) { CHOICE_1(1.8), CHOICE_2(18.0) }

/** A Request add of the Lowest service: [start] is "yyyy-MM-dd", the period runs [days] days from it. */
data class LowestRequest(
    val id: Long,
    val position: LowestPosition,
    val days: Int,
    val start: String,
    val end: String,
    val productNumbers: List<String>,
    val requestedAt: String,
    /** Charged once per request (¥): price per day × days. */
    val amount: Double = position.perDay * days,
    /** The bill issued for it, to pay in Financial → Bill list. */
    val billNumber: String? = null,
    /** The platform's review: PENDING (under review), APPROVED or REJECTED (with [rejectReason]). */
    val review: LowestReview = LowestReview.PENDING,
    val rejectReason: String? = null,
)

enum class LowestReview { PENDING, APPROVED, REJECTED }
