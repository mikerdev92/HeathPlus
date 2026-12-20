package com.healthplus.media.api

import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.kit.ActingShop
import com.healthplus.kit.Caller
import com.healthplus.media.clients.FileProductView
import com.healthplus.media.clients.People
import com.healthplus.media.files.AdminMediaView
import com.healthplus.media.files.FileKind
import com.healthplus.media.files.FileService
import com.healthplus.media.files.FilesSummaryView
import com.healthplus.kit.DecisionRequest
import com.healthplus.media.files.MediaInfo
import com.healthplus.media.files.MediaReviewStatus
import com.healthplus.media.files.MediaVariants
import com.healthplus.media.files.MediaView
import com.healthplus.media.files.RenameFileRequest
import com.healthplus.media.files.ShopFileView
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.CacheControl
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import javax.validation.Valid
import javax.validation.constraints.Max
import javax.validation.constraints.Min

/** The shop an /api/shop/files call acts on (the gateway resolved it with staff-service). */
private fun shop(caller: Caller): Long {
    caller.requireUser()
    return ActingShop.require().id
}

private fun writable(caller: Caller): Long {
    caller.requireUser()
    return ActingShop.require().requireWritable().id
}

/**
 * Pictures. GET is public (the gateway lets it through without a token) so image loaders can fetch it; uploads need
 * a signed-in user. Pictures are stored in Oracle so the service needs no extra storage account.
 */
@RestController
@RequestMapping("/api/shop/media")
@Tag(name = "Media", description = "Product and ad pictures")
class MediaController(private val files: FileService, private val variants: MediaVariants, private val people: People) {
    @GetMapping("/{key:[A-Za-z0-9._-]+}")
    @Operation(summary = "A stored picture (public). Optional size=s (320px) or size=m (960px); omit for the original.")
    fun get(@PathVariable key: String, @RequestParam(name = "size", required = false) size: String?): ResponseEntity<ByteArray> {
        val (type, original) = files.picture(key) ?: throw ApiException.notFound("Picture")
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(type))
            .cacheControl(CacheControl.maxAge(7, TimeUnit.DAYS).cachePublic())
            .eTag(variants.tag(key, size))
            .body(variants.bytes(key, type, original, size))
    }

    @PostMapping(consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    @Operation(summary = "Upload a JPEG or PNG picture (at most 2 MB); returns its path for products.imageUrl")
    fun upload(
        caller: Caller, @RequestParam("file") file: MultipartFile, @RequestHeader(name = "X-Shop-Id", required = false) shopHeader: Long?,
    ): ApiResponse<MediaView> {
        val user = caller.requireUser()
        // History → Files: the shop it was uploaded for (one the caller acts on or owns, else their own shop).
        val shopId = shopHeader?.takeIf { ActingShop.current()?.id == it || people.shop(it)?.ownerUserId == user } ?: people.ownedBy(user)?.id
        val f = files.upload(caller, shopId, file, keyPrefix = "u")
        return ApiResponse.ok(MediaView(f.key, f.url, f.size))
    }
}

/** Files (app sidebar): the shop's pictures; idle ones (used by no product or ad) can be deleted. */
@RestController
@RequestMapping("/api/shop")
@Validated
@Tag(name = "Files", description = "The shop's uploaded pictures")
class FileController(private val files: FileService) {
    @GetMapping("/files/summary")
    @Operation(summary = "How many files, pictures, PDFs and idle files; storage used and the limit")
    fun summary(caller: Caller): ApiResponse<FilesSummaryView> = ApiResponse.ok(files.summary(shop(caller)))

    @GetMapping("/files")
    @Operation(summary = "Files newest first: kind IMAGE or PDF (none = all), idle=true for files no product uses, q searches the name")
    fun list(
        caller: Caller, @RequestParam(required = false) kind: FileKind?, @RequestParam(defaultValue = "false") idle: Boolean,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "50") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<ShopFileView>> = ApiResponse.ok(files.list(shop(caller), kind, idle, q, page, size))

    @PostMapping("/files", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Upload a JPEG or PNG (at most 2 MB); 200 MB per shop (STORAGE_FULL)")
    fun upload(caller: Caller, @RequestParam("file") file: MultipartFile): ApiResponse<ShopFileView> =
        ApiResponse.ok(files.upload(caller, writable(caller), file))

    @GetMapping("/files/{key:[A-Za-z0-9._-]+}/content")
    @Operation(summary = "The file itself (for PDFs, which are not public)")
    fun content(caller: Caller, @PathVariable key: String): ResponseEntity<ByteArray> {
        val shopId = shop(caller)
        val name = files.info(shopId, key).name ?: key
        val (type, bytes) = files.content(shopId, key)
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(type))
            .cacheControl(CacheControl.noStore())
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(name, StandardCharsets.UTF_8).build().toString())
            .body(bytes)
    }

    @GetMapping("/files/{key:[A-Za-z0-9._-]+}/products")
    @Operation(summary = "The products using this picture")
    fun products(caller: Caller, @PathVariable key: String): ApiResponse<List<FileProductView>> = ApiResponse.ok(files.products(shop(caller), key))

    @PutMapping("/files/{key:[A-Za-z0-9._-]+}/name")
    @Operation(summary = "Rename a file")
    fun rename(caller: Caller, @PathVariable key: String, @Valid @RequestBody req: RenameFileRequest): ApiResponse<ShopFileView> =
        ApiResponse.ok(files.rename(caller, writable(caller), key, req))

    @PostMapping("/files/{key:[A-Za-z0-9._-]+}/actions/submit")
    @Operation(summary = "Send a draft or rejected picture to the platform for approval")
    fun submit(caller: Caller, @PathVariable key: String): ApiResponse<ShopFileView> = ApiResponse.ok(files.submit(caller, writable(caller), key))

    @DeleteMapping("/files/{key:[A-Za-z0-9._-]+}")
    @Operation(summary = "Delete an idle file (FILE_IN_USE while a product or ad shows it)")
    fun delete(caller: Caller, @PathVariable key: String): ApiResponse<Unit> {
        files.delete(caller, writable(caller), key)
        return ApiResponse.ok(Unit)
    }
}

/** Admin panel: the pictures shops sent for approval. */
@RestController
@RequestMapping("/api/admin/media")
@Validated
@Tag(name = "Media (admin)", description = "Picture approval")
class AdminMediaController(private val files: FileService) {
    @GetMapping
    @Operation(summary = "Shop-uploaded pictures waiting for, or already given, an approval")
    fun media(
        caller: Caller, @RequestParam(required = false) status: MediaReviewStatus?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<AdminMediaView>> {
        caller.requireStaff()
        return ApiResponse.ok(files.adminPage(status, q, page, size))
    }

    @PutMapping("/{key:[A-Za-z0-9._-]+}/decision")
    @Operation(summary = "Approve a picture for products and ads, or reject it with a reason")
    fun decide(caller: Caller, @PathVariable key: String, @Valid @RequestBody req: DecisionRequest): ApiResponse<AdminMediaView> =
        ApiResponse.ok(files.decide(caller.requireStaff(), key, req))
}

/** Other services only (not routed by the gateway). */
@RestController
@RequestMapping("/internal/media")
class InternalMediaController(private val files: FileService) {
    /** 404 when the shop has no such file. */
    @GetMapping("/{shopId}/{key}")
    fun media(@PathVariable shopId: Long, @PathVariable key: String): MediaInfo = files.info(shopId, key)
}
