package com.healthplus.shop.domain

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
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

// Entities refer to each other by id; only owned children (variants, order items/events) are mapped as
// collections. That keeps list queries free of lazy proxies and N+1 selects.

@Entity
@Table(name = "shops")
class Shop(
    @Column(name = "owner_user_id", nullable = false) val ownerUserId: Long,
    var name: String,
    @Column(name = "owner_name") var ownerName: String,
    var phone: String,
    var address: String,
    var country: String = "China",
    var province: String? = null,
    var city: String? = null,
    var district: String? = null,
    var hours: String,
    var rating: BigDecimal = BigDecimal.ZERO,
    var balance: BigDecimal = BigDecimal.ZERO,
    @Column(name = "products_permitted") var productsPermitted: Int = 500,
    @Enumerated(EnumType.STRING) var status: ShopStatus = ShopStatus.ACTIVE,
    /** Foreign-currency wallet; [balance] is the RMB one. */
    @Column(name = "wallet_usd") var walletUsd: BigDecimal = BigDecimal.ZERO,
    @Column(name = "credit_level") var creditLevel: Int = 1,
    @Column(name = "credit_score") var creditScore: Int = 60,
    @Column(name = "credit_updated") var creditUpdated: LocalDate? = null,
    /** Days a trashed listing of the "Other" trash classification is kept. */
    @Column(name = "trash_other_days") var trashOtherDays: Int = 30,
    /** Set while the shop is stopped for orders left unprocessed (see ShopOperationService); null = running. */
    @Column(name = "operation_stopped_at") var operationStoppedAt: Instant? = null,
    /** Overdue orders when it was stopped. */
    @Column(name = "operation_stop_orders") var operationStopOrders: Int? = null,
    @Column(name = "operation_resumed_at") var operationResumedAt: Instant? = null,
    @Column(name = "created_at") val createdAt: Instant = Instant.now(),
    @Column(name = "updated_at") var updatedAt: Instant = Instant.now(),
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0
}

@Entity
@Table(name = "products")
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
@Table(name = "orders")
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

@Entity
@Table(name = "product_questions")
class ProductQuestion(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "product_name") val productName: String,
    @Column(name = "user_name") val userName: String,
    @Column(name = "user_age") val userAge: Int?,
    val content: String,
    @Enumerated(EnumType.STRING) var status: QuestionStatus,
    @Column(name = "asked_at") val askedAt: Instant = Instant.now(),
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
    /** The product asked about and the asker (null for questions from before shoppers could ask in the app). */
    @Column(name = "product_id") val productId: Long? = null,
    @Column(name = "user_id") val userId: Long? = null,
) {
    /** PENDING until an admin approves; the shop only sees APPROVED questions. */
    @Enumerated(EnumType.STRING) var review: MessageReview = MessageReview.APPROVED
    @Column(name = "reject_reason") var rejectReason: String? = null
    /** Users ↔ Company message created for the same ask, so admin can decide it there too. */
    @Column(name = "thread_message_id") var threadMessageId: Long? = null
    /** The shop's reply, shown to every shopper on the product's page. */
    var answer: String? = null
    @Column(name = "answered_by") var answeredBy: Long? = null
    @Column(name = "answered_at") var answeredAt: Instant? = null
}

@Entity
@Table(name = "shop_roles")
class ShopRole(
    @Column(name = "shop_id") val shopId: Long,
    @Column(name = "role_no") val roleNo: Long,
    @Enumerated(EnumType.STRING) val builtin: BuiltinRole? = null,
    var name: String,
    /** Comma-separated permission names (android domain/Employee.kt Permission). */
    var permissions: String,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    var permissionSet: Set<String>
        get() = permissions.split(',').filter { it.isNotBlank() }.toSet()
        set(value) { permissions = value.sorted().joinToString(",") }
}

@Entity
@Table(name = "staff")
class Staff(
    @Column(name = "shop_id") val shopId: Long,
    @Enumerated(EnumType.STRING) val kind: StaffKind,
    var name: String,
    var username: String,
    @Column(name = "role_no") var roleNo: Long,
    @Enumerated(EnumType.STRING) var status: StaffStatus = StaffStatus.ACTIVE,
    /** Comma-separated mobile numbers. */
    var phones: String,
    @Column(name = "password_hash") var passwordHash: String,
    var device: String? = null,
    @Enumerated(EnumType.STRING) @Column(name = "join_device") var joinDevice: JoinDevice? = null,
    @Column(name = "last_joined_at") var lastJoinedAt: Instant? = null,
    var deliveries: Int = 0,
    var score: BigDecimal = BigDecimal.ZERO,
    @Enumerated(EnumType.STRING) var affiliation: DelivererAffiliation = DelivererAffiliation.SHOP,
    @Column(name = "created_at") val createdAt: Instant = Instant.now(),
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0

    var phoneList: List<String>
        get() = phones.split(',').filter { it.isNotBlank() }
        set(value) { phones = value.joinToString(",") }
}

@Entity
@Table(name = "threads")
class SuggestionThread(
    @Column(name = "shop_id") val shopId: Long,
    @Enumerated(EnumType.STRING) val channel: ThreadChannel,
    @Enumerated(EnumType.STRING) var status: ThreadStatus,
    val title: String,
    /** The customer (USERS / PETITION) or "Administration Department" (ADMIN). */
    @Column(name = "counterpart_name") val counterpartName: String,
    @Enumerated(EnumType.STRING) @Column(name = "last_sender") var lastSender: MessageSender,
    /** Null = the shop itself ("Me"); Oracle stores '' as NULL. */
    @Column(name = "last_sender_name") var lastSenderName: String?,
    @Column(name = "last_at") var lastAt: Instant,
    var summary: String,
    @Column(name = "message_count") var messageCount: Int = 0,
    @Column(name = "created_at") val createdAt: Instant = Instant.now(),
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
) {
    @Version var version: Long = 0
}

@Entity
@Table(name = "thread_messages")
class ThreadMessage(
    @Column(name = "thread_id") val threadId: Long,
    @Column(name = "shop_id") val shopId: Long,
    @Enumerated(EnumType.STRING) val sender: MessageSender,
    /** Null = the shop itself ("Me"). */
    @Column(name = "sender_name") val senderName: String?,
    val body: String,
    @Enumerated(EnumType.STRING) var review: MessageReview,
    @Column(name = "reviewed_by") var reviewedBy: Long? = null,
    @Column(name = "reviewed_at") var reviewedAt: Instant? = null,
    @Column(name = "created_at") val createdAt: Instant = Instant.now(),
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

@Entity
@Table(name = "audit_log")
class AuditEntry(
    @Column(name = "actor_id") val actorId: Long?,
    @Column(name = "actor_roles") val actorRoles: String?,
    val action: String,
    @Column(name = "entity_type") val entityType: String,
    @Column(name = "entity_id") val entityId: String?,
    @Column(name = "shop_id") val shopId: Long?,
    val detail: String?,
    @Column(name = "request_id") val requestId: String?,
    /** The actor's name when written: the shop owner's or the staff member's (History shows it). */
    @Column(name = "actor_name") val actorName: String? = null,
    @Column(name = "created_at") val createdAt: Instant = Instant.now(),
    /** The event's id; a message delivered twice is written once. */
    @Column(name = "event_id") val eventId: String? = null,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)
