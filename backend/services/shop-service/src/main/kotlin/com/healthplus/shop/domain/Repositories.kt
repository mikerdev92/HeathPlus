package com.healthplus.shop.domain

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant

/** A (key, count) row of a GROUP BY query, used for tab counts. */
interface KeyCount {
    val key: String?
    val count: Long
}

interface ShopRepository : JpaRepository<Shop, Long>, JpaSpecificationExecutor<Shop> {
    fun findByOwnerUserId(ownerUserId: Long): Shop?
    fun findByOwnerUserIdIn(ownerUserIds: Collection<Long>): List<Shop>

    /** Stops a running, active shop; 0 when another instance already did, or the shop is not active. */
    @org.springframework.data.jpa.repository.Modifying
    @Query(
        "update Shop s set s.operationStoppedAt = :now, s.operationStopOrders = :orders " +
            "where s.id = :id and s.operationStoppedAt is null and s.status = com.healthplus.shop.domain.ShopStatus.ACTIVE",
    )
    fun stopOperation(@Param("id") id: Long, @Param("now") now: Instant, @Param("orders") orders: Int): Int
}

interface ProductRepository : JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {
    fun findByIdAndShopId(id: Long, shopId: Long): Product?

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

interface OrderRepository : JpaRepository<Order, Long>, JpaSpecificationExecutor<Order> {
    fun findByIdAndShopId(id: Long, shopId: Long): Order?

    fun findByShopIdAndShipmentNo(shopId: Long, shipmentNo: String): List<Order>

    /** Orders still waiting to be accepted (Not processed or Paid) that were placed before [before]. */
    @Query(
        "select count(o) from Order o where o.shopId = :shopId and o.status in :statuses and o.acceptedAt is null " +
            "and o.createdAt < :before",
    )
    fun countWaitingSince(@Param("shopId") shopId: Long, @Param("statuses") statuses: Collection<OrderStatus>, @Param("before") before: Instant): Long

    /** Shops with orders waiting to be accepted since before [before], and how many. */
    @Query(
        "select o.shopId as key, count(o) as count from Order o where o.status in :statuses and o.acceptedAt is null " +
            "and o.createdAt < :before group by o.shopId",
    )
    fun shopsWaitingSince(@Param("statuses") statuses: Collection<OrderStatus>, @Param("before") before: Instant): List<IdCount>

    @EntityGraph(attributePaths = ["items"])
    @Query("select distinct o from Order o where o.id in :ids")
    fun findWithItems(@Param("ids") ids: Collection<Long>): List<Order>

    @Query("select o.status as key, count(o) as count from Order o where o.shopId = :shopId group by o.status")
    fun countByStatus(@Param("shopId") shopId: Long): List<KeyCount>

    @Query("select o.status as key, count(o) as count from Order o group by o.status")
    fun countAllByStatus(): List<KeyCount>

    /** Orders created in [from, to) — the Home charts bucket them. Only the columns the charts need. */
    @Query(
        "select o.createdAt as createdAt, o.arrivedAt as arrivedAt, o.canceledAt as canceledAt, o.itemCount as itemCount, " +
            "o.salesPrice as salesPrice, o.deliveryFee as deliveryFee, o.status as status, o.paid as paid " +
            "from Order o where o.shopId = :shopId and o.createdAt >= :from and o.createdAt < :to",
    )
    fun chartRows(@Param("shopId") shopId: Long, @Param("from") from: Instant, @Param("to") to: Instant): List<OrderChartRow>

    @Query(
        "select o.createdAt as createdAt, o.arrivedAt as arrivedAt, o.canceledAt as canceledAt, o.itemCount as itemCount, " +
            "o.salesPrice as salesPrice, o.deliveryFee as deliveryFee, o.status as status, o.paid as paid " +
            "from Order o where o.createdAt >= :from and o.createdAt < :to",
    )
    fun platformChartRows(@Param("from") from: Instant, @Param("to") to: Instant): List<OrderChartRow>

    @Query("select coalesce(max(o.id), 0) from Order o")
    fun maxId(): Long
}

interface OrderChartRow {
    val createdAt: Instant
    val arrivedAt: Instant?
    val canceledAt: Instant?
    val itemCount: Int
    val salesPrice: java.math.BigDecimal
    val deliveryFee: java.math.BigDecimal
    val status: OrderStatus
    val paid: Boolean
}

interface FeedbackRepository : JpaRepository<Feedback, Long>, JpaSpecificationExecutor<Feedback> {
    @Query("select f.status as key, count(f) as count from Feedback f group by f.status")
    fun countAllByStatus(): List<KeyCount>

