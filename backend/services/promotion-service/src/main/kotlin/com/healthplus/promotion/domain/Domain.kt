package com.healthplus.promotion.domain

import java.math.BigDecimal
import java.io.Serializable
import java.time.Instant
import java.time.LocalDate
import javax.persistence.CascadeType
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Id
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.OrderBy
import javax.persistence.Table
import javax.persistence.Version

import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param


/** Days of ads, preferentials, reductions and the Lowest service are China days. */
val ZONE: java.time.ZoneId = java.time.ZoneId.of("Asia/Shanghai")

/** A bill was paid and the platform has the money (finance-service told us): an ad waiting for payment moves on. */
data class BillSettled(val shopId: Long, val sourceType: String?, val sourceId: Long?)

/** A page of one tab, with the counts of every tab. */
data class TabbedPage<T>(val page: com.healthplus.common.api.PageResult<T>, val counts: Map<String, Long>)

// Tables of V1__create_promotion_schema.sql (copied from shops-service's V3 with their data).

enum class ProductKind { VITAMIN, DEVICE, MASK, CARE, MEDICINE }

/** Approved product (Approved listings page). */
enum class ListingStatus { SELLING, BANNED, TRASH }

/** What a finance-service bill is for (the paid services issue them). */
enum class BillKind { NOTICE_NEWS, IMAGE_AD, LOWEST_SERVICE, COMMISSION, DELIVERY }

/** Lowest service position; the price is per day, charged once per request (price × days). */
enum class LowestPosition(val perDay: java.math.BigDecimal) {
    CHOICE_1(java.math.BigDecimal("1.80")), CHOICE_2(java.math.BigDecimal("18.00")),
}

enum class AdKind(val isImage: Boolean, val censorship: Boolean) {
    NEWS(false, false), IMAGE(true, false), CENSOR_NEWS(false, true), CENSOR_IMAGE(true, true),
}

enum class AdStatus { PAY_CONFIRM, WAITING_DISPLAY, DISPLAYING, REJECTED, SUBMITTED, UNDER_REVIEW, APPROVED }

/** Ad classification: one charge per request, whatever the number of days. */
enum class AdClassification(val choice: Int, val price: java.math.BigDecimal) {
    CHOICE_1_30(1, java.math.BigDecimal("30.00")), CHOICE_1_300(1, java.math.BigDecimal("300.00")),
    CHOICE_2_15(2, java.math.BigDecimal("15.00")), CHOICE_2_120(2, java.math.BigDecimal("120.00")),
}

enum class AdSort { REQUEST, DISPLAY, VISITORS, PAID }

enum class ClassProductStatus { APPROVED, SUBMITTED, REJECTED }

enum class PreferentialType { RATE, POINTS }

enum class PreferentialReview { PENDING, APPROVED, REJECTED }

/** What the app shows: PENDING = Waiting request; APPROVED splits by date into Waiting display / Active / Ended. */
enum class PreferentialStatus { ACTIVE, WAITING_DISPLAY, WAITING_REQUEST, REJECTED, ENDED }

@Entity
@Table(name = "lowest_requests")
class LowestRequest(
    @Column(name = "shop_id") val shopId: Long,
    @Enumerated(EnumType.STRING) val position: LowestPosition,
    val days: Int,
    @Column(name = "start_day") val startDay: LocalDate,
    @Column(name = "end_day") val endDay: LocalDate,
    @Column(name = "product_nos") val productNos: String,
    val amount: BigDecimal,
    @Column(name = "requested_at") val requestedAt: Instant,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    /** The platform's review: PENDING until an admin approves or rejects it (with a reason). */
    @Enumerated(EnumType.STRING) var review: LowestReview = LowestReview.PENDING
    @Column(name = "reject_reason") var rejectReason: String? = null
    @Column(name = "decided_at") var decidedAt: Instant? = null
}

enum class LowestReview { PENDING, APPROVED, REJECTED }

