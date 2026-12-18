package com.healthplus.shop.media

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.shop.change.queued
import com.healthplus.shop.product.view
import com.healthplus.shop.domain.MediaReviewStatus
import com.healthplus.shop.domain.ProductRepository
import com.healthplus.shop.staff.ActorNames
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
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

data class FileProductView(val id: Long, val productNo: String, val name: String) : Serializable

data class RenameFileRequest(@field:NotBlank @field:Size(max = 200) val name: String)

data class PictureRequest(@field:NotBlank @field:Size(max = 120) val key: String)

data class PicturesRequest(@field:Size(max = 8) val keys: List<String> = emptyList())

/** Admin queue: a shop-uploaded picture waiting for, or already given, a decision. */
data class AdminMediaView(
    val key: String, val shopId: Long?, val shopName: String?, val name: String, val url: String, val size: Int,
    val uploadedAt: Instant, val uploader: String?, val reviewStatus: MediaReviewStatus, val rejectReason: String?, val usedBy: Int,
) : Serializable

data class MediaDecisionRequest(
    @field:NotNull val approved: Boolean? = null,
    @field:Size(max = 500) val reason: String? = null,
)

/**
 * Files (app sidebar): the shop's uploaded files, kept in media_files with their shop. Pictures are served publicly at
 * /api/shop/media/{key} (product pictures); PDFs only to the shop, through /files/{key}/content.
 * Pictures start DRAFT (no admin notice). The shop submits the ones it wants; then they are PENDING
 * until an admin approves them for products and ads.
 */
