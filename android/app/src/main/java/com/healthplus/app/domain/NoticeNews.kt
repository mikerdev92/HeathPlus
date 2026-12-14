package com.healthplus.app.domain

/** Which Ad manage page an ad belongs to: Notice news or Image ad (same page, separate lists). */
enum class AdKind { NEWS, IMAGE }

/** Where a notice-news ad stands: paid (waiting for the payment to be confirmed), waiting to show, showing, rejected. */
enum class NoticeNewsStatus { PAY_CONFIRM, WAITING_DISPLAY, DISPLAYING, REJECTED }

/**
 * A notice-news ad. [requestedAt] is "yyyy-MM-dd HH:mm"; [displayFrom] / [displayTo] are "yyyy-MM-dd". Visitor
 * counts are for today and in total. [rejectReason] is set for REJECTED.
 */
data class NoticeNews(
    val id: Long,
    val title: String,
    val content: String,
    val requestedAt: String,
    val displayFrom: String,
    val displayTo: String,
    val todayVisitors: Int,
    val totalVisitors: Int,
    val paid: Double,
    val status: NoticeNewsStatus,
    val rejectReason: String? = null,
    /** Ad classification: the option chosen (and paid for) in the request. */
    val classification: AdClassification? = null,
    /** Image ad: requested (paid) with preferential points instead of money. */
    val byPoints: Boolean = false,
)

/** One of the shop's own notices that can be promoted as notice news. */
data class ShopNotice(val id: Long, val title: String, val content: String)

/** Ad classification options of a News service request: the choice number and its price (once per request). */
enum class AdClassification(val choice: Int, val price: Double) {
    CHOICE_1_30(1, 30.0), CHOICE_1_300(1, 300.0), CHOICE_2_15(2, 15.0), CHOICE_2_120(2, 120.0),
}

enum class NoticeNewsSort { REQUEST, DISPLAY, VISITORS, PAID }
