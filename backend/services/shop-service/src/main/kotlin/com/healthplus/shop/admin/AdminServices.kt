package com.healthplus.shop.admin

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.shop.domain.AuditEntry
import com.healthplus.shop.domain.DateRange
import com.healthplus.shop.domain.FeedbackRepository
import com.healthplus.shop.domain.HistoryReason
import com.healthplus.shop.domain.ListingStatus
import com.healthplus.shop.domain.OrderRepository
import com.healthplus.shop.domain.Product
import com.healthplus.shop.domain.ProductRepository
import com.healthplus.shop.domain.ReviewStatus
import com.healthplus.shop.domain.Shop
import com.healthplus.shop.domain.ShopRepository
import com.healthplus.shop.domain.ShopStatus
import com.healthplus.shop.domain.ThreadMessageRepository
import com.healthplus.shop.product.BulkResult
import com.healthplus.shop.product.ListingService
import com.healthplus.shop.product.ProductView
import com.healthplus.shop.product.view
import com.healthplus.shop.shop.Buckets
import com.healthplus.shop.shop.DashboardService
import com.healthplus.shop.shop.OrderStatsView
import com.healthplus.shop.shop.SalesStatsView
import com.healthplus.shop.shop.ShopContext
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import com.healthplus.shop.support.Queries
import com.healthplus.shop.support.SortBy
import com.healthplus.shop.support.Where
import com.healthplus.shop.support.containsAny
import com.healthplus.shop.support.pageRequest
import com.healthplus.shop.support.toResult
import org.springframework.cache.annotation.CacheEvict
import org.springframework.cache.annotation.Cacheable
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.io.Serializable
import com.healthplus.shop.domain.KeyCount
import java.math.RoundingMode
import java.time.LocalDate
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.persistence.criteria.Predicate
import javax.validation.constraints.Min
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Size

// ---- Platform dashboard ----

data class TopShopView(val shopId: Long, val name: String, val orders: Long, val turnover: BigDecimal) : Serializable

/** The shop a dashboard is narrowed to. */
data class ShopRefView(val id: Long, val name: String, val status: ShopStatus) : Serializable

data class PlatformDashboardView(
    val shops: Map<String, Long>,
    val orders: Map<String, Long>,
    val listings: Map<String, Long>,
    val submissions: Map<String, Long>,
    val reviews: Map<String, Long>,
    val pendingMessages: Long,
    val orderStats: OrderStatsView,
    val salesStats: SalesStatsView,
    val topShops: List<TopShopView>,
    val generatedAt: Instant,
    /** Set when the dashboard shows one shop (then the counts and charts are that shop's). */
    val shop: ShopRefView? = null,
    /** HOUR, DAY or MONTH: what one chart point covers. */
    val granularity: String = "DAY",
) : Serializable

/** One shop's figures for a period (orders created in the period). */
data class ShopStatsRow(
    val shopId: Long,
    val name: String,
    val status: ShopStatus,
    val submitted: Long,
    val items: Long,
    val completed: Long,
    val canceled: Long,
    /** canceled / submitted, 0..1. */
    val cancelRate: Double,
    /** Sales of orders not canceled. */
    val turnover: BigDecimal,
    /** turnover / orders not canceled. */
    val avgOrder: BigDecimal,
    val deliveryFees: BigDecimal,
) : Serializable

data class ShopStatsTotals(
    val shops: Long,
    val activeShops: Long,
    val submitted: Long,
    val items: Long,
    val completed: Long,
    val canceled: Long,
    val turnover: BigDecimal,
    val deliveryFees: BigDecimal,
) : Serializable

/** A page of [ShopStatsRow]s (its own class, not PageResult, so it can be cached). */
data class ShopStatsPage(
    val items: List<ShopStatsRow>,
    val total: Long,
    val page: Int,
    val size: Int,
    val totals: ShopStatsTotals,
    val periodStart: String,
    val periodEnd: String,
) : Serializable

