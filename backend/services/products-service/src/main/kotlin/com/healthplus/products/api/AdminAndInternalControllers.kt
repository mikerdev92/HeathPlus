package com.healthplus.products.api

import com.healthplus.kit.DecisionRequest
import com.healthplus.kit.BulkDecisionRequest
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
import com.healthplus.products.support.Pictures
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
    /** Required to accept: who takes the photos, shown to the shop. */
    @field:javax.validation.constraints.Size(max = 50) val photographerName: String? = null,
    @field:javax.validation.constraints.Size(max = 20) val photographerPhone: String? = null,
)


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

    @PutMapping("/products/{id:\\d+}/decision")
    @Operation(summary = "APPROVED puts a submission on sale; REJECTED (reason required) sends it back")
    fun decide(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: DecisionRequest): ApiResponse<ProductView> {
        val staff = caller.requireStaff()
        if (req.approved) return ApiResponse.ok(moderation.approve(staff, id))
        return ApiResponse.ok(moderation.reject(staff, id, requireReason(req.reason)))
    }

    @PutMapping("/products/decisions")
    @Operation(summary = "The same decision for up to 200 submissions (reason required to reject)")
    fun decideMany(caller: Caller, @Valid @RequestBody req: BulkDecisionRequest): ApiResponse<BulkResult> =
        ApiResponse.ok(moderation.bulk(caller.requireStaff(), if (req.approved) "approve" else "reject", req.ids, req.reason?.trim()?.ifEmpty { null }))

    @PostMapping("/products/{id:\\d+}/actions/ban")
    fun ban(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ReasonRequest): ApiResponse<ProductView> =
        ApiResponse.ok(moderation.ban(caller.requireStaff(), id, req.reason))

    @PostMapping("/products/{id:\\d+}/actions/unban")
    fun unban(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(moderation.unban(caller.requireStaff(), id))

    @PostMapping("/products/actions/{action:ban|unban}")
    @Operation(summary = "Ban (reason required) or unban up to 200 products")
    fun banMany(caller: Caller, @PathVariable action: String, @Valid @RequestBody req: BulkReasonRequest): ApiResponse<BulkResult> =
        ApiResponse.ok(moderation.bulk(caller.requireStaff(), action, req.ids, req.reason?.trim()?.ifEmpty { null }))

    @GetMapping("/min-price-requests")
    fun minPriceRequests(
        caller: Caller, @RequestParam(required = false) status: PriceRequestStatus?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<MinPriceRequestView>> {
        caller.requireStaff()
        return ApiResponse.ok(more.minPriceQueue(status, page, size))
    }

    @PutMapping("/min-price-requests/{id}/decision")
    @Operation(summary = "APPROVED sets the product's minimum price; REJECTED turns the request down")
    fun decideMinPrice(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: DecisionRequest): ApiResponse<Unit> {
        more.decideMinPrice(caller.requireStaff(), id, req.approved, req.reason)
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

    @PutMapping("/photo-requests/{id}/status")
    @Operation(summary = "Set a shoot request ACCEPTED (with the expected shoot date and the photographer's name and phone) or PROGRESSING")
    fun movePhoto(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: PhotoMoveRequest): ApiResponse<PhotoRequestView> =
        ApiResponse.ok(more.movePhotoRequest(caller.requireStaff(), id, req.status, req.expectedDate, req.photographerName, req.photographerPhone))
}

/** An approved shop change of a product kind, run here (shops-service keeps the change queue). */
data class ApplyChangeRequest(
    val shopId: Long, val kind: String, val entityId: Long?, val payload: JsonNode?, val actorId: Long?, val actorRoles: String = "",
)

/** Internal API for the other shop-side services (not routed by the gateway). */
data class MediaUsageRequest(val shopId: Long? = null, val keys: List<String>? = null)

data class MediaProductView(val id: Long, val productNo: String, val name: String)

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
    private val jdbc: org.springframework.jdbc.core.JdbcTemplate,
    private val promo: com.healthplus.products.product.PromoLookups,
    private val warehouse: com.healthplus.products.product.WarehouseLookups,
) {
    /** For warehouse-service: the shop's stock figures (low = [low] units or fewer) and listings per consignor. */
    @GetMapping("/warehouse/summary")
    fun warehouseSummary(@RequestParam shopId: Long, @RequestParam(defaultValue = "10") low: Int): com.healthplus.products.product.StockSummary =
        warehouse.summary(shopId, low)

    /** For warehouse-service: listings by stock, fewest first. */
    @GetMapping("/warehouse/items")
    fun warehouseItems(
        @RequestParam shopId: Long, @RequestParam(defaultValue = "ALL") filter: com.healthplus.products.product.StockFilter,
        @RequestParam(defaultValue = "10") low: Int, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") page: Int, @RequestParam(defaultValue = "20") size: Int,
    ): com.healthplus.common.api.PageResult<com.healthplus.products.product.StockItem> = warehouse.items(shopId, filter, low, q, page, size.coerceIn(1, 1000))

    /** For warehouse-service: listings with their consignor (consignorId 0 = the shop's own). */
    @GetMapping("/warehouse/consigned")
    fun warehouseConsigned(
        @RequestParam shopId: Long, @RequestParam(required = false) consignorId: Long?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") page: Int, @RequestParam(defaultValue = "20") size: Int,
    ): com.healthplus.common.api.PageResult<com.healthplus.products.product.StockItem> = warehouse.consigned(shopId, consignorId, q, page, size.coerceIn(1, 1000))

    /** For warehouse-service: products by id with stock, price and consignor. */
    @GetMapping("/warehouse/products")
    fun warehouseProducts(@RequestParam ids: List<Long>): List<com.healthplus.products.product.StockItem> = warehouse.byIds(ids)

    /** For promotion-service: products by id (any shop, without options). */
    @GetMapping("/promo/products")
    fun promoProducts(@RequestParam ids: List<Long>): List<com.healthplus.products.product.ProductView> = promo.products(ids)

    /** For promotion-service: the shop's priced products on sale (the promotion pickers). */
    @GetMapping("/promo/candidates")
    fun promoCandidates(
        @RequestParam shopId: Long, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") page: Int, @RequestParam(defaultValue = "100") size: Int,
    ): com.healthplus.common.api.PageResult<com.healthplus.products.product.ProductView> = promo.candidates(shopId, q, page, size.coerceIn(1, 100))

    /** For promotion-service: which product numbers are the shop's products on sale. */
    @GetMapping("/promo/selling-numbers")
    fun sellingNumbers(@RequestParam shopId: Long, @RequestParam numbers: List<String>): List<String> = promo.sellingNumbers(shopId, numbers)

    /**
     * For media-service: how many product pictures (galleries and options) use each of [MediaUsageRequest.keys] of the
     * shop (any shop when null), or every key the shop's products use when keys is null.
     */
    @PostMapping("/media/usage")
    fun mediaUsage(@RequestBody req: MediaUsageRequest): Map<String, Int> {
        val out = mutableMapOf<String, Int>()
        fun add(key: String, n: Int) { out[key] = (out[key] ?: 0) + n }
        val keys = req.keys?.distinct()
        if (keys != null && keys.isEmpty()) return out
        if (keys == null && req.shopId == null) throw com.healthplus.common.error.ApiException.badRequest("VALIDATION_FAILED", "shopId or keys")
        val shopWhere = if (req.shopId != null) " AND p.shop_id = ?" else ""
        val shopArg = listOfNotNull(req.shopId)
        val chunks: List<List<String>?> = keys?.chunked(500) ?: listOf(null)
        for (chunk in chunks) {
            val keyWhere = chunk?.let { c -> " AND pi.media_key IN (${c.joinToString(",") { "?" }})" } ?: ""
            jdbc.query(
                "SELECT pi.media_key, COUNT(*) FROM product_images pi JOIN products p ON p.id = pi.product_id WHERE 1 = 1$shopWhere$keyWhere GROUP BY pi.media_key",
                { rs, _ -> add(rs.getString(1), rs.getInt(2)) }, *(shopArg + chunk.orEmpty()).toTypedArray(),
            )
            val urlWhere = chunk?.let { c -> " AND v.image_url IN (${c.joinToString(",") { "?" }})" } ?: " AND v.image_url LIKE '${Pictures.PATH}%'"
            jdbc.query(
                "SELECT v.image_url, COUNT(*) FROM product_variants v JOIN products p ON p.id = v.product_id WHERE 1 = 1$shopWhere$urlWhere GROUP BY v.image_url",
                { rs, _ -> add(rs.getString(1).removePrefix(Pictures.PATH), rs.getInt(2)) }, *(shopArg + chunk.orEmpty().map { Pictures.PATH + it }).toTypedArray(),
            )
        }
        return out
    }

    /** For media-service: the shop's products whose gallery or cover shows the picture. */
    @GetMapping("/media/products")
    fun mediaProducts(@RequestParam shopId: Long, @RequestParam key: String): List<MediaProductView> = jdbc.query(
        """SELECT DISTINCT p.id, p.product_no, p.name FROM products p
           LEFT JOIN product_images pi ON pi.product_id = p.id
           WHERE p.shop_id = ? AND (pi.media_key = ? OR p.image_url = ?)
           ORDER BY p.name""",
        { rs, _ -> MediaProductView(rs.getLong(1), rs.getString(2), rs.getString(3)) }, shopId, key, Pictures.PATH + key,
    )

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
    @PostMapping("/stock/moves/actions/undo")
    fun undo(@RequestParam ref: String): StockMoveResult = stock.undo(ref)

    @PutMapping("/products/{id}/price")
    fun setPrice(@PathVariable id: Long, @RequestBody req: PriceSetRequest): ProductSnapshot = stock.setPrice(id, req)

    @PutMapping("/products/{id}/consignor")
    fun setConsignor(@PathVariable id: Long, @RequestBody req: ConsignorSetRequest): ProductSnapshot = stock.setConsignor(id, req)

    /** Products as shops-service's read copy keeps them (a missing id comes back as deleted). */
    @GetMapping("/products/snapshots")
    fun snapshots(@RequestParam ids: List<Long>): List<ProductSnapshot> = stock.snapshots(ids)

    /** Every product id of a shop (to rebuild the read copy). */
    @GetMapping("/products/ids")
    fun ids(@RequestParam shopId: Long): List<Long> = stock.shopProductIds(shopId)

    @PostMapping("/changes/actions/apply")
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

/** A rejection needs its reason (API conventions §3: the reason travels in the decision). */
internal fun requireReason(reason: String?): String {
    val r = reason?.trim()
    if (r.isNullOrEmpty()) throw com.healthplus.common.error.ApiException.badRequest("VALIDATION_FAILED", "reason: required to reject")
    return r
}
