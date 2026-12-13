package com.healthplus.notice

import javax.validation.constraints.NotBlank
import javax.validation.constraints.Size
import java.io.Serializable
import java.time.Instant

/** What the app gets (android `NoticeDto`). Serializable for the Redis cache. */
data class NoticeView(
    val id: Long,
    val title: String,
    val body: String,
    val important: Boolean,
    val publishedAt: Instant,
) : Serializable

/** Admin view: includes drafts and scheduled notices. */
data class AdminNoticeView(
    val id: Long,
    val title: String,
    val body: String,
    val important: Boolean,
    val publishedAt: Instant?,
    val status: String,
    val createdAt: Instant,
    val updatedAt: Instant,
)

/** Create / update. [publishedAt] null keeps it a draft; a future time schedules it. */
data class NoticeRequest(
    @field:NotBlank @field:Size(max = 200) val title: String,
    @field:NotBlank @field:Size(max = 2000) val body: String,
    val important: Boolean = false,
    val publishedAt: Instant? = null,
)
