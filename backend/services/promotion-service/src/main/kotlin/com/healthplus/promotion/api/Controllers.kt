package com.healthplus.promotion.api

import com.healthplus.kit.DecisionRequest
import com.fasterxml.jackson.databind.node.ObjectNode
import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.kit.ActingShop
import com.healthplus.kit.Caller
import com.healthplus.promotion.ads.AdDecisionRequest
import com.healthplus.promotion.ads.AdQuery
import com.healthplus.promotion.ads.AdRequest
import com.healthplus.promotion.ads.AdService
import com.healthplus.promotion.ads.AdView
import com.healthplus.promotion.ads.CensorImageRequest
import com.healthplus.promotion.ads.CensorNewsRequest
import com.healthplus.promotion.classes.ClassProductFilter
import com.healthplus.promotion.classes.ClassProductQueueView
import com.healthplus.promotion.classes.ClassProductView
import com.healthplus.promotion.classes.ClassificationService
import com.healthplus.promotion.classes.ClassificationServiceView
import com.healthplus.promotion.classes.ProductIdsRequest
import com.healthplus.promotion.classes.ThemeView
import com.healthplus.promotion.clients.Pictures
import com.healthplus.promotion.clients.ShopNoticeView
import com.healthplus.promotion.domain.AdKind
import com.healthplus.promotion.domain.AdSort
import com.healthplus.promotion.domain.AdStatus
import com.healthplus.promotion.domain.BillSettled
import com.healthplus.promotion.domain.ClassProductStatus
import com.healthplus.promotion.domain.PreferentialReview
import com.healthplus.promotion.domain.ProductKind
import com.healthplus.promotion.domain.TabbedPage
import com.healthplus.promotion.promo.BundleBody
import com.healthplus.promotion.promo.BundleService
import com.healthplus.promotion.promo.BundleView
import com.healthplus.promotion.promo.Candidates
import com.healthplus.promotion.promo.InUseBody
import com.healthplus.promotion.promo.LowestRequestBody
import com.healthplus.promotion.promo.LowestRequestView
import com.healthplus.promotion.promo.LowestService
import com.healthplus.promotion.domain.LowestReview
import com.healthplus.promotion.promo.PreferentialBody
import com.healthplus.promotion.promo.PreferentialPageView
import com.healthplus.promotion.promo.PreferentialService
import com.healthplus.promotion.promo.PreferentialView
import com.healthplus.promotion.promo.ReducedPriceBody
import com.healthplus.promotion.promo.ReductionBody
import com.healthplus.promotion.promo.ReductionService
import com.healthplus.promotion.promo.ReductionView
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.context.ApplicationEventPublisher
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import javax.validation.Valid
import javax.validation.constraints.Max
import javax.validation.constraints.Min
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.ResponseStatus

/** The shop an /api/shop call acts on (the gateway resolved it with staff-service). */
private fun read(caller: Caller): Long {
    caller.requireUser()
    return ActingShop.require().id
}

/** For changes: a suspended shop or maintenance stops them. */
private fun write(caller: Caller): Long {
    caller.requireUser()
    return ActingShop.require().requireWritable().id
}