@Entity
@Table(name = "ads")
class Ad(
    @Column(name = "shop_id") val shopId: Long,
    @Enumerated(EnumType.STRING) val kind: AdKind,
    var title: String,
    var content: String?,
    @Enumerated(EnumType.STRING) var status: AdStatus,
    @Column(name = "requested_at") val requestedAt: Instant,
    @Column(name = "display_from") var displayFrom: LocalDate,
    @Column(name = "display_to") var displayTo: LocalDate,
    @Column(name = "today_visitors") var todayVisitors: Int = 0,
    @Column(name = "total_visitors") var totalVisitors: Int = 0,
    /** The day [todayVisitors] counts; another day means 0 today. */
    @Column(name = "visitors_day") var visitorsDay: LocalDate? = null,
    var paid: BigDecimal = BigDecimal.ZERO,
    @Enumerated(EnumType.STRING) var classification: AdClassification? = null,
    @Column(name = "by_points") var byPoints: Boolean = false,
    @Column(name = "reject_reason") var rejectReason: String? = null,
    var description: String? = null,
    @Column(name = "with_contact") var withContact: Boolean = false,
    @Column(name = "with_images") var withImages: Boolean = false,
    @Column(name = "additional_info") var additionalInfo: String? = null,
    @Column(name = "contact_info") var contactInfo: String? = null,
    /** Approved picture shown by an image ad (`/api/shop/media/{key}`). */
    @Column(name = "image_url") var imageUrl: String? = null,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0
}

@Entity
@Table(name = "class_themes")
class ClassTheme(
    var name: String,
    var description: String,
    var icon: String,
    var position: Int = 0,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

@Entity
@Table(name = "classifications")
class Classification(
    @Column(name = "group_name") var groupName: String,
    var name: String,
    @Enumerated(EnumType.STRING) var kind: ProductKind,
    var position: Int = 0,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

@Embeddable
data class ThemeItemId(
    @Column(name = "theme_id") val themeId: Long = 0,
    @Column(name = "classification_id") val classificationId: Long = 0,
) : Serializable

@Entity
@Table(name = "class_theme_items")
class ClassThemeItem(
    @EmbeddedId val id: ThemeItemId,
    var position: Int = 0,
)

@Embeddable
data class ShopClassificationId(
    @Column(name = "shop_id") val shopId: Long = 0,
    @Column(name = "classification_id") val classificationId: Long = 0,
) : Serializable

@Entity
@Table(name = "shop_classifications")
class ShopClassification(
    @EmbeddedId val id: ShopClassificationId,
    @Column(name = "service_until") var serviceUntil: LocalDate,
)

@Entity
@Table(name = "classification_products")
class ClassificationProduct(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "classification_id") val classificationId: Long,
    @Column(name = "product_id") val productId: Long,
    @Enumerated(EnumType.STRING) var status: ClassProductStatus,
    @Column(name = "reject_reason") var rejectReason: String? = null,
    @Column(name = "added_at") val addedAt: Instant,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

@Entity
@Table(name = "bundles")
class Bundle(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "bundle_no") val bundleNo: String,
    var name: String,
    @Column(name = "in_use") var inUse: Boolean = true,
    @Column(name = "updated_at") var updatedAt: Instant,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true, fetch = FetchType.LAZY)
    @JoinColumn(name = "bundle_id", nullable = false)
    @OrderBy("position ASC, id ASC")
    var items: MutableList<BundleItem> = mutableListOf()
}

@Entity
@Table(name = "bundle_items")
class BundleItem(
    @Column(name = "product_id") val productId: Long,
    @Column(name = "item_count") var count: Int,
    var reduction: Int,
    var display: Boolean = true,
    var position: Int = 0,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

@Entity
@Table(name = "preferentials")
class Preferential(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "product_id") val productId: Long,
    @Enumerated(EnumType.STRING) @Column(name = "pref_type") var type: PreferentialType,
    var value: Int,
    @Column(name = "start_day") var startDay: LocalDate,
    @Column(name = "end_day") var endDay: LocalDate,
    @Enumerated(EnumType.STRING) var review: PreferentialReview = PreferentialReview.PENDING,
    @Column(name = "reject_reason") var rejectReason: String? = null,
    @Column(name = "added_at") var addedAt: Instant,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0

    fun status(today: LocalDate): PreferentialStatus = when (review) {
        PreferentialReview.PENDING -> PreferentialStatus.WAITING_REQUEST
        PreferentialReview.REJECTED -> PreferentialStatus.REJECTED
        PreferentialReview.APPROVED -> when {
            today.isBefore(startDay) -> PreferentialStatus.WAITING_DISPLAY
            today.isAfter(endDay) -> PreferentialStatus.ENDED
            else -> PreferentialStatus.ACTIVE
        }
    }
}

