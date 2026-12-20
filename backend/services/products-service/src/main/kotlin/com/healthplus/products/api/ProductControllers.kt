package com.healthplus.products.api

import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.kit.ActingShop
import com.healthplus.kit.Caller
import com.healthplus.products.domain.HistoryPeriod
import com.healthplus.products.domain.HistoryReason
import com.healthplus.products.domain.ListingStatus
import com.healthplus.products.domain.PhotoStatus
import com.healthplus.products.domain.PriceKind
import com.healthplus.products.domain.PriceRequestStatus
import com.healthplus.products.domain.ProductKind
import com.healthplus.products.domain.ReviewStatus
import com.healthplus.products.product.Csv
import com.healthplus.products.product.DraftRequest
import com.healthplus.products.product.DuplicateRequest
import com.healthplus.products.product.DuplicateResult
import com.healthplus.products.product.FeaturedRequest
import com.healthplus.products.product.HintsRequest
import com.healthplus.products.product.InventoryHistoryView
import com.healthplus.products.product.InventoryRequest
import com.healthplus.products.product.ListingDetailView
import com.healthplus.products.product.ListingDetailsRequest
import com.healthplus.products.product.ListingQuery
import com.healthplus.products.product.ListingService
import com.healthplus.products.product.ListingSort
import com.healthplus.products.product.ListingTrashClassRequest
import com.healthplus.products.product.LowestPriceItemView
import com.healthplus.products.product.LowestPricePageView
import com.healthplus.products.product.LowestPriceQuery
import com.healthplus.products.product.LowestPriceSort
import com.healthplus.products.product.MinPriceRequestBody
import com.healthplus.products.product.PhotoRequestBody
import com.healthplus.products.product.PhotoRequestView
import com.healthplus.products.product.PictureRequest
import com.healthplus.products.product.PictureService
import com.healthplus.products.product.PriceHistoryView
import com.healthplus.products.product.PriceRequest
import com.healthplus.products.product.ProductExtras
import com.healthplus.products.product.ProductExtrasService
import com.healthplus.products.product.ProductMenuView
import com.healthplus.products.product.ProductView
import com.healthplus.products.product.RequestReasonBody
import com.healthplus.products.product.SubmissionQuery
import com.healthplus.products.product.SubmissionService
import com.healthplus.products.product.TabbedPage
import com.healthplus.products.product.TrashClassRequest
import com.healthplus.products.product.TrashClassView
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.ZoneId
import javax.validation.Valid
import javax.validation.constraints.Max
import javax.validation.constraints.Min
import javax.validation.constraints.Size

internal const val TZ = "Asia/Shanghai"

internal fun zone(tz: String): ZoneId = try {
    ZoneId.of(tz)
} catch (e: Exception) {
    throw ApiException.badRequest("VALIDATION_FAILED", "Unknown time zone: $tz")
}

/** The shop the call acts on (the gateway resolved it and checked the caller's permissions for the path). */
internal fun read(): Long = ActingShop.require().id

/** As [read], for changes: not while the shop is suspended or the platform is under maintenance. */
internal fun write(): Long = ActingShop.require().requireWritable().id

