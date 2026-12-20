package com.healthplus.statistics.domain

import org.hibernate.annotations.Immutable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Id
import javax.persistence.Table

/** Copy of shops-service's shop (only what the statistics read); written by ShopReplica. */
@Entity
@Table(name = "shops")
@Immutable
class Shop(
    @Id val id: Long,
    @Column(name = "owner_user_id") val ownerUserId: Long,
    val name: String,
    @Enumerated(EnumType.STRING) val status: ShopStatus,
    val country: String?,
    val province: String?,
    val city: String?,
    val district: String?,
    @Column(name = "credit_level") val creditLevel: Int,
    @Column(name = "credit_score") val creditScore: Int,
    @Column(name = "credit_updated") val creditUpdated: LocalDate?,
    @Column(name = "created_at") val createdAt: Instant,
)

/** Copy of products-service's product (no variants or pictures); written by ProductReplica. */
@Entity
@Table(name = "products")
@Immutable
class Product(
    @Id val id: Long,
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "product_no") val productNo: String,
    val name: String,
    val description: String?,
    @Enumerated(EnumType.STRING) val kind: ProductKind,
    @Column(name = "image_url") val imageUrl: String?,
    @Enumerated(EnumType.STRING) @Column(name = "review_status") val reviewStatus: ReviewStatus?,
    @Enumerated(EnumType.STRING) @Column(name = "listing_status") val listingStatus: ListingStatus?,
    val price: BigDecimal?,
    @Column(name = "min_price") val minPrice: BigDecimal?,
    @Column(name = "cost_price") val costPrice: BigDecimal?,
    val stock: Int?,
    val sales: Int,
    @Column(name = "inventory_id") val inventoryId: String,
    @Enumerated(EnumType.STRING) val currency: Currency,
    @Column(name = "price_no") val priceNo: String?,
    @Column(name = "price_approval_no") val priceApprovalNo: String?,
    @Column(name = "price_approval_date") val priceApprovalDate: LocalDate?,
    val recommended: Boolean,
    @Column(name = "ban_reason") val banReason: String?,
    @Column(name = "reject_reason") val rejectReason: String?,
    @Column(name = "scheduled_shipment") val scheduledShipment: Boolean,
    @Column(name = "trash_class_id") val trashClassId: Long?,
    val hints: String?,
    @Column(name = "submitted_at") val submittedAt: Instant,
    @Column(name = "approved_at") val approvedAt: Instant?,
)

interface ShopRepository : JpaRepository<Shop, Long>

interface ProductRepository : JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {
    fun findByIdAndShopId(id: Long, shopId: Long): Product?
}
