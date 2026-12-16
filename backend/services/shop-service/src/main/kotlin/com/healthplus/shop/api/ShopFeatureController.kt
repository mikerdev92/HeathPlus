package com.healthplus.shop.api

import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.shop.admin.zone
import com.healthplus.shop.ads.AdQuery
import com.healthplus.shop.ads.AdRequest
import com.healthplus.shop.ads.AdService
import com.healthplus.shop.ads.AdView
import com.healthplus.shop.ads.CensorImageRequest
import com.healthplus.shop.ads.CensorNewsRequest
import com.healthplus.shop.ads.ClassProductFilter
import com.healthplus.shop.ads.ClassProductView
import com.healthplus.shop.ads.ClassificationService
import com.healthplus.shop.ads.ClassificationServiceView
import com.healthplus.shop.ads.ProductIdsRequest
import com.healthplus.shop.ads.ShopNoticeView
import com.healthplus.shop.ads.ThemeView
import com.healthplus.shop.domain.AdKind
import com.healthplus.shop.domain.AdSort
import com.healthplus.shop.domain.AdStatus
import com.healthplus.shop.domain.BillStatus
import com.healthplus.shop.domain.ClassProductStatus
import com.healthplus.shop.domain.CountUnit
import com.healthplus.shop.domain.Currency
import com.healthplus.shop.domain.PhotoStatus
import com.healthplus.shop.domain.PriceRequestStatus
import com.healthplus.shop.domain.ProductKind
import com.healthplus.shop.domain.SummaryRange
import com.healthplus.shop.domain.VisitorNetwork
import com.healthplus.shop.finance.BillPageView
import com.healthplus.shop.finance.BillView
import com.healthplus.shop.finance.DepositRequest
import com.healthplus.shop.finance.DepositView
import com.healthplus.shop.finance.FinanceService
import com.healthplus.shop.finance.PayBillRequest
import com.healthplus.shop.finance.WalletView
import com.healthplus.shop.product.DuplicateRequest
import com.healthplus.shop.product.DuplicateResult
import com.healthplus.shop.product.ListingTrashClassRequest
import com.healthplus.shop.product.LowestPriceItemView
import com.healthplus.shop.product.LowestPricePageView
import com.healthplus.shop.product.LowestPriceQuery
import com.healthplus.shop.product.LowestPriceSort
import com.healthplus.shop.product.MinPriceRequestBody
import com.healthplus.shop.product.PhotoRequestBody
import com.healthplus.shop.product.PhotoRequestView
import com.healthplus.shop.product.ProductExtrasService
import com.healthplus.shop.product.ProductMenuView
import com.healthplus.shop.product.ProductView
import com.healthplus.shop.product.RequestReasonBody
import com.healthplus.shop.product.TabbedPage
import com.healthplus.shop.product.TrashClassRequest
import com.healthplus.shop.product.TrashClassView
import com.healthplus.shop.promo.BundleBody
import com.healthplus.shop.promo.BundleService
import com.healthplus.shop.promo.BundleView
import com.healthplus.shop.promo.Candidates
import com.healthplus.shop.promo.InUseBody
import com.healthplus.shop.promo.LowestRequestBody
import com.healthplus.shop.promo.LowestRequestView
import com.healthplus.shop.promo.LowestService
import com.healthplus.shop.promo.PreferentialBody
import com.healthplus.shop.promo.PreferentialPageView
import com.healthplus.shop.promo.PreferentialService
import com.healthplus.shop.promo.PreferentialView
import com.healthplus.shop.promo.ReducedPriceBody
import com.healthplus.shop.promo.ReductionBody
import com.healthplus.shop.promo.ReductionService
import com.healthplus.shop.promo.ReductionView
import com.healthplus.shop.score.ScoreEntryView
import com.healthplus.shop.score.ScoreService
import com.healthplus.shop.settings.DeliverySettingsBody
import com.healthplus.shop.settings.FaqService
import com.healthplus.shop.settings.FaqView
import com.healthplus.shop.settings.ManagementInfoBody
import com.healthplus.shop.settings.RegionServiceBody
import com.healthplus.shop.settings.RegionServiceView
import com.healthplus.shop.settings.ShopSettingsService
import com.healthplus.shop.shop.ShopContext
import com.healthplus.shop.stats.CreditView
import com.healthplus.shop.stats.DeliveryStatsView
import com.healthplus.shop.stats.EarningDayView
import com.healthplus.shop.stats.EarningsView
import com.healthplus.shop.stats.EmployeeStatsView
import com.healthplus.shop.stats.ProductHistoryPointView
import com.healthplus.shop.stats.ProductSaleOrderView
import com.healthplus.shop.stats.ProductStatView
import com.healthplus.shop.stats.SaleStatusView
import com.healthplus.shop.stats.SearchWordView
import com.healthplus.shop.stats.StatsClientView
import com.healthplus.shop.stats.StatsOrderView
import com.healthplus.shop.stats.StatsService
import com.healthplus.shop.stats.VisitorsView
import com.healthplus.shop.support.Caller
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.format.annotation.DateTimeFormat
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
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate
import javax.validation.Valid
import javax.validation.constraints.Max
import javax.validation.constraints.Min
import javax.validation.constraints.Size

