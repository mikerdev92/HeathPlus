package com.healthplus.app.domain

/**
 * Which page an ad list belongs to: Ad manage → Notice news / Image ad, or Publication censorship → Notice news /
 * Image ads (the same page, separate lists).
 */
enum class AdKind(val isImage: Boolean, val censorship: Boolean) {
    NEWS(false, false), IMAGE(true, false), CENSOR_NEWS(false, true), CENSOR_IMAGE(true, true),
}

/**
 * Where an ad stands. Ad manage lists: paid (waiting for the payment to be confirmed), waiting to show, showing,
 * rejected. Publication censorship lists: submitted, under the admin's review, approved, rejected.
 */
enum class NoticeNewsStatus {
    PAY_CONFIRM, WAITING_DISPLAY, DISPLAYING, REJECTED, SUBMITTED, UNDER_REVIEW, APPROVED;

    companion object {
        /** The statuses a list of [kind] uses (its Filter choices). */
        fun of(kind: AdKind): List<NoticeNewsStatus> =
            if (kind.censorship) listOf(SUBMITTED, UNDER_REVIEW, APPROVED, REJECTED) else listOf(PAY_CONFIRM, WAITING_DISPLAY, DISPLAYING, REJECTED)
    }
}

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
    /** Publication censorship news: its description, and whether contact info / images are in the content. */
    val description: String? = null,
    val withContact: Boolean = false,
    val withImages: Boolean = false,
    /** Publication censorship image ad: additional info and contact info sent with the request. */
    val additionalInfo: String? = null,
    val contactInfo: String? = null,
    val imageUrl: String? = null,
)

/** Publication censorship image ad positions and the image size (pixels) each needs. */
enum class CensorImagePosition(val width: Int, val height: Int) {
    TOP(1080, 360), FULL_SCREEN(1080, 1920), NEWS_LIST(690, 300), RECOMMENDED_PRODUCT(600, 600), COMPANY_INTRO(1080, 600),
}

/** One of the shop's own approved notices (or image ads, with their picture [imageKey] and [position]) that can be requested. */
data class ShopNotice(
    val id: Long, val title: String, val content: String, val imageKey: String? = null, val position: String? = null,
    /** Notice news: when it was submitted for approval (local "yyyy-MM-dd HH:mm"), its description and options. */
    val requestedAt: String = "", val description: String? = null, val withContact: Boolean = false, val withImages: Boolean = false,
    /** Image ads: the censorship image ad's additional and contact info. */
    val additionalInfo: String? = null, val contactInfo: String? = null,
) {
    val imageUrl: String? get() = imageKey?.let { "/api/shop/media/$it" }
}

/** Ad classification options of a News service request: the choice number and its price (once per request). */
enum class AdClassification(val choice: Int, val price: Double) {
    CHOICE_1_30(1, 30.0), CHOICE_1_300(1, 300.0), CHOICE_2_15(2, 15.0), CHOICE_2_120(2, 120.0),
}

enum class NoticeNewsSort { REQUEST, DISPLAY, VISITORS, PAID }
