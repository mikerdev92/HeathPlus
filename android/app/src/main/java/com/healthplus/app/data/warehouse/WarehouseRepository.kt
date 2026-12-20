package com.healthplus.app.data.warehouse

import com.healthplus.app.data.remote.shop.DecisionBody
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.remote.Synced
import com.healthplus.app.data.remote.safeApiCall
import com.healthplus.app.data.remote.shop.AssignBody
import com.healthplus.app.data.remote.shop.ConsignEntryDto
import com.healthplus.app.data.remote.shop.ConsignFinanceDto
import com.healthplus.app.data.remote.shop.ConsignProductDto
import com.healthplus.app.data.remote.shop.ConsignRequestBody
import com.healthplus.app.data.remote.shop.ConsignRequestDto
import com.healthplus.app.data.remote.shop.ConsignSummaryDto
import com.healthplus.app.data.remote.shop.ConsignorBody
import com.healthplus.app.data.remote.shop.ConsignorDto
import com.healthplus.app.data.remote.shop.ConsignorMembershipDto
import com.healthplus.app.data.remote.shop.ConsignorStatusBody
import com.healthplus.app.data.remote.shop.PAGE_SIZE
import com.healthplus.app.data.remote.shop.ReasonBody
import com.healthplus.app.data.remote.shop.ReceiptBody
import com.healthplus.app.data.remote.shop.ReceiptDto
import com.healthplus.app.data.remote.shop.ReturnDto
import com.healthplus.app.data.remote.shop.StockBody
import com.healthplus.app.data.remote.shop.StockItemDto
import com.healthplus.app.data.remote.shop.StorageSummaryDto
import com.healthplus.app.data.remote.shop.WarehouseApi
import com.healthplus.app.data.remote.shop.allPages
import com.healthplus.app.data.remote.write
import kotlinx.serialization.builtins.ListSerializer
import javax.inject.Inject
import javax.inject.Singleton

/** Consignment request kinds; [path] is the server's URL word. */
enum class ConsignKind(val path: String) { INVENTORY("inventory"), PRICE("price"), PAYMENT("payment") }

/**
 * Warehouse and Consignment from shops-service. Lists load whole (every page) and are saved for offline viewing;
 * searches and filters run on the phone. Changes need the network; each reloads what it touched.
 */
@Singleton
class WarehouseRepository @Inject constructor(private val api: WarehouseApi, private val cached: CachedCall) {

    // ---- Warehouse ----

    val summary = Synced(StorageSummaryDto()) { cached.get("warehouse.summary", StorageSummaryDto.serializer()) { api.storageSummary(LOW_STOCK) } }

    val stock = Synced(emptyList<StockItemDto>()) {
        cached.allPages("warehouse.stock", StockItemDto.serializer()) { api.storageItems("ALL", LOW_STOCK, it, PAGE_SIZE) }
    }

    val receipts = Synced(emptyList<ReceiptDto>()) { cached.allPages("warehouse.receipts", ReceiptDto.serializer()) { api.receipts(it, PAGE_SIZE) } }

    val returns = Synced(emptyList<ReturnDto>()) { cached.allPages("warehouse.returns", ReturnDto.serializer()) { api.returns(it, PAGE_SIZE) } }

    /** Sets a listing's stock (reason required, kept in its inventory history). */
    suspend fun setStock(productId: Long, stock: Int, reason: String): ApiResult<*> =
        this.stock.write(summary) { api.setInventory(productId, StockBody(stock, reason)) }

    suspend fun receive(body: ReceiptBody): ApiResult<*> = receipts.write(summary) { api.receive(body) }

    suspend fun verify(id: Long): ApiResult<*> = receipts.write(stock, summary) { api.decideReceipt(id, DecisionBody(DecisionBody.APPROVED)) }

    suspend fun rejectReceipt(id: Long, reason: String): ApiResult<*> = receipts.write(summary) { api.decideReceipt(id, DecisionBody(DecisionBody.REJECTED, reason)) }

    suspend fun restock(id: Long, note: String?): ApiResult<*> = returns.write(stock, summary) { api.restock(id, ReasonBody(note)) }

    suspend fun discard(id: Long, note: String?): ApiResult<*> = returns.write(summary) { api.discard(id, ReasonBody(note)) }

    // ---- Consignment (shop side) ----

