package com.healthplus.app.data.ad

import com.healthplus.app.domain.AdKind
import com.healthplus.app.domain.NoticeNews
import com.healthplus.app.domain.NoticeNewsSort
import com.healthplus.app.domain.NoticeNewsStatus
import com.healthplus.app.domain.AdClassification
import com.healthplus.app.domain.ShopNotice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Notice-news and image ads (one list per [AdKind]): in-memory example data (works offline) until the ad API exists. */
@Singleton
class NoticeNewsRepository @Inject constructor() {
    private val lists: Map<AdKind, MutableList<NoticeNews>> = AdKind.entries.associateWith { build(it).toMutableList() }
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes.asStateFlow()

    /** Ads in [status] (null = all) whose title or content contains [query], in [sort] order (newest / most first). */
    fun list(kind: AdKind, query: String, status: NoticeNewsStatus?, sort: NoticeNewsSort): List<NoticeNews> {
        val q = query.trim()
        return lists.getValue(kind).filter {
            (status == null || it.status == status) &&
                (q.isEmpty() || it.title.contains(q, ignoreCase = true) || it.content.contains(q, ignoreCase = true))
        }.sortedWith(
            when (sort) {
                NoticeNewsSort.REQUEST -> compareByDescending { it.requestedAt }
                NoticeNewsSort.DISPLAY -> compareByDescending { it.displayFrom }
                NoticeNewsSort.VISITORS -> compareByDescending { it.totalVisitors }
                NoticeNewsSort.PAID -> compareByDescending { it.paid }
            },
        )
    }

    fun item(kind: AdKind, id: Long): NoticeNews? = lists.getValue(kind).firstOrNull { it.id == id }

    fun remove(kind: AdKind, id: Long) {
        if (lists.getValue(kind).removeAll { it.id == id }) _changes.value++
    }

    /** The shop's notices (or images) that can be requested. */
    fun shopNotices(kind: AdKind): List<ShopNotice> = titles(kind).mapIndexed { i, t ->
        // Image ads: the picture's caption only (the ad position is chosen separately).
        val name = if (kind == AdKind.IMAGE) t.substringAfter(":").trim() else t
        ShopNotice(i + 1L, name, BODY.format(name))
    }

    /** News service request: a new ad waiting for its payment to be confirmed; it pays the classification's price. */
    fun request(kind: AdKind, noticeId: Long, from: String, to: String, classification: AdClassification,
                position: String? = null, byPoints: Boolean = false) {
        val items = lists.getValue(kind)
        val n = shopNotices(kind).first { it.id == noticeId }
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        val title = if (position != null) "$position: ${n.title}" else n.title
        items += NoticeNews((items.maxOfOrNull { it.id } ?: 0L) + 1, title, n.content, stamp, from, to, 0, 0,
            classification.price, NoticeNewsStatus.PAY_CONFIRM, classification = classification, byPoints = byPoints)
        _changes.value++
    }

    companion object {
        /** Where an image ad can be shown. */
        val IMAGE_POSITIONS = listOf("Home banner", "Category banner", "Search banner", "Pop-up")
        private val DAY_FMT = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        fun today(): String = DAY_FMT.format(Date())
        /** Days from [from] to [to], both included. */
        fun days(from: String, to: String): Int =
            (((DAY_FMT.parse(to)!!.time - DAY_FMT.parse(from)!!.time) / 86_400_000L) + 1).toInt()
        fun shift(day: String, n: Int): String =
            DAY_FMT.format(Calendar.getInstance().apply { time = DAY_FMT.parse(day)!!; add(Calendar.DAY_OF_MONTH, n) }.time)

        private val DAY = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        private fun day(offset: Int): String = DAY.format(Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, offset) }.time)

        private val TITLES = listOf(
            "Winter flu season: masks and vitamins in stock", "New arrival: digital blood pressure monitors",
            "Free delivery on orders over ¥99 this week", "Pharmacist consultation now open on weekends",
            "Children's cold medicine: what parents should know", "Holiday opening hours", "Skin care set — 20% off",
            "How to store medicine safely at home", "Senior health check package available", "Our shop has moved to a bigger store",
            "Hand sanitizer restocked", "Join our member program and earn points",
        )
        private val BODY = "Dear customers, we are glad to share this news with you. %s. Visit our shop page to see the products " +
            "and details. Stocks are limited, so please order early. If you have any questions, contact our pharmacist " +
            "through the shop chat; we answer every day from 9:00 to 21:00. Thank you for choosing our shop."
        private val REASONS = listOf(
            "The title contains a medical claim that is not allowed.", "The content links to another shop.",
            "The payment could not be confirmed.",
        )

        /** 34 example ads across the four statuses. */
        private val IMAGE_TITLES = listOf(
            "Home banner: winter vitamins", "Category banner: blood pressure monitors", "Pop-up: free delivery week",
            "Home banner: family mask box", "Search banner: skin care set", "Category banner: baby care",
            "Home banner: member points", "Pop-up: senior health check",
        )

        private fun titles(kind: AdKind) = if (kind == AdKind.IMAGE) IMAGE_TITLES else TITLES

        private fun build(kind: AdKind): List<NoticeNews> = (0 until (if (kind == AdKind.IMAGE) 22 else 34)).map { i ->
            val status = when (i % 7) {
                0, 1, 2 -> NoticeNewsStatus.DISPLAYING
                3 -> NoticeNewsStatus.PAY_CONFIRM
                4, 5 -> NoticeNewsStatus.WAITING_DISPLAY
                else -> NoticeNewsStatus.REJECTED
            }
            val requested = -(i + 3)
            val from = when (status) {
                NoticeNewsStatus.DISPLAYING -> -(i % 6)
                NoticeNewsStatus.REJECTED -> requested + 2
                else -> 1 + i % 9
            }
            val days = 7 + (i % 4) * 7
            val total = if (status == NoticeNewsStatus.DISPLAYING) 120 + (i * 397) % 4800 else 0
            val title = titles(kind)[i % titles(kind).size]
            NoticeNews(
                id = i + 1L,
                title = title,
                content = BODY.format(title),
                requestedAt = "${day(requested)} ${"%02d".format(9 + i % 10)}:${"%02d".format((i * 17) % 60)}",
                displayFrom = day(from),
                displayTo = day(from + days - 1),
                todayVisitors = if (status == NoticeNewsStatus.DISPLAYING) 3 + (i * 31) % 180 else 0,
                totalVisitors = total,
                paid = AdClassification.entries[i % AdClassification.entries.size].price,
                status = status,
                rejectReason = if (status == NoticeNewsStatus.REJECTED) REASONS[i % REASONS.size] else null,
                classification = AdClassification.entries[i % AdClassification.entries.size],
            )
        }
    }
}
