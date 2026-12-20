package com.healthplus.warehouse

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.warehouse.clients.AuditRecord
import com.healthplus.warehouse.clients.ConsignorSetRequest
import com.healthplus.warehouse.clients.FinanceClient
import com.healthplus.warehouse.clients.NotifyEffect
import com.healthplus.warehouse.clients.OrderSettings
import com.healthplus.warehouse.clients.PendingChange
import com.healthplus.warehouse.clients.PriceSetRequest
import com.healthplus.warehouse.clients.ProductsClient
import com.healthplus.warehouse.clients.ShopClient
import com.healthplus.warehouse.clients.ShopState
import com.healthplus.warehouse.clients.StockItem
import com.healthplus.warehouse.clients.StockMoveRequest
import com.healthplus.warehouse.clients.StockMoveResult
import com.healthplus.warehouse.clients.StockSummary
import com.healthplus.warehouse.clients.SubmitChange
import com.healthplus.warehouse.clients.UserClient
import com.healthplus.warehouse.clients.UserDto
import com.healthplus.warehouse.clients.WalletMove
import com.healthplus.warehouse.domain.ProductKind
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import java.math.BigDecimal
import java.time.Instant

/** products-service: listings added by the test, with stock moves applied once per ref. */
class FakeProducts(private val json: ObjectMapper) : ProductsClient {
    val items = linkedMapOf<Long, StockItem>()
    val moves = linkedMapOf<String, StockMoveRequest>()

    fun reset() { items.clear(); moves.clear() }

    fun add(id: Long, shopId: Long, name: String, price: String, stock: Int, listed: Boolean = true, options: Boolean = false) {
        items[id] = StockItem(id, shopId, "P%06d".format(id), "INV$id", name, ProductKind.VITAMIN, null, stock, BigDecimal(price), null, 0, null, listed, options, Instant.now())
    }

    private fun listed(shopId: Long) = items.values.filter { it.shopId == shopId && it.listed }

    override fun summary(shopId: Long, low: Int): StockSummary {
        val l = listed(shopId)
        val by = l.mapNotNull { it.consignorId }.groupingBy { it }.eachCount().mapValues { it.value.toLong() }
        return StockSummary(l.size.toLong(), l.sumOf { it.stock }.toLong(), l.count { it.stock in 1..low }.toLong(), l.count { it.stock <= 0 }.toLong(), by.values.sum(), by)
    }

    override fun items(shopId: Long, filter: String, low: Int, q: String?, page: Int, size: Int): PageResult<StockItem> {
        val l = listed(shopId).filter {
            when (filter) { "LOW" -> it.stock in 1..low; "OUT" -> it.stock <= 0; else -> true } && (q == null || it.name.contains(q, true))
        }.sortedWith(compareBy({ it.stock }, { it.id }))
        return PageResult(l.drop((page - 1) * size).take(size), l.size.toLong(), page, size)
    }

    override fun consigned(shopId: Long, consignorId: Long?, q: String?, page: Int, size: Int): PageResult<StockItem> {
        val l = listed(shopId).filter {
            when (consignorId) { null -> true; 0L -> it.consignorId == null; else -> it.consignorId == consignorId } && (q == null || it.name.contains(q, true))
        }.sortedBy { it.name }
        return PageResult(l.drop((page - 1) * size).take(size), l.size.toLong(), page, size)
    }

    override fun products(ids: List<Long>): List<StockItem> = ids.mapNotNull { items[it] }

    override fun move(req: StockMoveRequest): StockMoveResult {
        if (req.ref in moves) return StockMoveResult(false)
        req.lines.forEach { l ->
            val p = items[l.productId]?.takeIf { it.shopId == req.shopId } ?: throw ApiException.notFound("Product")
            items[p.id] = p.copy(stock = p.stock + l.delta)
        }
        moves[req.ref] = req
        return StockMoveResult(true)
    }

    override fun undo(ref: String): StockMoveResult {
        val req = moves.remove(ref) ?: return StockMoveResult(false)
        req.lines.forEach { l -> items[l.productId]?.let { items[it.id] = it.copy(stock = it.stock - l.delta) } }
        return StockMoveResult(true)
    }

    override fun setPrice(id: Long, req: PriceSetRequest): JsonNode {
        val p = items[id]?.takeIf { it.shopId == req.shopId } ?: throw ApiException.notFound("Listing")
        items[id] = p.copy(price = req.price)
        return json.createObjectNode()
    }

    override fun setConsignor(id: Long, req: ConsignorSetRequest): JsonNode {
        val p = items[id]?.takeIf { it.shopId == req.shopId } ?: throw ApiException.notFound("Listing")
        items[id] = p.copy(consignorId = req.consignorId)
        return json.createObjectNode()
    }
}

/** shops-service: shop states, "Manage returns", the change queue, and what it was sent. */
class FakeShop : ShopClient {
    val shops = mutableMapOf<Long, ShopState>()
    val returnsManaged = mutableSetOf<Long>()
    val changes = mutableListOf<SubmitChange>()
    val audits = mutableListOf<AuditRecord>()
    val notices = mutableListOf<NotifyEffect>()

    fun reset() { shops.clear(); returnsManaged.clear(); changes.clear(); audits.clear(); notices.clear() }

    override fun states(ids: List<Long>): List<ShopState> = ids.mapNotNull { shops[it] }
    override fun orderSettings(id: Long) = OrderSettings(id in returnsManaged)
    override fun submitChange(req: SubmitChange): PendingChange {
        changes += req
        return PendingChange(changes.size.toLong(), req.entityId, req.kind, req.summary, "PENDING")
    }
    override fun audit(entry: AuditRecord) { audits += entry }
    override fun notify(effect: NotifyEffect) { notices += effect }
}

/** finance-service: the shops' RMB wallets. */
class FakeFinance(private val json: ObjectMapper) : FinanceClient {
    val balances = mutableMapOf<Long, BigDecimal>()
    val refs = mutableSetOf<String>()

    override fun debit(shopId: Long, req: WalletMove): JsonNode {
        if (!refs.add(req.ref)) return json.createObjectNode()
        val have = balances[shopId] ?: BigDecimal.ZERO
        if (have < req.amount) { refs.remove(req.ref); throw ApiException.conflict("INSUFFICIENT_BALANCE", "The wallet is short") }
        balances[shopId] = have - req.amount
        return json.createObjectNode()
    }

    override fun credit(shopId: Long, req: WalletMove): JsonNode {
        balances[shopId] = (balances[shopId] ?: BigDecimal.ZERO) + req.amount
        return json.createObjectNode()
    }
}

/** user-service: Net IDs of the test's accounts. */
class FakeUsers : UserClient {
    val netIds = mutableMapOf<Long, String>()
    var down = false
    override fun get(id: Long): UserDto {
        if (down) throw IllegalStateException("connection refused")
        return UserDto(id, "User $id", netIds[id])
    }
}

@TestConfiguration
class FakesConfig {
    @Bean @Primary fun fakeProducts(json: ObjectMapper) = FakeProducts(json)
    @Bean @Primary fun fakeShop() = FakeShop()
    @Bean @Primary fun fakeFinance(json: ObjectMapper) = FakeFinance(json)
    @Bean @Primary fun fakeUsers() = FakeUsers()
}
