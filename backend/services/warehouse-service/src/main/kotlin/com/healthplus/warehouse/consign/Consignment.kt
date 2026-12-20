package com.healthplus.warehouse.consign

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.common.validation.Patterns
import com.healthplus.kit.Caller
import com.healthplus.kit.Queries
import com.healthplus.kit.SortBy
import com.healthplus.kit.Where
import com.healthplus.kit.containsAny
import com.healthplus.kit.pageRequest
import com.healthplus.kit.toResult
import com.healthplus.warehouse.clients.ChangeGate
import com.healthplus.warehouse.clients.Finance
import com.healthplus.warehouse.clients.Products
import com.healthplus.warehouse.clients.Shops
import com.healthplus.warehouse.clients.StockItem
import com.healthplus.warehouse.clients.StockLine
import com.healthplus.warehouse.clients.UserClient
import com.healthplus.warehouse.domain.ConsignEntry
import com.healthplus.warehouse.domain.ConsignEntryKind
import com.healthplus.warehouse.domain.ConsignEntryRepository
import com.healthplus.warehouse.domain.ConsignRequest
import com.healthplus.warehouse.domain.ConsignRequestKind
import com.healthplus.warehouse.domain.ConsignRequestRepository
import com.healthplus.warehouse.domain.ConsignRequestStatus
import com.healthplus.warehouse.domain.Consignor
import com.healthplus.warehouse.domain.ConsignorRepository
import com.healthplus.warehouse.domain.ConsignorStatus
import com.healthplus.warehouse.domain.HistoryReason
import com.healthplus.warehouse.domain.MessageReview
import com.healthplus.warehouse.domain.ProductKind
import com.healthplus.warehouse.outbox.Outbox
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.validation.constraints.DecimalMax
import javax.validation.constraints.DecimalMin
import javax.validation.constraints.Digits
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Pattern
import javax.validation.constraints.Size

// ---- Order facts (order-service's effects) ----

data class EffectItem(
    val id: Long, val productId: Long?, val productNo: String, val productName: String, val kind: String, val quantity: Int,
    val unitPrice: BigDecimal,
)

/** The facts of an order as an order change saw them. */
data class OrderFacts(
    val id: Long, val shopId: Long, val orderNo: String, val salesPrice: BigDecimal, val buyerUserId: Long?, val items: List<EffectItem>,
)

/** What an order change means for the warehouse (order-service sends at least once; applied once per [eventId]). */
data class WarehouseEffect(
    val eventId: String, val kind: String, val at: Instant, val order: OrderFacts? = null, val lines: Map<Long, Int>? = null, val reason: String? = null,
)

// ---- Views (android domain/Consignment.kt) ----

data class ConsignorView(
    val id: Long, val shopId: Long, val username: String, val name: String, val phone: String?, val commissionRate: BigDecimal,
    val status: ConsignorStatus, val note: String?, val products: Long, val balance: BigDecimal, val createdAt: Instant,
    val review: MessageReview? = null,
)

data class ConsignSummaryView(
    val consignors: Long,
    val products: Long,
    val pendingInventory: Long,
    val pendingPrice: Long,
    val pendingPayment: Long,
    /** What the shop owes its consignors now. */
    val owed: BigDecimal,
)

data class ConsignProductView(
    val id: Long, val productNo: String, val name: String, val kind: ProductKind, val imageUrl: String?, val price: BigDecimal?, val stock: Int,
    val sales: Int, val consignorId: Long?, val consignorName: String?,
)

data class ConsignRequestView(
    val id: Long, val consignorId: Long, val consignorName: String?, val kind: ConsignRequestKind, val productId: Long?, val productName: String?,
    val quantity: Int?, val price: BigDecimal?, val currentPrice: BigDecimal?, val currentStock: Int?, val amount: BigDecimal?, val note: String?,
    val status: ConsignRequestStatus, val rejectReason: String?, val createdAt: Instant, val decidedAt: Instant?,
)

data class ConsignEntryView(
    val id: Long, val consignorId: Long, val consignorName: String?, val kind: ConsignEntryKind, val orderNo: String?, val productId: Long?,
    val productName: String?, val quantity: Int?, val amount: BigDecimal, val commission: BigDecimal, val payable: BigDecimal, val createdAt: Instant,
)

/** One consignor's figures in a date range (Consignment finance). */
data class ConsignFinanceRow(
    val consignorId: Long, val name: String, val commissionRate: BigDecimal, val sales: Long, val salesAmount: BigDecimal, val commission: BigDecimal,
    val refunds: Long, val refundAmount: BigDecimal, val paidOut: BigDecimal, val balance: BigDecimal,
)

