package com.healthplus.app.domain

/** Why the shop's score changed. */
enum class ScoreReason { ORDER, REVIEW, RETURN, CANCEL }

/**
 * One change of the shop's score (Score history): [reason] for order [orderNo] of [product]; [amount] is the order's
 * price in yuan (negative for a refund); [change] the points it added or removed; [total] the cumulative score after
 * it; [at] "yyyy-MM-dd HH:mm".
 */
data class ScoreEntry(
    val id: Long,
    val reason: ScoreReason,
    val product: String,
    val orderNo: String,
    val amount: Double,
    val change: Int,
    val total: Int,
    val at: String,
)

/** Score history filter: last-change date [from]..[to] ("yyyy-MM-dd", inclusive) and [query] (product or order number). */
data class ScoreQuery(val from: String, val to: String, val query: String)
