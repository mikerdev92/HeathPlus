package com.healthplus.warehouse.domain

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Id
import javax.persistence.Table
import javax.persistence.Version

// Tables of V1__create_warehouse_schema.sql (shops-service's V10 tables, moved here).

enum class ProductKind { VITAMIN, DEVICE, MASK, CARE, MEDICINE }

/** Stock history reasons, as products-service records them. */
enum class HistoryReason { REQUEST, PRODUCT_ADD, CANCEL, INVENTORY_UPGRADE, SUMMATION, ERROR }

/** A shop change waiting for, or decided by, the Administration Department. */
enum class MessageReview { PENDING, APPROVED, REJECTED }

enum class ReceiptStatus { PENDING, VERIFIED, REJECTED }

enum class ReturnStatus { PENDING, RESTOCKED, DISCARDED }

enum class ConsignorStatus { ACTIVE, DISABLED }

enum class ConsignRequestKind { INVENTORY, PRICE, PAYMENT }

enum class ConsignRequestStatus { PENDING, APPROVED, REJECTED, CANCELED }

enum class ConsignEntryKind { SALE, REFUND, PAYOUT }

/** Goods received; they count as stock once the warehouse has verified them (Product verification). */
@Entity
@Table(name = "stock_receipts")
class StockReceipt(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "product_id") val productId: Long,
    @Column(name = "product_name") val productName: String,
    val quantity: Int,
    @Column(name = "batch_no") val batchNo: String?,
    @Column(name = "expiry_date") val expiryDate: LocalDate?,
    val supplier: String?,
    val note: String?,
    @Enumerated(EnumType.STRING) var status: ReceiptStatus = ReceiptStatus.PENDING,
    @Column(name = "reject_reason") var rejectReason: String? = null,
    @Column(name = "created_by") val createdBy: Long?,
    @Column(name = "created_at") val createdAt: Instant,
    @Column(name = "decided_by") var decidedBy: Long? = null,
    @Column(name = "decided_at") var decidedAt: Instant? = null,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0
}

/** A canceled order's product waiting to be put back into stock or discarded (Return processing). */
@Entity
@Table(name = "order_returns")
class OrderReturn(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "order_id") val orderId: Long,
    @Column(name = "order_no") val orderNo: String,
    @Column(name = "product_id") val productId: Long?,
    @Column(name = "product_name") val productName: String,
    val quantity: Int,
    val reason: String?,
    @Enumerated(EnumType.STRING) var status: ReturnStatus = ReturnStatus.PENDING,
    var note: String? = null,
    @Column(name = "created_at") val createdAt: Instant,
    @Column(name = "decided_by") var decidedBy: Long? = null,
    @Column(name = "decided_at") var decidedAt: Instant? = null,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0
}

/** Someone whose goods the shop sells for a commission; [username] is their app account's Net ID. */
@Entity
@Table(name = "consignors")
class Consignor(
    @Column(name = "shop_id") val shopId: Long,
    val username: String,
    var name: String,
    var phone: String?,
    /** Percent of each sale the shop keeps. */
    @Column(name = "commission_rate") var commissionRate: BigDecimal,
    @Enumerated(EnumType.STRING) var status: ConsignorStatus = ConsignorStatus.ACTIVE,
    var note: String? = null,
    @Column(name = "created_at") val createdAt: Instant,
    @Column(name = "updated_at") var updatedAt: Instant,
    /** The app account with [username] as Net ID, once seen (notifications go to it). */
    @Column(name = "user_id") var userId: Long? = null,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0
}

@Entity
@Table(name = "consign_requests")
class ConsignRequest(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "consignor_id") val consignorId: Long,
    @Enumerated(EnumType.STRING) val kind: ConsignRequestKind,
    @Column(name = "product_id") val productId: Long?,
    @Column(name = "product_name") val productName: String?,
    /** INVENTORY: units to add (+) or withdraw (−). */
    val quantity: Int?,
    /** PRICE: the new sale price. */
    val price: BigDecimal?,
    /** PAYMENT: the amount to pay out. */
    val amount: BigDecimal?,
    val note: String?,
    @Enumerated(EnumType.STRING) var status: ConsignRequestStatus = ConsignRequestStatus.PENDING,
    @Column(name = "reject_reason") var rejectReason: String? = null,
    @Column(name = "created_at") val createdAt: Instant,
    @Column(name = "decided_by") var decidedBy: Long? = null,
    @Column(name = "decided_at") var decidedAt: Instant? = null,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0
}

