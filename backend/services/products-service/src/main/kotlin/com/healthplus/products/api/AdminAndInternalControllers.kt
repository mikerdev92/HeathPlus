package com.healthplus.products.api

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.kit.Caller
import com.healthplus.products.admin.ProductAdminService
import com.healthplus.products.domain.ListingStatus
import com.healthplus.products.domain.PhotoStatus
import com.healthplus.products.domain.PriceRequestStatus
import com.healthplus.products.domain.ProductKind
import com.healthplus.products.domain.ReviewStatus
import com.healthplus.products.product.BulkReasonRequest
import com.healthplus.products.product.BulkResult
import com.healthplus.products.product.ConsignorSetRequest
import com.healthplus.products.product.FeaturedRequest
import com.healthplus.products.product.HintsRequest
import com.healthplus.products.product.InventoryRequest
import com.healthplus.products.product.ListingDetailsRequest
import com.healthplus.products.product.ListingQuery
import com.healthplus.products.product.ListingService
import com.healthplus.products.product.ListingSort
import com.healthplus.products.product.ListingTrashClassRequest
import com.healthplus.products.product.MinPriceRequestView
import com.healthplus.products.product.PhotoRequestView
import com.healthplus.products.product.PictureService
import com.healthplus.products.product.PriceRequest
import com.healthplus.products.product.PriceSetRequest
import com.healthplus.products.product.ProductExtras
import com.healthplus.products.product.ProductExtrasService
import com.healthplus.products.product.ProductView
import com.healthplus.products.product.ReasonRequest
import com.healthplus.products.product.StockMoveRequest
import com.healthplus.products.product.StockMoveResult
import com.healthplus.products.product.StockService
import com.healthplus.products.product.SubmissionQuery
import com.healthplus.products.product.SubmissionService
import com.healthplus.products.product.TabbedPage
import com.healthplus.products.product.TrashClassRequest
import com.healthplus.products.sync.ProductSnapshot
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate
import javax.validation.Valid
import javax.validation.constraints.Max
import javax.validation.constraints.Min
import javax.validation.constraints.Size

data class PhotoMoveRequest(
    val status: PhotoStatus = PhotoStatus.ACCEPTED,
    @field:DateTimeFormat(iso = DateTimeFormat.ISO.DATE) val expectedDate: LocalDate? = null,
)

data class MinPriceDecision(val approve: Boolean = true, @field:Size(max = 500) val reason: String? = null)

