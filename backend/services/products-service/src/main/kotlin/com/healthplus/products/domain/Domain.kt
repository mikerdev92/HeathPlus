package com.healthplus.products.domain

import com.healthplus.kit.KeyCount
import java.io.Serializable
import java.math.BigDecimal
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
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

// Copied from shops-service with the move; products-service owns these tables now.

@Entity
@Table(name = "products")
@javax.persistence.EntityListeners(com.healthplus.products.sync.ProductListener::class)
class Product(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "product_no") val productNo: String,
    var name: String,
    /** Null when empty (Oracle stores '' as NULL). */
    var description: String?,
    @Enumerated(EnumType.STRING) var kind: ProductKind,
    @Column(name = "image_url") var imageUrl: String? = null,
    @Enumerated(EnumType.STRING) @Column(name = "review_status") var reviewStatus: ReviewStatus? = null,
    @Enumerated(EnumType.STRING) @Column(name = "listing_status") var listingStatus: ListingStatus? = null,
    var price: BigDecimal? = null,
    @Column(name = "min_price") var minPrice: BigDecimal? = null,
    var stock: Int? = null,
    var sales: Int = 0,
    @Column(name = "inventory_id") val inventoryId: String,
    @Enumerated(EnumType.STRING) var currency: Currency = Currency.RMB,
    @Column(name = "price_no") var priceNo: String? = null,
    @Column(name = "price_approval_no") var priceApprovalNo: String? = null,
    @Column(name = "price_approval_date") var priceApprovalDate: LocalDate? = null,
    @Column(name = "additional_info") var additionalInfo: String? = null,
    var recommended: Boolean = false,
    @Column(name = "no_duplication") var noDuplication: Boolean = false,
    @Column(name = "collateral_date") var collateralDate: LocalDate? = null,
    @Column(name = "min_buy_count") var minBuyCount: Int = 1,
    @Column(name = "search_words") var searchWords: String? = null,
    @Column(name = "ban_reason") var banReason: String? = null,
    @Column(name = "reject_reason") var rejectReason: String? = null,
    @Column(name = "scheduled_shipment") var scheduledShipment: Boolean = false,
    @Column(name = "cost_price") var costPrice: BigDecimal? = null,
    /** Trash classification; null = "Other". */
    @Column(name = "trash_class_id") var trashClassId: Long? = null,
    /** The catalogue product this one was duplicated from (Product duplication), if any. */
    @Column(name = "duplicated_from") val duplicatedFrom: Long? = null,
    /** The consignor whose goods this listing is (Consignment); null = the shop's own. */
    @Column(name = "consignor_id") var consignorId: Long? = null,
    @Column(name = "submitted_at") var submittedAt: Instant = Instant.now(),
    @Column(name = "approved_at") var approvedAt: Instant? = null,
    @Column(name = "created_at") val createdAt: Instant = Instant.now(),
    @Column(name = "updated_at") var updatedAt: Instant = Instant.now(),
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0

    /** Hints customers see on the product (Manage hints), one per line; null = none. */
    @Column(name = "hints") var hints: String? = null
    /** The details and price as they were before the last edit (JSON), and when that edit was; Reset puts them back. */
    @Column(name = "edit_backup") var editBackup: String? = null
    @Column(name = "edit_backup_at") var editBackupAt: Instant? = null

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true, fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", nullable = false)
    @OrderBy("position ASC, id ASC")
    var variants: MutableList<ProductVariant> = mutableListOf()
}

