package com.healthplus.shop.api

import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.shop.ads.AdDecisionRequest
import com.healthplus.shop.ads.AdQuery
import com.healthplus.shop.ads.AdService
import com.healthplus.shop.ads.AdView
import com.healthplus.shop.domain.MediaReviewStatus
import com.healthplus.shop.media.AdminMediaView
import com.healthplus.shop.media.FileService
import com.healthplus.shop.media.MediaDecisionRequest
import com.healthplus.shop.ads.ClassProductDecision
import com.healthplus.shop.ads.ClassProductQueueView
import com.healthplus.shop.ads.ClassificationService
import com.healthplus.shop.domain.AdKind
import com.healthplus.shop.domain.AdSort
import com.healthplus.shop.domain.AdStatus
import com.healthplus.shop.domain.BillStatus
import com.healthplus.shop.domain.ClassProductStatus
import com.healthplus.shop.domain.DepositStatus
import com.healthplus.shop.domain.PhotoStatus
import com.healthplus.shop.domain.PreferentialReview
import com.healthplus.shop.domain.PriceRequestStatus
import com.healthplus.shop.finance.BillPageView
import com.healthplus.shop.finance.BillView
import com.healthplus.shop.finance.DepositView
import com.healthplus.shop.finance.FinanceService
import com.healthplus.shop.product.MinPriceRequestView
import com.healthplus.shop.product.PhotoRequestView
import com.healthplus.shop.product.ProductExtrasService
import com.healthplus.shop.product.TabbedPage
import com.healthplus.shop.promo.PreferentialService
import com.healthplus.shop.promo.PreferentialView
import com.healthplus.shop.promo.ReviewDecision
import com.healthplus.shop.settings.FaqBody
import com.healthplus.shop.settings.FaqService
import com.healthplus.shop.settings.FaqView
import com.healthplus.shop.support.Caller
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.format.annotation.DateTimeFormat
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
import java.time.LocalDate
import javax.validation.Valid
import javax.validation.constraints.Max
import javax.validation.constraints.Min
import javax.validation.constraints.Size

data class DepositDecision(val complete: Boolean = true)

data class PhotoMoveRequest(
    val status: PhotoStatus = PhotoStatus.ACCEPTED,
    @field:DateTimeFormat(iso = DateTimeFormat.ISO.DATE) val expectedDate: LocalDate? = null,
)

data class MinPriceDecision(val approve: Boolean = true, @field:Size(max = 500) val reason: String? = null)

/**
 * Admin website: the platform's side of the shop features: confirming payments and deposits, reviewing ads,
 * classification products, preferential entries and minimum price requests, photography requests and the FAQ.
 * OPERATOR and ADMIN may review; money decisions and FAQ deletion are ADMIN only.
 */
