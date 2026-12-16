package com.healthplus.app.data.stats

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.remote.fileCall
import com.healthplus.app.data.remote.shop.AnalysisApi
import com.healthplus.app.data.remote.shop.InventoryAnalysisDto
import com.healthplus.app.data.remote.shop.MonthlyDto
import com.healthplus.app.data.remote.shop.PriceCompareDto
import java.util.TimeZone
import javax.inject.Inject
import javax.inject.Singleton

/** Monthly total, Inventory analysis and Price comparison (saved for offline viewing), and the CSV downloads. */
@Singleton
class AnalysisRepository @Inject constructor(private val api: AnalysisApi, private val cached: CachedCall) {
    private val tz get() = TimeZone.getDefault().id

    suspend fun monthly(year: Int): Loaded<MonthlyDto> = cached.get("analysis.monthly.$year", MonthlyDto.serializer()) { api.monthly(year, tz) }
    suspend fun inventory(lowAt: Int): Loaded<InventoryAnalysisDto> =
        cached.get("analysis.inventory.$lowAt", InventoryAnalysisDto.serializer()) { api.inventory(lowAt, tz) }
    suspend fun priceCompare(): Loaded<PriceCompareDto> = cached.get("analysis.prices", PriceCompareDto.serializer()) { api.priceCompare() }

    /** File download: MONTHLY (year), INVENTORY, PRICE_COMPARE or PRODUCTS (range). */
    suspend fun export(file: String, year: Int?, range: String?): ApiResult<ByteArray> = fileCall { api.export(file, year, range, tz) }

    /** Total shipping cost: orders delivered [from]..[to] ("yyyy-MM-dd"), totals and the first [size] orders. */
    suspend fun shippingCosts(from: String, to: String, size: Int): Loaded<com.healthplus.app.data.remote.shop.ShippingCostsDto> =
        cached.get("shipping.costs.$from.$to", com.healthplus.app.data.remote.shop.ShippingCostsDto.serializer()) { api.shippingCosts(from, to, tz, 1, size) }

    suspend fun setShippingCost(id: Long, cost: Double) =
        com.healthplus.app.data.remote.safeApiCall { api.setShippingCost(id, com.healthplus.app.data.remote.shop.ShippingCostBody(cost)) }

    /** Sales report download: products sold in [range] (of [kind]; null = all). */
    suspend fun salesExport(range: String, kind: String?): ApiResult<ByteArray> = fileCall { api.salesExport(range, kind, tz) }
}
