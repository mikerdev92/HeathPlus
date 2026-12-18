package com.healthplus.shop.domain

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

// Tables of V3__shop_features.sql. Lists kept in one column are comma-separated (see [csv] / [joinCsv]).

fun String?.csv(): List<String> = this.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
fun Collection<Any>.joinCsv(): String? = joinToString(",").ifEmpty { null }

@Entity
@Table(name = "bills")
class Bill(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "bill_no") var billNo: String,
    @Enumerated(EnumType.STRING) val kind: BillKind,
    @Enumerated(EnumType.STRING) var status: BillStatus,
    val amount: BigDecimal,
    @Column(name = "issued_at") val issuedAt: Instant,
    @Column(name = "due_date") val dueDate: LocalDate,
    @Column(name = "paid_at") var paidAt: Instant? = null,
    @Column(name = "confirmed_at") var confirmedAt: Instant? = null,
    @Enumerated(EnumType.STRING) @Column(name = "pay_method") var payMethod: BillPayMethod? = null,
    @Column(name = "source_type") val sourceType: String? = null,
    @Column(name = "source_id") val sourceId: Long? = null,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0
}

@Entity
@Table(name = "wallet_deposits")
class WalletDeposit(
    @Column(name = "shop_id") val shopId: Long,
    val amount: BigDecimal,
    @Enumerated(EnumType.STRING) val currency: Currency,
    @Enumerated(EnumType.STRING) val method: DepositMethod,
    val collateral: Boolean,
    @Enumerated(EnumType.STRING) var status: DepositStatus = DepositStatus.PENDING,
    @Column(name = "requested_at") val requestedAt: Instant,
    @Column(name = "decided_at") var decidedAt: Instant? = null,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0
}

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
)

@Entity
@Table(name = "min_price_requests")
class MinPriceRequest(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "product_id") val productId: Long,
    var price: BigDecimal,
    @Enumerated(EnumType.STRING) var status: PriceRequestStatus,
    var reason: String?,
    @Column(name = "reject_reason") var rejectReason: String? = null,
    @Column(name = "requested_at") var requestedAt: Instant,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0
}

@Entity
@Table(name = "photo_requests")
class PhotoRequest(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "request_no") var requestNo: String,
    @Enumerated(EnumType.STRING) var status: PhotoStatus,
    @Enumerated(EnumType.STRING) var kind: ProductKind,
    @Column(name = "product_count") var productCount: Int,
    var quantity: Int,
    var address: String,
    var building: String?,
    var way: String?,
    var note: String?,
    var contact: String,
    @Column(name = "expected_date") var expectedDate: LocalDate? = null,
    @Column(name = "requested_at") val requestedAt: Instant,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0
}

@Entity
@Table(name = "trash_classes")
class TrashClass(
    @Column(name = "shop_id") val shopId: Long,
    var name: String,
    var days: Int,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

@Entity
@Table(name = "shop_notices")
class ShopNotice(
    @Column(name = "shop_id") val shopId: Long,
    val image: Boolean,
    var title: String,
    var content: String,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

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

@Entity
@Table(name = "score_entries")
class ScoreEntry(
    @Column(name = "shop_id") val shopId: Long,
    @Enumerated(EnumType.STRING) val reason: ScoreReason,
    val product: String,
    @Column(name = "order_no") val orderNo: String,
    val amount: BigDecimal,
    val points: Int,
    val total: Int,
    @Column(name = "created_at") val createdAt: Instant,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

@Entity
@Table(name = "delivery_settings")
class DeliverySettingsRow(
    @Id @Column(name = "shop_id") val shopId: Long,
    @Enumerated(EnumType.STRING) var currency: Currency,
    /** Comma-separated region names. */
    var regions: String?,
    @Column(name = "normal_fee") var normalFee: BigDecimal,
    @Column(name = "normal_company") var normalCompany: BigDecimal?,
    @Enumerated(EnumType.STRING) @Column(name = "normal_days") var normalDays: DeliveryTime,
    @Column(name = "normal_by") var normalBy: String,
    @Column(name = "out_fee") var outFee: BigDecimal?,
    @Column(name = "use_paid") var usePaid: Boolean,
    @Column(name = "paid_fee") var paidFee: BigDecimal,
    @Column(name = "paid_company") var paidCompany: BigDecimal?,
    @Enumerated(EnumType.STRING) @Column(name = "paid_days") var paidDays: DeliveryTime,
    @Column(name = "paid_by") var paidBy: String,
    @Enumerated(EnumType.STRING) @Column(name = "free_shipping") var freeShipping: FreeShipping,
    @Column(name = "free_from") var freeFrom: BigDecimal?,
    @Column(name = "updated_at") var updatedAt: Instant,
) {
    @Version var version: Long = 0
}

@Entity
@Table(name = "delivery_regions")
class DeliveryRegion(
    @Column(name = "shop_id") val shopId: Long,
    var name: String,
    var places: String,
    @Column(name = "normal_fee") var normalFee: BigDecimal,
    @Column(name = "normal_company") var normalCompany: BigDecimal?,
    @Enumerated(EnumType.STRING) @Column(name = "normal_days") var normalDays: DeliveryTime,
    @Column(name = "normal_by") var normalBy: String,
    @Column(name = "paid_fee") var paidFee: BigDecimal?,
    @Column(name = "paid_company") var paidCompany: BigDecimal?,
    @Enumerated(EnumType.STRING) @Column(name = "paid_days") var paidDays: DeliveryTime?,
    @Column(name = "paid_by") var paidBy: String?,
    @Column(name = "no_delivery") var noDelivery: Boolean,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0
}

@Entity
@Table(name = "management_info")
class ManagementInfoRow(
    @Id @Column(name = "shop_id") val shopId: Long,
    @Column(name = "product_kinds") var productKinds: String?,
    @Column(name = "custom_types") var customTypes: String?,
    @Column(name = "selected_custom") var selectedCustom: String?,
    @Enumerated(EnumType.STRING) var currency: CurrencySetting,
    @Column(name = "contact_numbers") var contactNumbers: String?,
    @Column(name = "order_statuses") var orderStatuses: String?,
    @Column(name = "pay_methods") var payMethods: String?,
    @Column(name = "max_inventory") var maxInventory: Long?,
    @Column(name = "price_discussion") var priceDiscussion: Boolean,
    @Column(name = "exceed_capacity") var exceedCapacity: Boolean,
    @Column(name = "storage_managed") var storageManaged: Boolean,
    @Column(name = "returns_managed") var returnsManaged: Boolean,
    @Column(name = "updated_at") var updatedAt: Instant,
) {
    @Version var version: Long = 0

    /** Orders go out for delivery only once packed (Order processing → Packing). */
    @Column(name = "packing_required") var packingRequired: Boolean = false
}

@Entity
@Table(name = "faq_items")
class FaqItem(
    @Enumerated(EnumType.STRING) @Column(name = "faq_type") var type: FaqType,
    var question: String,
    var answer: String,
    @Enumerated(EnumType.STRING) var link: FaqLink,
    var position: Int = 0,
    @Column(name = "updated_at") var updatedAt: Instant,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0
}
