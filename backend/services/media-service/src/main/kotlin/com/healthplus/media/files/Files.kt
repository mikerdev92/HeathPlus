package com.healthplus.media.files

import com.healthplus.kit.DecisionRequest
import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.kit.Caller
import com.healthplus.media.clients.FileProductView
import com.healthplus.media.clients.MediaUsage
import com.healthplus.media.clients.People
import com.healthplus.media.outbox.Outbox
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.multipart.MultipartFile
import java.io.Serializable
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Clock
import java.time.Instant
import java.util.UUID
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Size

enum class FileKind { IMAGE, PDF }

enum class MediaReviewStatus { DRAFT, PENDING, APPROVED, REJECTED }

/** A shop's file: a picture (usable as a product or ad picture once approved) or a PDF. */
data class ShopFileView(
    val key: String, val name: String, val kind: FileKind, val contentType: String, val size: Int, val uploadedAt: Instant,
    val uploader: String?, val url: String,
    /** Products and ads using it; 0 = idle (not used anywhere, can be deleted). */
    val usedBy: Int,
    val reviewStatus: MediaReviewStatus,
    val rejectReason: String? = null,
) : Serializable

data class FilesSummaryView(val files: Int, val images: Int, val pdfs: Int, val idle: Int, val bytes: Long, val limitBytes: Long) : Serializable

data class RenameFileRequest(@field:NotBlank @field:Size(max = 200) val name: String)

/** Admin queue: a shop-uploaded picture waiting for, or already given, a decision. */
data class AdminMediaView(
    val key: String, val shopId: Long?, val shopName: String?, val name: String, val url: String, val size: Int,
    val uploadedAt: Instant, val uploader: String?, val reviewStatus: MediaReviewStatus, val rejectReason: String?, val usedBy: Int,
) : Serializable


/** What products-service and shops-service ask before showing a picture on a product or an ad. */
data class MediaInfo(val key: String, val name: String?, val kind: String, val reviewStatus: String)

data class MediaView(val key: String, val url: String, val size: Int)

/** A file's row without its bytes. */
internal class Row(
    val key: String, val name: String?, val contentType: String, val size: Int, val createdAt: Instant, val uploader: String?,
    val status: MediaReviewStatus, val rejectReason: String?, val shopId: Long?,
) {
    val kind: FileKind get() = if (contentType == FileService.PDF) FileKind.PDF else FileKind.IMAGE

    fun view(usedBy: Int) = ShopFileView(
        key, name ?: key, kind, contentType, size, createdAt, uploader,
        if (kind == FileKind.IMAGE) FileService.PATH + key else "/api/shop/files/$key/content", usedBy, status, rejectReason,
    )
}

/**
 * Files (app sidebar): the shop's uploaded files. Pictures are served publicly at /api/shop/media/{key} (product and
 * ad pictures); PDFs only to the shop, through /files/{key}/content. Pictures start DRAFT (no admin notice). The shop
 * submits the ones it wants; then they are PENDING until an admin approves them for products and ads. Which files
 * are in use is asked from products-service and promotion-service.
 */