enum class ShopStatsSort(val column: String) {
    TURNOVER("turnover"), SUBMITTED("submitted"), COMPLETED("completed"), CANCELED("canceled"), CANCEL_RATE("cancel_rate"),
    AVG_ORDER("avg_order"), ITEMS("items"), DELIVERY_FEES("delivery_fees"), NAME("name"),
}

@Service
class PlatformDashboardService(
    private val shops: ShopRepository,
    private val orders: OrderRepository,
    private val products: ProductRepository,
    private val feedback: FeedbackRepository,
    private val messages: ThreadMessageRepository,
    private val queries: Queries,
    private val jdbc: JdbcTemplate,
    private val clock: Clock,
) {
    /**
     * Platform KPIs, or one shop's when [shopId] is set; order and sales charts for the period. Cached for a
     * minute: it aggregates the order table.
     */
    @Transactional(readOnly = true)
    @Cacheable(cacheNames = ["platformDashboard"], key = "#range + ':' + #zone + ':' + #shopId + ':' + #from + ':' + #to")
    fun dashboard(range: DateRange, zone: String, shopId: Long? = null, from: LocalDate? = null, to: LocalDate? = null): PlatformDashboardView {
        val z = DashboardService.zoneOf(zone)
        val b = Buckets.of(range, ZonedDateTime.now(clock.withZone(z)), from, to)
        val shop = shopId?.let { shops.findById(it).orElseThrow { ApiException.notFound("Shop") } }
        val rows = if (shop != null) orders.chartRows(shop.id!!, b.start.toInstant(), b.end.toInstant())
        else orders.platformChartRows(b.start.toInstant(), b.end.toInstant())
        val top = if (shop != null) emptyList() else jdbc.query(
            """
            SELECT o.shop_id, s.name, COUNT(*) AS orders, SUM(o.sales_price) AS turnover
            FROM orders o JOIN shops s ON s.id = o.shop_id
            WHERE o.created_at >= ? AND o.created_at < ? AND o.status <> 'CANCELED'
            GROUP BY o.shop_id, s.name ORDER BY turnover DESC FETCH FIRST 10 ROWS ONLY
            """.trimIndent(),
            { rs, _ -> TopShopView(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getBigDecimal(4)) },
            // TIMESTAMP columns hold UTC (hibernate.jdbc.time_zone), so plain JDBC binds UTC wall-clock times too.
            utc(b.start.toInstant()), utc(b.end.toInstant()),
        )
        fun List<KeyCount>.toCounts() = associate { it.key.orEmpty() to it.count }
        val shopCounts = if (shop != null) mapOf(shop.status.name to 1L)
        else queries.countBy(Shop::class.java, "status") { _, _, _ -> emptyList() }
        return PlatformDashboardView(
            shops = ShopStatus.values().associate { it.name to (shopCounts[it.name] ?: 0L) },
            orders = (if (shop != null) orders.countByStatus(shop.id!!) else orders.countAllByStatus()).toCounts(),
            listings = (if (shop != null) products.countListingsOf(shop.id!!) else products.countAllListings()).toCounts(),
            submissions = (if (shop != null) products.countSubmissionsOf(shop.id!!) else products.countAllSubmissions()).toCounts(),
            reviews = (if (shop != null) feedback.countByStatusOf(shop.id!!) else feedback.countAllByStatus()).toCounts(),
            pendingMessages = if (shop != null) messages.countPendingOf(shop.id!!) else messages.countPending(),
            orderStats = DashboardService.orderStatsOf(range, b, rows),
            salesStats = DashboardService.salesStatsOf(range, b, rows),
            topShops = top,
            generatedAt = Instant.now(clock),
            shop = shop?.let { ShopRefView(it.id!!, it.name, it.status) },
            granularity = b.granularity.name,
        )
    }

    /**
     * Every shop's figures for the period, one row per shop (shops without orders included), filtered by name and
     * status, sorted and paged; [ShopStatsPage.totals] covers all the filtered shops.
     */
    @Transactional(readOnly = true)
    @Cacheable(
        cacheNames = ["shopStats"],
        key = "#range + ':' + #zone + ':' + #from + ':' + #to + ':' + #q + ':' + #status + ':' + #sort + ':' + #asc + ':' + #page + ':' + #size",
    )
    fun shopStats(
        range: DateRange, zone: String, from: LocalDate?, to: LocalDate?,
        q: String?, status: ShopStatus?, sort: ShopStatsSort, asc: Boolean, page: Int, size: Int,
    ): ShopStatsPage {
        val z = DashboardService.zoneOf(zone)
        val b = Buckets.of(range, ZonedDateTime.now(clock.withZone(z)), from, to)
        val start = utc(b.start.toInstant())
        val end = utc(b.end.toInstant())
        val name = q?.trim()?.takeIf { it.isNotEmpty() }?.lowercase()?.let { "%" + it.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%" }
        val filter = StringBuilder("WHERE 1 = 1")
        val filterArgs = mutableListOf<Any>()
        if (name != null) { filter.append(" AND LOWER(s.name) LIKE ? ESCAPE '\\'"); filterArgs += name }
        if (status != null) { filter.append(" AND s.status = ?"); filterArgs += status.name }
        val perShop = """
            SELECT s.id, s.name, s.status,
                   COUNT(o.id) AS submitted,
                   NVL(SUM(o.item_count), 0) AS items,
                   COUNT(CASE WHEN o.canceled_at IS NULL AND o.arrived_at IS NOT NULL THEN 1 END) AS completed,
                   COUNT(o.canceled_at) AS canceled,
                   NVL(SUM(CASE WHEN o.canceled_at IS NULL THEN o.sales_price END), 0) AS turnover,
                   NVL(SUM(CASE WHEN o.canceled_at IS NULL THEN o.delivery_fee END), 0) AS delivery_fees,
                   COUNT(CASE WHEN o.canceled_at IS NULL THEN o.id END) AS kept
            FROM shops s LEFT JOIN orders o ON o.shop_id = s.id AND o.created_at >= ? AND o.created_at < ?
            $filter
            GROUP BY s.id, s.name, s.status
        """.trimIndent()
        val dir = if (asc) "ASC" else "DESC"
        val sql = """
            SELECT x.*,
                   CASE WHEN x.submitted = 0 THEN 0 ELSE x.canceled / x.submitted END AS cancel_rate,
                   CASE WHEN x.kept = 0 THEN 0 ELSE x.turnover / x.kept END AS avg_order
            FROM ($perShop) x
        """.trimIndent()
        val safeSize = size.coerceIn(1, 500)
        val safePage = page.coerceAtLeast(1)
        val rows = jdbc.query(
            "SELECT * FROM ($sql) ORDER BY ${sort.column} $dir NULLS LAST, id OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
            { rs, _ ->
                ShopStatsRow(
                    rs.getLong("id"), rs.getString("name"), ShopStatus.valueOf(rs.getString("status")),
                    rs.getLong("submitted"), rs.getLong("items"), rs.getLong("completed"), rs.getLong("canceled"),
                    rs.getBigDecimal("cancel_rate").setScale(4, RoundingMode.HALF_UP).toDouble(),
                    rs.getBigDecimal("turnover").setScale(2, RoundingMode.HALF_UP),
                    rs.getBigDecimal("avg_order").setScale(2, RoundingMode.HALF_UP),
                    rs.getBigDecimal("delivery_fees").setScale(2, RoundingMode.HALF_UP),
                )
            },
            *(listOf<Any>(start, end) + filterArgs + listOf((safePage - 1) * safeSize, safeSize)).toTypedArray(),
        )
        val totals = jdbc.queryForObject(
            """
            SELECT COUNT(*), COUNT(CASE WHEN status = 'ACTIVE' THEN 1 END), NVL(SUM(submitted), 0), NVL(SUM(items), 0),
                   NVL(SUM(completed), 0), NVL(SUM(canceled), 0), NVL(SUM(turnover), 0), NVL(SUM(delivery_fees), 0)
            FROM ($perShop)
            """.trimIndent(),
            { rs, _ ->
                ShopStatsTotals(
                    rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5), rs.getLong(6),
                    rs.getBigDecimal(7).setScale(2, RoundingMode.HALF_UP), rs.getBigDecimal(8).setScale(2, RoundingMode.HALF_UP),
                )
            },
            *(listOf<Any>(start, end) + filterArgs).toTypedArray(),
        )!!
        return ShopStatsPage(
            rows, totals.shops, safePage, safeSize,
            totals,
            b.start.toLocalDate().toString(),
            b.end.toLocalDate().minusDays(1).toString(),
        )
    }
}