    @Query("select f.status as key, count(f) as count from Feedback f where f.shopId = :shopId group by f.status")
    fun countByStatusOf(@Param("shopId") shopId: Long): List<KeyCount>
}

interface ProductQuestionRepository : JpaRepository<ProductQuestion, Long>, JpaSpecificationExecutor<ProductQuestion> {
    fun findByShopIdAndReview(shopId: Long, review: MessageReview, pageable: Pageable): Page<ProductQuestion>
    fun findByShopIdAndReviewAndStatusIn(shopId: Long, review: MessageReview, statuses: Collection<QuestionStatus>, pageable: Pageable): Page<ProductQuestion>
    fun findByThreadMessageId(threadMessageId: Long): ProductQuestion?

    /** A product page: answered questions (approved), plus the caller's own still waiting or rejected. */
    @org.springframework.data.jpa.repository.Query(
        "select q from ProductQuestion q where q.productId = :productId and (q.answer is not null or q.userId = :userId)",
    )
    fun visibleOn(productId: Long, userId: Long, pageable: Pageable): Page<ProductQuestion>

    fun countByUserIdAndAskedAtAfter(userId: Long, after: java.time.Instant): Long
    fun countByReview(review: MessageReview): Long
}

interface ShopRoleRepository : JpaRepository<ShopRole, Long> {
    fun findByShopIdOrderByRoleNo(shopId: Long): List<ShopRole>
    fun findByShopIdAndRoleNo(shopId: Long, roleNo: Long): ShopRole?
    fun existsByShopIdAndNameIgnoreCase(shopId: Long, name: String): Boolean
}

interface StaffRepository : JpaRepository<Staff, Long>, JpaSpecificationExecutor<Staff> {
    fun findByIdAndShopId(id: Long, shopId: Long): Staff?
    fun existsByUsernameIgnoreCase(username: String): Boolean
    fun findByUsernameIgnoreCase(username: String): List<Staff>
    fun findByShopId(shopId: Long): List<Staff>

    @Query("select s from Staff s where lower(s.username) in :usernames")
    fun findByUsernamesIgnoreCase(@Param("usernames") usernames: Collection<String>): List<Staff>

    @Query("select s.roleNo as key, count(s) as count from Staff s where s.shopId = :shopId group by s.roleNo")
    fun countByRole(@Param("shopId") shopId: Long): List<RoleCount>
}

interface RoleCount {
    val key: Long
    val count: Long
}

interface ThreadRepository : JpaRepository<SuggestionThread, Long>, JpaSpecificationExecutor<SuggestionThread> {
    fun findByIdAndShopId(id: Long, shopId: Long): SuggestionThread?
}

interface ThreadMessageRepository : JpaRepository<ThreadMessage, Long>, JpaSpecificationExecutor<ThreadMessage> {
    /** Newest first, older than [beforeId] (paging back through the chat). */
    @Query("select m from ThreadMessage m where m.threadId = :threadId and m.id < :beforeId order by m.id desc")
    fun pageBefore(@Param("threadId") threadId: Long, @Param("beforeId") beforeId: Long, pageable: Pageable): List<ThreadMessage>

    @Query("select m from ThreadMessage m where m.threadId = :threadId and m.id > :afterId order by m.id asc")
    fun after(@Param("threadId") threadId: Long, @Param("afterId") afterId: Long, pageable: Pageable): List<ThreadMessage>

    @Query("select count(m) from ThreadMessage m where m.review = 'PENDING'")
    fun countPending(): Long

    @Query("select count(m) from ThreadMessage m where m.review = 'PENDING' and m.shopId = :shopId")
    fun countPendingOf(@Param("shopId") shopId: Long): Long

    @Query("select count(m) from ThreadMessage m where m.threadId = :threadId and m.review = 'PENDING' and m.id <> :exceptId")
    fun countPendingExcept(@Param("threadId") threadId: Long, @Param("exceptId") exceptId: Long): Long
}

interface AuditRepository : JpaRepository<AuditEntry, Long>, JpaSpecificationExecutor<AuditEntry> {
    fun existsByEventId(eventId: String): Boolean
}
