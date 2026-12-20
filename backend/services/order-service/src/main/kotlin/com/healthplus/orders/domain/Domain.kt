package com.healthplus.orders.domain

import com.healthplus.kit.KeyCount
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.math.BigDecimal
import java.time.Instant
import javax.persistence.CascadeType
import javax.persistence.Column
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

// Orders, their items and history, refunds, buyers' return requests and reviews: this service's tables (moved from
// shops-service, which keeps a read copy). Shops, products and staff are referred to by id.

@Entity
@Table(name = "orders")
@javax.persistence.EntityListeners(com.healthplus.orders.sync.OrderListener::class)
class Order(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "order_no") val orderNo: String,
    @Enumerated(EnumType.STRING) var status: OrderStatus,
    /** Comma-separated [OrderBadge] names. */
    var badges: String? = null,
    @Column(name = "client_name") var clientName: String,
    @Column(name = "contact_name") var contactName: String,
    @Column(name = "contact_phone") var contactPhone: String,
    @Column(name = "contact_phone2") var contactPhone2: String? = null,
    var address: String,
    var country: String = "China",
    var province: String? = null,
    var city: String? = null,
    var district: String? = null,
    var building: String? = null,
    @Column(name = "admin_info") var adminInfo: String? = null,
    @Column(name = "additional_info") var additionalInfo: String? = null,
    var reason: String? = null,
    @Enumerated(EnumType.STRING) @Column(name = "payment_method") var paymentMethod: PaymentMethod,
    var paid: Boolean = false,
    @Enumerated(EnumType.STRING) @Column(name = "delivery_method") var deliveryMethod: DeliveryMethod,
    @Column(name = "sales_price") var salesPrice: BigDecimal,
    @Column(name = "delivery_fee") var deliveryFee: BigDecimal = BigDecimal.ZERO,
    @Column(name = "item_count") var itemCount: Int,
    @Column(name = "has_preferential") var hasPreferential: Boolean = false,
    @Column(name = "has_bundle") var hasBundle: Boolean = false,
    @Column(name = "created_at") val createdAt: Instant = Instant.now(),
    @Column(name = "updated_at") var updatedAt: Instant = Instant.now(),
    @Column(name = "accepted_at") var acceptedAt: Instant? = null,
    @Column(name = "delivery_request_at") var deliveryRequestAt: Instant,
    @Column(name = "arrived_at") var arrivedAt: Instant? = null,
    @Column(name = "canceled_at") var canceledAt: Instant? = null,
    @Enumerated(EnumType.STRING) var currency: Currency = Currency.RMB,
    @Column(name = "deliverer_id") var delivererId: Long? = null,
    var region: String? = null,
    @Column(name = "client_username") var clientUsername: String? = null,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0

    /** The app user (buyer) who placed the order in the store; null for orders from elsewhere. */
    @Column(name = "buyer_user_id") var buyerUserId: Long? = null

    /** When the buyer reviewed the order (its items' reviews are in feedback). */
    @Column(name = "reviewed_at") var reviewedAt: Instant? = null

    /** Order processing: the document's last print and how many times; packing; shipped together; refunds after delivery. */
    @Column(name = "printed_at") var printedAt: Instant? = null
    @Column(name = "print_count") var printCount: Int = 0
    @Column(name = "packed_at") var packedAt: Instant? = null
    @Column(name = "packed_by") var packedBy: String? = null
    @Column(name = "shipment_no") var shipmentNo: String? = null
    @Column(name = "refunded_amount") var refundedAmount: BigDecimal = BigDecimal.ZERO

    /** The deliverer's name when assigned (kept: the staff member may later leave); see [delivererId]. */
    @Column(name = "deliverer_name") var delivererName: String? = null
    /** Total shipping cost: what delivering this order cost the shop (set on delivery from the settings, editable). */
    @Column(name = "shipping_cost") var shippingCost: BigDecimal? = null

    /** True once the real cost was entered (Total shipping cost); false while it is the settings' fee. */
    @Column(name = "shipping_cost_entered") var shippingCostEntered: Boolean = false

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true, fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    @OrderBy("id ASC")
    var items: MutableList<OrderItem> = mutableListOf()

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true, fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    @OrderBy("createdAt ASC, id ASC")
    var events: MutableList<OrderEvent> = mutableListOf()

    var badgeSet: Set<OrderBadge>
        get() = badges.orEmpty().split(',').filter { it.isNotBlank() }.map { OrderBadge.valueOf(it) }.toSet()
        set(value) { badges = value.sortedBy { it.ordinal }.joinToString(",").ifEmpty { null } }

    val total: BigDecimal get() = salesPrice + deliveryFee
}

