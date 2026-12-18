package com.healthplus.shop.api

import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.shop.media.FileKind
import com.healthplus.shop.media.FileProductView
import com.healthplus.shop.media.FileService
import com.healthplus.shop.media.FilesSummaryView
import com.healthplus.shop.media.PictureRequest
import com.healthplus.shop.media.RenameFileRequest
import com.healthplus.shop.media.ShopFileView
import com.healthplus.shop.shop.ShopContext
import com.healthplus.shop.support.Caller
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
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import java.nio.charset.StandardCharsets
import javax.validation.Valid
import javax.validation.constraints.Max
import javax.validation.constraints.Min

/** Files (app sidebar): the shop's pictures; idle ones (used by no product) can be deleted. */
@RestController
@RequestMapping("/api/shop")
@Validated
@Tag(name = "Files", description = "The shop's uploaded pictures")
class FileController(private val files: FileService, private val context: ShopContext) {

    @GetMapping("/files/summary")
    @Operation(summary = "How many files, pictures, PDFs and idle files; storage used and the limit")
    fun summary(caller: Caller): ApiResponse<FilesSummaryView> = ApiResponse.ok(files.summary(context.of(caller).id))

    @GetMapping("/files")
    @Operation(summary = "Files newest first: kind IMAGE or PDF (none = all), idle=true for files no product uses, q searches the name")
    fun list(
        caller: Caller, @RequestParam(required = false) kind: FileKind?, @RequestParam(defaultValue = "false") idle: Boolean,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "50") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<ShopFileView>> = ApiResponse.ok(files.list(context.of(caller).id, kind, idle, q, page, size))

    @PostMapping("/files", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Upload a JPEG or PNG (at most 2 MB) or a PDF (at most 5 MB); 200 MB per shop (STORAGE_FULL)")
    fun upload(caller: Caller, @RequestParam("file") file: MultipartFile): ApiResponse<ShopFileView> =
        ApiResponse.ok(files.upload(caller, context.writable(caller).id, file))

    @GetMapping("/files/{key:[A-Za-z0-9._-]+}/content")
    @Operation(summary = "The file itself (for PDFs, which are not public)")
    fun content(caller: Caller, @PathVariable key: String): ResponseEntity<ByteArray> {
        val shopId = context.of(caller).id
        val f = files.file(shopId, key)
        val (type, bytes) = files.content(shopId, key)
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(type))
            .cacheControl(CacheControl.noStore())
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(f.name, StandardCharsets.UTF_8).build().toString())
            .body(bytes)
    }

    @GetMapping("/files/{key:[A-Za-z0-9._-]+}/products")
    @Operation(summary = "The products using this picture")
    fun products(caller: Caller, @PathVariable key: String): ApiResponse<List<FileProductView>> = ApiResponse.ok(files.products(context.of(caller).id, key))

    @PatchMapping("/files/{key:[A-Za-z0-9._-]+}")
    @Operation(summary = "Rename a file")
    fun rename(caller: Caller, @PathVariable key: String, @Valid @RequestBody req: RenameFileRequest): ApiResponse<ShopFileView> =
        ApiResponse.ok(files.rename(caller, context.writable(caller).id, key, req))

    @DeleteMapping("/files/{key:[A-Za-z0-9._-]+}")
    @Operation(summary = "Delete an idle file (FILE_IN_USE while a product shows it)")
    fun delete(caller: Caller, @PathVariable key: String): ApiResponse<Unit> {
        files.delete(caller, context.writable(caller).id, key)
        return ApiResponse.ok(Unit)
    }

    @PutMapping("/listings/{id:\\d+}/picture")
    @Operation(summary = "Add an approved picture to a listing (cover if it has none); only approved pictures")
    fun setPicture(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: PictureRequest): ApiResponse<com.healthplus.shop.product.ProductView> =
        ApiResponse.ok(files.setPicture(caller, context.writable(caller).id, id, req.key))

    @DeleteMapping("/listings/{id:\\d+}/picture")
    @Operation(summary = "Take every picture off a listing")
    fun removePicture(caller: Caller, @PathVariable id: Long): ApiResponse<com.healthplus.shop.product.ProductView> =
        ApiResponse.ok(files.setPicture(caller, context.writable(caller).id, id, null))

    @DeleteMapping("/listings/{id:\\d+}/pictures/{key:[A-Za-z0-9._-]+}")
    @Operation(summary = "Take one picture off a listing")
    fun removeOnePicture(caller: Caller, @PathVariable id: Long, @PathVariable key: String): ApiResponse<com.healthplus.shop.product.ProductView> =
        ApiResponse.ok(files.removePicture(caller, context.writable(caller).id, id, key))
}
