package com.healthplus.app.data.ad

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Synced
import com.healthplus.app.data.remote.shop.AdDto
import com.healthplus.app.data.remote.shop.AdRequestBody
import com.healthplus.app.data.remote.shop.CensorImageBody
import com.healthplus.app.data.remote.shop.CensorNewsBody
import com.healthplus.app.data.remote.shop.PAGE_SIZE
import com.healthplus.app.data.remote.shop.ShopFeatureApi
import com.healthplus.app.data.remote.shop.ShopNoticeDto
import com.healthplus.app.data.remote.shop.allPages
import com.healthplus.app.data.remote.shop.enumOr
import com.healthplus.app.data.remote.shop.enumOrNull
import com.healthplus.app.data.remote.shop.map
import com.healthplus.app.data.remote.shop.mapData
import com.healthplus.app.data.remote.shop.zip
import com.healthplus.app.data.remote.write
import com.healthplus.app.data.shop.IsoTime
import com.healthplus.app.domain.AdClassification
import com.healthplus.app.domain.AdKind
import com.healthplus.app.domain.NoticeNews
import com.healthplus.app.domain.NoticeNewsSort
import com.healthplus.app.domain.NoticeNewsStatus
import com.healthplus.app.domain.ShopNotice
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.builtins.ListSerializer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Notice-news and image ads (one list per [AdKind]) from shops-service, with the shop's notices that can be requested.
 * Paid requests are charged once by the server (a bill); censorship requests wait for the admin. Saved for offline
 * viewing; requests and removal need the network.
 */
@Singleton
class NoticeNewsRepository @Inject constructor(private val api: ShopFeatureApi, private val cached: CachedCall) {
    private class Snapshot(val ads: List<NoticeNews>, val notices: List<ShopNotice>)

    private val syncs: Map<AdKind, Synced<Snapshot>> = AdKind.entries.associateWith { kind ->
        Synced(Snapshot(emptyList(), emptyList())) {
            val ads = cached.allPages("ads.${kind.name}", AdDto.serializer(), maxPages = 20) { p ->
                api.ads(kind.name, p, PAGE_SIZE).mapData { it.page }
            }
            val notices = cached.get("ads.notices.${kind.name}", ListSerializer(ShopNoticeDto.serializer())) { api.adNotices(kind.name) }
            ads.zip(notices).map { (a, n) -> Snapshot(a.map { it.toDomain() }, n.map { ShopNotice(it.id, it.title, it.content, it.imageKey, it.position, IsoTime.localMinute(it.requestedAt), it.description, it.withContact, it.withImages, it.additionalInfo, it.contactInfo) }) }
        }
    }

    private fun sync(kind: AdKind) = syncs.getValue(kind)

    fun status(kind: AdKind) = sync(kind).status
    fun changes(kind: AdKind): StateFlow<Int> = sync(kind).version
    fun ensure(kind: AdKind) = sync(kind).ensure()
    fun refresh(kind: AdKind) { sync(kind).refresh() }

    private fun snapshot(kind: AdKind) = sync(kind).also { it.loadIfNeeded() }.current

    /** Ads in [status] (null = all) whose title or content contains [query], in [sort] order (newest / most first). */
    fun list(kind: AdKind, query: String, status: NoticeNewsStatus?, sort: NoticeNewsSort): List<NoticeNews> {
        val q = query.trim()
        return snapshot(kind).ads.filter {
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

    fun item(kind: AdKind, id: Long): NoticeNews? = sync(kind).current.ads.firstOrNull { it.id == id }

    /** Removes an ad (not while it is displaying: AD_DISPLAYING). */
    suspend fun remove(kind: AdKind, id: Long): ApiResult<*> = sync(kind).write { api.removeAd(id) }

    /** Pays the ad's waiting bill from the shop wallet (NOTHING_TO_PAY, INSUFFICIENT_BALANCE). */
    suspend fun payFromWallet(kind: AdKind, id: Long): ApiResult<*> = sync(kind).write { api.payAdFromWallet(id) }

    /** The shop's notices (or images) that can be requested, newest first (approved in Publication censorship). */
    fun shopNotices(kind: AdKind): List<ShopNotice> = snapshot(kind).notices.sortedByDescending { it.id }

    /** Publication censorship news request: waits for the admin's approval (no payment). */
    suspend fun requestNews(kind: AdKind, title: String, content: String, description: String, withContact: Boolean, withImages: Boolean): ApiResult<*> =
        sync(kind).write { api.censorNews(CensorNewsBody(title.trim(), content.trim(), description.trim(), withContact, withImages)) }

    /** Publication censorship image ad creating request: waits for the admin's review (no payment). */
    suspend fun requestImage(kind: AdKind, positionName: String, additional: String, contact: String, description: String, imageKey: String): ApiResult<*> =
        sync(kind).write { api.censorImage(CensorImageBody(positionName, additional.trim(), contact.trim(), description.trim(), imageKey)) }

    /**
     * News / image service request: charged once (the classification's price, or points) and waits for confirmation.
     * An image ad shows the picture of the approved image ad chosen ([noticeId]).
     */
    suspend fun request(kind: AdKind, noticeId: Long, from: String, to: String, classification: AdClassification,
                        position: String? = null, byPoints: Boolean = false): ApiResult<*> =
        sync(kind).write { api.requestAd(AdRequestBody(kind.name, noticeId, from, to, classification.name, position, byPoints)) }

    companion object {
        /** Admin account the approved image is sent to. */
        const val ADMIN_USERNAME = "healthplus_admin"
        /** Where an image ad can be shown. */
        /** Where the shop's picture [key] is served. */
        fun mediaPath(key: String) = "/api/shop/media/$key"
        val IMAGE_POSITIONS = listOf("Home banner", "Category banner", "Search banner", "Pop-up")
        private val DAY_FMT = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        fun today(): String = DAY_FMT.format(Date())
        /** Days from [from] to [to], both included. */
        fun days(from: String, to: String): Int =
            (((DAY_FMT.parse(to)!!.time - DAY_FMT.parse(from)!!.time) / 86_400_000L) + 1).toInt()
        fun shift(day: String, n: Int): String =
            DAY_FMT.format(Calendar.getInstance().apply { time = DAY_FMT.parse(day)!!; add(Calendar.DAY_OF_MONTH, n) }.time)
    }
}

private fun AdDto.toDomain() = NoticeNews(
    id = id, title = title, content = content, requestedAt = IsoTime.localMinute(requestedAt), displayFrom = displayFrom,
    displayTo = displayTo, todayVisitors = todayVisitors, totalVisitors = totalVisitors, paid = paid,
    status = enumOr(status, NoticeNewsStatus.SUBMITTED), rejectReason = rejectReason,
    classification = enumOrNull<AdClassification>(classification), byPoints = byPoints, description = description,
    withContact = withContact, withImages = withImages, additionalInfo = additionalInfo, contactInfo = contactInfo, imageUrl = imageUrl,
)