@Service
@Transactional(readOnly = true)
class FileService(
    private val jdbc: JdbcTemplate,
    private val usage: MediaUsage,
    private val people: People,
    private val outbox: Outbox,
    private val clock: Clock,
) {
    private val columns = "media_key, file_name, content_type, byte_size, created_at, uploader_name, review_status, reject_reason, shop_id"

    private fun row(rs: ResultSet) = Row(
        rs.getString("media_key"), rs.getString("file_name"), rs.getString("content_type"), rs.getInt("byte_size"),
        rs.getTimestamp("created_at").toLocalDateTime().toInstant(java.time.ZoneOffset.UTC), rs.getString("uploader_name"),
        runCatching { MediaReviewStatus.valueOf(rs.getString("review_status") ?: "APPROVED") }.getOrDefault(MediaReviewStatus.APPROVED),
        rs.getString("reject_reason"), rs.getObject("shop_id")?.let { (it as Number).toLong() },
    )

    private fun rows(shopId: Long): List<Row> =
        jdbc.query("SELECT $columns FROM media_files WHERE shop_id = ? ORDER BY created_at DESC, media_key", { rs, _ -> row(rs) }, shopId)

    private fun find(shopId: Long, key: String): Row =
        jdbc.query("SELECT $columns FROM media_files WHERE shop_id = ? AND media_key = ?", { rs, _ -> row(rs) }, shopId, key).firstOrNull()
            ?: throw ApiException.notFound("File")

    fun summary(shopId: Long): FilesSummaryView {
        val all = rows(shopId)
        val used = usage.ofShop(shopId)
        return FilesSummaryView(
            all.size, all.count { it.kind == FileKind.IMAGE }, all.count { it.kind == FileKind.PDF }, all.count { (used[it.key] ?: 0) == 0 },
            all.sumOf { it.size.toLong() }, LIMIT_BYTES,
        )
    }

    /** Newest first; [kind] null = all; [idle] true = only files no product or ad uses. */
    fun list(shopId: Long, kind: FileKind?, idle: Boolean, q: String?, page: Int, size: Int): PageResult<ShopFileView> {
        val text = q?.trim()?.lowercase()?.take(100)?.ifEmpty { null }
        val used = usage.ofShop(shopId)
        val matching = rows(shopId).filter { r ->
            (kind == null || r.kind == kind) && (!idle || (used[r.key] ?: 0) == 0) && (text == null || (r.name ?: r.key).lowercase().contains(text))
        }
        val sz = size.coerceIn(1, 100)
        val pg = page.coerceAtLeast(1)
        val items = matching.drop((pg - 1) * sz).take(sz).map { it.view(used[it.key] ?: 0) }
        return PageResult(items, matching.size.toLong(), pg, sz)
    }

    fun file(shopId: Long, key: String): ShopFileView = find(shopId, key).let { it.view(usage.of(listOf(it.key), shopId)[it.key] ?: 0) }

    /** Without asking who uses it (products-service and shops-service check pictures this way). */
    fun info(shopId: Long, key: String): MediaInfo = find(shopId, key).let { MediaInfo(it.key, it.name, it.kind.name, it.status.name) }

    fun content(shopId: Long, key: String): Pair<String, ByteArray> = jdbc.query(
        "SELECT content_type, content FROM media_files WHERE shop_id = ? AND media_key = ?", { rs, _ -> rs.getString(1) to rs.getBytes(2) }, shopId, key,
    ).firstOrNull() ?: throw ApiException.notFound("File")

    /** The picture's bytes for the public URL; pictures only. */
    fun picture(key: String): Pair<String, ByteArray>? = jdbc.query(
        "SELECT content_type, content FROM media_files WHERE media_key = ?", { rs, _ -> rs.getString(1) to rs.getBytes(2) }, key,
    ).firstOrNull()?.takeIf { it.first.startsWith("image/") }

    /** The products whose gallery or options show this picture. */
    fun products(shopId: Long, key: String): List<FileProductView> {
        find(shopId, key)
        return usage.products(shopId, key)
    }

    fun adminPage(status: MediaReviewStatus?, q: String?, page: Int, size: Int): PageResult<AdminMediaView> {
        val where = StringBuilder("content_type <> '$PDF' AND shop_id IS NOT NULL")
        val args = mutableListOf<Any>()
        status?.let { where.append(" AND review_status = ?"); args += it.name }
        q?.trim()?.lowercase()?.take(100)?.ifEmpty { null }?.let {
            where.append(" AND LOWER(NVL(file_name, media_key)) LIKE ? ESCAPE '\\'")
            args += "%" + it.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        }
        val sz = size.coerceIn(1, 100)
        val pg = page.coerceAtLeast(1)
        val total = jdbc.queryForObject("SELECT COUNT(*) FROM media_files WHERE $where", Long::class.java, *args.toTypedArray()) ?: 0L
        val rows = jdbc.query(
            "SELECT $columns FROM media_files WHERE $where ORDER BY created_at DESC, media_key OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
            { rs, _ -> row(rs) }, *(args + ((pg - 1) * sz) + sz).toTypedArray(),
        )
        return PageResult(adminViews(rows), total, pg, sz)
    }

    private fun adminViews(rows: List<Row>): List<AdminMediaView> {
        val used = usage.of(rows.map { it.key })
        val names = people.shopNames(rows.mapNotNull { it.shopId })
        return rows.map { r ->
            val f = r.view(used[r.key] ?: 0)
            AdminMediaView(f.key, r.shopId, r.shopId?.let { names[it] }, f.name, f.url, f.size, f.uploadedAt, f.uploader, f.reviewStatus, f.rejectReason, f.usedBy)
        }
    }

    /** JPEG or PNG up to 2 MB; the shop keeps at most [LIMIT_BYTES]. Pictures stay DRAFT until the shop submits them. */
    @Transactional
    fun upload(caller: Caller, shopId: Long?, file: MultipartFile, keyPrefix: String = "f"): ShopFileView {
        val type = file.contentType
        val ext = when (type) {
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            else -> throw ApiException.badRequest("BAD_TYPE", "Only JPEG or PNG pictures")
        }
        if (file.isEmpty || file.size > IMAGE_MAX) throw ApiException.badRequest("BAD_SIZE", "The picture must be under 2 MB")
        val bytes = file.bytes
        if (shopId != null) {
            val used = jdbc.queryForObject("SELECT NVL(SUM(byte_size), 0) FROM media_files WHERE shop_id = ?", Long::class.java, shopId) ?: 0L
            if (used + bytes.size > LIMIT_BYTES) throw ApiException.conflict("STORAGE_FULL", "The shop's file storage is full; delete idle files first")
        }
        // ≤ 40 characters (audit_log.entity_id).
        val key = "$keyPrefix${UUID.randomUUID().toString().replace("-", "")}.$ext"
        val name = cleanName(file.originalFilename) ?: key
        val now = Instant.now(clock)
        val uploader = people.actorName(caller.userId, shopId)
        jdbc.update(
            """INSERT INTO media_files (media_key, content_type, byte_size, content, uploaded_by, created_at, shop_id, file_name, uploader_name, review_status)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
            key, type, bytes.size, bytes, caller.userId, java.sql.Timestamp.valueOf(java.time.LocalDateTime.ofInstant(now, java.time.ZoneOffset.UTC)), shopId, name, uploader,
            MediaReviewStatus.DRAFT.name,
        )
        // History → Files lists uploads from the audit trail: "<bytes> <content type> <name>".
        if (shopId != null) outbox.audit(caller, "FILE_ADD", key, shopId, "${bytes.size} $type $name")
        return Row(key, name, type!!, bytes.size, now, uploader, MediaReviewStatus.DRAFT, null, shopId).view(0)
    }

    /** DRAFT or REJECTED picture → PENDING and notify staff. Does not run on upload. */
    @Transactional
    fun submit(caller: Caller, shopId: Long, key: String): ShopFileView {
        val f = file(shopId, key)
        if (f.kind != FileKind.IMAGE) throw ApiException.badRequest("BAD_TYPE", "Only a picture can be submitted")
        if (f.reviewStatus == MediaReviewStatus.PENDING) return f
        if (f.reviewStatus == MediaReviewStatus.APPROVED) throw ApiException.conflict("ALREADY_DECIDED", "This picture is already approved")
        jdbc.update("UPDATE media_files SET review_status = ?, reject_reason = NULL WHERE shop_id = ? AND media_key = ?", MediaReviewStatus.PENDING.name, shopId, key)
        outbox.audit(caller, "FILE_UPLOAD", key, shopId, f.name)
        return file(shopId, key)
    }

    @Transactional
    fun rename(caller: Caller, shopId: Long, key: String, req: RenameFileRequest): ShopFileView {
        val f = find(shopId, key)
        val name = cleanName(req.name) ?: throw ApiException.badRequest("VALIDATION_FAILED", "Enter a name")
        jdbc.update("UPDATE media_files SET file_name = ? WHERE shop_id = ? AND media_key = ?", name, shopId, key)
        outbox.audit(caller, "FILE_RENAME", key, shopId, "${f.name ?: key} → $name")
        return file(shopId, key)
    }

    /** Only idle files: a picture still on a product or ad must be replaced there first. */
    @Transactional
    fun delete(caller: Caller, shopId: Long, key: String) {
        val f = file(shopId, key)
        if (f.usedBy > 0) throw ApiException.conflict("FILE_IN_USE", "Products still use this picture")
        jdbc.update("DELETE FROM media_files WHERE shop_id = ? AND media_key = ?", shopId, key)
        outbox.audit(caller, "FILE_DELETE", key, shopId, f.name)
    }

    @Transactional
    fun decide(caller: Caller, key: String, req: DecisionRequest): AdminMediaView {
        val r = jdbc.query("SELECT $columns FROM media_files WHERE media_key = ?", { rs, _ -> row(rs) }, key).firstOrNull()
            ?: throw ApiException.notFound("File")
        if (r.kind != FileKind.IMAGE) throw ApiException.badRequest("BAD_TYPE", "Only pictures are reviewed")
        if (r.status == MediaReviewStatus.DRAFT) throw ApiException.conflict("NOT_UNDER_REVIEW", "The shop has not submitted this picture")
        val approved = req.approved!!
        if (!approved && req.reason.isNullOrBlank()) throw ApiException.badRequest("VALIDATION_FAILED", "reason: required to reject")
        if (r.status == MediaReviewStatus.APPROVED && approved) return adminView(key)
        if (r.status == MediaReviewStatus.APPROVED && !approved && (usage.of(listOf(key))[key] ?: 0) > 0) {
            throw ApiException.conflict("FILE_IN_USE", "Products or ads still use this picture")
        }
        val status = if (approved) MediaReviewStatus.APPROVED else MediaReviewStatus.REJECTED
        val reason = if (approved) null else req.reason!!.trim()
        jdbc.update("UPDATE media_files SET review_status = ?, reject_reason = ? WHERE media_key = ?", status.name, reason, key)
        outbox.audit(caller, if (approved) "FILE_APPROVE" else "FILE_REJECT", key, r.shopId, r.name ?: key)
        return adminView(key)
    }

    private fun adminView(key: String): AdminMediaView =
        adminViews(jdbc.query("SELECT $columns FROM media_files WHERE media_key = ?", { rs, _ -> row(rs) }, key)).first()

    private fun cleanName(raw: String?): String? =
        raw?.substringAfterLast('/')?.substringAfterLast('\\')?.replace(Regex("[\\p{Cntrl}]"), "")?.trim()?.take(200)?.ifEmpty { null }

    companion object {
        const val PATH = "/api/shop/media/"
        const val PDF = "application/pdf"
        const val IMAGE_MAX = 2L * 1024 * 1024
        /** Per shop. */
        const val LIMIT_BYTES = 200L * 1024 * 1024
    }
}
