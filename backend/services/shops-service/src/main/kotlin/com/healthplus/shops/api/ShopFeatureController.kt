package com.healthplus.shops.api

import com.healthplus.common.api.ApiResponse
import com.healthplus.common.api.PageResult
import com.healthplus.shops.admin.zone
import com.healthplus.shops.domain.AdKind
import com.healthplus.shops.domain.AdSort
import com.healthplus.shops.domain.AdStatus
import com.healthplus.shops.domain.ClassProductStatus
import com.healthplus.shops.domain.CountUnit
import com.healthplus.shops.domain.Currency
import com.healthplus.shops.domain.PhotoStatus
import com.healthplus.shops.domain.PriceRequestStatus
import com.healthplus.shops.domain.ProductKind
import com.healthplus.shops.domain.SummaryRange
import com.healthplus.shops.domain.VisitorNetwork
import com.healthplus.shops.product.ProductView
import com.healthplus.shops.product.TabbedPage
import com.healthplus.shops.score.ScoreEntryView
import com.healthplus.shops.score.ScoreService
import com.healthplus.shops.settings.DeliverySettingsBody
import com.healthplus.shops.settings.ManagementInfoBody
import com.healthplus.shops.settings.RegionServiceBody
import com.healthplus.shops.settings.RegionServiceView
import com.healthplus.shops.settings.ShopSettingsService
import com.healthplus.shops.shop.ShopContext
import com.healthplus.shops.support.Caller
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
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.ResponseStatus

private const val TZ = "Asia/Shanghai"

/**
 * The app's shop features beyond products and orders: product extras, paid services, ads, promotions,
 * delivery and shop settings, FAQ, score and the Analyze pages. Same rules as [ShopController].
 */
@RestController
@RequestMapping("/api/shop")
@Validated
@Tag(name = "Shop features (app)", description = "Finance, ads, promotions, settings and statistics used by the Android app")
class ShopFeatureController(
    private val context: ShopContext,
    private val settings: ShopSettingsService,
    private val score: ScoreService,
) {
    private fun read(caller: Caller) = context.of(caller).id
    private fun write(caller: Caller) = context.writable(caller).id

    // ---- Product extras (trash classes, photography, lowest price, duplication, the Products sheet) are products-service's ----

    // ---- Finance: wallet, bills and deposits are finance-service's (/api/shop/wallet, /bills, /deposits) ----

    // ---- Ads, classification services and promotions are promotion-service's ----

    // ---- Settings ----

    @GetMapping("/delivery-settings")
    fun delivery(caller: Caller): ApiResponse<DeliverySettingsBody> = ApiResponse.ok(settings.delivery(read(caller)))

    @PutMapping("/delivery-settings")
    fun saveDelivery(caller: Caller, @Valid @RequestBody req: DeliverySettingsBody): ApiResponse<DeliverySettingsBody> =
        ApiResponse.ok(settings.saveDelivery(caller, write(caller), req))

    @GetMapping("/region-services")
    fun regions(caller: Caller): ApiResponse<List<RegionServiceView>> = ApiResponse.ok(settings.regionServices(read(caller)))

    @PostMapping("/region-services")
    @ResponseStatus(HttpStatus.CREATED)
    fun addRegion(caller: Caller, @Valid @RequestBody req: RegionServiceBody): ApiResponse<RegionServiceView> =
        ApiResponse.ok(settings.saveRegion(caller, write(caller), null, req))

    @PutMapping("/region-services/{id}")
    fun editRegion(caller: Caller, @PathVariable id: Long, @Valid @RequestBody req: RegionServiceBody): ApiResponse<RegionServiceView> =
        ApiResponse.ok(settings.saveRegion(caller, write(caller), id, req))

    @DeleteMapping("/region-services/{id}")
    fun deleteRegion(caller: Caller, @PathVariable id: Long): ApiResponse<RegionServiceView> =
        ApiResponse.ok(settings.deleteRegion(caller, write(caller), id))

    @GetMapping("/management-info")
    fun managementInfo(caller: Caller): ApiResponse<ManagementInfoBody> = ApiResponse.ok(settings.managementInfo(read(caller)))

    @PutMapping("/management-info")
    @Operation(summary = "Save Management Information Settings (the currency stays the platform's)")
    fun saveManagementInfo(caller: Caller, @Valid @RequestBody req: ManagementInfoBody): ApiResponse<ManagementInfoBody> =
        ApiResponse.ok(settings.saveManagementInfo(caller, write(caller), req))

    @GetMapping("/score")
    @Operation(summary = "Score history in a date range, newest first")
    fun score(
        caller: Caller, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate?,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate?, @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = TZ) tz: String,
        @RequestParam(defaultValue = "1") @Min(1) page: Int, @RequestParam(defaultValue = "100") @Min(1) @Max(100) size: Int,
    ): ApiResponse<PageResult<ScoreEntryView>> = ApiResponse.ok(score.history(read(caller), from, to, q, zone(tz), page, size))
}