data class ConsignFinanceView(
    val from: LocalDate, val to: LocalDate, val salesAmount: BigDecimal, val commission: BigDecimal, val paidOut: BigDecimal, val owed: BigDecimal,
    val rows: List<ConsignFinanceRow>,
)

/** A shop the signed-in user consigns goods to (their consignor page). */
data class ConsignorMembershipView(
    val consignorId: Long, val shopId: Long, val shopName: String, val name: String, val commissionRate: BigDecimal, val status: ConsignorStatus,
    val products: Long, val balance: BigDecimal, val pendingRequests: Long,
) : java.io.Serializable

data class ConsignorBody(
    @field:NotBlank @field:Pattern(regexp = Patterns.NET_ID, message = "3–32 letters, numbers, . _ -") val username: String,
    @field:Size(max = 100) val name: String? = null,
    @field:Pattern(regexp = Patterns.MOBILE, message = "Enter a 199 or 197 mobile number") val phone: String? = null,
    @field:NotNull @field:DecimalMin("0") @field:DecimalMax("100") @field:Digits(integer = 3, fraction = 2) val commissionRate: BigDecimal?,
    @field:Size(max = 500) val note: String? = null,
)

data class ConsignorStatusBody(@field:NotNull val status: ConsignorStatus?)

data class AssignBody(val consignorId: Long? = null)

data class ConsignRequestBody(
    @field:NotNull val kind: ConsignRequestKind?,
    val productId: Long? = null,
    val quantity: Int? = null,
    @field:DecimalMin("0.01") @field:Digits(integer = 10, fraction = 2) val price: BigDecimal? = null,
    @field:DecimalMin("0.01") @field:Digits(integer = 12, fraction = 2) val amount: BigDecimal? = null,
    @field:Size(max = 500) val note: String? = null,
)

/**
 * Consignment: goods a consignor (an app account, linked by Net ID) has the shop sell for a commission.
 * - The shop keeps its consignors (commission %), marks which listings are theirs (products-service keeps the mark)
 *   and decides their requests: inventory (add / withdraw units), price, and payment (paid out of the shop wallet in
 *   finance-service, up to what they are owed).
 * - A completed order adds a SALE to the consignor's account (sale − commission is theirs); a canceled one is listed
 *   under Refunds (nothing was owed yet). order-service sends these.
 * - The consignor sees their goods, account and requests on their consignor page and sends requests from there.
 */
