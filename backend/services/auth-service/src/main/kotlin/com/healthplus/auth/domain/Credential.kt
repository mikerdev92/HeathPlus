package com.healthplus.auth.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.springframework.data.jpa.repository.JpaRepository
import java.time.Instant

@Entity
@Table(name = "credentials")
class Credential(
    @Column(name = "user_id", nullable = false, unique = true)
    val userId: Long,

    @Column(nullable = false, unique = true, length = 320)
    val email: String,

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
}