/** The app's ads, classification services and promotions (bundles, preferentials, reductions, the Lowest service). */
@RestController
@RequestMapping("/api/shop")
@Validated
@Tag(name = "Promotions (app)", description = "Ads, classification services and promotions")
class ShopPromotionController(
    private val ads: AdService,
    private val classes: ClassificationService,
    private val candidates: Candidates,
    private val lowest: LowestService,
    private val bundles: BundleService,
    private val preferential: PreferentialService,
    private val reductions: ReductionService,
) {
    // ---- Ads ----

    @GetMapping("/ads")
    @Operation(summary = "Notice news / image ads of one kind, with counts per status")
    fun ads(
        caller: Caller, @RequestParam kind: AdKind, @RequestParam(required = false) status: AdStatus?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "REQUEST") sort: AdSort,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "100") @Min(1) @Max(100) size: Int,
    ): ApiResponse<TabbedPage<AdView>> = ApiResponse.ok(ads.page(AdQuery(kind, status, q, sort, read(caller)), page, size))

    @GetMapping("/ads/{id:\\d+}")
    fun ad(caller: Caller, @PathVariable id: Long): ApiResponse<AdView> = ApiResponse.ok(ads.get(read(caller), id))

    @DeleteMapping("/ads/{id:\\d+}")
    fun removeAd(caller: Caller, @PathVariable id: Long): ApiResponse<Unit> {
        ads.remove(caller, write(caller), id)
        return ApiResponse.ok(Unit)
    }

    @PostMapping("/ads/{id:\\d+}/actions/pay-wallet")
    @Operation(summary = "Pay an ad's waiting bill from the shop wallet (NOTHING_TO_PAY, INSUFFICIENT_BALANCE)")
    fun payAdFromWallet(caller: Caller, @PathVariable id: Long): ApiResponse<AdView> = ApiResponse.ok(ads.payFromWallet(caller, write(caller), id))

    @GetMapping("/ads/notices")
    @Operation(summary = "The shop's notices (or pictures, for image kinds) an ad can be made from")
    fun adNotices(caller: Caller, @RequestParam kind: AdKind): ApiResponse<List<ShopNoticeView>> = ApiResponse.ok(ads.notices(read(caller), kind))

    @PostMapping("/ads/requests")
    @Operation(summary = "News service / image ad request: one charge per request; a bill is issued unless paid with points")
    @ResponseStatus(HttpStatus.CREATED)
    fun requestAd(caller: Caller, @Valid @RequestBody req: AdRequest): ApiResponse<AdView> = ApiResponse.ok(ads.request(caller, write(caller), req))

    @PostMapping("/ads/censor-news")
    fun censorNews(caller: Caller, @Valid @RequestBody req: CensorNewsRequest): ApiResponse<AdView> = ApiResponse.ok(ads.requestNews(caller, write(caller), req))

    @PostMapping("/ads/censor-images")
    fun censorImage(caller: Caller, @Valid @RequestBody req: CensorImageRequest): ApiResponse<AdView> = ApiResponse.ok(ads.requestImage(caller, write(caller), req))

    @GetMapping("/classification/themes")
    fun themes(caller: Caller, @RequestParam(required = false) q: String?): ApiResponse<List<ThemeView>> {
        read(caller)
        return ApiResponse.ok(classes.themes(q))
    }

    @GetMapping("/classification/themes/{id}/services")
    fun classServices(caller: Caller, @PathVariable id: Long, @RequestParam(required = false) q: String?): ApiResponse<List<ClassificationServiceView>> =
        ApiResponse.ok(classes.services(read(caller), id, q))

    @GetMapping("/classification/services/{id}")
    fun classService(caller: Caller, @PathVariable id: Long): ApiResponse<ClassificationServiceView> = ApiResponse.ok(classes.service(read(caller), id))

    @GetMapping("/classification/services/{id}/products")
    fun classProducts(
        caller: Caller, @PathVariable id: Long, @RequestParam(required = false) q: String?, @RequestParam(required = false) status: ClassProductStatus?,
        @RequestParam(required = false) kind: ProductKind?, @RequestParam(defaultValue = "ALL") filter: ClassProductFilter,
    ): ApiResponse<List<ClassProductView>> = ApiResponse.ok(classes.products(read(caller), id, q, status, kind, filter))

    @PostMapping("/classification/services/{id}/products")
    @Operation(summary = "Put products on sale into the classification (each waits for review)")
    @ResponseStatus(HttpStatus.CREATED)
    fun addClassProducts(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ProductIdsRequest): ApiResponse<Int> =
        ApiResponse.ok(classes.add(caller, write(caller), id, req.productIds))

    @PostMapping("/classification/services/{id}/products/actions/remove")
    fun removeClassProducts(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ProductIdsRequest): ApiResponse<Int> =
        ApiResponse.ok(classes.remove(caller, write(caller), id, req.productIds))

    // ---- Promotions ----

    @GetMapping("/promo/candidates")
    @Operation(summary = "Products on sale with a price (bundle, preferential and reduce pickers)")
    fun candidates(
        caller: Caller, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "100") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<ObjectNode>> = ApiResponse.ok(candidates.page(read(caller), q, page, size))

    @GetMapping("/lowest-service")
    fun lowestRequests(
        caller: Caller, @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "100") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<LowestRequestView>> = ApiResponse.ok(lowest.page(read(caller), page, size))

    @PostMapping("/lowest-service")
    @Operation(summary = "Lowest service request: price per day × days, charged once (a bill is issued)")
    @ResponseStatus(HttpStatus.CREATED)
    fun requestLowest(caller: Caller, @Valid @RequestBody req: LowestRequestBody): ApiResponse<LowestRequestView> =
        ApiResponse.ok(lowest.request(caller, write(caller), req))

    @GetMapping("/bundles")
    fun bundles(caller: Caller, @RequestParam(required = false) q: String?): ApiResponse<List<BundleView>> = ApiResponse.ok(bundles.list(read(caller), q))

    @GetMapping("/bundles/{id}")
    fun bundle(caller: Caller, @PathVariable id: Long): ApiResponse<BundleView> = ApiResponse.ok(bundles.get(read(caller), id))

    @PostMapping("/bundles")
    @ResponseStatus(HttpStatus.CREATED)
    fun createBundle(caller: Caller, @Valid @RequestBody req: BundleBody): ApiResponse<BundleView> = ApiResponse.ok(bundles.create(caller, write(caller), req))

    @PutMapping("/bundles/{id}")
    fun updateBundle(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: BundleBody): ApiResponse<BundleView> =
        ApiResponse.ok(bundles.update(caller, write(caller), id, req))

    @PutMapping("/bundles/{id}/in-use")
    fun bundleInUse(caller: Caller, @PathVariable id: Long, @RequestBody req: InUseBody): ApiResponse<BundleView> =
        ApiResponse.ok(bundles.setInUse(caller, write(caller), id, req.inUse))

    @DeleteMapping("/bundles/{id}")
    fun deleteBundle(caller: Caller, @PathVariable id: Long): ApiResponse<Unit> {
        bundles.delete(caller, write(caller), id)
        return ApiResponse.ok(Unit)
    }

    @GetMapping("/preferentials")
    @Operation(summary = "Preferential entries (every tab), counts per status and products still waiting out the 15 days")
    fun preferentials(caller: Caller): ApiResponse<PreferentialPageView> = ApiResponse.ok(preferential.list(read(caller)))

    @PostMapping("/preferentials")
    @Operation(summary = "Preferential add (ids are product ids); entries wait for review")
    @ResponseStatus(HttpStatus.CREATED)
    fun addPreferentials(caller: Caller, @Valid @RequestBody req: PreferentialBody): ApiResponse<List<PreferentialView>> =
        ApiResponse.ok(preferential.add(caller, write(caller), req))

    @PutMapping("/preferentials")
    @Operation(summary = "Set together (ids are entry ids); they go back to review")
    fun setPreferentials(caller: Caller, @Valid @RequestBody req: PreferentialBody): ApiResponse<List<PreferentialView>> =
        ApiResponse.ok(preferential.setTogether(caller, write(caller), req))

    @GetMapping("/reductions")
    fun reductions(caller: Caller): ApiResponse<List<ReductionView>> = ApiResponse.ok(reductions.list(read(caller)))

    @PostMapping("/reductions")
    @Operation(summary = "Add a price reduction (409 OVERLAP when the product already has one in the period)")
    @ResponseStatus(HttpStatus.CREATED)
    fun addReduction(caller: Caller, @Valid @RequestBody req: ReductionBody): ApiResponse<ReductionView> =
        ApiResponse.ok(reductions.add(caller, write(caller), req))

    @PutMapping("/reductions/{id}/reduced-price")
    fun editReduction(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ReducedPriceBody): ApiResponse<ReductionView> =
        ApiResponse.ok(reductions.setReducedPrice(caller, write(caller), id, req.reducedPrice!!))
}

