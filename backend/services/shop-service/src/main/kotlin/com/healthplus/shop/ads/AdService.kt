package com.healthplus.shop.ads

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.shop.domain.Ad
import com.healthplus.shop.domain.AdClassification
import com.healthplus.shop.domain.AdKind
import com.healthplus.shop.domain.AdRepository
import com.healthplus.shop.domain.AdSort
import com.healthplus.shop.domain.AdStatus
import com.healthplus.shop.domain.BillKind
import com.healthplus.shop.domain.ShopNoticeRepository
import com.healthplus.shop.finance.BillSettled
import com.healthplus.shop.finance.FinanceService
import com.healthplus.shop.product.TabbedPage
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import com.healthplus.shop.support.Queries
import com.healthplus.shop.support.SortBy
import com.healthplus.shop.support.Where
import com.healthplus.shop.support.containsAny
import com.healthplus.shop.support.pageRequest
import com.healthplus.shop.support.toResult
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import javax.persistence.criteria.CriteriaBuilder
import javax.persistence.criteria.Predicate
import javax.persistence.criteria.Root
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Size

/** android domain NoticeNews. [status] is as shown today (an approved ad is Displaying within its period). */
data class AdView(
    val id: Long, val shopId: Long, val kind: AdKind, val title: String, val content: String, val requestedAt: Instant,
    val displayFrom: LocalDate, val displayTo: LocalDate, val todayVisitors: Int, val totalVisitors: Int, val paid: BigDecimal,
    val status: AdStatus, val rejectReason: String?, val classification: AdClassification?, val byPoints: Boolean,
    val description: String?, val withContact: Boolean, val withImages: Boolean, val additionalInfo: String?, val contactInfo: String?,
    val imageUrl: String? = null,
)

data class ShopNoticeView(val id: Long, val title: String, val content: String)

data class AdQuery(val kind: AdKind? = null, val status: AdStatus? = null, val q: String? = null, val sort: AdSort = AdSort.REQUEST, val shopId: Long? = null)

/** News service / Image ad request: an existing shop notice shown for a period; one charge per request. */
data class AdRequest(
    @field:NotNull val kind: AdKind?,
    @field:NotNull val noticeId: Long?,
    @field:NotNull val from: LocalDate?,
    @field:NotNull val to: LocalDate?,
    @field:NotNull val classification: AdClassification?,
    /** Image ads: where it is shown (one of [AdService.IMAGE_POSITIONS]). */
    @field:Size(max = 40) val position: String? = null,
    val byPoints: Boolean = false,
    /** Image ads: an approved picture of this shop. */
    @field:Size(max = 120) val imageKey: String? = null,
)

/** Publication censorship news request (no payment). */
data class CensorNewsRequest(
    @field:NotBlank @field:Size(max = 200) val title: String = "",
    @field:NotBlank @field:Size(max = 2000) val content: String = "",
    @field:Size(max = 1000) val description: String = "",
    val withContact: Boolean = false,
    val withImages: Boolean = false,
)

/** Publication censorship image ad creating request (no payment). */
data class CensorImageRequest(
    @field:NotBlank @field:Size(max = 40) val positionName: String = "",
    @field:Size(max = 1000) val additional: String = "",
    @field:Size(max = 200) val contact: String = "",
    @field:Size(max = 1000) val description: String = "",
    @field:NotBlank @field:Size(max = 120) val imageKey: String = "",
)

/** Admin decision. */
data class AdDecisionRequest(@field:NotNull val status: AdStatus?, @field:Size(max = 500) val reason: String? = null)

