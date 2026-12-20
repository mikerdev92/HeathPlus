package com.healthplus.store.store

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.io.Serializable
import java.math.BigDecimal
import java.time.Instant
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Id
import javax.persistence.IdClass
import javax.persistence.Table

// The store's tables (V1__create_store_schema.sql). user_id is the app user's id (X-User-Id).

@Entity
@Table(name = "buyer_addresses")
class BuyerAddress(
    @Column(name = "user_id") val userId: Long,
    var name: String,
    var phone: String,
    var address: String,
    var country: String = "China",
    var province: String? = null,
    var city: String? = null,
    var district: String? = null,
    var building: String? = null,
    @Column(name = "is_default") var isDefault: Boolean = false,
    @Column(name = "created_at") val createdAt: Instant = Instant.now(),
    @Column(name = "updated_at") var updatedAt: Instant = Instant.now(),
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

@Entity
@Table(name = "buyer_cart_items")
class CartItem(
    @Column(name = "user_id") val userId: Long,
    @Column(name = "product_id") val productId: Long,
    /** 0 = no option chosen (the product has none); otherwise a product_variants id. */
    @Column(name = "variant_id") val variantId: Long = 0,
    var quantity: Int,
    var selected: Boolean = true,
    @Column(name = "created_at") val createdAt: Instant = Instant.now(),
    @Column(name = "updated_at") var updatedAt: Instant = Instant.now(),
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

data class FavoriteKey(val userId: Long = 0, val productId: Long = 0) : Serializable

@Entity
@Table(name = "buyer_favorites")
@IdClass(FavoriteKey::class)
class Favorite(
    @Id @Column(name = "user_id") val userId: Long,
    @Id @Column(name = "product_id") val productId: Long,
    @Column(name = "created_at") val createdAt: Instant = Instant.now(),
)

interface BuyerAddressRepository : JpaRepository<BuyerAddress, Long> {
    fun findByUserIdOrderByIsDefaultDescUpdatedAtDesc(userId: Long): List<BuyerAddress>
    fun findByIdAndUserId(id: Long, userId: Long): BuyerAddress?
    fun countByUserId(userId: Long): Long

    @Modifying
    @Query("update BuyerAddress a set a.isDefault = false where a.userId = :userId and a.id <> :keep")
    fun clearDefault(@Param("userId") userId: Long, @Param("keep") keep: Long)
}

interface CartItemRepository : JpaRepository<CartItem, Long> {
    fun findByUserIdOrderByUpdatedAtDescIdDesc(userId: Long): List<CartItem>
    fun findByIdAndUserId(id: Long, userId: Long): CartItem?
    fun findByUserIdAndProductIdAndVariantId(userId: Long, productId: Long, variantId: Long): CartItem?
    fun countByUserId(userId: Long): Long
}

interface FavoriteRepository : JpaRepository<Favorite, FavoriteKey> {
    fun findByUserId(userId: Long, pageable: Pageable): Page<Favorite>
    fun countByUserId(userId: Long): Long
    fun existsByUserIdAndProductId(userId: Long, productId: Long): Boolean

    @Query("select f.productId from Favorite f where f.userId = :userId and f.productId in :ids")
    fun favoriteIds(@Param("userId") userId: Long, @Param("ids") ids: Collection<Long>): List<Long>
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

/** Money helper: unit price × quantity. */
internal fun BigDecimal.times(quantity: Int): BigDecimal = multiply(BigDecimal(quantity))