// ---- Shops ----

data class ShopAdminView(
    val id: Long,
    val ownerUserId: Long,
    val name: String,
    val ownerName: String,
    val phone: String,
    val address: String,
    val hours: String,
    val rating: BigDecimal,
    val balance: BigDecimal,
    val productsPermitted: Int,
    val status: ShopStatus,
    val createdAt: Instant,
    val updatedAt: Instant,
    /** Set while the shop is stopped for overdue orders (it returns to operations itself). */
    val operationStoppedAt: Instant? = null,
    val operationStopOrders: Int? = null,
)

data class ShopUpdateRequest(
    @field:NotBlank @field:Size(max = 100) val name: String,
    @field:NotBlank @field:Size(max = 100) val ownerName: String,
    @field:NotBlank @field:javax.validation.constraints.Pattern(regexp = com.healthplus.common.validation.Patterns.MOBILE, message = "must be 11 digits starting with 199 or 197") val phone: String,
    @field:NotBlank @field:Size(max = 300) val address: String,
    @field:NotBlank @field:Size(max = 60) val hours: String,
    @field:NotNull @field:Min(0) val productsPermitted: Int?,
)

data class ShopStatusRequest(@field:NotNull val status: ShopStatus?, @field:Size(max = 300) val reason: String? = null)