@Service
class ConsignmentService(
    private val consignors: ConsignorRepository,
    private val requests: ConsignRequestRepository,
    private val entries: ConsignEntryRepository,
    private val products: Products,
    private val shops: Shops,
    private val users: UserClient,
    private val queries: Queries,
    private val outbox: Outbox,
    private val clock: Clock,
    private val finance: Finance,
    private val changes: ChangeGate,
) {
    // ---- Shop side ----

    @Transactional(readOnly = true)
    fun summary(shopId: Long): ConsignSummaryView {
        val pending = queries.countBy(ConsignRequest::class.java, "kind") { r, _, cb ->
            listOf(cb.equal(r.get<Long>("shopId"), shopId), cb.equal(r.get<ConsignRequestStatus>("status"), ConsignRequestStatus.PENDING))
        }
        return ConsignSummaryView(
            queries.count(Consignor::class.java) { r, _, cb -> listOf(cb.equal(r.get<Long>("shopId"), shopId)) },
            products.summary(shopId, LOW).consigned,
            pending[ConsignRequestKind.INVENTORY.name] ?: 0, pending[ConsignRequestKind.PRICE.name] ?: 0, pending[ConsignRequestKind.PAYMENT.name] ?: 0,
            entries.balances(shopId).fold(BigDecimal.ZERO) { a, b -> a + b.balance.max(BigDecimal.ZERO) },
        )
    }

    @Transactional(readOnly = true)
    fun list(shopId: Long, q: String?): List<ConsignorView> {
        val all = consignors.findByShopIdOrderByName(shopId)
        val s = q?.trim().orEmpty()
        val shown = if (s.isEmpty()) all else all.filter { it.name.contains(s, true) || it.username.contains(s, true) || it.phone.orEmpty().contains(s) }
        if (shown.isEmpty()) return emptyList()
        val balances = entries.balances(shopId).associate { it.id to it.balance }
        val counts = productCounts(shopId)
        return shown.map { it.view(counts[it.id] ?: 0, balances[it.id] ?: BigDecimal.ZERO) }
    }

    @Transactional
    fun create(caller: Caller, shopId: Long, body: ConsignorBody, applyApproved: Boolean = false): ConsignorView {
        val username = body.username.trim()
        if (consignors.existsByShopIdAndUsernameIgnoreCase(shopId, username)) {
            throw ApiException.conflict("CONSIGNOR_EXISTS", "This Net ID is already one of your consignors")
        }
        if (changes.shouldQueue(applyApproved)) {
            val review = changes.submit(caller, shopId, "CONSIGNOR_CREATE", "Consignor", null, username, body)
            return ConsignorView(0, shopId, username, body.name.clean() ?: username, body.phone.clean(), body.commissionRate!!, ConsignorStatus.ACTIVE, body.note.clean(), 0, BigDecimal.ZERO, Instant.now(clock), review)
        }
        val now = Instant.now(clock)
        val c = consignors.save(
            Consignor(shopId, username, body.name.clean() ?: username, body.phone.clean(), body.commissionRate!!.setScale(2, RoundingMode.HALF_UP),
                note = body.note.clean(), createdAt = now, updatedAt = now),
        )
        outbox.audit(caller, "CONSIGNOR_CREATE", "Consignor", c.id, shopId, "${c.username} ${c.commissionRate}%")
        return c.view(0, BigDecimal.ZERO)
    }

    /** The Net ID cannot change (it is who the consignor is); everything else can. */
    @Transactional
    fun update(caller: Caller, shopId: Long, id: Long, body: ConsignorBody, applyApproved: Boolean = false): ConsignorView {
        val c = consignor(shopId, id)
        if (!c.username.equals(body.username.trim(), true)) throw ApiException.badRequest("USERNAME_FIXED", "A consignor's Net ID cannot be changed")
        if (changes.shouldQueue(applyApproved)) {
            val review = changes.submit(caller, shopId, "CONSIGNOR_UPDATE", "Consignor", id, c.username, body)
            return c.view(productCounts(shopId)[c.id] ?: 0, entries.balance(c.id!!)).copy(review = review)
        }
        c.name = body.name.clean() ?: c.username
        c.phone = body.phone.clean()
        c.commissionRate = body.commissionRate!!.setScale(2, RoundingMode.HALF_UP)
        c.note = body.note.clean()
        c.updatedAt = Instant.now(clock)
        outbox.audit(caller, "CONSIGNOR_UPDATE", "Consignor", c.id, shopId, "${c.username} ${c.commissionRate}%")
        return c.view(productCounts(shopId)[c.id] ?: 0, entries.balance(c.id!!))
    }

    /** Disabled: the consignor can still see their account but cannot send requests. */
    @Transactional
    fun setStatus(caller: Caller, shopId: Long, id: Long, status: ConsignorStatus, applyApproved: Boolean = false): ConsignorView {
        val c = consignor(shopId, id)
        if (changes.shouldQueue(applyApproved)) {
            val review = changes.submit(caller, shopId, "CONSIGNOR_STATUS", "Consignor", id, "${c.username} $status", ConsignorStatusBody(status))
            return c.view(productCounts(shopId)[c.id] ?: 0, entries.balance(c.id!!)).copy(review = review)
        }
        c.status = status
        c.updatedAt = Instant.now(clock)
        outbox.audit(caller, "CONSIGNOR_STATUS", "Consignor", c.id, shopId, "${c.username} $status")
        return c.view(productCounts(shopId)[c.id] ?: 0, entries.balance(c.id!!))
    }

    /** Listings, optionally only one consignor's ([consignorId] 0 = the shop's own, not consigned). */
    @Transactional(readOnly = true)
    fun products(shopId: Long, consignorId: Long?, q: String?, page: Int, size: Int): PageResult<ConsignProductView> {
        val result = products.consigned(shopId, consignorId, q, page, size)
        val names = consignors.findAllById(result.items.mapNotNull { it.consignorId }.distinct()).associate { it.id to it.name }
        return PageResult(result.items.map { it.consignView(it.consignorId?.let(names::get)) }, result.total, result.page, result.size)
    }

    /** Marks a listing as a consignor's goods, or ([AssignBody.consignorId] null) as the shop's own again. */
    @Transactional
    fun assign(caller: Caller, shopId: Long, productId: Long, consignorId: Long?, applyApproved: Boolean = false): ConsignProductView {
        val p = products.listing(shopId, productId)
        val c = consignorId?.let { consignor(shopId, it) }
        if (changes.shouldQueue(applyApproved)) {
            changes.submit(caller, shopId, "CONSIGN_ASSIGN", "Product", productId, c?.username ?: "own", AssignBody(consignorId))
            return p.consignView(p.consignorId?.let { consignors.findById(it).orElse(null)?.name })
        }
        products.setConsignor(productId, shopId, c?.id, p.consignorId)
        outbox.audit(caller, "CONSIGN_ASSIGN", "Product", p.id, shopId, c?.username ?: "own")
        return p.copy(consignorId = c?.id).consignView(c?.name)
    }

    @Transactional(readOnly = true)
    fun requests(shopId: Long, kind: ConsignRequestKind, status: ConsignRequestStatus?, q: String?, page: Int, size: Int): PageResult<ConsignRequestView> {
        val where: Where<ConsignRequest> = { r, _, cb ->
            listOfNotNull(
                cb.equal(r.get<Long>("shopId"), shopId), cb.equal(r.get<ConsignRequestKind>("kind"), kind),
                status?.let { cb.equal(r.get<ConsignRequestStatus>("status"), it) },
                q?.takeIf { it.isNotBlank() }?.let { cb.containsAny(r, it, "productName", "note") },
            )
        }
        return requestViews(queries.page(ConsignRequest::class.java, where, listOf(SortBy("createdAt", false), SortBy("id", false)), pageRequest(page, size)))
    }

    /** Applies the request: stock, price, or a payout from the shop wallet. */
    @Transactional
    fun approve(caller: Caller, shopId: Long, kind: ConsignRequestKind, id: Long, applyApproved: Boolean = false): ConsignRequestView {
        val r = pendingRequest(shopId, kind, id)
        if (changes.shouldQueue(applyApproved)) {
            changes.submit(caller, shopId, "CONSIGN_APPROVE", "ConsignRequest", id, "${kind.name} #${r.id}", mapOf("kind" to kind.name))
            return requestViews(listOf(r)).first()
        }
        val c = consignor(shopId, r.consignorId)
        val now = Instant.now(clock)
        when (r.kind) {
            ConsignRequestKind.INVENTORY -> {
                val p = consignedListing(shopId, r)
                val after = p.stock + r.quantity!!
                if (after < 0) throw ApiException.conflict("NOT_ENOUGH_STOCK", "Only ${p.stock} in stock; the withdrawal is larger")
                val note = if (r.quantity > 0) "Consignment from ${c.name}" else "Withdrawn by ${c.name}"
                products.move(
                    "consign:${r.id}:approve", shopId, if (r.quantity > 0) HistoryReason.PRODUCT_ADD else HistoryReason.INVENTORY_UPGRADE, note,
                    listOf(StockLine(p.id, delta = r.quantity)),
                )
            }
            ConsignRequestKind.PRICE -> {
                val p = consignedListing(shopId, r)
                if (p.hasOptions) throw ApiException.conflict("HAS_OPTIONS", "This product has options; change their prices on the product")
                products.setPrice(p.id, shopId, r.price!!, "Consignor request")
            }
            ConsignRequestKind.PAYMENT -> {
                val amount = r.amount!!
                val owed = entries.balance(c.id!!)
                if (amount > owed) throw ApiException.conflict("MORE_THAN_OWED", "The consignor is owed ¥${owed.toPlainString()} only")
                entries.save(ConsignEntry(shopId, c.id, ConsignEntryKind.PAYOUT, null, null, null, null, amount, BigDecimal.ZERO, amount.negate(), r.id, now))
                // Paid from the shop wallet in finance-service (409 INSUFFICIENT_BALANCE); credited back if this rolls back.
                finance.debit(shopId, amount, "CONSIGN-${r.id}", "CONSIGN_PAYOUT")
            }
        }
        r.status = ConsignRequestStatus.APPROVED
        r.decidedBy = caller.userId
        r.decidedAt = now
        outbox.audit(caller, "CONSIGN_REQUEST_APPROVE", "ConsignRequest", r.id, shopId, "${r.kind} ${c.username}")
        tellConsignor(c, r)
        return requestViews(listOf(r)).first()
    }

    @Transactional
    fun reject(caller: Caller, shopId: Long, kind: ConsignRequestKind, id: Long, reason: String?, applyApproved: Boolean = false): ConsignRequestView {
        val r = pendingRequest(shopId, kind, id)
        val why = reason.clean() ?: throw ApiException.badRequest("VALIDATION_FAILED", "Enter why the request is rejected")
        if (changes.shouldQueue(applyApproved)) {
            changes.submit(caller, shopId, "CONSIGN_REJECT", "ConsignRequest", id, "${kind.name} #${r.id}", mapOf("kind" to kind.name, "reason" to reason))
            return requestViews(listOf(r)).first()
        }
        r.rejectReason = why
        r.status = ConsignRequestStatus.REJECTED
        r.decidedBy = caller.userId
        r.decidedAt = Instant.now(clock)
        val c = consignor(shopId, r.consignorId)
        outbox.audit(caller, "CONSIGN_REQUEST_REJECT", "ConsignRequest", r.id, shopId, "${r.kind} ${c.username}")
        tellConsignor(c, r)
        return requestViews(listOf(r)).first()
    }

    /** Each consignor's sales, commission, refunds and payouts from [from] to [to] (inclusive), and what is owed now. */
    @Transactional(readOnly = true)
    fun finance(shopId: Long, from: LocalDate, to: LocalDate, zone: ZoneId): ConsignFinanceView {
        val start = from.atStartOfDay(zone).toInstant()
        val end = to.plusDays(1).atStartOfDay(zone).toInstant()
        val totals = entries.totals(shopId, start, end).groupBy { it.consignorId }
        val balances = entries.balances(shopId).associate { it.id to it.balance }
        val rows = consignors.findByShopIdOrderByName(shopId).map { c ->
            val t = totals[c.id].orEmpty().associateBy { it.kind }
            val sale = t[ConsignEntryKind.SALE]
            val refund = t[ConsignEntryKind.REFUND]
            ConsignFinanceRow(
                c.id!!, c.name, c.commissionRate, sale?.count ?: 0, sale?.amount ?: BigDecimal.ZERO, sale?.commission ?: BigDecimal.ZERO,
                refund?.count ?: 0, refund?.amount ?: BigDecimal.ZERO, t[ConsignEntryKind.PAYOUT]?.amount ?: BigDecimal.ZERO, balances[c.id] ?: BigDecimal.ZERO,
            )
        }
        return ConsignFinanceView(
            from, to, rows.fold(BigDecimal.ZERO) { a, r -> a + r.salesAmount }, rows.fold(BigDecimal.ZERO) { a, r -> a + r.commission },
            rows.fold(BigDecimal.ZERO) { a, r -> a + r.paidOut }, rows.fold(BigDecimal.ZERO) { a, r -> a + r.balance.max(BigDecimal.ZERO) }, rows,
        )
    }

    /** Account entries, newest first ([kinds] empty = all). */
    @Transactional(readOnly = true)
    fun entries(shopId: Long?, consignorId: Long?, kinds: Set<ConsignEntryKind>, q: String?, page: Int, size: Int): PageResult<ConsignEntryView> {
        val where: Where<ConsignEntry> = { r, _, cb ->
            listOfNotNull(
                shopId?.let { cb.equal(r.get<Long>("shopId"), it) },
                consignorId?.let { cb.equal(r.get<Long>("consignorId"), it) },
                kinds.takeIf { it.isNotEmpty() }?.let { r.get<ConsignEntryKind>("kind").`in`(it) },
                q?.takeIf { it.isNotBlank() }?.let { cb.containsAny(r, it, "productName", "orderNo") },
            )
        }
        val result = queries.page(ConsignEntry::class.java, where, listOf(SortBy("createdAt", false), SortBy("id", false)), pageRequest(page, size))
        val names = consignors.findAllById(result.content.map { it.consignorId }.distinct()).associate { it.id to it.name }
        return result.toResult { it.view(names[it.consignorId]) }
    }

    // ---- Orders (order-service's effects, applied once each) ----

    /** A completed order: each consigned product sold adds a SALE (sale − the consignor's commission is theirs). */
    @Transactional(propagation = Propagation.MANDATORY)
    fun recordSales(o: OrderFacts, at: Instant) = consignedItems(o).forEach { (item, c) ->
        val amount = item.unitPrice.multiply(BigDecimal(item.quantity)).setScale(2, RoundingMode.HALF_UP)
        val commission = amount.multiply(c.commissionRate).divide(HUNDRED, 2, RoundingMode.HALF_UP)
        entries.save(ConsignEntry(o.shopId, c.id!!, ConsignEntryKind.SALE, o.orderNo, item.productId, item.productName, item.quantity, amount, commission, amount - commission, null, at))
    }

    /** A canceled order: listed under the consignor's refunds; nothing was owed for it yet. */
    @Transactional(propagation = Propagation.MANDATORY)
    fun recordRefunds(o: OrderFacts, at: Instant) = consignedItems(o).forEach { (item, c) ->
        val amount = item.unitPrice.multiply(BigDecimal(item.quantity)).setScale(2, RoundingMode.HALF_UP)
        entries.save(ConsignEntry(o.shopId, c.id!!, ConsignEntryKind.REFUND, o.orderNo, item.productId, item.productName, item.quantity, amount, BigDecimal.ZERO, BigDecimal.ZERO, null, at))
    }

    /**
     * Products taken back after delivery ([lines]: order item id → quantity): a REFUND that takes back what the sale
     * had owed the consignor (amount less the shop's commission).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    fun recordReturn(o: OrderFacts, lines: Map<Long, Int>, at: Instant) = consignedItems(o).forEach { (item, c) ->
        val q = lines[item.id] ?: return@forEach
        val amount = item.unitPrice.multiply(BigDecimal(q)).setScale(2, RoundingMode.HALF_UP)
        val commission = amount.multiply(c.commissionRate).divide(HUNDRED, 2, RoundingMode.HALF_UP)
        entries.save(ConsignEntry(o.shopId, c.id!!, ConsignEntryKind.REFUND, o.orderNo, item.productId, item.productName, q, amount,
            commission.negate(), (amount - commission).negate(), null, at))
    }

    /** The order's items whose product is a consignor's (asked of products-service: a 503 retries the effect later). */
    private fun consignedItems(o: OrderFacts): List<Pair<EffectItem, Consignor>> {
        val ids = o.items.mapNotNull { it.productId }.distinct()
        if (ids.isEmpty()) return emptyList()
        val owner = products.byIds(ids).values.filter { it.consignorId != null }.associate { it.id to it.consignorId!! }
        if (owner.isEmpty()) return emptyList()
        val byId = consignors.findAllById(owner.values.distinct()).associateBy { it.id }
        return o.items.mapNotNull { item -> owner[item.productId]?.let(byId::get)?.let { item to it } }
    }

    // ---- Consignor page (the signed-in consignor) ----

    /**
     * Shops the user consigns to, by their Net ID; null when user-service cannot say who they are. Its own
     * transaction: it remembers the account on the consignor (for notifications) even from a read-only caller.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun memberships(userId: Long): List<ConsignorMembershipView>? {
        val netId = try {
            users.get(userId).netId
        } catch (e: Exception) {
            return null
        }
        if (netId.isNullOrBlank()) return emptyList()
        val mine = consignors.findByUsernameIgnoreCase(netId)
        if (mine.isEmpty()) return emptyList()
        val shopStates = shops.states(mine.map { it.shopId })
        return mine.mapNotNull { c ->
            if (c.userId != userId) c.userId = userId
            val shop = shopStates[c.shopId]?.takeIf { it.status != "CLOSED" } ?: return@mapNotNull null
            ConsignorMembershipView(
                c.id!!, shop.id, shop.name, c.name, c.commissionRate, c.status, productCounts(c.shopId)[c.id] ?: 0, entries.balance(c.id),
                queries.count(ConsignRequest::class.java) { r, _, cb ->
                    listOf(cb.equal(r.get<Long>("consignorId"), c.id), cb.equal(r.get<ConsignRequestStatus>("status"), ConsignRequestStatus.PENDING))
                },
            )
        }
    }

    @Transactional(readOnly = true)
    fun myProducts(caller: Caller, consignorId: Long): List<ConsignProductView> {
        val c = mine(caller, consignorId)
        return products.allConsigned(c.shopId, c.id!!).sortedBy { it.name }.map { it.consignView(c.name) }
    }

    @Transactional(readOnly = true)
    fun myRequests(caller: Caller, consignorId: Long, page: Int, size: Int): PageResult<ConsignRequestView> {
        val c = mine(caller, consignorId)
        val where: Where<ConsignRequest> = { r, _, cb -> listOf(cb.equal(r.get<Long>("consignorId"), c.id)) }
        return requestViews(queries.page(ConsignRequest::class.java, where, listOf(SortBy("createdAt", false), SortBy("id", false)), pageRequest(page, size)))
    }

    @Transactional(readOnly = true)
    fun myEntries(caller: Caller, consignorId: Long, kinds: Set<ConsignEntryKind>, page: Int, size: Int): PageResult<ConsignEntryView> {
        val c = mine(caller, consignorId)
        return entries(c.shopId, c.id, kinds, null, page, size)
    }

    @Transactional
    fun request(caller: Caller, consignorId: Long, body: ConsignRequestBody): ConsignRequestView {
        val c = mine(caller, consignorId)
        if (c.status != ConsignorStatus.ACTIVE) throw ApiException(403, "CONSIGNOR_DISABLED", "The shop has paused your consignment; you cannot send requests")
        if (shops.state(c.shopId).status != "ACTIVE") throw ApiException(403, "SHOP_SUSPENDED", "This shop is suspended; requests are not accepted")
        val kind = body.kind!!
        var product: StockItem? = null
        if (kind != ConsignRequestKind.PAYMENT) {
            val pid = body.productId ?: throw ApiException.badRequest("VALIDATION_FAILED", "Choose a product")
            product = products.byIds(listOf(pid))[pid]?.takeIf { it.shopId == c.shopId && it.listed && it.consignorId == c.id }
                ?: throw ApiException.notFound("Product")
        }
        when (kind) {
            ConsignRequestKind.INVENTORY -> {
                val q = body.quantity ?: 0
                if (q == 0 || q !in -1_000_000..1_000_000) throw ApiException.badRequest("VALIDATION_FAILED", "Enter the units to add or withdraw")
                if (q < 0 && -q > product!!.stock) throw ApiException.badRequest("NOT_ENOUGH_STOCK", "Only ${product.stock} in stock")
            }
            ConsignRequestKind.PRICE -> {
                val price = body.price ?: throw ApiException.badRequest("VALIDATION_FAILED", "Enter the new price")
                product!!.minPrice?.let { if (price < it) throw ApiException.badRequest("BELOW_MIN_PRICE", "The price cannot be lower than the minimum price ¥$it") }
                if (product.price != null && product.price.compareTo(price) == 0) throw ApiException.badRequest("SAME_PRICE", "That is the current price")
            }
            ConsignRequestKind.PAYMENT -> {
                val amount = body.amount ?: throw ApiException.badRequest("VALIDATION_FAILED", "Enter the amount")
                val owed = entries.balance(c.id!!)
                if (amount > owed) throw ApiException.badRequest("MORE_THAN_OWED", "You are owed ¥${owed.toPlainString()}")
                if (requests.existsByConsignorIdAndKindAndStatus(c.id, kind, ConsignRequestStatus.PENDING)) {
                    throw ApiException.conflict("PAYMENT_PENDING", "A payment request is already waiting for the shop")
                }
            }
        }
        val r = requests.save(
            ConsignRequest(
                c.shopId, c.id!!, kind, product?.id, product?.name, body.quantity.takeIf { kind == ConsignRequestKind.INVENTORY },
                body.price.takeIf { kind == ConsignRequestKind.PRICE }, body.amount?.setScale(2, RoundingMode.HALF_UP).takeIf { kind == ConsignRequestKind.PAYMENT },
                body.note.clean(), createdAt = Instant.now(clock),
            ),
        )
        outbox.audit(caller, "CONSIGN_REQUEST", "ConsignRequest", r.id, c.shopId, "$kind ${c.username}")
        outbox.toShop(c.shopId, "CONSIGN_REQUEST", mapOf("consignor" to c.name, "kind" to kind.name, "product" to product?.name), r.id)
        return requestViews(listOf(r)).first()
    }

    @Transactional
    fun cancel(caller: Caller, consignorId: Long, id: Long): ConsignRequestView {
        val c = mine(caller, consignorId)
        val r = requests.findById(id).orElse(null)?.takeIf { it.consignorId == c.id } ?: throw ApiException.notFound("Request")
        if (r.status != ConsignRequestStatus.PENDING) throw ApiException.conflict("ALREADY_DECIDED", "The shop has already decided this request")
        r.status = ConsignRequestStatus.CANCELED
        r.decidedAt = Instant.now(clock)
        outbox.audit(caller, "CONSIGN_REQUEST_CANCEL", "ConsignRequest", r.id, c.shopId, "${r.kind} ${c.username}")
        return requestViews(listOf(r)).first()
    }

    // ---- helpers ----

    private fun mine(caller: Caller, consignorId: Long): Consignor {
        val userId = caller.requireUser()
        val netId = try {
            users.get(userId).netId
        } catch (e: Exception) {
            throw ApiException(503, "USER_SERVICE_UNAVAILABLE", "Cannot check your consignor account right now; try again")
        }
        return consignors.findById(consignorId).orElse(null)?.takeIf { !netId.isNullOrBlank() && it.username.equals(netId, true) }
            ?: throw ApiException(403, "NOT_CONSIGNOR", "You are not this shop's consignor")
    }

    private fun consignor(shopId: Long, id: Long) = consignors.findByIdAndShopId(id, shopId) ?: throw ApiException.notFound("Consignor")

    private fun pendingRequest(shopId: Long, kind: ConsignRequestKind, id: Long): ConsignRequest {
        val r = requests.findByIdAndShopId(id, shopId)?.takeIf { it.kind == kind } ?: throw ApiException.notFound("Request")
        if (r.status != ConsignRequestStatus.PENDING) throw ApiException.conflict("ALREADY_DECIDED", "This request has already been decided")
        return r
    }

    private fun consignedListing(shopId: Long, r: ConsignRequest): StockItem =
        r.productId?.let { products.byIds(listOf(it))[it] }?.takeIf { it.shopId == shopId && it.listed && it.consignorId == r.consignorId }
            ?: throw ApiException.conflict("LISTING_GONE", "The product is no longer this consignor's listing; reject the request")

    /** Listings per consignor of the shop (products-service). */
    private fun productCounts(shopId: Long): Map<Long, Long> = products.summary(shopId, LOW).byConsignor

    private fun requestViews(page: org.springframework.data.domain.Page<ConsignRequest>): PageResult<ConsignRequestView> {
        val views = requestViews(page.content)
        return PageResult(views, page.totalElements, page.number + 1, page.size)
    }

    private fun requestViews(list: List<ConsignRequest>): List<ConsignRequestView> {
        if (list.isEmpty()) return emptyList()
        val names = consignors.findAllById(list.map { it.consignorId }.distinct()).associate { it.id to it.name }
        // The current price and stock beside each request; the list still shows when products-service cannot answer.
        val ps = runCatching { products.byIds(list.mapNotNull { it.productId }) }.getOrDefault(emptyMap())
        return list.map { r ->
            val p = r.productId?.let(ps::get)
            ConsignRequestView(
                r.id!!, r.consignorId, names[r.consignorId], r.kind, r.productId, r.productName, r.quantity, r.price, p?.price, p?.stock, r.amount,
                r.note, r.status, r.rejectReason, r.createdAt, r.decidedAt,
            )
        }
    }

    private fun tellConsignor(c: Consignor, r: ConsignRequest) {
        c.userId?.let {
            val shop = runCatching { shops.state(c.shopId).name }.getOrNull()
            outbox.toUser(it, "CONSIGN_DECIDED", mapOf("shop" to shop, "kind" to r.kind.name, "status" to r.status.name, "reason" to r.rejectReason), r.id)
        }
    }

    private fun String?.clean(): String? = this?.trim()?.ifEmpty { null }

    private companion object {
        val HUNDRED = BigDecimal(100)
        /** Any threshold: only the per-consignor counts of the summary are used. */
        const val LOW = 10
    }
}