@Entity
@Table(name = "consign_entries")
class ConsignEntry(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "consignor_id") val consignorId: Long,
    @Enumerated(EnumType.STRING) val kind: ConsignEntryKind,
    @Column(name = "order_no") val orderNo: String?,
    @Column(name = "product_id") val productId: Long?,
    @Column(name = "product_name") val productName: String?,
    val quantity: Int?,
    val amount: BigDecimal,
    val commission: BigDecimal,
    /**
     * What the consignor is owed by this entry: sale − commission; for a refund 0 (order canceled before delivery) or
     * −(amount − commission) (taken back after delivery); −amount for a payout.
     */
    val payable: BigDecimal,
    @Column(name = "request_id") val requestId: Long?,
    @Column(name = "created_at") val createdAt: Instant,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

interface StockReceiptRepository : JpaRepository<StockReceipt, Long>, JpaSpecificationExecutor<StockReceipt> {
    fun findByIdAndShopId(id: Long, shopId: Long): StockReceipt?
    fun countByShopIdAndStatus(shopId: Long, status: ReceiptStatus): Long
}

interface OrderReturnRepository : JpaRepository<OrderReturn, Long>, JpaSpecificationExecutor<OrderReturn> {
    fun findByIdAndShopId(id: Long, shopId: Long): OrderReturn?
    fun countByShopIdAndStatus(shopId: Long, status: ReturnStatus): Long
}

interface ConsignorRepository : JpaRepository<Consignor, Long>, JpaSpecificationExecutor<Consignor> {
    fun findByIdAndShopId(id: Long, shopId: Long): Consignor?
    fun findByShopIdOrderByName(shopId: Long): List<Consignor>
    fun existsByShopIdAndUsernameIgnoreCase(shopId: Long, username: String): Boolean
    fun findByUsernameIgnoreCase(username: String): List<Consignor>
}

interface ConsignRequestRepository : JpaRepository<ConsignRequest, Long>, JpaSpecificationExecutor<ConsignRequest> {
    fun findByIdAndShopId(id: Long, shopId: Long): ConsignRequest?

    fun existsByConsignorIdAndKindAndStatus(consignorId: Long, kind: ConsignRequestKind, status: ConsignRequestStatus): Boolean
}

interface ConsignEntryRepository : JpaRepository<ConsignEntry, Long>, JpaSpecificationExecutor<ConsignEntry> {
    @Query("select coalesce(sum(e.payable), 0) from ConsignEntry e where e.consignorId = :id")
    fun balance(@Param("id") consignorId: Long): BigDecimal

    @Query(
        "select e.consignorId as consignorId, e.kind as kind, count(e) as count, coalesce(sum(e.amount), 0) as amount, " +
            "coalesce(sum(e.commission), 0) as commission, coalesce(sum(e.payable), 0) as payable " +
            "from ConsignEntry e where e.shopId = :shopId and e.createdAt >= :from and e.createdAt < :to group by e.consignorId, e.kind",
    )
    fun totals(@Param("shopId") shopId: Long, @Param("from") from: Instant, @Param("to") to: Instant): List<ConsignTotal>

    @Query("select e.consignorId as id, coalesce(sum(e.payable), 0) as balance from ConsignEntry e where e.shopId = :shopId group by e.consignorId")
    fun balances(@Param("shopId") shopId: Long): List<ConsignBalance>
}

interface ConsignTotal {
    val consignorId: Long
    val kind: ConsignEntryKind
    val count: Long
    val amount: BigDecimal
    val commission: BigDecimal
    val payable: BigDecimal
}

interface ConsignBalance {
    val id: Long
    val balance: BigDecimal
}
