package com.healthplus.shop.media

import com.healthplus.common.api.ApiResponse
import com.healthplus.common.error.ApiException
import com.healthplus.shop.support.Caller
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.CacheControl
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit

data class MediaView(val key: String, val url: String, val size: Int)

/**
 * Product pictures. GET is public (the gateway lets it through without a token) so image loaders can fetch it;
 * uploads need a signed-in user. Pictures are stored in Oracle so the service needs no extra storage account.
 */
@RestController
@RequestMapping("/api/shop/media")
@Tag(name = "Media", description = "Product pictures")
class MediaController(
    private val jdbc: JdbcTemplate,
    private val shops: com.healthplus.shop.domain.ShopRepository,
    private val names: com.healthplus.shop.staff.ActorNames,
    private val variants: MediaVariants,
) {

    @GetMapping("/{key:[A-Za-z0-9._-]+}")
    @Operation(summary = "A stored picture (public). Optional size=s (320px) or size=m (960px); omit for the original.")
    fun get(@PathVariable key: String, @RequestParam(name = "size", required = false) size: String?): ResponseEntity<ByteArray> {
        val row = jdbc.query("SELECT content_type, content FROM media_files WHERE media_key = ?", { rs, _ ->
            rs.getString(1) to rs.getBytes(2)
        }, key).firstOrNull()?.takeIf { it.first.startsWith("image/") } ?: throw ApiException.notFound("Picture")
        val body = variants.bytes(key, row.first, row.second, size)
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(row.first))
            .cacheControl(CacheControl.maxAge(7, TimeUnit.DAYS).cachePublic())
            .eTag(variants.tag(key, size))
            .body(body)
    }

    @PostMapping(consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    @Operation(summary = "Upload a JPEG or PNG picture (at most 2 MB); returns its path for products.imageUrl")
    fun upload(
        caller: Caller, @RequestParam("file") file: MultipartFile,
        @org.springframework.web.bind.annotation.RequestHeader(name = "X-Shop-Id", required = false) shopHeader: Long?,
    ): ApiResponse<MediaView> {
        val user = caller.requireUser()
        val type = file.contentType
        val ext = when (type) { "image/jpeg" -> "jpg"; "image/png" -> "png"; else -> throw ApiException.badRequest("BAD_TYPE", "Only JPEG or PNG pictures") }
        if (file.isEmpty || file.size > MAX_BYTES) throw ApiException.badRequest("BAD_SIZE", "The picture must be under 2 MB")
        val bytes = file.bytes
        val key = "upload-${UUID.randomUUID()}.$ext"
        // History → Files: the shop it was uploaded for (a staff member's X-Shop-Id, checked by StaffAccessInterceptor, else their own shop).
        val shopId = shopHeader?.takeIf { (org.springframework.web.context.request.RequestContextHolder.getRequestAttributes()
            ?.getAttribute(com.healthplus.shop.staff.StaffAccessInterceptor.ACTING_SHOP, 0) as? com.healthplus.shop.shop.ShopRef)?.id == it || shops.findById(it).map { s -> s.ownerUserId == user }.orElse(false) }
            ?: shops.findByOwnerUserId(user)?.id
        val name = file.originalFilename?.substringAfterLast('/')?.substringAfterLast('\\')?.trim()?.take(200)?.ifEmpty { null }
        jdbc.update(
            "INSERT INTO media_files (media_key, content_type, byte_size, content, uploaded_by, created_at, shop_id, file_name, uploader_name, review_status) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING')",
            key, type, bytes.size, bytes, user, Timestamp.from(Instant.now()), shopId, name, names.of(user, shopId),
        )
        return ApiResponse.ok(MediaView(key, PATH + key, bytes.size))
    }

    companion object {
        const val PATH = "/api/shop/media/"
        private const val MAX_BYTES = 2L * 1024 * 1024
    }
}