    val consignSummary = Synced(ConsignSummaryDto()) { cached.get("consign.summary", ConsignSummaryDto.serializer()) { api.consignSummary() } }

    val consignors = Synced(emptyList<ConsignorDto>()) { cached.get("consign.consignors", ListSerializer(ConsignorDto.serializer())) { api.consignors() } }

    val consignProducts = Synced(emptyList<ConsignProductDto>()) {
        cached.allPages("consign.products", ConsignProductDto.serializer()) { api.consignProducts(it, PAGE_SIZE) }
    }

    val requests: Map<ConsignKind, Synced<List<ConsignRequestDto>>> = ConsignKind.entries.associateWith { k ->
        Synced(emptyList<ConsignRequestDto>()) {
            cached.allPages("consign.requests.${k.path}", ConsignRequestDto.serializer()) { api.consignRequests(k.path, it, PAGE_SIZE) }
        }
    }

    val refunds = Synced(emptyList<ConsignEntryDto>()) {
        cached.allPages("consign.refunds", ConsignEntryDto.serializer()) { api.consignRefunds(it, PAGE_SIZE) }
    }

    suspend fun finance(from: String, to: String): Loaded<ConsignFinanceDto> =
        cached.get("consign.finance.$from.$to", ConsignFinanceDto.serializer()) { api.consignFinance(from, to, TZ) }

    suspend fun saveConsignor(id: Long?, body: ConsignorBody): ApiResult<*> =
        consignors.write(consignSummary) { if (id == null) api.addConsignor(body) else api.editConsignor(id, body) }

    suspend fun setConsignorStatus(id: Long, active: Boolean): ApiResult<*> =
        consignors.write { api.consignorStatus(id, ConsignorStatusBody(if (active) "ACTIVE" else "DISABLED")) }

    suspend fun assign(productId: Long, consignorId: Long?): ApiResult<*> =
        consignProducts.write(consignors, consignSummary, stock) { api.assign(productId, AssignBody(consignorId)) }

    suspend fun approve(kind: ConsignKind, id: Long): ApiResult<*> {
        val after = when (kind) {
            ConsignKind.INVENTORY -> arrayOf(consignSummary, consignProducts, stock)
            ConsignKind.PRICE -> arrayOf(consignSummary, consignProducts)
            ConsignKind.PAYMENT -> arrayOf(consignSummary, consignors)
        }
        return requests.getValue(kind).write(*after) { api.decideRequest(kind.path, id, DecisionBody(DecisionBody.APPROVED)) }
    }

    suspend fun reject(kind: ConsignKind, id: Long, reason: String): ApiResult<*> =
        requests.getValue(kind).write(consignSummary) { api.decideRequest(kind.path, id, DecisionBody(DecisionBody.REJECTED, reason)) }

    // ---- The consignor's own page (kept as the user's own data, whatever side they are on) ----

    suspend fun myConsignments(): Loaded<List<ConsignorMembershipDto>> =
        cached.get("store.consignor.shops", ListSerializer(ConsignorMembershipDto.serializer())) { api.myConsignments() }

    suspend fun myProducts(consignorId: Long): Loaded<List<ConsignProductDto>> =
        cached.get("store.consignor.$consignorId.products", ListSerializer(ConsignProductDto.serializer())) { api.myProducts(consignorId) }

    suspend fun myRequests(consignorId: Long): Loaded<List<ConsignRequestDto>> =
        cached.allPages("store.consignor.$consignorId.requests", ConsignRequestDto.serializer(), maxPages = 5) { api.myRequests(consignorId, it, PAGE_SIZE) }

    suspend fun myEntries(consignorId: Long): Loaded<List<ConsignEntryDto>> =
        cached.allPages("store.consignor.$consignorId.entries", ConsignEntryDto.serializer(), maxPages = 5) { api.myEntries(consignorId, it, PAGE_SIZE) }

    suspend fun sendRequest(consignorId: Long, body: ConsignRequestBody): ApiResult<*> = safeApiCall { api.sendRequest(consignorId, body) }

    suspend fun cancelRequest(consignorId: Long, id: Long): ApiResult<*> = safeApiCall { api.cancelRequest(consignorId, id) }

    companion object {
        /** Stock at or below this (and above 0) is low. */
        const val LOW_STOCK = 10
        const val TZ = "Asia/Shanghai"
    }
}