@Entity
@Table(name = "order_items")
class OrderItem(
    @Column(name = "product_id") val productId: Long?,
    @Column(name = "product_no") val productNo: String,
    @Column(name = "product_name") val productName: String,
    @Enumerated(EnumType.STRING) val kind: ProductKind,
    @Column(name = "inventory_id") val inventoryId: String,
    var quantity: Int,
    @Column(name = "unit_price") var unitPrice: BigDecimal,
    val preferential: Boolean = false,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    /** Taken back after delivery (Returns). */
    @Column(name = "returned_quantity") var returnedQuantity: Int = 0
}

@Entity
@Table(name = "order_events")
class OrderEvent(
    @Enumerated(EnumType.STRING) @Column(name = "event_type") val type: OrderEventType,
    val note: String? = null,
    @Column(name = "created_at") val createdAt: Instant = Instant.now(),
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

@Entity
@Table(name = "feedback")
@javax.persistence.EntityListeners(com.healthplus.orders.sync.FeedbackListener::class)
class Feedback(
    @Column(name = "shop_id") val shopId: Long,
    @Enumerated(EnumType.STRING) val source: FeedbackSource,
    @Column(name = "product_id") val productId: Long?,
    @Column(name = "product_no") val productNo: String,
    @Column(name = "product_name") val productName: String,
    @Enumerated(EnumType.STRING) val kind: ProductKind,
    @Column(name = "order_no") val orderNo: String,
    @Column(name = "user_name") val userName: String,
    val rating: Int,
    @Column(name = "explain_score") val explainScore: Int,
    @Column(name = "price_score") val priceScore: Int,
    @Column(name = "delivery_score") val deliveryScore: Int,
    val content: String,
    val photos: Int = 0,
    @Column(name = "paid_price") val paidPrice: BigDecimal,
    @Enumerated(EnumType.STRING) var status: FeedbackStatus,
    @Column(name = "reject_reason") var rejectReason: String? = null,
    @Column(name = "created_at") val createdAt: Instant = Instant.now(),
    @Column(name = "moderated_at") var moderatedAt: Instant? = null,
    @Column(name = "moderated_by") var moderatedBy: Long? = null,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)


/** Products of a delivered order taken back, with the refund. [held]: the goods wait in the Warehouse's Return processing. */
@Entity
@Table(name = "order_refunds")
@javax.persistence.EntityListeners(com.healthplus.orders.sync.RefundListener::class)
class OrderRefund(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "order_id") val orderId: Long,
    @Column(name = "order_no") val orderNo: String,
    /** "Vitamin C ×2, Fish oil ×1" */
    val items: String,
    val quantity: Int,
    val amount: BigDecimal,
    val reason: String,
    val held: Boolean,
    @Column(name = "created_by") val createdBy: String?,
    @Column(name = "created_at") val createdAt: Instant,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)


enum class ReturnRequestStatus { PENDING, APPROVED, REJECTED, WITHDRAWN }

/**
 * A shopper asking to send products of a delivered order back. The shop approves it by taking the products back
 * (Order processing → Returns, which refunds) or rejects it with a note.
 */