@Service
@Transactional(readOnly = true)
class FileService(
    private val jdbc: JdbcTemplate,
    private val products: ProductRepository,
    private val names: ActorNames,
    private val audit: Auditor,
    private val clock: Clock,
    @org.springframework.context.annotation.Lazy private val changes: com.healthplus.shop.change.ChangeRequestService,
) {
    private fun used(alias: String) =
        """((SELECT COUNT(*) FROM product_images pi JOIN products p ON p.id = pi.product_id
            WHERE p.shop_id = $alias.shop_id AND pi.media_key = $alias.media_key)
          + (SELECT COUNT(*) FROM product_variants v JOIN products p ON p.id = v.product_id
            WHERE p.shop_id = $alias.shop_id AND v.image_url = '${MediaController.PATH}' || $alias.media_key)
          + (SELECT COUNT(*) FROM ads a WHERE a.shop_id = $alias.shop_id AND a.image_url = '${MediaController.PATH}' || $alias.media_key))"""

    private fun view(rs: ResultSet): ShopFileView {
        val type = rs.getString("content_type")
        val key = rs.getString("media_key")
        val kind = if (type == PDF) FileKind.PDF else FileKind.IMAGE
        val status = runCatching { MediaReviewStatus.valueOf(rs.getString("review_status") ?: "APPROVED") }
            .getOrDefault(MediaReviewStatus.APPROVED)
        return ShopFileView(
            key, rs.getString("file_name") ?: key, kind, type, rs.getInt("byte_size"), rs.getTimestamp("created_at").toInstant(),
            rs.getString("uploader_name"), if (kind == FileKind.IMAGE) MediaController.PATH + key else "/api/shop/files/$key/content",
            rs.getInt("used_by"), status, rs.getString("reject_reason"),
        )
    }

    private val columns = "m.media_key, m.file_name, m.content_type, m.byte_size, m.created_at, m.uploader_name, m.review_status, m.reject_reason"

    fun summary(shopId: Long): FilesSummaryView = jdbc.query(
        """SELECT COUNT(*) n, SUM(CASE WHEN m.content_type = '$PDF' THEN 0 ELSE 1 END) images, SUM(CASE WHEN m.content_type = '$PDF' THEN 1 ELSE 0 END) pdfs,
                  SUM(CASE WHEN ${used("m")} = 0 THEN 1 ELSE 0 END) idle, NVL(SUM(m.byte_size), 0) bytes
           FROM media_files m WHERE m.shop_id = ?""",
        { rs, _ -> FilesSummaryView(rs.getInt("n"), rs.getInt("images"), rs.getInt("pdfs"), rs.getInt("idle"), rs.getLong("bytes"), LIMIT_BYTES) }, shopId,
    ).first()

    /** Newest first; [kind] null = all; [idle] true = only files no product or ad uses. */
    fun list(shopId: Long, kind: FileKind?, idle: Boolean, q: String?, page: Int, size: Int): PageResult<ShopFileView> {
        val where = StringBuilder("m.shop_id = ?")
        val args = mutableListOf<Any>(shopId)
        when (kind) {
            FileKind.PDF -> where.append(" AND m.content_type = '$PDF'")
            FileKind.IMAGE -> where.append(" AND m.content_type <> '$PDF'")
            null -> Unit
        }
        if (idle) where.append(" AND ${used("m")} = 0")
        q?.trim()?.lowercase()?.take(100)?.ifEmpty { null }?.let {
            where.append(" AND LOWER(NVL(m.file_name, m.media_key)) LIKE ? ESCAPE '\\'")
            args += "%" + it.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        }
        val sz = size.coerceIn(1, 100)
        val pg = page.coerceAtLeast(1)
        val total = jdbc.queryForObject("SELECT COUNT(*) FROM media_files m WHERE $where", Long::class.java, *args.toTypedArray()) ?: 0L
        val items = jdbc.query(
            "SELECT $columns, ${used("m")} used_by FROM media_files m WHERE $where ORDER BY m.created_at DESC, m.media_key OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
            { rs, _ -> view(rs) }, *(args + ((pg - 1) * sz) + sz).toTypedArray(),
        )
        return PageResult(items, total, pg, sz)
    }

    fun file(shopId: Long, key: String): ShopFileView = jdbc.query(
        "SELECT $columns, ${used("m")} used_by FROM media_files m WHERE m.shop_id = ? AND m.media_key = ?", { rs, _ -> view(rs) }, shopId, key,
    ).firstOrNull() ?: throw ApiException.notFound("File")

    fun content(shopId: Long, key: String): Pair<String, ByteArray> = jdbc.query(
        "SELECT content_type, content FROM media_files WHERE shop_id = ? AND media_key = ?", { rs, _ -> rs.getString(1) to rs.getBytes(2) }, shopId, key,
    ).firstOrNull() ?: throw ApiException.notFound("File")

    /** Public URLs of a product's pictures, cover first. */
    fun imagesOf(productId: Long): List<String> = jdbc.query(
        "SELECT media_key FROM product_images WHERE product_id = ? ORDER BY position, id",
        { rs, _ -> MediaController.PATH + rs.getString(1) }, productId,
    )

    fun imagesOf(productIds: Collection<Long>): Map<Long, List<String>> {
        if (productIds.isEmpty()) return emptyMap()
        val out = productIds.associateWith { mutableListOf<String>() }
        val placeholders = productIds.joinToString(",") { "?" }
        jdbc.query(
            "SELECT product_id, media_key FROM product_images WHERE product_id IN ($placeholders) ORDER BY position, id",
            { rs, _ -> out[rs.getLong(1)]?.add(MediaController.PATH + rs.getString(2)); },
            *productIds.toTypedArray(),
        )
        return out
    }

    /** The products whose gallery includes this picture. */
    fun products(shopId: Long, key: String): List<FileProductView> {
        file(shopId, key)
        return jdbc.query(
            """SELECT DISTINCT p.id, p.product_no, p.name FROM products p
               LEFT JOIN product_images pi ON pi.product_id = p.id
               WHERE p.shop_id = ? AND (pi.media_key = ? OR p.image_url = ?)
               ORDER BY p.name""",
            { rs, _ -> FileProductView(rs.getLong(1), rs.getString(2), rs.getString(3)) },
            shopId, key, MediaController.PATH + key,
        )
    }

    fun adminPage(status: MediaReviewStatus?, q: String?, page: Int, size: Int): PageResult<AdminMediaView> {
        val where = StringBuilder("m.content_type <> '$PDF' AND m.shop_id IS NOT NULL")
        val args = mutableListOf<Any>()
        status?.let { where.append(" AND m.review_status = ?"); args += it.name }
        q?.trim()?.lowercase()?.take(100)?.ifEmpty { null }?.let {
            where.append(" AND (LOWER(NVL(m.file_name, m.media_key)) LIKE ? ESCAPE '\\' OR LOWER(NVL(s.name, '')) LIKE ? ESCAPE '\\')")
            val like = "%" + it.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
            args += like; args += like
        }
        val sz = size.coerceIn(1, 100)
        val pg = page.coerceAtLeast(1)
        val total = jdbc.queryForObject(
            "SELECT COUNT(*) FROM media_files m LEFT JOIN shops s ON s.id = m.shop_id WHERE $where",
            Long::class.java, *args.toTypedArray(),
        ) ?: 0L
        val items = jdbc.query(
            """SELECT $columns, m.shop_id, s.name shop_name, ${used("m")} used_by
               FROM media_files m LEFT JOIN shops s ON s.id = m.shop_id
               WHERE $where ORDER BY m.created_at DESC, m.media_key OFFSET ? ROWS FETCH NEXT ? ROWS ONLY""",
            { rs, _ ->
                val f = view(rs)
                AdminMediaView(
                    f.key, rs.getObject("shop_id")?.let { (it as Number).toLong() }, rs.getString("shop_name"),
                    f.name, f.url, f.size, f.uploadedAt, f.uploader, f.reviewStatus, f.rejectReason, f.usedBy,
                )
            },
            *(args + ((pg - 1) * sz) + sz).toTypedArray(),
        )
        return PageResult(items, total, pg, sz)
    }

    /** JPEG or PNG up to 2 MB; the shop keeps at most [LIMIT_BYTES]. Pictures stay DRAFT until the shop submits them. */
    @Transactional
    fun upload(caller: Caller, shopId: Long, file: MultipartFile): ShopFileView {
        val type = file.contentType
        val ext = when (type) {
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            else -> throw ApiException.badRequest("BAD_TYPE", "Only JPEG or PNG pictures")
        }
        if (file.isEmpty || file.size > IMAGE_MAX) throw ApiException.badRequest("BAD_SIZE", "The file is too large")
        val bytes = file.bytes
        val used = jdbc.queryForObject("SELECT NVL(SUM(byte_size), 0) FROM media_files WHERE shop_id = ?", Long::class.java, shopId) ?: 0L
        if (used + bytes.size > LIMIT_BYTES) throw ApiException.conflict("STORAGE_FULL", "The shop's file storage is full; delete idle files first")
        val key = "f${UUID.randomUUID().toString().replace("-", "")}.$ext" // ≤ 40 chars: audit_log.entity_id
        val name = cleanName(file.originalFilename) ?: key
        jdbc.update(
            """INSERT INTO media_files (media_key, content_type, byte_size, content, uploaded_by, created_at, shop_id, file_name, uploader_name, review_status)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
            key, type, bytes.size, bytes, caller.userId, Timestamp.from(Instant.now(clock)), shopId, name, names.of(caller.userId, shopId),
            MediaReviewStatus.DRAFT.name,
        )
        return file(shopId, key)
    }

    /** DRAFT or REJECTED picture → PENDING and notify staff. Does not run on upload. */
    @Transactional
    fun submit(caller: Caller, shopId: Long, key: String): ShopFileView {
        val f = file(shopId, key)
        if (f.kind != FileKind.IMAGE) throw ApiException.badRequest("BAD_TYPE", "Only a picture can be submitted")
        if (f.reviewStatus == MediaReviewStatus.PENDING) return f
        if (f.reviewStatus == MediaReviewStatus.APPROVED) throw ApiException.conflict("ALREADY_DECIDED", "This picture is already approved")
        if (f.reviewStatus != MediaReviewStatus.DRAFT && f.reviewStatus != MediaReviewStatus.REJECTED) {
            throw ApiException.conflict("NOT_SUBMITTABLE", "Only pictures that are not submitted or were rejected can be sent for approval")
        }
        jdbc.update("UPDATE media_files SET review_status = ?, reject_reason = NULL WHERE shop_id = ? AND media_key = ?", MediaReviewStatus.PENDING.name, shopId, key)
        audit.record(caller, "FILE_UPLOAD", "File", key, shopId, f.name)
        return file(shopId, key)
    }

    @Transactional
    fun rename(caller: Caller, shopId: Long, key: String, req: RenameFileRequest): ShopFileView {
        val f = file(shopId, key)
        val name = cleanName(req.name) ?: throw ApiException.badRequest("VALIDATION_FAILED", "Enter a name")
        jdbc.update("UPDATE media_files SET file_name = ? WHERE shop_id = ? AND media_key = ?", name, shopId, key)
        audit.record(caller, "FILE_RENAME", "File", key, shopId, "${f.name} → $name")
        return file(shopId, key)
    }

    /** Only idle files: a picture still on a product or ad must be replaced there first. */
    @Transactional
    fun delete(caller: Caller, shopId: Long, key: String) {
        val f = file(shopId, key)
        if (f.usedBy > 0) throw ApiException.conflict("FILE_IN_USE", "Products still use this picture")
        jdbc.update("DELETE FROM media_files WHERE shop_id = ? AND media_key = ?", shopId, key)
        audit.record(caller, "FILE_DELETE", "File", key, shopId, f.name)
    }

    /** Public media URL of an approved picture of this shop. */
    fun approvedUrl(shopId: Long, key: String): String = MediaController.PATH + requireApprovedImage(shopId, key).key

    /** Adds [key] to the product gallery if it is not there yet (cover unchanged). */
    fun addGallery(productId: Long, key: String) {
        val current = keysOf(productId)
        if (key in current) return
        if (current.size >= MAX_IMAGES) throw ApiException.badRequest("TOO_MANY_IMAGES", "A product can show at most $MAX_IMAGES pictures")
        replaceImages(productId, current + key)
    }

    /** Replaces the product gallery with [keys] (empty = none). Cover is the first key. */
    fun setGallery(shopId: Long, productId: Long, keys: List<String>): List<String> {
        val unique = keys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (unique.size > MAX_IMAGES) throw ApiException.badRequest("TOO_MANY_IMAGES", "A product can show at most $MAX_IMAGES pictures")
        unique.forEach { requireApprovedImage(shopId, it) }
        replaceImages(productId, unique)
        return unique
    }

    /** An approved picture of this shop, or IMAGE_NOT_APPROVED / BAD_TYPE. */
    fun requireApprovedImage(shopId: Long, key: String): ShopFileView {
        val f = file(shopId, key)
        if (f.kind != FileKind.IMAGE) throw ApiException.badRequest("BAD_TYPE", "Only a picture can be used here")
        if (f.reviewStatus != MediaReviewStatus.APPROVED) {
            throw ApiException.conflict("IMAGE_NOT_APPROVED", "Only pictures the admin has approved can be used on products and ads")
        }
        return f
    }

    /** Products → pictures: add an approved picture to the gallery (cover if it has none). */
    @Transactional
    fun setPicture(caller: Caller, shopId: Long, productId: Long, key: String?, applyApproved: Boolean = false): com.healthplus.shop.product.ProductView {
        val p = products.findByIdAndShopId(productId, shopId) ?: throw ApiException.notFound("Product")
        if (changes.shouldQueue(applyApproved)) {
            return p.view().queued(
                changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.LISTING_PICTURE, "Product", productId, "${p.name}: picture", mapOf("key" to key)),
            )
        }
        if (key == null) {
            replaceImages(p.id!!, emptyList())
            p.imageUrl = null
        } else {
            requireApprovedImage(shopId, key)
            val current = keysOf(p.id!!)
            if (key !in current) {
                if (current.size >= MAX_IMAGES) throw ApiException.badRequest("TOO_MANY_IMAGES", "A product can show at most $MAX_IMAGES pictures")
                replaceImages(p.id!!, current + key)
            }
            p.imageUrl = MediaController.PATH + (keysOf(p.id!!).firstOrNull() ?: key)
        }
        p.updatedAt = Instant.now(clock)
        audit.record(caller, "LISTING_PICTURE", "Product", productId, shopId, key?.let { file(shopId, it).name } ?: "none")
        return p.view()
    }

    @Transactional
    fun removePicture(caller: Caller, shopId: Long, productId: Long, key: String, applyApproved: Boolean = false): com.healthplus.shop.product.ProductView {
        val p = products.findByIdAndShopId(productId, shopId) ?: throw ApiException.notFound("Product")
        if (changes.shouldQueue(applyApproved)) {
            return p.view().queued(
                changes.submit(caller, shopId, com.healthplus.shop.change.ChangeKind.LISTING_PICTURE_REMOVE, "Product", productId, "${p.name}: remove picture", mapOf("key" to key)),
            )
        }
        val next = keysOf(p.id!!).filter { it != key }
        replaceImages(p.id!!, next)
        p.imageUrl = next.firstOrNull()?.let { MediaController.PATH + it }
        p.updatedAt = Instant.now(clock)
        audit.record(caller, "LISTING_PICTURE", "Product", productId, shopId, "remove $key")
        return p.view()
    }

    /** Copy a source product's gallery onto a newly created listing (catalog keys need not belong to this shop). */
    @Transactional
    fun copyImages(fromProductId: Long, toProductId: Long) {
        val keys = keysOf(fromProductId)
        replaceImages(toProductId, keys)
        if (keys.isNotEmpty()) {
            jdbc.update("UPDATE products SET image_url = ? WHERE id = ?", MediaController.PATH + keys.first(), toProductId)
        }
    }

    @Transactional
    fun decide(caller: Caller, key: String, req: MediaDecisionRequest): AdminMediaView {
        val row = jdbc.query(
            "SELECT $columns, ${used("m")} used_by, m.shop_id FROM media_files m WHERE m.media_key = ?",
            { rs, _ -> Triple(view(rs), rs.getObject("shop_id")?.let { (it as Number).toLong() }, rs.getInt("used_by")) },
            key,
        ).firstOrNull() ?: throw ApiException.notFound("File")
        val f = row.first
        if (f.kind != FileKind.IMAGE) throw ApiException.badRequest("BAD_TYPE", "Only pictures are reviewed")
        if (f.reviewStatus == MediaReviewStatus.DRAFT) throw ApiException.conflict("NOT_UNDER_REVIEW", "The shop has not submitted this picture")
        val approved = req.approved!!
        if (!approved && req.reason.isNullOrBlank()) throw ApiException.badRequest("VALIDATION_FAILED", "reason: required to reject")
        if (f.reviewStatus == MediaReviewStatus.APPROVED && approved) return adminView(key)
        if (f.reviewStatus == MediaReviewStatus.APPROVED && !approved && f.usedBy > 0) {
            throw ApiException.conflict("FILE_IN_USE", "Products or ads still use this picture")
        }
        val status = if (approved) MediaReviewStatus.APPROVED else MediaReviewStatus.REJECTED
        val reason = if (approved) null else req.reason!!.trim()
        jdbc.update("UPDATE media_files SET review_status = ?, reject_reason = ? WHERE media_key = ?", status.name, reason, key)
        audit.record(caller, if (approved) "FILE_APPROVE" else "FILE_REJECT", "File", key, row.second, f.name)
        return adminView(key)
    }

    private fun adminView(key: String): AdminMediaView = jdbc.query(
        """SELECT $columns, m.shop_id, s.name shop_name, ${used("m")} used_by
           FROM media_files m LEFT JOIN shops s ON s.id = m.shop_id WHERE m.media_key = ?""",
        { rs, _ ->
            val f = view(rs)
            AdminMediaView(
                f.key, rs.getObject("shop_id")?.let { (it as Number).toLong() }, rs.getString("shop_name"),
                f.name, f.url, f.size, f.uploadedAt, f.uploader, f.reviewStatus, f.rejectReason, f.usedBy,
            )
        },
        key,
    ).first()

    private fun keysOf(productId: Long): List<String> = jdbc.query(
        "SELECT media_key FROM product_images WHERE product_id = ? ORDER BY position, id",
        { rs, _ -> rs.getString(1) }, productId,
    )

    private fun replaceImages(productId: Long, keys: List<String>) {
        jdbc.update("DELETE FROM product_images WHERE product_id = ?", productId)
        keys.forEachIndexed { i, k ->
            jdbc.update("INSERT INTO product_images (product_id, media_key, position) VALUES (?, ?, ?)", productId, k, i)
        }
    }

    private fun cleanName(raw: String?): String? =
        raw?.substringAfterLast('/')?.substringAfterLast('\\')?.replace(Regex("[\\p{Cntrl}]"), "")?.trim()?.take(200)?.ifEmpty { null }

    companion object {
        const val PDF = "application/pdf"
        const val IMAGE_MAX = 2L * 1024 * 1024
        const val PDF_MAX = 5L * 1024 * 1024
        /** Per shop. */
        const val LIMIT_BYTES = 200L * 1024 * 1024
        const val MAX_IMAGES = 8
    }
}
