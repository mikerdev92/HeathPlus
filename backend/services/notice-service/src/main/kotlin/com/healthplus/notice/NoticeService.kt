package com.healthplus.notice

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import org.springframework.cache.annotation.CacheEvict
import org.springframework.cache.annotation.Cacheable
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant

@Service
class NoticeService(private val repository: NoticeRepository, private val clock: Clock) {

    /** Published notices for the app, newest first (at most [MAX_PUBLIC]). Cached; evicted on every change. */
    @Transactional(readOnly = true)
    @Cacheable(cacheNames = [CACHE], key = "'published'")
    fun published(): List<NoticeView> =
        repository.findByPublishedAtLessThanEqualOrderByPublishedAtDescIdDesc(Instant.now(clock), PageRequest.of(0, MAX_PUBLIC))
            .map { NoticeView(it.id!!, it.title, it.body, it.important, it.publishedAt!!) }

    @Transactional(readOnly = true)
    fun search(query: String?, page: Int, size: Int): PageResult<AdminNoticeView> {
        val pageable = PageRequest.of(maxOf(page - 1, 0), size.coerceIn(1, 100), Sort.by("id").descending())
        val result = if (query.isNullOrBlank()) repository.findAll(pageable)
        else repository.findByTitleContainingIgnoreCase(query.trim(), pageable)
        return PageResult(result.content.map { it.toAdmin() }, result.totalElements, page, pageable.pageSize)
    }

    @Transactional
    @CacheEvict(cacheNames = [CACHE], allEntries = true)
    fun create(req: NoticeRequest): AdminNoticeView =
        repository.save(Notice(req.title.trim(), req.body.trim(), req.important, req.publishedAt)).toAdmin()

    @Transactional
    @CacheEvict(cacheNames = [CACHE], allEntries = true)
    fun update(id: Long, req: NoticeRequest): AdminNoticeView {
        val notice = repository.findById(id).orElseThrow { ApiException.notFound("Notice") }
        notice.title = req.title.trim()
        notice.body = req.body.trim()
        notice.important = req.important
        notice.publishedAt = req.publishedAt
        notice.updatedAt = Instant.now(clock)
        return notice.toAdmin()
    }

    @Transactional
    @CacheEvict(cacheNames = [CACHE], allEntries = true)
    fun delete(id: Long) {
        if (!repository.existsById(id)) throw ApiException.notFound("Notice")
        repository.deleteById(id)
    }

    private fun Notice.toAdmin(): AdminNoticeView {
        val status = when {
            publishedAt == null -> "DRAFT"
            publishedAt!!.isAfter(Instant.now(clock)) -> "SCHEDULED"
            else -> "PUBLISHED"
        }
        return AdminNoticeView(id!!, title, body, important, publishedAt, status, createdAt, updatedAt)
    }

    companion object {
        const val CACHE = "notices"
        const val MAX_PUBLIC = 100
    }
}