/** The Administration Department's product pages: listings, the review queue, minimum prices and photography. */
@RestController
@RequestMapping("/api/admin")
@Validated
@Tag(name = "Admin products")
class AdminProductController(
    private val listings: ListingService,
    private val submissions: SubmissionService,
    private val moderation: ProductAdminService,
    private val more: ProductExtrasService,
) {
    @GetMapping("/listings")
    fun listings(
        caller: Caller, @RequestParam(required = false) shopId: Long?, @RequestParam(required = false) status: ListingStatus?,
        @RequestParam(required = false) kind: ProductKind?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "LATEST") sort: ListingSort, @RequestParam(defaultValue = "false") asc: Boolean,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<TabbedPage<ProductView>> {
        caller.requireStaff()
        return ApiResponse.ok(listings.page(shopId, ListingQuery(status, kind, q, sort, asc), page, size))
    }

    @GetMapping("/submissions")
    @Operation(summary = "Review queue: products shops sent for review (status=REVIEWING)")
    fun submissions(
        caller: Caller, @RequestParam(required = false) shopId: Long?, @RequestParam(defaultValue = "REVIEWING") status: ReviewStatus?,
        @RequestParam(required = false) kind: ProductKind?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<TabbedPage<ProductView>> {
        caller.requireStaff()
        return ApiResponse.ok(submissions.page(shopId, SubmissionQuery(status, kind, q), page, size))
    }

    @GetMapping("/products/{id:\\d+}")
    fun product(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> {
        caller.requireStaff()
        return ApiResponse.ok(moderation.get(id))
    }

    @PostMapping("/products/{id:\\d+}/approve")
    fun approve(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(moderation.approve(caller.requireStaff(), id))

    @PostMapping("/products/{id:\\d+}/reject")
    fun reject(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ReasonRequest): ApiResponse<ProductView> =
        ApiResponse.ok(moderation.reject(caller.requireStaff(), id, req.reason))

    @PostMapping("/products/{id:\\d+}/ban")
    fun ban(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ReasonRequest): ApiResponse<ProductView> =
        ApiResponse.ok(moderation.ban(caller.requireStaff(), id, req.reason))

    @PostMapping("/products/{id:\\d+}/unban")
    fun unban(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(moderation.unban(caller.requireStaff(), id))

    @PostMapping("/products/bulk/{action}")
    @Operation(summary = "Bulk approve / reject / ban / unban (up to 200; reason required for reject and ban)")
    fun bulkProducts(caller: Caller, @PathVariable action: String, @Valid @RequestBody req: BulkReasonRequest): ApiResponse<BulkResult> =
        ApiResponse.ok(moderation.bulk(caller.requireStaff(), action, req.ids, req.reason?.trim()?.ifEmpty { null }))

    @GetMapping("/min-price-requests")
    fun minPriceRequests(
        caller: Caller, @RequestParam(required = false) status: PriceRequestStatus?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<MinPriceRequestView>> {
        caller.requireStaff()
        return ApiResponse.ok(more.minPriceQueue(status, page, size))
    }

    @PostMapping("/min-price-requests/{id}/decide")
    @Operation(summary = "Approve (sets the product's minimum price) or reject a minimum price request")
    fun decideMinPrice(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: MinPriceDecision): ApiResponse<Unit> {
        more.decideMinPrice(caller.requireStaff(), id, req.approve, req.reason)
        return ApiResponse.ok(Unit)
    }

    @GetMapping("/photo-requests")
    fun photoRequests(
        caller: Caller, @RequestParam(required = false) status: PhotoStatus?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<PhotoRequestView>> {
        caller.requireStaff()
        return ApiResponse.ok(more.allPhotoRequests(status, q, page, size))
    }

    @PostMapping("/photo-requests/{id}/move")
    @Operation(summary = "Accept a request (with the expected shoot date) or start it")
    fun movePhoto(caller: Caller, @PathVariable id: Long, @RequestBody req: PhotoMoveRequest): ApiResponse<PhotoRequestView> =
        ApiResponse.ok(more.movePhotoRequest(caller.requireStaff(), id, req.status, req.expectedDate))
}

/** An approved shop change of a product kind, run here (shop-service keeps the change queue). */
data class ApplyChangeRequest(
    val shopId: Long, val kind: String, val entityId: Long?, val payload: JsonNode?, val actorId: Long?, val actorRoles: String = "",
)

/** Internal API for the other shop-side services (not routed by the gateway). */
@RestController
@RequestMapping("/internal")
class InternalProductController(
    private val stock: StockService,
    private val listings: ListingService,
    private val extras: ProductExtras,
    private val more: ProductExtrasService,
    private val pictures: PictureService,
    private val json: ObjectMapper,
    private val catalog: com.healthplus.products.product.StoreCatalog,
) {
    /** The store's product list (store-service): products on sale in the open shops it names. */
    @GetMapping("/store/products")
    fun storeProducts(
        @RequestParam shopIds: List<Long>,
        @RequestParam(required = false) q: String?,
        @RequestParam(required = false) kind: com.healthplus.products.domain.ProductKind?,
        @RequestParam(required = false) shopId: Long?,
        @RequestParam(defaultValue = "LATEST") sort: com.healthplus.products.product.CatalogSort,
        @RequestParam(defaultValue = "1") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): com.healthplus.common.api.PageResult<com.healthplus.products.product.CatalogProduct> =
        catalog.search(shopIds, q, kind, shopId, sort, page.coerceAtLeast(1), size.coerceIn(1, 100))

    /** Products by id with options and pictures, in any state (a missing id is left out). */
    @GetMapping("/store/products/details")
    fun storeDetails(@RequestParam ids: List<Long>): List<com.healthplus.products.product.CatalogProduct> = catalog.details(ids)

    /** Stock taken by an order or put back by a cancel, a return or a goods receipt; a repeated ref changes nothing. */
    @PostMapping("/stock/moves")
    fun move(@RequestBody req: StockMoveRequest): StockMoveResult = stock.move(req)

    /** Undo a move whose caller rolled its own change back. */
    @PostMapping("/stock/moves/undo")
    fun undo(@RequestParam ref: String): StockMoveResult = stock.undo(ref)

    @PostMapping("/products/{id}/price")
    fun setPrice(@PathVariable id: Long, @RequestBody req: PriceSetRequest): ProductSnapshot = stock.setPrice(id, req)

    @PutMapping("/products/{id}/consignor")
    fun setConsignor(@PathVariable id: Long, @RequestBody req: ConsignorSetRequest): ProductSnapshot = stock.setConsignor(id, req)

    /** Products as shop-service's read copy keeps them (a missing id comes back as deleted). */
    @GetMapping("/products/snapshots")
    fun snapshots(@RequestParam ids: List<Long>): List<ProductSnapshot> = stock.snapshots(ids)

    /** Every product id of a shop (to rebuild the read copy). */
    @GetMapping("/products/ids")
    fun ids(@RequestParam shopId: Long): List<Long> = stock.shopProductIds(shopId)

    @PostMapping("/changes/apply")
    fun applyChange(@RequestBody req: ApplyChangeRequest) {
        val caller = Caller.of(req.actorId, req.actorRoles)
        val shopId = req.shopId
        val id = req.entityId
        val body: JsonNode = req.payload ?: json.createObjectNode()
        when (req.kind) {
            "LISTING_PRICE" -> listings.setPrice(caller, shopId, id!!, json.treeToValue(body, PriceRequest::class.java), true)
            "LISTING_INVENTORY" -> listings.setInventory(caller, shopId, id!!, json.treeToValue(body, InventoryRequest::class.java), true)
            "LISTING_EDIT" -> listings.saveDetails(caller, shopId, id!!, json.treeToValue(body, ListingDetailsRequest::class.java), true)
            "LISTING_TRASH" -> listings.trash(caller, shopId, id!!, true)
            "LISTING_RESTORE" -> listings.restore(caller, shopId, id!!, true)
            "LISTING_UNBAN" -> listings.unban(caller, shopId, id!!, true)
            "LISTING_DELETE" -> listings.delete(caller, shopId, id!!, true)
            "LISTING_FEATURED" -> extras.setFeatured(caller, shopId, id!!, json.treeToValue(body, FeaturedRequest::class.java).featured!!, true)
            "LISTING_HINTS" -> extras.setHints(caller, shopId, id!!, json.treeToValue(body, HintsRequest::class.java).hints!!, true)
            "LISTING_RESET" -> extras.reset(caller, shopId, id!!, true)
            "LISTING_PICTURE" -> pictures.setPicture(caller, shopId, id!!, body.path("key").takeIf { it.isTextual }?.asText(), true)
            "LISTING_PICTURE_REMOVE" -> pictures.removePicture(caller, shopId, id!!, body.path("key").asText(), true)
            "LISTING_TRASH_CLASS" ->
                more.setListingTrashClass(caller, shopId, id!!, json.treeToValue(body, ListingTrashClassRequest::class.java).classId, true)
            "TRASH_CLASS_SAVE" -> more.saveTrashClass(caller, shopId, id, json.treeToValue(body, TrashClassRequest::class.java), true)
            "TRASH_CLASS_DELETE" -> more.deleteTrashClass(caller, shopId, id!!, true)
            else -> throw ApiException.badRequest("UNKNOWN_CHANGE", "products-service does not run ${req.kind}")
        }
    }
}