@Service
class ShopAdminService(
    private val shops: ShopRepository,
    private val queries: Queries,
    private val context: ShopContext,
    private val audit: Auditor,
    private val clock: Clock,
) {
    @Transactional(readOnly = true)
    fun page(q: String?, status: ShopStatus?, sort: String, ascending: Boolean, page: Int, size: Int, stopped: Boolean? = null): PageResult<ShopAdminView> {
        val where: Where<Shop> = { r, cq, cb ->
            listOfNotNull(
                q?.takeIf { it.isNotBlank() }?.let { cb.containsAny(r, it, "name", "ownerName", "phone", "address") },
                status?.let { cb.equal(r.get<ShopStatus>("status"), it) },
                stopped?.let { if (it) cb.isNotNull(r.get<Instant>("operationStoppedAt")) else cb.isNull(r.get<Instant>("operationStoppedAt")) },
            )
        }
        val attribute = sort.takeIf { it in SORTABLE } ?: "id"
        return queries.page(Shop::class.java, where, listOf(SortBy(attribute, ascending), SortBy("id", ascending)), pageRequest(page, size)).toResult { it.view() }
    }

    @Transactional(readOnly = true)
    fun get(id: Long): ShopAdminView = shop(id).view()

    @Transactional
    @CacheEvict(cacheNames = ["shopOverview"], allEntries = true)
    fun update(caller: Caller, id: Long, req: ShopUpdateRequest): ShopAdminView {
        val s = shop(id)
        s.name = req.name.trim(); s.ownerName = req.ownerName.trim(); s.phone = req.phone.trim()
        s.address = req.address.trim(); s.hours = req.hours.trim(); s.productsPermitted = req.productsPermitted!!
        s.updatedAt = Instant.now(clock)
        audit.record(caller, "SHOP_UPDATE", "Shop", id, id, s.name)
        return s.view()
    }

    /** Suspend (read-only for the shop), close, or reactivate. Evicts the owner's cached shop status. */
    @Transactional
    fun setStatus(caller: Caller, id: Long, status: ShopStatus, reason: String?): ShopAdminView {
        val s = shop(id)
        s.status = status
        s.updatedAt = Instant.now(clock)
        context.evict(s.ownerUserId)
        audit.record(caller, "SHOP_STATUS", "Shop", id, id, "$status ${reason.orEmpty()}".trim())
        return s.view()
    }

    private fun shop(id: Long) = shops.findById(id).orElseThrow { ApiException.notFound("Shop") }

    companion object {
        val SORTABLE = setOf("id", "name", "rating", "balance", "createdAt", "status")
    }
}

