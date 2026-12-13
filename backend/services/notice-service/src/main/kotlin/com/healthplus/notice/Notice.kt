package com.healthplus.notice

import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Id
import javax.persistence.Table
import javax.persistence.Version
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import java.time.Instant

@Entity
@Table(name = "notices")
class Notice(
    @Column(nullable = false, length = 200)
    var title: String,

    @Column(nullable = false, length = 2000)
    var body: String,

    @Column(nullable = false)
    var important: Boolean = false,

    /** null = draft; in the future = scheduled. */
    @Column(name = "published_at")
    var publishedAt: Instant? = null,

    @Column(name = "created_at", nullable = false)
    val createdAt: Instant = Instant.now(),

    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant = Instant.now(),

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
) {
    @Version
    var version: Long = 0
}

interface NoticeRepository : JpaRepository<Notice, Long> {
    /** Published notices, newest first. */
    fun findByPublishedAtLessThanEqualOrderByPublishedAtDescIdDesc(now: Instant, page: Pageable): List<Notice>

    fun findByTitleContainingIgnoreCase(title: String, page: Pageable): Page<Notice>
}
