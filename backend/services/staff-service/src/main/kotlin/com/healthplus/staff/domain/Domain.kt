package com.healthplus.staff.domain

import com.healthplus.kit.access.BuiltinRole
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.math.BigDecimal
import java.time.Instant
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Id
import javax.persistence.Lob
import javax.persistence.Table
import javax.persistence.Version

enum class StaffKind { EMPLOYEE, DELIVERER }

enum class StaffStatus { ACTIVE, INACTIVE, DISABLED }

enum class JoinDevice { FIXED_NETWORK, MOBILE_NETWORK, PHONE_BROWSER }

enum class DelivererAffiliation { SHOP, SF_EXPRESS, JD_LOGISTICS, DADA, MEITUAN }

enum class MessageReview { PENDING, APPROVED, REJECTED }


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
@Table(name = "outbox_events")
class OutboxEvent(
    @Column(name = "event_id") val eventId: String,
    @Column(name = "event_type") val eventType: String,
    @Lob val body: String,
    @Column(name = "created_at") val createdAt: Instant,
    @Column(name = "sent_at") var sentAt: Instant? = null,
    var attempts: Int = 0,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) val id: Long? = null,
)

interface ShopRoleRepository : JpaRepository<ShopRole, Long> {
    fun findByShopIdOrderByRoleNo(shopId: Long): List<ShopRole>
    fun findByShopIdAndRoleNo(shopId: Long, roleNo: Long): ShopRole?
    fun existsByShopIdAndNameIgnoreCase(shopId: Long, name: String): Boolean
    fun existsByShopId(shopId: Long): Boolean
}

interface StaffRepository : JpaRepository<Staff, Long>, JpaSpecificationExecutor<Staff> {
    fun findByIdAndShopId(id: Long, shopId: Long): Staff?
    fun existsByUsernameIgnoreCase(username: String): Boolean
    fun findByUsernameIgnoreCase(username: String): List<Staff>
    fun findByShopId(shopId: Long): List<Staff>
    fun countByShopIdIn(shopIds: Collection<Long>): Long

    @Query("select s from Staff s where lower(s.username) in :usernames")
    fun findByUsernamesIgnoreCase(@Param("usernames") usernames: Collection<String>): List<Staff>

    @Query("select s.roleNo as key, count(s) as count from Staff s where s.shopId = :shopId group by s.roleNo")
    fun countByRole(@Param("shopId") shopId: Long): List<RoleCount>
}

interface RoleCount {
    val key: Long
    val count: Long
}

interface OutboxRepository : JpaRepository<OutboxEvent, Long> {
    fun findTop100BySentAtIsNullOrderByIdAsc(): List<OutboxEvent>
}