fun Shop.view() = ShopAdminView(
    id!!, ownerUserId, name, ownerName, phone, address, hours, rating, balance, productsPermitted, status, createdAt, updatedAt,
    operationStoppedAt, operationStopOrders,
)

// ---- Product moderation ----

@Service
class ProductAdminService(
    private val products: ProductRepository,
    private val listings: ListingService,
    private val audit: Auditor,
    private val clock: Clock,
) {
    @Transactional(readOnly = true)
    fun get(id: Long): ProductView = product(id).view()

    /** Approve a submission under review: it becomes a Selling listing; its stock enters the history as Product add. */
    @Transactional
    fun approve(caller: Caller, id: Long): ProductView = product(id).also { approve(caller, it) }.view()

    @Transactional
    fun reject(caller: Caller, id: Long, reason: String): ProductView = product(id).also { reject(caller, it, reason) }.view()

    @Transactional
    fun ban(caller: Caller, id: Long, reason: String): ProductView = product(id).also { ban(caller, it, reason) }.view()

    @Transactional
    fun unban(caller: Caller, id: Long): ProductView = product(id).also { unban(caller, it) }.view()

    /** Bulk action over up to 200 products; each one succeeds or fails on its own (reported per id). */
    @Transactional
    fun bulk(caller: Caller, action: String, ids: List<Long>, reason: String?): BulkResult {
        val found = products.findAllById(ids.distinct()).associateBy { it.id!! }
        val ok = mutableListOf<Long>()
        val failed = linkedMapOf<Long, String>()
        ids.distinct().forEach { id ->
            val p = found[id] ?: run { failed[id] = "NOT_FOUND"; return@forEach }
            try {
                when (action) {
                    "approve" -> approve(caller, p)
                    "reject" -> reject(caller, p, reason ?: throw ApiException.badRequest("REASON_REQUIRED", "reason required"))
                    "ban" -> ban(caller, p, reason ?: throw ApiException.badRequest("REASON_REQUIRED", "reason required"))
                    "unban" -> unban(caller, p)
                    else -> throw ApiException.badRequest("UNKNOWN_ACTION", "Unknown bulk action: $action")
                }
                ok += id
            } catch (e: ApiException) {
                if (e.code == "UNKNOWN_ACTION") throw e
                failed[id] = e.code
            }
        }
        return BulkResult(ok, failed)
    }

    private fun approve(caller: Caller, p: Product) {
        if (p.reviewStatus != ReviewStatus.REVIEWING) throw ApiException.conflict("NOT_UNDER_REVIEW", "Only products under review can be approved")
        val now = Instant.now(clock)
        val stock = p.stock
        p.reviewStatus = null
        p.listingStatus = ListingStatus.SELLING
        p.approvedAt = now
        p.rejectReason = null
        p.updatedAt = now
        p.stock = null
        listings.changeStock(p, stock ?: 1, HistoryReason.PRODUCT_ADD, "Approved")
        audit.record(caller, "PRODUCT_APPROVE", "Product", p.id, p.shopId, p.productNo)
    }

    private fun reject(caller: Caller, p: Product, reason: String) {
        if (p.reviewStatus != ReviewStatus.REVIEWING) throw ApiException.conflict("NOT_UNDER_REVIEW", "Only products under review can be rejected")
        p.reviewStatus = ReviewStatus.REJECTED
        p.rejectReason = reason.trim()
        p.updatedAt = Instant.now(clock)
        audit.record(caller, "PRODUCT_REJECT", "Product", p.id, p.shopId, reason)
    }

    private fun ban(caller: Caller, p: Product, reason: String) {
        if (p.listingStatus == null) throw ApiException.conflict("NOT_A_LISTING", "Only approved listings can be banned")
        if (p.listingStatus == ListingStatus.BANNED) throw ApiException.conflict("ALREADY_BANNED", "The listing is already banned")
        p.listingStatus = ListingStatus.BANNED
        p.banReason = reason.trim()
        p.updatedAt = Instant.now(clock)
        audit.record(caller, "LISTING_BAN", "Product", p.id, p.shopId, reason)
    }

    private fun unban(caller: Caller, p: Product) {
        if (p.listingStatus != ListingStatus.BANNED && p.banReason == null) throw ApiException.conflict("NOT_BANNED", "The listing is not banned")
        if (p.listingStatus == ListingStatus.BANNED) p.listingStatus = ListingStatus.SELLING
        p.banReason = null
        p.updatedAt = Instant.now(clock)
        audit.record(caller, "LISTING_UNBAN", "Product", p.id, p.shopId)
    }

    private fun product(id: Long) = products.findById(id).orElseThrow { ApiException.notFound("Product") }
}