@RestController
@RequestMapping("/api/admin")
@Validated
@Tag(name = "Admin: shop features", description = "Payments, reviews and FAQ for the admin website")
class AdminFeatureController(
    private val finance: FinanceService,
    private val ads: AdService,
    private val classes: ClassificationService,
    private val preferential: PreferentialService,
    private val extras: ProductExtrasService,
    private val faq: FaqService,
    private val files: FileService,
) {
    @GetMapping("/bills")
    fun bills(
        caller: Caller, @RequestParam(required = false) status: BillStatus?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<BillPageView> {
        caller.requireStaff()
        return ApiResponse.ok(finance.bills(null, status, q, page, size))
    }

    @PostMapping("/bills/{number}/confirm")
    @Operation(summary = "Confirm a bill's payment arrived (WAITING_CONFIRM → COMPLETED)")
    fun confirmBill(caller: Caller, @PathVariable number: String): ApiResponse<BillView> = ApiResponse.ok(finance.confirm(caller.requireAdmin(), number))

    @GetMapping("/deposits")
    fun deposits(
        caller: Caller, @RequestParam(required = false) status: DepositStatus?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<DepositView>> {
        caller.requireStaff()
        return ApiResponse.ok(finance.deposits(null, status, page, size))
    }

    @PostMapping("/deposits/{id}/decide")
    @Operation(summary = "Complete (adds to the shop wallet) or fail a pending deposit")
    fun decideDeposit(caller: Caller, @PathVariable id: Long, @RequestBody req: DepositDecision): ApiResponse<DepositView> =
        ApiResponse.ok(finance.decideDeposit(caller.requireAdmin(), id, req.complete))

    @GetMapping("/ads")
    fun ads(
        caller: Caller, @RequestParam(required = false) kind: AdKind?, @RequestParam(required = false) status: AdStatus?,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<TabbedPage<AdView>> {
        caller.requireStaff()
        return ApiResponse.ok(ads.page(AdQuery(kind, status, q, AdSort.REQUEST), page, size))
    }

    @PostMapping("/ads/{id}/decide")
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

    @PostMapping("/classification-products/{id}/decide")
    fun decideClassProduct(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ClassProductDecision): ApiResponse<Unit> {
        classes.decide(caller.requireStaff(), id, req.approve!!, req.reason)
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

    @PostMapping("/preferentials/{id}/decide")
    fun decidePreferential(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ReviewDecision): ApiResponse<Unit> {
        preferential.decide(caller.requireStaff(), id, req.approve!!, req.reason)
        return ApiResponse.ok(Unit)
    }

    @GetMapping("/min-price-requests")
    fun minPriceRequests(
        caller: Caller, @RequestParam(required = false) status: PriceRequestStatus?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<MinPriceRequestView>> {
        caller.requireStaff()
        return ApiResponse.ok(extras.minPriceQueue(status, page, size))
    }

    @PostMapping("/min-price-requests/{id}/decide")
    @Operation(summary = "Approve (sets the product's minimum price) or reject a minimum price request")
    fun decideMinPrice(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: MinPriceDecision): ApiResponse<Unit> {
        extras.decideMinPrice(caller.requireStaff(), id, req.approve, req.reason)
        return ApiResponse.ok(Unit)
    }

    @GetMapping("/photo-requests")
    fun photoRequests(
        caller: Caller, @RequestParam(required = false) status: PhotoStatus?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<PhotoRequestView>> {
        caller.requireStaff()
        return ApiResponse.ok(extras.allPhotoRequests(status, q, page, size))
    }

    @PostMapping("/photo-requests/{id}/move")
    @Operation(summary = "Accept a request (with the expected shoot date) or start it")
    fun movePhoto(caller: Caller, @PathVariable id: Long, @RequestBody req: PhotoMoveRequest): ApiResponse<PhotoRequestView> =
        ApiResponse.ok(extras.movePhotoRequest(caller.requireStaff(), id, req.status, req.expectedDate))

    @GetMapping("/media")
    @Operation(summary = "Shop-uploaded pictures waiting for, or already given, an approval")
    fun media(
        caller: Caller, @RequestParam(required = false) status: MediaReviewStatus?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "20") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<AdminMediaView>> {
        caller.requireStaff()
        return ApiResponse.ok(files.adminPage(status, q, page, size))
    }

    @PostMapping("/media/{key:[A-Za-z0-9._-]+}/decide")
    @Operation(summary = "Approve a picture for products and ads, or reject it with a reason")
    fun decideMedia(caller: Caller, @PathVariable key: String, @Valid @RequestBody req: MediaDecisionRequest): ApiResponse<AdminMediaView> =
        ApiResponse.ok(files.decide(caller.requireStaff(), key, req))

    @GetMapping("/faq")
    fun faq(caller: Caller): ApiResponse<List<FaqView>> {
        caller.requireStaff()
        return ApiResponse.ok(faq.all())
    }

    @PostMapping("/faq")
    fun addFaq(caller: Caller, @Valid @RequestBody req: FaqBody): ApiResponse<FaqView> = ApiResponse.ok(faq.save(caller.requireStaff(), null, req))

    @PutMapping("/faq/{id}")
    fun editFaq(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: FaqBody): ApiResponse<FaqView> = ApiResponse.ok(faq.save(caller.requireStaff(), id, req))

    @DeleteMapping("/faq/{id}")
    fun deleteFaq(caller: Caller, @PathVariable id: Long): ApiResponse<Unit> {
        faq.delete(caller.requireAdmin(), id)
        return ApiResponse.ok(Unit)
    }
}
