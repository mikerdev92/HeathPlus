package com.healthplus.shops.domain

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

// Tables of V3__shop_features.sql (ads, classifications and promotions are promotion-service's now). Lists kept in one column are comma-separated (see [csv] / [joinCsv]).

fun String?.csv(): List<String> = this.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
fun Collection<Any>.joinCsv(): String? = joinToString(",").ifEmpty { null }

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