private const val TZ = "Asia/Shanghai"

/**
 * The app's shop features beyond products and orders: product extras, finance, paid services, ads, promotions,
 * delivery and shop settings, FAQ, score and the Analyze pages. Same rules as [ShopController].
 */
@RestController
@RequestMapping("/api/shop")
@Validated
@Tag(name = "Shop features (app)", description = "Finance, ads, promotions, settings and statistics used by the Android app")
class ShopFeatureController(
    private val context: ShopContext,
    private val extras: ProductExtrasService,
    private val finance: FinanceService,
    private val ads: AdService,
    private val classes: ClassificationService,
    private val candidates: Candidates,
    private val lowest: LowestService,
    private val bundles: BundleService,
    private val preferential: PreferentialService,
    private val reductions: ReductionService,
    private val settings: ShopSettingsService,
    private val faq: FaqService,
    private val score: ScoreService,
    private val stats: StatsService,
) {
    private fun read(caller: Caller) = context.of(caller).id
    private fun write(caller: Caller) = context.writable(caller).id

    // ---- Product extras ----

    @GetMapping("/product-menu")
    @Operation(summary = "Counts of the sidebar's Products sheet")
    fun productMenu(caller: Caller): ApiResponse<ProductMenuView> = ApiResponse.ok(extras.menuCounts(read(caller)))

    @GetMapping("/trash-classes")
    @Operation(summary = "Trash classifications with how many listings use each; id 0 is \"Other\"")
    fun trashClasses(caller: Caller): ApiResponse<List<TrashClassView>> = ApiResponse.ok(extras.trashClasses(read(caller)))

    @PostMapping("/trash-classes")
    @Operation(summary = "Add a trash classification (409 TRASH_CLASS_NAME_TAKEN)")
    fun addTrashClass(caller: Caller, @Valid @RequestBody req: TrashClassRequest): ApiResponse<List<TrashClassView>> =
        ApiResponse.ok(extras.saveTrashClass(caller, write(caller), null, req))

    @PutMapping("/trash-classes/{id}")
    @Operation(summary = "Change a trash classification; for \"Other\" (0) only the days")
    fun editTrashClass(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: TrashClassRequest): ApiResponse<List<TrashClassView>> =
        ApiResponse.ok(extras.saveTrashClass(caller, write(caller), id, req))

    @DeleteMapping("/trash-classes/{id}")
    @Operation(summary = "Delete a trash classification; its listings move to \"Other\"")
    fun deleteTrashClass(caller: Caller, @PathVariable id: Long): ApiResponse<List<TrashClassView>> =
        ApiResponse.ok(extras.deleteTrashClass(caller, write(caller), id))

    @PutMapping("/listings/{id:\\d+}/trash-class")
    @Operation(summary = "Set the trash classification a listing uses (0 = Other)")
    fun setTrashClass(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ListingTrashClassRequest): ApiResponse<ProductView> =
        ApiResponse.ok(extras.setListingTrashClass(caller, write(caller), id, req.classId))

    @GetMapping("/photo-requests")
    @Operation(summary = "Photography requests, newest first, with counts per status (ALL included)")
    fun photoRequests(
        caller: Caller, @RequestParam(required = false) status: PhotoStatus?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "100") @Min(1) @Max(100) size: Int,
    ): ApiResponse<TabbedPage<PhotoRequestView>> = ApiResponse.ok(extras.photoRequests(read(caller), status, page, size))

    @PostMapping("/photo-requests")
    @Operation(summary = "Send a shoot request (starts Submitted; contact defaults to the shop's phone)")
    fun createPhoto(caller: Caller, @Valid @RequestBody req: PhotoRequestBody): ApiResponse<PhotoRequestView> =
        ApiResponse.ok(extras.createPhotoRequest(caller, write(caller), req))

    @PutMapping("/photo-requests/{id}")
    @Operation(summary = "Change a request that is still Submitted (409 PHOTO_REQUEST_ACCEPTED)")
    fun updatePhoto(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: PhotoRequestBody): ApiResponse<PhotoRequestView> =
        ApiResponse.ok(extras.updatePhotoRequest(caller, write(caller), id, req))

    @DeleteMapping("/photo-requests/{id}")
    @Operation(summary = "Withdraw a request that is still Submitted")
    fun cancelPhoto(caller: Caller, @PathVariable id: Long): ApiResponse<Unit> {
        extras.cancelPhotoRequest(caller, write(caller), id)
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
        ApiResponse.ok(extras.lowestPrice(read(caller), LowestPriceQuery(requestsOnly, kind, requestStatus, q, sort, asc), page, size))

    @GetMapping("/lowest-price/{productId}")
    fun lowestPriceItem(caller: Caller, @PathVariable productId: Long): ApiResponse<LowestPriceItemView> =
        ApiResponse.ok(extras.lowestPriceItem(read(caller), productId))

    @PostMapping("/lowest-price/requests")
    @Operation(summary = "Ask the platform to change minimum prices (each request starts Submitted)")
    fun requestMinPrices(caller: Caller, @Valid @RequestBody req: MinPriceRequestBody): ApiResponse<Int> =
        ApiResponse.ok(extras.requestMinPrices(caller, write(caller), req))

    @PutMapping("/lowest-price/requests/reason")
    @Operation(summary = "Set the shop's reason on products' change requests")
    fun setRequestReason(caller: Caller, @Valid @RequestBody req: RequestReasonBody): ApiResponse<Int> =
        ApiResponse.ok(extras.setRequestReason(caller, write(caller), req))

    @GetMapping("/catalogue")
    @Operation(summary = "Product duplication search: other shops' products on sale that allow duplication")
    fun catalogue(
        caller: Caller, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "50") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<ProductView>> = ApiResponse.ok(extras.catalogue(read(caller), q, page, size))

    @GetMapping("/catalogue/by-ids")
    fun catalogueByIds(caller: Caller, @RequestParam @Size(max = 100) ids: List<Long>): ApiResponse<List<ProductView>> =
        ApiResponse.ok(extras.catalogueByIds(read(caller), ids))

    @PostMapping("/duplicates")
    @Operation(summary = "Duplicate catalogue products into this shop; they go to review (Under review)")
    fun duplicate(caller: Caller, @Valid @RequestBody req: DuplicateRequest): ApiResponse<DuplicateResult> =
        ApiResponse.ok(extras.duplicate(caller, write(caller), req))

    // ---- Finance ----

    @GetMapping("/wallet")
    fun wallet(caller: Caller): ApiResponse<WalletView> = ApiResponse.ok(finance.wallet(read(caller)))

    @GetMapping("/bills")
    @Operation(summary = "Bills of one status (all when omitted), newest first, with counts per status")
    fun bills(
        caller: Caller, @RequestParam(required = false) status: BillStatus?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "100") @Min(1) @Max(100) size: Int,
    ): ApiResponse<BillPageView> = ApiResponse.ok(finance.bills(read(caller), status, q, page, size))

    @GetMapping("/bills/{number}")
    fun bill(caller: Caller, @PathVariable number: String): ApiResponse<BillView> = ApiResponse.ok(finance.bill(read(caller), number))

    @PostMapping("/bills/{number}/pay")
    @Operation(summary = "Pay a bill. Shop wallet: settled at once (409 INSUFFICIENT_BALANCE); other methods wait for the platform's confirmation")
    fun payBill(caller: Caller, @PathVariable number: String, @Valid @RequestBody req: PayBillRequest): ApiResponse<BillView> =
        ApiResponse.ok(finance.pay(caller, write(caller), number, req.method!!))

    @GetMapping("/deposits")
    fun deposits(
        caller: Caller, @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "100") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<DepositView>> = ApiResponse.ok(finance.deposits(read(caller), null, page, size))

    @PostMapping("/deposits")
    @Operation(summary = "Request a wallet deposit; the balance changes once the platform confirms it")
    fun deposit(caller: Caller, @Valid @RequestBody req: DepositRequest): ApiResponse<DepositView> =
        ApiResponse.ok(finance.requestDeposit(caller, write(caller), req))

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

    @org.springframework.web.bind.annotation.PostMapping("/ads/{id:\\d+}/pay-wallet")
    @Operation(summary = "Pay an ad's waiting bill from the shop wallet (NOTHING_TO_PAY, INSUFFICIENT_BALANCE)")
    fun payAdFromWallet(caller: Caller, @PathVariable id: Long): ApiResponse<AdView> = ApiResponse.ok(ads.payFromWallet(caller, write(caller), id))

    @GetMapping("/ads/notices")
    @Operation(summary = "The shop's notices (or pictures, for image kinds) an ad can be made from")
    fun adNotices(caller: Caller, @RequestParam kind: AdKind): ApiResponse<List<ShopNoticeView>> = ApiResponse.ok(ads.notices(read(caller), kind))

    @PostMapping("/ads/requests")
    @Operation(summary = "News service / image ad request: one charge per request; a bill is issued unless paid with points")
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
    fun addClassProducts(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ProductIdsRequest): ApiResponse<Int> =
        ApiResponse.ok(classes.add(caller, write(caller), id, req.productIds))

    @PostMapping("/classification/services/{id}/products/remove")
    fun removeClassProducts(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ProductIdsRequest): ApiResponse<Int> =
        ApiResponse.ok(classes.remove(caller, write(caller), id, req.productIds))

    // ---- Promotions ----

    @GetMapping("/promo/candidates")
    @Operation(summary = "Products on sale with a price (bundle, preferential and reduce pickers)")
    fun candidates(
        caller: Caller, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "100") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<ProductView>> = ApiResponse.ok(candidates.page(read(caller), q, page, size))

    @GetMapping("/lowest-service")
    fun lowestRequests(
        caller: Caller, @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "100") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<LowestRequestView>> = ApiResponse.ok(lowest.page(read(caller), page, size))

    @PostMapping("/lowest-service")
    @Operation(summary = "Lowest service request: price per day × days, charged once (a bill is issued)")
    fun requestLowest(caller: Caller, @Valid @RequestBody req: LowestRequestBody): ApiResponse<LowestRequestView> =
        ApiResponse.ok(lowest.request(caller, write(caller), req))

    @GetMapping("/bundles")
    fun bundles(caller: Caller, @RequestParam(required = false) q: String?): ApiResponse<List<BundleView>> = ApiResponse.ok(bundles.list(read(caller), q))

    @GetMapping("/bundles/{id}")
    fun bundle(caller: Caller, @PathVariable id: Long): ApiResponse<BundleView> = ApiResponse.ok(bundles.get(read(caller), id))

    @PostMapping("/bundles")
    fun createBundle(caller: Caller, @Valid @RequestBody req: BundleBody): ApiResponse<BundleView> = ApiResponse.ok(bundles.create(caller, write(caller), req))

    @PutMapping("/bundles/{id}")
    fun updateBundle(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: BundleBody): ApiResponse<BundleView> =
        ApiResponse.ok(bundles.update(caller, write(caller), id, req))

    @PatchMapping("/bundles/{id}/in-use")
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
    fun addReduction(caller: Caller, @Valid @RequestBody req: ReductionBody): ApiResponse<ReductionView> =
        ApiResponse.ok(reductions.add(caller, write(caller), req))

    @PatchMapping("/reductions/{id}")
    fun editReduction(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: ReducedPriceBody): ApiResponse<ReductionView> =
        ApiResponse.ok(reductions.setReducedPrice(caller, write(caller), id, req.reducedPrice!!))

    // ---- Settings ----

    @GetMapping("/delivery-settings")
    fun delivery(caller: Caller): ApiResponse<DeliverySettingsBody> = ApiResponse.ok(settings.delivery(read(caller)))

    @PutMapping("/delivery-settings")
    fun saveDelivery(caller: Caller, @Valid @RequestBody req: DeliverySettingsBody): ApiResponse<DeliverySettingsBody> =
        ApiResponse.ok(settings.saveDelivery(caller, write(caller), req))

    @GetMapping("/region-services")
    fun regions(caller: Caller): ApiResponse<List<RegionServiceView>> = ApiResponse.ok(settings.regionServices(read(caller)))

    @PostMapping("/region-services")
    fun addRegion(caller: Caller, @Valid @RequestBody req: RegionServiceBody): ApiResponse<RegionServiceView> =
        ApiResponse.ok(settings.saveRegion(caller, write(caller), null, req))

    @PutMapping("/region-services/{id}")
    fun editRegion(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: RegionServiceBody): ApiResponse<RegionServiceView> =
        ApiResponse.ok(settings.saveRegion(caller, write(caller), id, req))

    @DeleteMapping("/region-services/{id}")
    fun deleteRegion(caller: Caller, @PathVariable id: Long): ApiResponse<Unit> {
        settings.deleteRegion(caller, write(caller), id)
        return ApiResponse.ok(Unit)
    }

    @GetMapping("/management-info")
    fun managementInfo(caller: Caller): ApiResponse<ManagementInfoBody> = ApiResponse.ok(settings.managementInfo(read(caller)))

    @PutMapping("/management-info")
    @Operation(summary = "Save Management Information Settings (the currency stays the platform's)")
    fun saveManagementInfo(caller: Caller, @Valid @RequestBody req: ManagementInfoBody): ApiResponse<ManagementInfoBody> =
        ApiResponse.ok(settings.saveManagementInfo(caller, write(caller), req))

    @GetMapping("/faq")
    fun faq(caller: Caller): ApiResponse<List<FaqView>> {
        caller.requireUser()
        return ApiResponse.ok(faq.all())
    }

    @GetMapping("/score")
    @Operation(summary = "Score history in a date range, newest first")
    fun score(
        caller: Caller, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "100") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<ScoreEntryView>> = ApiResponse.ok(score.history(read(caller), from, to, q, zone(tz), page, size))

    // ---- Analyze ----

    @GetMapping("/stats/sale-status")
    fun saleStatus(caller: Caller, @RequestParam range: SummaryRange, @RequestParam(defaultValue = TZ) tz: String): ApiResponse<SaleStatusView> =
        ApiResponse.ok(stats.saleStatus(read(caller), range, zone(tz)))

    @GetMapping("/stats/credit")
    fun credit(caller: Caller): ApiResponse<CreditView> = ApiResponse.ok(stats.credit(read(caller)))

    @GetMapping("/stats/visitors")
    fun visitors(
        caller: Caller, @RequestParam range: SummaryRange, @RequestParam(defaultValue = "BY_DAY") unit: CountUnit,
        @RequestParam(required = false) network: VisitorNetwork?, @RequestParam(defaultValue = TZ) tz: String,
    ): ApiResponse<VisitorsView> = ApiResponse.ok(stats.visitors(read(caller), range, unit, network, zone(tz)))

    @GetMapping("/stats/earnings")
    fun earnings(
        caller: Caller, @RequestParam range: SummaryRange, @RequestParam(defaultValue = "BY_DAY") unit: CountUnit,
        @RequestParam(defaultValue = "RMB") currency: Currency, @RequestParam(defaultValue = TZ) tz: String,
    ): ApiResponse<EarningsView> = ApiResponse.ok(stats.earnings(read(caller), range, unit, currency, zone(tz)))

    @GetMapping("/stats/earning-days")
    fun earningDays(
        caller: Caller, @RequestParam range: SummaryRange, @RequestParam(defaultValue = "RMB") currency: Currency, @RequestParam(defaultValue = TZ) tz: String,
    ): ApiResponse<List<EarningDayView>> = ApiResponse.ok(stats.earningDays(read(caller), range, currency, zone(tz)))

    @GetMapping("/stats/orders")
    fun statsOrders(
        caller: Caller, @RequestParam range: SummaryRange, @RequestParam(required = false) currency: Currency?, @RequestParam(defaultValue = TZ) tz: String,
    ): ApiResponse<List<StatsOrderView>> = ApiResponse.ok(stats.orderList(read(caller), range, currency, zone(tz)))

    @GetMapping("/stats/clients")
    fun clients(caller: Caller, @RequestParam range: SummaryRange, @RequestParam(defaultValue = TZ) tz: String): ApiResponse<List<StatsClientView>> =
        ApiResponse.ok(stats.clients(read(caller), range, zone(tz)))

    @GetMapping("/stats/deliveries")
    fun deliveries(caller: Caller, @RequestParam range: SummaryRange, @RequestParam(defaultValue = TZ) tz: String): ApiResponse<DeliveryStatsView> =
        ApiResponse.ok(stats.deliveries(read(caller), range, zone(tz)))

    @GetMapping("/stats/employees")
    fun employees(caller: Caller, @RequestParam range: SummaryRange, @RequestParam(defaultValue = TZ) tz: String): ApiResponse<EmployeeStatsView> =
        ApiResponse.ok(stats.employees(read(caller), range, zone(tz)))

    @GetMapping("/stats/search-words")
    fun searchWords(caller: Caller, @RequestParam(defaultValue = TZ) tz: String): ApiResponse<List<SearchWordView>> =
        ApiResponse.ok(stats.searchWords(read(caller), zone(tz)))

    @GetMapping("/stats/products")
    fun productStats(
        caller: Caller, @RequestParam range: SummaryRange, @RequestParam(required = false) kind: ProductKind?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = TZ) tz: String,
    ): ApiResponse<List<ProductStatView>> = ApiResponse.ok(stats.productStats(read(caller), range, kind, q?.trim()?.ifEmpty { null }, zone(tz)))

    @GetMapping("/stats/products/{id}")
    fun statsProduct(caller: Caller, @PathVariable id: Long): ApiResponse<ProductView> = ApiResponse.ok(stats.product(read(caller), id))

    @GetMapping("/stats/products/{id}/history")
    fun productHistory(caller: Caller, @PathVariable id: Long, @RequestParam range: SummaryRange, @RequestParam(defaultValue = TZ) tz: String): ApiResponse<List<ProductHistoryPointView>> =
        ApiResponse.ok(stats.productHistory(read(caller), id, range, zone(tz)))

    @GetMapping("/stats/products/{id}/orders")
    fun productOrders(caller: Caller, @PathVariable id: Long, @RequestParam range: SummaryRange, @RequestParam(defaultValue = TZ) tz: String): ApiResponse<List<ProductSaleOrderView>> =
        ApiResponse.ok(stats.productOrders(read(caller), id, range, zone(tz)))
}
