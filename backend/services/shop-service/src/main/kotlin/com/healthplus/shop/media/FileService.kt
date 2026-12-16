package com.healthplus.shop.media

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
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
import javax.validation.constraints.Size

enum class FileKind { IMAGE, PDF }

/** A shop's file: a picture (usable as a product picture) or a PDF (certificates, licences, price lists…). */
data class ShopFileView(
    val key: String, val name: String, val kind: FileKind, val contentType: String, val size: Int, val uploadedAt: Instant,
    val uploader: String?, val url: String,
    /** Products using it as their picture; 0 = idle (not used anywhere, can be deleted). */
    val usedBy: Int,
) : Serializable

data class FilesSummaryView(val files: Int, val images: Int, val pdfs: Int, val idle: Int, val bytes: Long, val limitBytes: Long) : Serializable

data class FileProductView(val id: Long, val productNo: String, val name: String) : Serializable

data class RenameFileRequest(@field:NotBlank @field:Size(max = 200) val name: String)

data class PictureRequest(@field:NotBlank @field:Size(max = 120) val key: String)

/**
 * Files (app sidebar): the shop's uploaded files, kept in media_files with their shop. Pictures are served publicly at
 * /api/shop/media/{key} (product pictures); PDFs only to the shop, through /files/{key}/content.
 */
@Service
@Transactional(readOnly = true)
class FileService(
    private val jdbc: JdbcTemplate,
    private val products: ProductRepository,
    private val names: ActorNames,
    private val audit: Auditor,
    private val clock: Clock,
) {
    private fun used(alias: String) =
        "(SELECT COUNT(*) FROM products p WHERE p.shop_id = $alias.shop_id AND p.image_url = '${MediaController.PATH}' || $alias.media_key)"

    private fun view(rs: ResultSet): ShopFileView {
        val type = rs.getString("content_type")
        val key = rs.getString("media_key")
        val kind = if (type == PDF) FileKind.PDF else FileKind.IMAGE
        return ShopFileView(
            key, rs.getString("file_name") ?: key, kind, type, rs.getInt("byte_size"), rs.getTimestamp("created_at").toInstant(),
            rs.getString("uploader_name"), if (kind == FileKind.IMAGE) MediaController.PATH + key else "/api/shop/files/$key/content", rs.getInt("used_by"),
        )
    }

    private val columns = "m.media_key, m.file_name, m.content_type, m.byte_size, m.created_at, m.uploader_name"

    fun summary(shopId: Long): FilesSummaryView = jdbc.query(
        """SELECT COUNT(*) n, SUM(CASE WHEN m.content_type = '$PDF' THEN 0 ELSE 1 END) images, SUM(CASE WHEN m.content_type = '$PDF' THEN 1 ELSE 0 END) pdfs,
                  SUM(CASE WHEN ${used("m")} = 0 THEN 1 ELSE 0 END) idle, NVL(SUM(m.byte_size), 0) bytes
           FROM media_files m WHERE m.shop_id = ?""",
        { rs, _ -> FilesSummaryView(rs.getInt("n"), rs.getInt("images"), rs.getInt("pdfs"), rs.getInt("idle"), rs.getLong("bytes"), LIMIT_BYTES) }, shopId,
    ).first()

    /** Newest first; [kind] null = all; [idle] true = only files no product uses. */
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

    /** The products whose picture this is. */
    fun products(shopId: Long, key: String): List<FileProductView> {
        file(shopId, key)
        return products.findByShopIdAndImageUrl(shopId, MediaController.PATH + key)
            .map { FileProductView(it.id!!, it.productNo, it.name) }.sortedBy { it.name }
    }

    /** JPEG or PNG up to 2 MB, PDF up to 5 MB; the shop keeps at most [LIMIT_BYTES]. */
    @Transactional
    fun upload(caller: Caller, shopId: Long, file: MultipartFile): ShopFileView {
        val type = file.contentType
        val (ext, max) = when (type) {
            "image/jpeg" -> "jpg" to IMAGE_MAX
            "image/png" -> "png" to IMAGE_MAX
            PDF -> "pdf" to PDF_MAX
            else -> throw ApiException.badRequest("BAD_TYPE", "Only JPEG, PNG or PDF files")
        }
        if (file.isEmpty || file.size > max) throw ApiException.badRequest("BAD_SIZE", "The file is too large")
        val bytes = file.bytes
        if (type == PDF && !(bytes.size > 4 && String(bytes, 0, 5, Charsets.US_ASCII) == "%PDF-")) throw ApiException.badRequest("BAD_TYPE", "Not a PDF file")
        val used = jdbc.queryForObject("SELECT NVL(SUM(byte_size), 0) FROM media_files WHERE shop_id = ?", Long::class.java, shopId) ?: 0L
        if (used + bytes.size > LIMIT_BYTES) throw ApiException.conflict("STORAGE_FULL", "The shop's file storage is full; delete idle files first")
        val key = "f${UUID.randomUUID().toString().replace("-", "")}.$ext" // ≤ 40 chars: audit_log.entity_id
        val name = cleanName(file.originalFilename) ?: key
        jdbc.update(
            "INSERT INTO media_files (media_key, content_type, byte_size, content, uploaded_by, created_at, shop_id, file_name, uploader_name) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
            key, type, bytes.size, bytes, caller.userId, Timestamp.from(Instant.now(clock)), shopId, name, names.of(caller.userId, shopId),
        )
        audit.record(caller, "FILE_UPLOAD", "File", key, shopId, name)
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

    /** Only idle files: a picture still on a product must be replaced there first. */
    @Transactional
    fun delete(caller: Caller, shopId: Long, key: String) {
        val f = file(shopId, key)
        if (f.usedBy > 0) throw ApiException.conflict("FILE_IN_USE", "Products still use this picture")
        jdbc.update("DELETE FROM media_files WHERE shop_id = ? AND media_key = ?", shopId, key)
        audit.record(caller, "FILE_DELETE", "File", key, shopId, f.name)
    }

    /** Products → picture: one of the shop's pictures (or none). */
    @Transactional
    fun setPicture(caller: Caller, shopId: Long, productId: Long, key: String?) {
        val p = products.findByIdAndShopId(productId, shopId) ?: throw ApiException.notFound("Product")
        if (key != null && file(shopId, key).kind != FileKind.IMAGE) throw ApiException.badRequest("BAD_TYPE", "Only a picture can be a product picture")
        p.imageUrl = key?.let { MediaController.PATH + it }
        p.updatedAt = Instant.now(clock)
        audit.record(caller, "LISTING_PICTURE", "Product", productId, shopId, key?.let { file(shopId, it).name } ?: "none")
    }

    private fun cleanName(raw: String?): String? =
        raw?.substringAfterLast('/')?.substringAfterLast('\\')?.replace(Regex("[\\p{Cntrl}]"), "")?.trim()?.take(200)?.ifEmpty { null }

    companion object {
        const val PDF = "application/pdf"
        const val IMAGE_MAX = 2L * 1024 * 1024
        const val PDF_MAX = 5L * 1024 * 1024
        /** Per shop. */
        const val LIMIT_BYTES = 200L * 1024 * 1024
    }
}