@RestController
@RequestMapping("/api/shop")
@Validated
@Tag(name = "Products", description = "Approved listings, the Under review page, pictures and history")
class ListingController(
    private val listings: ListingService,
    private val submissions: SubmissionService,
    private val pictures: PictureService,
) {
    // ---- Approved listings ----

    @GetMapping("/listings")
    @Operation(summary = "Approved listings: one page of a status tab, plus each tab's count. Filters match ANY ticked box.")
    fun listings(
        caller: Caller,
        @RequestParam(required = false) status: ListingStatus?,
        @RequestParam(required = false) kind: ProductKind?,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "LATEST") sort: ListingSort,
        @RequestParam(defaultValue = "false") asc: Boolean,
        @RequestParam(defaultValue = "false") outOfStock: Boolean,
        @RequestParam(defaultValue = "false") noInventory: Boolean,
        @RequestParam(defaultValue = "false") noPrice: Boolean,
        @RequestParam(defaultValue = "1") @Min(1) page: Int,
        @RequestParam(defaultValue = "10") @Min(1) @Max(100) size: Int,
    ): ApiResponse<TabbedPage<ProductView>> = ApiResponse.ok(
        listings.page(read(), ListingQuery(status, kind, q, sort, asc, outOfStock, noInventory, noPrice), page, size),
    )

    @GetMapping("/listings/{id:\\d+}")
    fun listing(caller: Caller, @PathVariable id: Long): ApiResponse<ListingDetailView> = ApiResponse.ok(listings.detail(read(), id))

    @PutMapping("/listings/{id:\\d+}/price")
    @Operation(summary = "Price modal (a product with options sets each option)")
    fun setPrice(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: PriceRequest): ApiResponse<ProductView> =
        ApiResponse.ok(listings.setPrice(caller, write(), id, req))

    @PutMapping("/listings/{id:\\d+}/inventory")
    @Operation(summary = "Inventory modal; reason required")
    fun setInventory(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: InventoryRequest): ApiResponse<ProductView> =
        ApiResponse.ok(listings.setInventory(caller, write(), id, req))

    @PutMapping("/listings/{id:\\d+}")
    @Operation(summary = "Product Edit page save")
    fun saveListing(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ListingDetailsRequest): ApiResponse<ListingDetailView> =
        ApiResponse.ok(listings.saveDetails(caller, write(), id, req))

    @PostMapping("/listings/{id:\\d+}/actions/trash")
    fun trashListing(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(listings.trash(caller, write(), id))

    @PostMapping("/listings/{id:\\d+}/actions/restore")
    fun restoreListing(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(listings.restore(caller, write(), id))

    @PostMapping("/listings/{id:\\d+}/actions/unban")
    @Operation(summary = "Ask to put a banned listing back on sale")
    fun unbanListing(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(listings.unban(caller, write(), id))

    @DeleteMapping("/listings/{id:\\d+}")
    @Operation(summary = "Delete a listing in Trash for good")
    fun deleteListing(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(listings.delete(caller, write(), id))

    @GetMapping("/listings/{id:\\d+}/inventory-history")
    fun inventoryHistory(
        caller: Caller, @PathVariable id: Long,
        @RequestParam(defaultValue = "ALL") period: HistoryPeriod, @RequestParam(required = false) reason: HistoryReason?,
        @RequestParam(required = false) q: String?, @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<InventoryHistoryView> = ApiResponse.ok(listings.inventoryHistory(read(), id, period, reason, q, zone(tz), page, size))

    @GetMapping("/listings/{id:\\d+}/price-history")
    fun priceHistory(
        caller: Caller, @PathVariable id: Long,
        @RequestParam(defaultValue = "ALL") period: HistoryPeriod, @RequestParam(required = false) reason: HistoryReason?,
        @RequestParam(required = false) q: String?, @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
        @RequestParam(defaultValue = "PRICE") kind: PriceKind,
    ): ApiResponse<PriceHistoryView> = ApiResponse.ok(listings.priceHistory(read(), id, period, reason, q, zone(tz), page, size, kind))

    // ---- Pictures ----

    @PutMapping("/listings/{id:\\d+}/picture")
    @Operation(summary = "Add an approved picture to a listing (cover if it has none); only approved pictures")
    fun setPicture(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: PictureRequest): ApiResponse<ProductView> =
        ApiResponse.ok(pictures.setPicture(caller, write(), id, req.key))

    @DeleteMapping("/listings/{id:\\d+}/picture")
    @Operation(summary = "Take every picture off a listing")
    fun removePicture(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> =
        ApiResponse.ok(pictures.setPicture(caller, write(), id, null))

    @DeleteMapping("/listings/{id:\\d+}/pictures/{key:[A-Za-z0-9._-]+}")
    @Operation(summary = "Take one picture off a listing")
    fun removeOnePicture(caller: Caller, @PathVariable id: Long, @PathVariable key: String): ApiResponse<ProductView> =
        ApiResponse.ok(pictures.removePicture(caller, write(), id, key))

    // ---- Under review ----

    @GetMapping("/submissions")
    fun submissions(
        caller: Caller,
        @RequestParam(required = false) status: ReviewStatus?, @RequestParam(required = false) kind: ProductKind?,
        @RequestParam(required = false) q: String?, @RequestParam(defaultValue = "false") scheduledOnly: Boolean,
        @RequestParam(defaultValue = "LATEST") sort: ListingSort, @RequestParam(defaultValue = "false") asc: Boolean,
        @RequestParam(defaultValue = "false") outOfStock: Boolean, @RequestParam(defaultValue = "false") noInventory: Boolean,
        @RequestParam(defaultValue = "false") noPrice: Boolean,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "10") @Min(1) @Max(100) size: Int,
    ): ApiResponse<TabbedPage<ProductView>> = ApiResponse.ok(
        submissions.page(read(), SubmissionQuery(status, kind, q, scheduledOnly, sort, asc, outOfStock, noInventory, noPrice), page, size),
    )

    @GetMapping("/submissions/{id:\\d+}")
    fun submission(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(submissions.get(read(), id))

    @PostMapping("/submissions")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create draft")
    fun createDraft(caller: Caller, @Valid @RequestBody req: DraftRequest): ApiResponse<ProductView> =
        ApiResponse.ok(submissions.createDraft(caller, write(), req))

    @PutMapping("/submissions/{id:\\d+}")
    fun updateDraft(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: DraftRequest): ApiResponse<ProductView> =
        ApiResponse.ok(submissions.updateDraft(caller, write(), id, req))

    @PutMapping("/submissions/{id:\\d+}/price")
    @Operation(summary = "Under review: set the price, or each option's price")
    fun setSubmissionPrice(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: PriceRequest): ApiResponse<ProductView> =
        ApiResponse.ok(submissions.setPrice(caller, write(), id, req))

    @PutMapping("/submissions/{id:\\d+}/inventory")
    @Operation(summary = "Under review: set inventory (reason required), or each option's inventory")
    fun setSubmissionInventory(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: InventoryRequest): ApiResponse<ProductView> =
        ApiResponse.ok(submissions.setInventory(caller, write(), id, req))

    @PostMapping("/submissions/{id:\\d+}/actions/submit")
    fun submit(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(submissions.submit(caller, write(), id))

    @PostMapping("/submissions/{id:\\d+}/actions/withdraw")
    fun withdraw(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(submissions.withdraw(caller, write(), id))

    @PostMapping("/submissions/{id:\\d+}/actions/trash")
    fun trashSubmission(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(submissions.trash(caller, write(), id))

    @PostMapping("/submissions/{id:\\d+}/actions/restore")
    fun restoreSubmission(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(submissions.restore(caller, write(), id))

    @DeleteMapping("/submissions/{id:\\d+}")
    fun deleteSubmission(caller: Caller, @PathVariable id: Long): ApiResponse<Unit> {
        submissions.delete(caller, write(), id)
        return ApiResponse.ok(Unit)
    }
}

/** Product actions with permissions of their own, and the sidebar's Products sheet. */
@RestController
@RequestMapping("/api/shop")
@Validated
@Tag(name = "Product extras", description = "Featured, hints, reset, downloads, trash classes, photography, lowest price, duplication")
class ProductExtrasController(private val extras: ProductExtras, private val more: ProductExtrasService) {
    @PutMapping("/listings/{id:\\d+}/featured")
    @Operation(summary = "Featured (recommended) in the store on or off")
    fun featured(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: FeaturedRequest): ApiResponse<ProductView> =
        ApiResponse.ok(extras.setFeatured(caller, write(), id, req.featured!!))

    @PutMapping("/listings/{id:\\d+}/hints")
    @Operation(summary = "Hints customers see on the product (at most 5, each at most 60 characters; TOO_MANY_HINTS, HINT_TOO_LONG)")
    fun hints(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: HintsRequest): ApiResponse<ProductView> =
        ApiResponse.ok(extras.setHints(caller, write(), id, req.hints!!))

    @PostMapping("/listings/{id:\\d+}/actions/reset")
    @Operation(summary = "Put the details and price back as they were before the last edit (NOTHING_TO_RESET)")
    fun reset(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(extras.reset(caller, write(), id))

    @GetMapping("/listings/export", produces = ["text/csv"])
    @Operation(summary = "Every approved listing as CSV")
    fun exportProducts(caller: Caller): ResponseEntity<ByteArray> = Csv.download(extras.exportProducts(read()), "products.csv")

    @GetMapping("/listings/inventory-export", produces = ["text/csv"])
    @Operation(summary = "Stock per product and option, with its value at price and at cost, as CSV")
    fun exportInventory(caller: Caller): ResponseEntity<ByteArray> = Csv.download(extras.exportInventory(read()), "inventory.csv")

    @PutMapping("/listings/{id:\\d+}/trash-class")
    @Operation(summary = "Set the trash classification a listing uses (0 = Other)")
    fun setTrashClass(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ListingTrashClassRequest): ApiResponse<ProductView> =
        ApiResponse.ok(more.setListingTrashClass(caller, write(), id, req.classId))

    @GetMapping("/product-menu")
    @Operation(summary = "Counts of the sidebar's Products sheet")
    fun productMenu(caller: Caller): ApiResponse<ProductMenuView> = ApiResponse.ok(more.menuCounts(read()))

    @GetMapping("/trash-classes")
    @Operation(summary = "Trash classifications with how many listings use each; id 0 is \"Other\"")
    fun trashClasses(caller: Caller): ApiResponse<List<TrashClassView>> = ApiResponse.ok(more.trashClasses(read()))

    @PostMapping("/trash-classes")
    @Operation(summary = "Add a trash classification (409 TRASH_CLASS_NAME_TAKEN)")
    @ResponseStatus(HttpStatus.CREATED)
    fun addTrashClass(caller: Caller, @Valid @RequestBody req: TrashClassRequest): ApiResponse<List<TrashClassView>> =
        ApiResponse.ok(more.saveTrashClass(caller, write(), null, req))

    @PutMapping("/trash-classes/{id}")
    @Operation(summary = "Change a trash classification; for \"Other\" (0) only the days")
    fun editTrashClass(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: TrashClassRequest): ApiResponse<List<TrashClassView>> =
        ApiResponse.ok(more.saveTrashClass(caller, write(), id, req))

    @DeleteMapping("/trash-classes/{id}")
    @Operation(summary = "Delete a trash classification; its listings move to \"Other\"")
    fun deleteTrashClass(caller: Caller, @PathVariable id: Long): ApiResponse<List<TrashClassView>> =
        ApiResponse.ok(more.deleteTrashClass(caller, write(), id))

    @GetMapping("/photo-requests")
    @Operation(summary = "Photography requests, newest first, with counts per status (ALL included)")
    fun photoRequests(
        caller: Caller, @RequestParam(required = false) status: PhotoStatus?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "100") @Min(1) @Max(100) size: Int,
    ): ApiResponse<TabbedPage<PhotoRequestView>> = ApiResponse.ok(more.photoRequests(read(), status, page, size))

    @PostMapping("/photo-requests")
    @Operation(summary = "Send a shoot request (starts Submitted; contact defaults to the shop's phone)")
    @ResponseStatus(HttpStatus.CREATED)
    fun createPhoto(caller: Caller, @Valid @RequestBody req: PhotoRequestBody): ApiResponse<PhotoRequestView> =
        ApiResponse.ok(more.createPhotoRequest(caller, write(), req))

    @PutMapping("/photo-requests/{id}")
    @Operation(summary = "Change a request that is still Submitted (409 PHOTO_REQUEST_ACCEPTED)")
    fun updatePhoto(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: PhotoRequestBody): ApiResponse<PhotoRequestView> =
        ApiResponse.ok(more.updatePhotoRequest(caller, write(), id, req))

    @DeleteMapping("/photo-requests/{id}")
    @Operation(summary = "Withdraw a request that is still Submitted")
    fun cancelPhoto(caller: Caller, @PathVariable id: Long): ApiResponse<Unit> {
        more.cancelPhotoRequest(caller, write(), id)
        return ApiResponse.ok(Unit)
    }

    @GetMapping("/lowest-price")
    @Operation(summary = "Lowest-price management: Product list or Request change tab")
    fun lowestPrice(
        caller: Caller, @RequestParam(defaultValue = "false") requestsOnly: Boolean, @RequestParam(required = false) kind: ProductKind?,
        @RequestParam(required = false) requestStatus: PriceRequestStatus?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "LATEST") sort: LowestPriceSort, @RequestParam(defaultValue = "false") asc: Boolean,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "50") @Min(1) @Max(100) size: Int,
    ): ApiResponse<LowestPricePageView> =
        ApiResponse.ok(more.lowestPrice(read(), LowestPriceQuery(requestsOnly, kind, requestStatus, q, sort, asc), page, size))

    @GetMapping("/lowest-price/{productId}")
    fun lowestPriceItem(caller: Caller, @PathVariable productId: Long): ApiResponse<LowestPriceItemView> =
        ApiResponse.ok(more.lowestPriceItem(read(), productId))

    @PostMapping("/lowest-price/requests")
    @Operation(summary = "Ask the platform to change minimum prices (each request starts Submitted)")
    @ResponseStatus(HttpStatus.CREATED)
    fun requestMinPrices(caller: Caller, @Valid @RequestBody req: MinPriceRequestBody): ApiResponse<Int> =
        ApiResponse.ok(more.requestMinPrices(caller, write(), req))

    @PutMapping("/lowest-price/requests/reason")
    @Operation(summary = "Set the shop's reason on products' change requests")
    fun setRequestReason(caller: Caller, @Valid @RequestBody req: RequestReasonBody): ApiResponse<Int> =
        ApiResponse.ok(more.setRequestReason(caller, write(), req))

    @GetMapping("/catalogue")
    @Operation(summary = "Product duplication search: other shops' products on sale that allow duplication")
    fun catalogue(
        caller: Caller, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "50") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<ProductView>> = ApiResponse.ok(more.catalogue(read(), q, page, size))

    @GetMapping("/catalogue/by-ids")
    fun catalogueByIds(caller: Caller, @RequestParam @Size(max = 100) ids: List<Long>): ApiResponse<List<ProductView>> =
        ApiResponse.ok(more.catalogueByIds(read(), ids))

    @PostMapping("/duplicates")
    @Operation(summary = "Duplicate catalogue products into this shop; they go to review (Under review)")
    @ResponseStatus(HttpStatus.CREATED)
    fun duplicate(caller: Caller, @Valid @RequestBody req: DuplicateRequest): ApiResponse<DuplicateResult> =
        ApiResponse.ok(more.duplicate(caller, write(), req))
}
