package com.healthplus.app.data.remote.shop

import com.healthplus.app.data.remote.ApiEnvelope
import kotlinx.serialization.Serializable
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

/** shops-service Analyze extras (Monthly total, Inventory analysis, Price comparison, File download) and the Sales report download. */
interface AnalysisApi {
    @GET("api/shop/stats/monthly")
    suspend fun monthly(@Query("year") year: Int, @Query("tz") tz: String): ApiEnvelope<MonthlyDto>

    @GET("api/shop/stats/inventory")
    suspend fun inventory(@Query("lowAt") lowAt: Int, @Query("tz") tz: String): ApiEnvelope<InventoryAnalysisDto>

    @GET("api/shop/stats/price-compare")
    suspend fun priceCompare(): ApiEnvelope<PriceCompareDto>

    /** CSV bytes (not the JSON envelope). */
    @GET("api/shop/stats/export/{file}")
    suspend fun export(@Path("file") file: String, @Query("year") year: Int?, @Query("range") range: String?, @Query("tz") tz: String): Response<ResponseBody>

    @GET("api/shop/shipping-costs")
    suspend fun shippingCosts(
        @Query("from") from: String, @Query("to") to: String, @Query("tz") tz: String, @Query("page") page: Int, @Query("size") size: Int,
    ): ApiEnvelope<ShippingCostsDto>

    @retrofit2.http.PUT("api/shop/shipping-costs/{id}")
    suspend fun setShippingCost(@Path("id") id: Long, @retrofit2.http.Body body: ShippingCostBody): ApiEnvelope<ShippingCostOrderDto>

    @GET("api/shop/sales-report/export")
    suspend fun salesExport(@Query("range") range: String, @Query("kind") kind: String?, @Query("tz") tz: String): Response<ResponseBody>
}

@Serializable
data class MonthTotalDto(
    val month: Int, val orders: Int = 0, val delivered: Int = 0, val canceled: Int = 0, val sales: Double = 0.0, val deliveryFees: Double = 0.0,
    val refunds: Double = 0.0, val net: Double = 0.0, val averageOrder: Double = 0.0,
)

@Serializable
data class MonthlyDto(val year: Int, val months: List<MonthTotalDto> = emptyList(), val total: MonthTotalDto, val lastYearNet: Double = 0.0)

@Serializable
data class InventoryItemDto(
    val id: Long, val number: String, val name: String, val kind: String, val imageUrl: String? = null, val stock: Int = 0, val price: Double? = null,
    val costPrice: Double? = null, val stockValue: Double = 0.0, val sold30: Int = 0, val daysOfCover: Int? = null, val level: String,
)

@Serializable
data class InventoryAnalysisDto(
    val products: Int = 0, val units: Long = 0, val stockValue: Double = 0.0, val stockCost: Double? = null, val out: Int = 0, val low: Int = 0,
    val slow: Int = 0, val lowAt: Int = 5, val items: List<InventoryItemDto> = emptyList(),
)

@Serializable
data class PriceCompareItemDto(
    val id: Long, val number: String, val name: String, val imageUrl: String? = null, val price: Double, val shops: Int = 0,
    val lowest: Double? = null, val average: Double? = null, val highest: Double? = null, val position: String,
)

@Serializable
data class PriceCompareDto(val compared: Int = 0, val cheapest: Int = 0, val aboveAverage: Int = 0, val only: Int = 0, val items: List<PriceCompareItemDto> = emptyList())

@Serializable
data class ShippingCostOrderDto(
    val id: Long, val orderNo: String, val arrivedAt: String, val deliveryMethod: String, val region: String? = null, val deliverer: String? = null,
    val charged: Double = 0.0, val cost: Double = 0.0, val estimated: Boolean = false,
)

@Serializable
data class ShippingCostMethodDto(val method: String, val orders: Int = 0, val charged: Double = 0.0, val cost: Double = 0.0)

@Serializable
data class ShippingCostsDto(
    val orders: Int = 0, val charged: Double = 0.0, val cost: Double = 0.0, val balance: Double = 0.0, val averageCost: Double = 0.0,
    val methods: List<ShippingCostMethodDto> = emptyList(), val page: PageDto<ShippingCostOrderDto>,
)

@Serializable
data class ShippingCostBody(val cost: Double)