@Entity
@Table(name = "return_requests")
@javax.persistence.EntityListeners(com.healthplus.orders.sync.ReturnRequestListener::class)
class ReturnRequestRow(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "order_id") val orderId: Long,
    @Column(name = "user_id") val userId: Long,
    /** "itemId:quantity,itemId:quantity" */
    val lines: String,
    /** "Vitamin C ×2, Fish oil ×1" */
    val items: String,
    val amount: BigDecimal,
    val reason: String,
    @Enumerated(EnumType.STRING) var status: ReturnRequestStatus,
    @Column(name = "created_at") val createdAt: Instant,
    @Column(name = "shop_note") var shopNote: String? = null,
    @Column(name = "decided_at") var decidedAt: Instant? = null,
    @Column(name = "decided_by") var decidedBy: String? = null,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    /** Order item id → quantity. */
    fun lineMap(): Map<Long, Int> = lines.split(',').filter { it.isNotBlank() }.associate { l ->
        val (id, q) = l.split(':')
        id.toLong() to q.toInt()
    }
}


interface OrderRepository : JpaRepository<Order, Long>, JpaSpecificationExecutor<Order> {
    fun findByIdAndShopId(id: Long, shopId: Long): Order?

    fun findByShopIdAndShipmentNo(shopId: Long, shipmentNo: String): List<Order>

    @EntityGraph(attributePaths = ["items"])
    @Query("select distinct o from Order o where o.id in :ids")
    fun findWithItems(@Param("ids") ids: Collection<Long>): List<Order>

    @Query("select o.status as key, count(o) as count from Order o where o.shopId = :shopId group by o.status")
    fun countByStatus(@Param("shopId") shopId: Long): List<KeyCount>

    @Query("select o.status as key, count(o) as count from Order o group by o.status")
    fun countAllByStatus(): List<KeyCount>
}

interface FeedbackRepository : JpaRepository<Feedback, Long>, JpaSpecificationExecutor<Feedback> {
    @Query("select f.status as key, count(f) as count from Feedback f group by f.status")
    fun countAllByStatus(): List<KeyCount>

    @Query("select f.status as key, count(f) as count from Feedback f where f.shopId = :shopId group by f.status")
    fun countByStatusOf(@Param("shopId") shopId: Long): List<KeyCount>

    /** Average rating and count of approved product reviews, per product (the store's product cards). */
    @Query(
        "select f.productId as productId, avg(f.rating) as average, count(f) as total from Feedback f " +
            "where f.productId in :ids and f.status = com.healthplus.orders.domain.FeedbackStatus.APPROVED " +
            "and f.source = com.healthplus.orders.domain.FeedbackSource.PRODUCT group by f.productId",
    )
    fun ratings(@Param("ids") ids: Collection<Long>): List<RatingRow>

    @Query(
        "select f from Feedback f where f.productId = :id and f.status = com.healthplus.orders.domain.FeedbackStatus.APPROVED " +
            "and f.source = com.healthplus.orders.domain.FeedbackSource.PRODUCT order by f.createdAt desc, f.id desc",
    )
    fun latest(@Param("id") productId: Long, pageable: org.springframework.data.domain.Pageable): List<Feedback>
}

interface ReturnRequestRepository : JpaRepository<ReturnRequestRow, Long> {
    fun findFirstByOrderIdOrderByCreatedAtDescIdDesc(orderId: Long): ReturnRequestRow?
    fun findByOrderIdInAndStatus(orderIds: Collection<Long>, status: ReturnRequestStatus): List<ReturnRequestRow>
    fun findFirstByOrderIdAndStatus(orderId: Long, status: ReturnRequestStatus): ReturnRequestRow?
    fun countByShopIdAndStatus(shopId: Long, status: ReturnRequestStatus): Long
}

interface OrderRefundRepository : JpaRepository<OrderRefund, Long>, JpaSpecificationExecutor<OrderRefund>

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

interface RatingRow {
    val productId: Long
    val average: Double?
    val total: Long
}