@Entity
@Table(name = "price_reductions")
class PriceReduction(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "product_id") val productId: Long,
    @Column(name = "reduced_price") var reducedPrice: BigDecimal,
    @Column(name = "start_day") val startDay: LocalDate,
    @Column(name = "end_day") val endDay: LocalDate,
    @Column(name = "created_at") val createdAt: Instant,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0
}

interface LowestRequestRepository : JpaRepository<LowestRequest, Long>, JpaSpecificationExecutor<LowestRequest>

interface AdRepository : JpaRepository<Ad, Long>, JpaSpecificationExecutor<Ad> {
    fun findByIdAndShopId(id: Long, shopId: Long): Ad?
    /** A shop's ads of one kind and status, newest first (Notice news: its approved censorship notices). */
    fun findByShopIdAndKindAndStatusOrderByIdDesc(shopId: Long, kind: AdKind, status: AdStatus): List<Ad>
}

interface ClassThemeRepository : JpaRepository<ClassTheme, Long>

interface ClassificationRepository : JpaRepository<Classification, Long>

interface ClassThemeItemRepository : JpaRepository<ClassThemeItem, ThemeItemId> {
    @Query("select i from ClassThemeItem i order by i.id.themeId, i.position")
    fun allOrdered(): List<ClassThemeItem>
}

interface ShopClassificationRepository : JpaRepository<ShopClassification, ShopClassificationId> {
    @Query("select s from ShopClassification s where s.id.shopId = :shopId")
    fun ofShop(@Param("shopId") shopId: Long): List<ShopClassification>
}

interface ClassificationProductRepository : JpaRepository<ClassificationProduct, Long>, JpaSpecificationExecutor<ClassificationProduct> {
    fun findByShopIdAndClassificationId(shopId: Long, classificationId: Long): List<ClassificationProduct>

    @Query("select c.classificationId as key, count(c) as count from ClassificationProduct c where c.shopId = :shopId group by c.classificationId")
    fun countByClassification(@Param("shopId") shopId: Long): List<IdCount>

    @Modifying
    @Query("delete from ClassificationProduct c where c.shopId = :shopId and c.classificationId = :classId and c.productId in :ids")
    fun remove(@Param("shopId") shopId: Long, @Param("classId") classId: Long, @Param("ids") ids: Collection<Long>): Int
}

interface IdCount {
    val key: Long
    val count: Long
}

interface BundleRepository : JpaRepository<Bundle, Long> {
    fun findByIdAndShopId(id: Long, shopId: Long): Bundle?

    @EntityGraph(attributePaths = ["items"])
    @Query("select distinct b from Bundle b where b.shopId = :shopId")
    fun allOfShop(@Param("shopId") shopId: Long): List<Bundle>

    @Query("select b.bundleNo from Bundle b where b.shopId = :shopId")
    fun numbers(@Param("shopId") shopId: Long): List<String>
}

interface PreferentialRepository : JpaRepository<Preferential, Long>, JpaSpecificationExecutor<Preferential> {
    fun findByShopId(shopId: Long): List<Preferential>
    fun findByProductIdIn(productIds: Collection<Long>): List<Preferential>
}

interface PriceReductionRepository : JpaRepository<PriceReduction, Long> {
    fun findByShopId(shopId: Long): List<PriceReduction>
    fun findByIdAndShopId(id: Long, shopId: Long): PriceReduction?

    @Query(
        "select count(r) from PriceReduction r where r.productId = :productId and r.endDay >= :start and r.startDay <= :end",
    )
    fun overlapping(@Param("productId") productId: Long, @Param("start") start: LocalDate, @Param("end") end: LocalDate): Long
}