/** Admin website: the platform's review of ads, classification products and preferential entries. */
@RestController
@RequestMapping("/api/admin")
@Validated
@Tag(name = "Promotions (admin)", description = "Ad, classification product, preferential and Recommended service review")
class AdminPromotionController(
    private val ads: AdService,
    private val classes: ClassificationService,
    private val preferential: PreferentialService,
    private val lowest: LowestService,
) {
    @GetMapping("/lowest-requests")
    @Operation(summary = "Recommended service requests of one review state (all when left out), newest first")
    fun lowestRequests(
        caller: Caller, @RequestParam(required = false) review: LowestReview?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<LowestRequestView>> {
        caller.requireStaff()
        return ApiResponse.ok(lowest.queue(review, page, size))
    }

    @PutMapping("/lowest-requests/{id}/decision")
    @Operation(summary = "Approve or reject a Recommended service request (reason required to reject)")
    fun decideLowest(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: DecisionRequest): ApiResponse<Unit> {
        lowest.decide(caller.requireStaff(), id, req.approved, req.reason)
        return ApiResponse.ok(Unit)
    }

    @GetMapping("/ads")
    fun ads(
        caller: Caller, @RequestParam(required = false) kind: AdKind?, @RequestParam(required = false) status: AdStatus?,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<TabbedPage<AdView>> {
        caller.requireStaff()
        return ApiResponse.ok(ads.page(AdQuery(kind, status, q, AdSort.REQUEST), page, size))
    }

    @PutMapping("/ads/{id}/status")
    @Operation(summary = "Move an ad: payment checked, under review, approved or rejected (reason required)")
    fun decideAd(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: AdDecisionRequest): ApiResponse<AdView> =
        ApiResponse.ok(ads.decide(caller.requireStaff(), id, req))

    @GetMapping("/classification-products")
    fun classProducts(
        caller: Caller, @RequestParam(required = false) status: ClassProductStatus?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<ClassProductQueueView>> {
        caller.requireStaff()
        return ApiResponse.ok(classes.queue(status, page, size))
    }

    @PutMapping("/classification-products/{id}/decision")
    fun decideClassProduct(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: DecisionRequest): ApiResponse<Unit> {
        classes.decide(caller.requireStaff(), id, req.approved, req.reason)
        return ApiResponse.ok(Unit)
    }

    @GetMapping("/preferentials")
    fun preferentials(
        caller: Caller, @RequestParam(required = false) review: PreferentialReview?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<PreferentialView>> {
        caller.requireStaff()
        return ApiResponse.ok(preferential.queue(review, page, size))
    }

    @PutMapping("/preferentials/{id}/decision")
    fun decidePreferential(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: DecisionRequest): ApiResponse<Unit> {
        preferential.decide(caller.requireStaff(), id, req.approved, req.reason)
        return ApiResponse.ok(Unit)
    }
}

/** Other services only (not routed by the gateway). */
@RestController
@RequestMapping("/internal")
class InternalPromotionController(private val events: ApplicationEventPublisher, private val jdbc: JdbcTemplate) {
    /**
     * finance-service: a bill of an ad or the Lowest service was paid. Delivered at least once; listeners act only on
     * what still waits for payment, so a repeat changes nothing.
     */
    @PostMapping("/finance-events")
    @org.springframework.transaction.annotation.Transactional
    fun financeEvent(@RequestBody e: Map<String, Any?>) {
        val shopId = (e["shopId"] as Number?)?.toLong() ?: throw ApiException.badRequest("VALIDATION_FAILED", "shopId")
        when (e["type"]) {
            "BILL_SETTLED" -> events.publishEvent(BillSettled(shopId, e["sourceType"] as String?, (e["sourceId"] as Number?)?.toLong()))
            else -> throw ApiException.badRequest("UNKNOWN_EVENT", "Unknown finance event ${e["type"]}")
        }
    }

    /** For media-service: how many image ads show each picture: [MediaUsageRequest.keys] of the shop (any shop when null), or all the shop's. */
    @PostMapping("/media/usage")
    fun mediaUsage(@RequestBody req: MediaUsageRequest): Map<String, Int> {
        val path = Pictures.PATH
        val keys = req.keys?.distinct()
        if (keys != null && keys.isEmpty()) return emptyMap()
        if (keys == null && req.shopId == null) throw ApiException.badRequest("VALIDATION_FAILED", "shopId or keys")
        // An image ad shows every picture of its slideshow (image_urls, one per line; older rows only image_url).
        val sql = StringBuilder("SELECT image_url, image_urls FROM ads WHERE image_url LIKE '$path%'")
        val args = mutableListOf<Any>()
        req.shopId?.let { sql.append(" AND shop_id = ?"); args.add(it) }
        val wanted = keys?.toSet()
        val out = mutableMapOf<String, Int>()
        jdbc.query(sql.toString(), { rs, _ ->
            val urls = rs.getString(2)?.split('\n')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: listOfNotNull(rs.getString(1))
            urls.distinct().filter { it.startsWith(path) }.map { it.removePrefix(path) }
                .filter { wanted == null || it in wanted }
                .forEach { k -> out[k] = (out[k] ?: 0) + 1 }
        }, *args.toTypedArray())
        return out
    }
}

data class MediaUsageRequest(val shopId: Long? = null, val keys: List<String>? = null)
