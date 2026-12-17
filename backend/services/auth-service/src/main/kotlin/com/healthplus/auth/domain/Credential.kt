package com.healthplus.auth.domain

import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Id
import javax.persistence.Table
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import javax.persistence.LockModeType
import java.time.Instant

@Entity
@Table(name = "credentials")
class Credential(
    @Column(name = "user_id", nullable = false, unique = true)
    val userId: Long,

    /** Staff accounts sign in with email; app users have none. */
    @Column(unique = true, length = 320)
    val email: String? = null,

    /** Issued CID (app users). Stored upper-case. */
    @Column(unique = true, length = 32)
    val cid: String? = null,

    /** Net ID chosen at registration (app users). Stored lower-case. */
    @Column(name = "net_id", unique = true, length = 32)
    var netId: String? = null,

    @Column(name = "password_hash", nullable = false, length = 100)
    var passwordHash: String,

    /** Comma-separated role names, e.g. "USER" or "ADMIN,OPERATOR". */
    @Column(nullable = false, length = 200)
    var roles: String = Role.USER.name,

    @Column(nullable = false)
    var enabled: Boolean = true,

    @Column(name = "created_at", nullable = false)
    val createdAt: Instant = Instant.now(),

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
) {
    fun roleList(): List<String> = roles.split(',').map { it.trim() }.filter { it.isNotEmpty() }
}

enum class Role { USER, OPERATOR, ADMIN }

interface CredentialRepository : JpaRepository<Credential, Long> {
    fun findByEmailIgnoreCase(email: String): Credential?
    fun findByUserId(userId: Long): Credential?
    fun findByCid(cid: String): Credential?
    fun existsByCid(cid: String): Boolean
    fun existsByNetIdIgnoreCase(netId: String): Boolean
    fun findByNetIdIgnoreCase(netId: String): Credential?
    fun findByUserIdIn(userIds: Collection<Long>): List<Credential>

    /** Accounts with admin-website access (ADMIN or OPERATOR). Few rows: platform staff only. */
    @Query("select c from Credential c where c.roles like '%ADMIN%' or c.roles like '%OPERATOR%' order by c.userId")
    fun findStaff(): List<Credential>

    /** [findStaff] with row locks: role changes run one at a time, so two admins cannot remove each other's access at once. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Credential c where c.roles like '%ADMIN%' or c.roles like '%OPERATOR%'")
    fun lockStaff(): List<Credential>
}