// ---- Audit trail ----

data class AuditView(
    val id: Long, val actorId: Long?, val actorRoles: String?, val action: String, val entityType: String, val entityId: String?,
    val shopId: Long?, val detail: String?, val requestId: String?, val at: Instant,
)

@Service
class AuditQueryService(private val queries: Queries) {
    @Transactional(readOnly = true)
    fun page(
        actorId: Long?, action: String?, entityType: String?, entityId: String?, shopId: Long?, from: Instant?, to: Instant?, page: Int, size: Int,
    ): PageResult<AuditView> {
        val where: Where<AuditEntry> = { r, cq, cb ->
            val p = mutableListOf<Predicate>()
            actorId?.let { p += cb.equal(r.get<Long>("actorId"), it) }
            action?.takeIf { it.isNotBlank() }?.let { p += cb.equal(r.get<String>("action"), it.trim().uppercase()) }
            entityType?.takeIf { it.isNotBlank() }?.let { p += cb.equal(r.get<String>("entityType"), it.trim()) }
            entityId?.takeIf { it.isNotBlank() }?.let { p += cb.equal(r.get<String>("entityId"), it.trim()) }
            shopId?.let { p += cb.equal(r.get<Long>("shopId"), it) }
            from?.let { p += cb.greaterThanOrEqualTo(r.get("createdAt"), it) }
            to?.let { p += cb.lessThan(r.get("createdAt"), it) }
            p
        }
        return queries.page(AuditEntry::class.java, where, listOf(SortBy("createdAt", false), SortBy("id", false)), pageRequest(page, size)).toResult {
            AuditView(it.id!!, it.actorId, it.actorRoles, it.action, it.entityType, it.entityId, it.shopId, it.detail, it.requestId, it.createdAt)
        }
    }
}

/** Zone parameter shared by controllers. */
fun zone(tz: String): ZoneId = DashboardService.zoneOf(tz)

/** An Instant as the UTC wall-clock Timestamp stored in TIMESTAMP columns, for plain JDBC queries. */
fun utc(instant: java.time.Instant): java.sql.Timestamp =
    java.sql.Timestamp.valueOf(java.time.LocalDateTime.ofInstant(instant, java.time.ZoneOffset.UTC))
