package com.healthplus.app.data.order

import com.healthplus.app.data.remote.shop.DecisionBody
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Synced
import com.healthplus.app.data.remote.shop.IdsBody
import com.healthplus.app.data.remote.shop.OrderDto
import com.healthplus.app.data.remote.shop.OrderProcessingApi
import com.healthplus.app.data.remote.shop.PAGE_SIZE
import com.healthplus.app.data.remote.shop.PrintStatusBody
import com.healthplus.app.data.remote.shop.ProcessingSummaryDto
import com.healthplus.app.data.remote.shop.RefundDto
import com.healthplus.app.data.remote.shop.ReturnBody
import com.healthplus.app.data.remote.shop.ShipmentGroupDto
import com.healthplus.app.data.remote.shop.allPages
import com.healthplus.app.data.remote.write
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import java.util.TimeZone
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Order processing from shops-service. Lists load whole (at most 1,000 each) and are saved for offline viewing;
 * changes need the network and reload the lists they touch, and tell [OrderRepository] so order lists reload.
 */
@Singleton
class OrderProcessingRepository @Inject constructor(
    private val api: OrderProcessingApi,
    private val cached: CachedCall,
    private val orders: OrderRepository,
) {
    val summary = Synced(ProcessingSummaryDto()) { cached.get("processing.summary", ProcessingSummaryDto.serializer()) { api.summary() } }

    val toPrint = Synced(emptyList<OrderDto>()) { cached.allPages("processing.print.no", OrderDto.serializer()) { api.printQueue("NOT_PRINTED", it, PAGE_SIZE) } }
    val printed = Synced(emptyList<OrderDto>()) { cached.allPages("processing.print.yes", OrderDto.serializer()) { api.printQueue("PRINTED", it, PAGE_SIZE) } }
    val toPack = Synced(emptyList<OrderDto>()) { cached.allPages("processing.pack.no", OrderDto.serializer()) { api.packQueue("TO_PACK", it, PAGE_SIZE) } }
    val packed = Synced(emptyList<OrderDto>()) { cached.allPages("processing.pack.yes", OrderDto.serializer()) { api.packQueue("PACKED", it, PAGE_SIZE) } }
    val shipments = Synced(emptyList<ShipmentGroupDto>()) { cached.get("processing.shipments", ListSerializer(ShipmentGroupDto.serializer())) { api.shipments() } }
    val returnable = Synced(emptyList<OrderDto>()) { cached.allPages("processing.returnable", OrderDto.serializer()) { api.returnable(it, PAGE_SIZE) } }
    val refunds = Synced(emptyList<RefundDto>()) { cached.allPages("processing.refunds", RefundDto.serializer()) { api.refunds(it, PAGE_SIZE) } }

    /** The documents of [ids] were sent to the printer. */
    suspend fun markPrinted(ids: List<Long>): ApiResult<*> = done(toPrint.write(printed, summary) { api.printed(IdsBody(ids)) })

    suspend fun setPrinted(ids: List<Long>, printed: Boolean): ApiResult<*> =
        done(toPrint.write(this.printed, summary) { api.printStatus(PrintStatusBody(ids, printed)) })

    suspend fun pack(id: Long): ApiResult<*> = done(toPack.write(packed, summary) { api.pack(id) })

    suspend fun unpack(id: Long): ApiResult<*> = done(toPack.write(packed, summary) { api.unpack(id) })

    suspend fun shipTogether(ids: List<Long>): ApiResult<*> = done(shipments.write(summary) { api.shipTogether(IdsBody(ids)) })

    suspend fun leaveShipment(id: Long): ApiResult<*> = done(shipments.write(summary) { api.leaveShipment(id) })

    suspend fun returnItems(id: Long, body: ReturnBody): ApiResult<*> = done(returnable.write(refunds, summary) { api.returnItems(id, body) })

    suspend fun rejectReturn(id: Long, note: String): ApiResult<*> =
        done(returnable.write(summary) { api.rejectReturn(id, com.healthplus.app.data.remote.shop.RejectReturnBody(DecisionBody.REJECTED, note)) })

    /** Orders created [from]..[to] ("yyyy-MM-dd", phone's time zone) as CSV bytes; [status] null = all. */
    suspend fun export(from: String, to: String, status: String?): ApiResult<ByteArray> = withContext(Dispatchers.IO) {
        try {
            val r = api.export(from, to, TimeZone.getDefault().id, status)
            val body = r.body()
            if (r.isSuccessful && body != null) ApiResult.Success(body.use { it.bytes() })
            else {
                // The error comes as the usual JSON envelope: let safeApiCall's parsing find its code.
                val text = r.errorBody()?.use { it.string() }.orEmpty()
                val code = Regex("\"code\"\\s*:\\s*\"([A-Z_]+)\"").find(text)?.groupValues?.get(1) ?: "HTTP_${r.code()}"
                ApiResult.Failure(if (r.code() == 401) ApiResult.Kind.UNAUTHORIZED else ApiResult.Kind.SERVER, code, text.take(200))
            }
        } catch (e: java.io.IOException) {
            ApiResult.Failure(ApiResult.Kind.NETWORK, null, e.message)
        }
    }

    fun ensureAll() = listOf(summary, toPrint, printed, toPack, packed, shipments, returnable, refunds).forEach { it.ensure() }

    private fun done(r: ApiResult<*>): ApiResult<*> {
        if (r is ApiResult.Success<*>) orders.touched()
        return r
    }
}