@Entity
@Table(name = "product_variants")
class ProductVariant(
    var spec: String,
    var swatch: Long? = null,
    var price: BigDecimal? = null,
    var stock: Int? = null,
    var position: Int = 0,
    @Column(name = "inventory_id") var inventoryId: String = "",
    @Column(name = "image_url") var imageUrl: String? = null,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

@Entity
@Table(name = "inventory_changes")
@javax.persistence.EntityListeners(com.healthplus.products.sync.InventoryHistoryListener::class)
class InventoryChange(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "product_id") val productId: Long,
    @Column(name = "before_qty") val beforeQty: Int?,
    @Column(name = "after_qty") val afterQty: Int,
    @Enumerated(EnumType.STRING) val reason: HistoryReason,
    val note: String? = null,
    @Column(name = "created_at") val createdAt: Instant = Instant.now(),
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

@Entity
@Table(name = "price_changes")
@javax.persistence.EntityListeners(com.healthplus.products.sync.PriceHistoryListener::class)
class PriceChange(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "product_id") val productId: Long,
    @Column(name = "before_price") val beforePrice: BigDecimal?,
    @Column(name = "after_price") val afterPrice: BigDecimal,
    @Enumerated(EnumType.STRING) val reason: HistoryReason,
    val note: String? = null,
    @Column(name = "created_at") val createdAt: Instant = Instant.now(),
    /** PRICE (the sale price) or MIN_PRICE (the platform's minimum price). */
    @Enumerated(EnumType.STRING) val kind: PriceKind = PriceKind.PRICE,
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
    /** Who takes the photos: set when the Administration Department accepts the request. */
    @Column(name = "photographer_name") var photographerName: String? = null,
    @Column(name = "photographer_phone") var photographerPhone: String? = null,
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


interface ProductRepository : JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {
    fun findByIdAndShopId(id: Long, shopId: Long): Product?

    @Query("select p.id from Product p where p.shopId = :shopId order by p.id")
    fun findIdsByShopId(@Param("shopId") shopId: Long): List<Long>

    /** Files: the products showing this picture. */
    fun findByShopIdAndImageUrl(shopId: Long, imageUrl: String): List<Product>

    /** Units in stock over the shop's listings (Warehouse). */
    @Query("select coalesce(sum(p.stock), 0) from Product p where p.shopId = :shopId and p.listingStatus is not null")
    fun stockUnits(@Param("shopId") shopId: Long): Long

    @EntityGraph(attributePaths = ["variants"])
    @Query("select p from Product p where p.id in :ids")
    fun findWithVariants(@Param("ids") ids: Collection<Long>): List<Product>

    @Query(
        "select p.listingStatus as key, count(p) as count from Product p " +
            "where p.shopId = :shopId and p.listingStatus is not null group by p.listingStatus",
    )
    fun countListings(@Param("shopId") shopId: Long): List<KeyCount>

    @Query(
        "select p.reviewStatus as key, count(p) as count from Product p " +
            "where p.shopId = :shopId and p.reviewStatus is not null group by p.reviewStatus",
    )
    fun countSubmissions(@Param("shopId") shopId: Long): List<KeyCount>

    @Query("select count(p) from Product p where p.shopId = :shopId and p.listingStatus = 'SELLING'")
    fun countSelling(@Param("shopId") shopId: Long): Long

    @Query(
        "select count(p) from Product p where p.shopId = :shopId and p.listingStatus = 'SELLING' " +
            "and p.stock is not null and p.stock > 0 and p.stock <= :threshold",
    )
    fun countLowStock(@Param("shopId") shopId: Long, @Param("threshold") threshold: Int): Long

    @Query("select count(p) from Product p where p.shopId = :shopId and p.listingStatus = 'SELLING' and p.stock = 0")
    fun countOutOfStock(@Param("shopId") shopId: Long): Long

    @Query("select coalesce(max(p.id), 0) from Product p where p.shopId = :shopId")
    fun maxId(@Param("shopId") shopId: Long): Long

    @Query("select p.reviewStatus as key, count(p) as count from Product p where p.reviewStatus is not null group by p.reviewStatus")
    fun countAllSubmissions(): List<KeyCount>

    @Query("select p.listingStatus as key, count(p) as count from Product p where p.listingStatus is not null group by p.listingStatus")
    fun countAllListings(): List<KeyCount>

    @Query("select p.reviewStatus as key, count(p) as count from Product p where p.shopId = :shopId and p.reviewStatus is not null group by p.reviewStatus")
    fun countSubmissionsOf(@Param("shopId") shopId: Long): List<KeyCount>

    @Query("select p.listingStatus as key, count(p) as count from Product p where p.shopId = :shopId and p.listingStatus is not null group by p.listingStatus")
    fun countListingsOf(@Param("shopId") shopId: Long): List<KeyCount>
}

interface InventoryChangeRepository : JpaRepository<InventoryChange, Long>, JpaSpecificationExecutor<InventoryChange>

interface PriceChangeRepository : JpaRepository<PriceChange, Long>, JpaSpecificationExecutor<PriceChange>

interface MinPriceRequestRepository : JpaRepository<MinPriceRequest, Long>, JpaSpecificationExecutor<MinPriceRequest> {
    fun findByShopId(shopId: Long): List<MinPriceRequest>
    fun findByProductId(productId: Long): MinPriceRequest?
}

interface PhotoRequestRepository : JpaRepository<PhotoRequest, Long>, JpaSpecificationExecutor<PhotoRequest> {
    fun findByIdAndShopId(id: Long, shopId: Long): PhotoRequest?

    @Query("select p.status as key, count(p) as count from PhotoRequest p where p.shopId = :shopId group by p.status")
    fun countByStatus(@Param("shopId") shopId: Long): List<KeyCount>
}

interface TrashClassRepository : JpaRepository<TrashClass, Long> {
    fun findByShopIdOrderById(shopId: Long): List<TrashClass>
    fun findByIdAndShopId(id: Long, shopId: Long): TrashClass?
    fun existsByShopIdAndNameIgnoreCase(shopId: Long, name: String): Boolean
}

@Entity
@Table(name = "product_moves")
class ProductMove(
    val ref: String,
    @javax.persistence.Lob val lines: String,
    var undone: Boolean = false,
    @Column(name = "created_at") val createdAt: Instant,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

interface ProductMoveRepository : JpaRepository<ProductMove, Long> {
    fun findByRef(ref: String): ProductMove?
}

@Entity
@Table(name = "outbox_events")
class OutboxEvent(
    @Column(name = "event_id") val eventId: String,
    @Column(name = "event_type") val eventType: String,
    @javax.persistence.Lob val body: String,
    @Column(name = "created_at") val createdAt: Instant,
    @Column(name = "sent_at") var sentAt: Instant? = null,
    var attempts: Int = 0,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

interface OutboxRepository : JpaRepository<OutboxEvent, Long> {
    fun findTop100BySentAtIsNullAndEventTypeInOrderByIdAsc(types: Collection<String>): List<OutboxEvent>
}

/** Days a listing in Trash under "Other" is kept, per shop (no row = [DEFAULT_DAYS]). */
@Entity
@Table(name = "trash_settings")
class TrashSetting(
    @Id @Column(name = "shop_id") val shopId: Long,
    @Column(name = "other_days") var otherDays: Int,
) {
    companion object {
        const val DEFAULT_DAYS = 30
    }
}

interface TrashSettingRepository : JpaRepository<TrashSetting, Long>