@Service
class AdService(
    private val ads: AdRepository,
    private val notices: ShopNoticeRepository,
    private val finance: FinanceService,
    private val bills: com.healthplus.shop.domain.BillRepository,
    private val queries: Queries,
    private val audit: Auditor,
    private val clock: Clock,
    private val files: com.healthplus.shop.media.FileService,
) {
    private fun today(): LocalDate = LocalDate.ofInstant(Instant.now(clock), FinanceService.ZONE)

    @Transactional(readOnly = true)
    fun page(query: AdQuery, page: Int, size: Int): TabbedPage<AdView> {
        val today = today()
        val base: Where<Ad> = { r, _, cb ->
            listOfNotNull(
                query.shopId?.let { cb.equal(r.get<Long>("shopId"), it) },
                query.kind?.let { cb.equal(r.get<AdKind>("kind"), it) },
                query.q?.takeIf { it.isNotBlank() }?.let { cb.containsAny(r, it, "title", "content") },
            )
        }
        val tab: Where<Ad> = { r, cq, cb -> base(r, cq, cb) + listOfNotNull(query.status?.let { statusIs(cb, r, it, today) }) }
        val sort = when (query.sort) {
            AdSort.REQUEST -> listOf(SortBy("requestedAt", false))
            AdSort.DISPLAY -> listOf(SortBy("displayFrom", false))
            AdSort.VISITORS -> listOf(SortBy("totalVisitors", false))
            AdSort.PAID -> listOf(SortBy("paid", false))
        } + SortBy("id", false)
        val result = queries.page(Ad::class.java, tab, sort, pageRequest(page, size))
        val statuses = query.kind?.let(::statusesOf) ?: AdStatus.values().toList()
        val counts = linkedMapOf("ALL" to queries.count(Ad::class.java, base)) +
            statuses.associate { s -> s.name to queries.count(Ad::class.java) { r, cq, cb -> base(r, cq, cb) + statusIs(cb, r, s, today) } }
        return TabbedPage(result.toResult { it.view(today) }, counts)
    }

    @Transactional(readOnly = true)
    fun get(shopId: Long, id: Long): AdView = (ads.findByIdAndShopId(id, shopId) ?: throw ApiException.notFound("Ad")).view(today())

    @Transactional
    fun remove(caller: Caller, shopId: Long, id: Long) {
        com.healthplus.shop.staff.ActingPermissions.require("AD_PRIORITY")
        val a = ads.findByIdAndShopId(id, shopId) ?: throw ApiException.notFound("Ad")
        if (a.view(today()).status == AdStatus.DISPLAYING) throw ApiException.conflict("AD_DISPLAYING", "An ad being displayed cannot be removed")
        ads.delete(a)
        audit.record(caller, "AD_REMOVE", "Ad", id, shopId, a.title)
    }

    @Transactional(readOnly = true)
    fun notices(shopId: Long, kind: AdKind): List<ShopNoticeView> =
        notices.findByShopIdAndImageOrderById(shopId, kind.isImage).map { ShopNoticeView(it.id!!, it.title, it.content) }

    /** Ad manage request. Paid with money: a bill is issued and the ad waits for the payment; with points it waits for review. */
    @Transactional
    fun request(caller: Caller, shopId: Long, req: AdRequest): AdView {
        val kind = req.kind!!
        // Placing an ad is Priority product management; paying it from the shop's points is Shop Wallet management.
        if (!kind.censorship) com.healthplus.shop.staff.ActingPermissions.require("AD_PRIORITY")
        if (req.byPoints) com.healthplus.shop.staff.ActingPermissions.require("AD_WALLET")
        val n = notices.findByIdAndShopId(req.noticeId!!, shopId)?.takeIf { it.image == kind.isImage } ?: throw ApiException.notFound("Shop notice")
        checkPeriod(req.from!!, req.to!!)
        val position = req.position?.trim()?.takeIf { it.isNotEmpty() }
        if (kind.isImage && position !in IMAGE_POSITIONS) throw ApiException.badRequest("VALIDATION_FAILED", "position: must be one of $IMAGE_POSITIONS")
        val imageUrl = if (kind.isImage) {
            val key = req.imageKey?.trim()?.takeIf { it.isNotEmpty() }
                ?: throw ApiException.badRequest("IMAGE_REQUIRED", "Choose an approved picture")
            com.healthplus.shop.media.MediaController.PATH + files.requireApprovedImage(shopId, key).key
        } else null
        val price = req.classification!!.price
        val a = ads.save(
            Ad(
                shopId = shopId, kind = kind, title = if (position != null) "$position: ${n.title}" else n.title, content = n.content,
                status = if (kind.censorship) AdStatus.SUBMITTED else AdStatus.PAY_CONFIRM, requestedAt = Instant.now(clock),
                displayFrom = req.from, displayTo = req.to, paid = price, classification = req.classification, byPoints = req.byPoints,
                imageUrl = imageUrl,
            ),
        )
        if (!req.byPoints && !kind.censorship) finance.issue(shopId, if (kind.isImage) BillKind.IMAGE_AD else BillKind.NOTICE_NEWS, price, SOURCE, a.id)
        audit.record(caller, "AD_REQUEST", "Ad", a.id, shopId, "${a.kind} ${a.classification} ${a.displayFrom}..${a.displayTo}")
        return a.view(today())
    }

    @Transactional
    fun requestNews(caller: Caller, shopId: Long, req: CensorNewsRequest): AdView {
        val today = today()
        val a = ads.save(
            Ad(
                shopId = shopId, kind = AdKind.CENSOR_NEWS, title = req.title.trim(), content = req.content.trim(), status = AdStatus.SUBMITTED,
                requestedAt = Instant.now(clock), displayFrom = today, displayTo = today, description = req.description.trim().ifEmpty { null },
                withContact = req.withContact, withImages = req.withImages,
            ),
        )
        audit.record(caller, "AD_REQUEST", "Ad", a.id, shopId, "CENSOR_NEWS")
        return a.view(today)
    }

    @Transactional
    fun requestImage(caller: Caller, shopId: Long, req: CensorImageRequest): AdView {
        val today = today()
        val desc = req.description.trim()
        val add = req.additional.trim()
        val key = req.imageKey.trim()
        if (key.isEmpty()) throw ApiException.badRequest("IMAGE_REQUIRED", "Choose an approved picture")
        val imageUrl = com.healthplus.shop.media.MediaController.PATH + files.requireApprovedImage(shopId, key).key
        val a = ads.save(
            Ad(
                shopId = shopId, kind = AdKind.CENSOR_IMAGE, title = "${req.positionName.trim()}: ${desc.ifEmpty { add }.take(40)}".take(200),
                content = add.ifEmpty { null }, status = AdStatus.SUBMITTED, requestedAt = Instant.now(clock), displayFrom = today, displayTo = today,
                description = desc.ifEmpty { null }, additionalInfo = add.ifEmpty { null }, contactInfo = req.contact.trim().ifEmpty { null },
                imageUrl = imageUrl,
            ),
        )
        audit.record(caller, "AD_REQUEST", "Ad", a.id, shopId, "CENSOR_IMAGE")
        return a.view(today)
    }

    /**
     * Admin decision. Ad manage: PAY_CONFIRM → WAITING_DISPLAY (payment checked) or REJECTED. Censorship: SUBMITTED →
     * UNDER_REVIEW → APPROVED / REJECTED.
     */
    @Transactional
    fun decide(caller: Caller, id: Long, req: AdDecisionRequest): AdView {
        val a = ads.findById(id).orElseThrow { ApiException.notFound("Ad") }
        val to = req.status!!
        val allowed = if (a.kind.censorship) when (a.status) {
            AdStatus.SUBMITTED -> to in setOf(AdStatus.UNDER_REVIEW, AdStatus.APPROVED, AdStatus.REJECTED)
            AdStatus.UNDER_REVIEW -> to in setOf(AdStatus.APPROVED, AdStatus.REJECTED)
            else -> false
        } else when (a.status) {
            AdStatus.PAY_CONFIRM -> to in setOf(AdStatus.WAITING_DISPLAY, AdStatus.REJECTED)
            AdStatus.WAITING_DISPLAY, AdStatus.DISPLAYING -> to == AdStatus.REJECTED
            else -> false
        }
        if (!allowed) throw ApiException.conflict("INVALID_STATE", "A ${a.status} ad cannot become $to")
        if (to == AdStatus.REJECTED && req.reason.isNullOrBlank()) throw ApiException.badRequest("VALIDATION_FAILED", "reason: required to reject")
        a.status = to
        a.rejectReason = if (to == AdStatus.REJECTED) req.reason!!.trim() else null
        audit.record(caller, "AD_$to", "Ad", id, a.shopId, req.reason)
        return a.view(today())
    }

    /**
     * Shop Wallet management: pays an ad's waiting bill from the shop wallet (the ad then waits for its display
     * period). NOTHING_TO_PAY when it has no unpaid bill; INSUFFICIENT_BALANCE when the wallet is short.
     */
    @Transactional
    fun payFromWallet(caller: Caller, shopId: Long, id: Long): AdView {
        val a = ads.findByIdAndShopId(id, shopId) ?: throw ApiException.notFound("Ad")
        val bill = bills.findFirstByShopIdAndSourceTypeAndSourceIdOrderByIdDesc(shopId, SOURCE, id)
            ?.takeIf { a.status == AdStatus.PAY_CONFIRM && it.status == com.healthplus.shop.domain.BillStatus.WAITING_PAYMENT }
            ?: throw ApiException.conflict("NOTHING_TO_PAY", "This ad has no bill waiting for payment")
        finance.pay(caller, shopId, bill.billNo, com.healthplus.shop.domain.BillPayMethod.SHOP_WALLET)
        return a.view(today())
    }

    /** The ad's bill was paid (and, for wallet payments, settled at once): it now waits for its display period. */
    @EventListener
    fun onBillSettled(e: BillSettled) {
        if (e.sourceType != SOURCE || e.sourceId == null) return
        ads.findById(e.sourceId).ifPresent { if (it.status == AdStatus.PAY_CONFIRM) it.status = AdStatus.WAITING_DISPLAY }
    }

    private fun checkPeriod(from: LocalDate, to: LocalDate) {
        if (from.isBefore(today())) throw ApiException.badRequest("PAST_START", "The display period cannot start in the past")
        if (to.isBefore(from)) throw ApiException.badRequest("END_BEFORE_START", "The display period ends before it starts")
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) throw ApiException.badRequest("TOO_LONG", "At most $MAX_DAYS days")
    }

    /** Stored WAITING_DISPLAY / DISPLAYING split by today's date. */
    private fun statusIs(cb: CriteriaBuilder, r: Root<Ad>, s: AdStatus, today: LocalDate): Predicate {
        val st = r.get<AdStatus>("status")
        val showing = cb.or(cb.equal(st, AdStatus.WAITING_DISPLAY), cb.equal(st, AdStatus.DISPLAYING))
        return when (s) {
            AdStatus.DISPLAYING -> cb.and(showing, cb.lessThanOrEqualTo(r.get("displayFrom"), today))
            AdStatus.WAITING_DISPLAY -> cb.and(showing, cb.greaterThan(r.get("displayFrom"), today))
            else -> cb.equal(st, s)
        }
    }

    companion object {
        const val SOURCE = "AD"
        const val MAX_DAYS = 365L
        val IMAGE_POSITIONS = listOf("Home banner", "Category banner", "Search banner", "Pop-up")

        fun statusesOf(kind: AdKind): List<AdStatus> =
            if (kind.censorship) listOf(AdStatus.SUBMITTED, AdStatus.UNDER_REVIEW, AdStatus.APPROVED, AdStatus.REJECTED)
            else listOf(AdStatus.PAY_CONFIRM, AdStatus.WAITING_DISPLAY, AdStatus.DISPLAYING, AdStatus.REJECTED)
    }
}

fun Ad.view(today: LocalDate): AdView {
    val shown = when (status) {
        AdStatus.WAITING_DISPLAY, AdStatus.DISPLAYING -> if (displayFrom.isAfter(today)) AdStatus.WAITING_DISPLAY else AdStatus.DISPLAYING
        else -> status
    }
    return AdView(
        id!!, shopId, kind, title, content.orEmpty(), requestedAt, displayFrom, displayTo, if (visitorsDay == today) todayVisitors else 0,
        totalVisitors, paid, shown, rejectReason, classification, byPoints, description, withContact, withImages, additionalInfo, contactInfo,
        imageUrl,
    )
}