fun Consignor.view(products: Long, balance: BigDecimal) =
    ConsignorView(id!!, shopId, username, name, phone, commissionRate, status, note, products, balance, createdAt)

fun StockItem.consignView(consignorName: String?) =
    ConsignProductView(id, productNo, name, kind, imageUrl, price, stock, sales, consignorId, consignorName)

fun ConsignEntry.view(consignorName: String?) =
    ConsignEntryView(id!!, consignorId, consignorName, kind, orderNo, productId, productName, quantity, amount, commission, payable, createdAt)

/**
 * Applies order-service's warehouse effects, each once (order-service sends at least once): consignment sales and
 * refunds, and products held for Return processing.
 */
@Service
class OrderEffects(
    private val jdbc: org.springframework.jdbc.core.JdbcTemplate,
    private val consignment: ConsignmentService,
    private val warehouse: com.healthplus.warehouse.stock.WarehouseService,
) {
    private val log = org.slf4j.LoggerFactory.getLogger(javaClass)

    @Transactional
    fun apply(e: WarehouseEffect) {
        try {
            jdbc.update("INSERT INTO applied_order_effects (event_id, kind, applied_at) VALUES (?, ?, ?)", e.eventId, e.kind, java.sql.Timestamp.valueOf(java.time.LocalDateTime.now(java.time.ZoneOffset.UTC)))
        } catch (dup: org.springframework.dao.DuplicateKeyException) {
            return // applied before
        }
        val o = e.order
        when (e.kind) {
            "CONSIGN_SALES" -> consignment.recordSales(o!!, e.at)
            "CONSIGN_REFUNDS" -> consignment.recordRefunds(o!!, e.at)
            "CONSIGN_RETURN" -> consignment.recordReturn(o!!, e.lines.orEmpty(), e.at)
            "HOLD_RETURNS" -> warehouse.holdReturnLines(o!!, e.lines.orEmpty(), e.reason, e.at)
            else -> log.warn("Unknown warehouse effect {} ({}) skipped", e.kind, e.eventId)
        }
    }
}
