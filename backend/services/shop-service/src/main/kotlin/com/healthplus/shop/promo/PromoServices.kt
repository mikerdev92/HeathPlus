package com.healthplus.shop.promo

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.shop.domain.BillKind
import com.healthplus.shop.domain.Bundle
import com.healthplus.shop.domain.BundleItem
import com.healthplus.shop.domain.BundleRepository
import com.healthplus.shop.domain.ListingStatus
import com.healthplus.shop.domain.LowestPosition
import com.healthplus.shop.domain.LowestRequest
import com.healthplus.shop.domain.LowestRequestRepository
import com.healthplus.shop.domain.Preferential
import com.healthplus.shop.domain.PreferentialRepository
import com.healthplus.shop.domain.PreferentialReview
import com.healthplus.shop.domain.PreferentialStatus
import com.healthplus.shop.domain.PreferentialType
import com.healthplus.shop.domain.PriceReduction
import com.healthplus.shop.domain.PriceReductionRepository
import com.healthplus.shop.domain.Product
import com.healthplus.shop.domain.ProductRepository
import com.healthplus.shop.finance.FinanceService
import com.healthplus.shop.product.ProductView
import com.healthplus.shop.product.view
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import com.healthplus.shop.support.Queries
import com.healthplus.shop.support.SortBy
import com.healthplus.shop.support.Where
import com.healthplus.shop.support.containsAny
import com.healthplus.shop.support.pageRequest
import com.healthplus.shop.support.toResult
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import javax.validation.Valid
import javax.validation.constraints.DecimalMin
import javax.validation.constraints.Digits
import javax.validation.constraints.Max
import javax.validation.constraints.Min
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Size

// ---- Lowest service ----

data class LowestRequestView(
    val id: Long, val position: LowestPosition, val days: Int, val start: LocalDate, val end: LocalDate, val productNumbers: List<String>,
    val amount: BigDecimal, val requestedAt: Instant, val billNumber: String?,
)

data class LowestRequestBody(
    @field:NotNull val position: LowestPosition?,
    @field:Min(10) @field:Max(365) val days: Int = 0,
    @field:NotNull val start: LocalDate?,
    @field:Size(min = 1, max = 100) val numbers: List<String> = emptyList(),
)

// ---- Bundles ----

/** One product of a bundle, with the product's current price, cost and stock. */
data class BundleItemView(
    val product: ProductView, val inventoryId: String, val stock: Int, val price: BigDecimal, val cost: BigDecimal, val count: Int,
    val reduction: Int, val display: Boolean,
)

data class BundleView(val id: Long, val number: String, val name: String, val updatedAt: Instant, val inUse: Boolean, val items: List<BundleItemView>)

data class BundleItemBody(
    @field:NotNull val productId: Long?,
    @field:Min(1) @field:Max(999) val count: Int = 1,
    @field:Min(1) @field:Max(90) val reduction: Int = 10,
    val display: Boolean = true,
)

data class BundleBody(
    @field:NotBlank @field:Size(max = 100) val name: String = "",
    @field:Size(min = 1, max = 50) @field:Valid val items: List<BundleItemBody> = emptyList(),
)

data class InUseBody(val inUse: Boolean = true)

// ---- Preferential ----

data class PreferentialView(
    val id: Long, val product: ProductView, val price: BigDecimal, val status: PreferentialStatus, val type: PreferentialType, val value: Int,
    val start: LocalDate, val end: LocalDate, val addedAt: Instant, val rejectReason: String?,
)

data class PreferentialPageView(val items: List<PreferentialView>, val counts: Map<String, Long>, val waitUntil: Map<Long, LocalDate>)

data class PreferentialBody(
    @field:Size(min = 1, max = 200) val ids: List<Long> = emptyList(),
    @field:NotNull val type: PreferentialType?,
    @field:Min(1) @field:Max(99_999) val value: Int = 0,
    @field:NotNull val start: LocalDate?,
    @field:NotNull val end: LocalDate?,
)

data class ReviewDecision(@field:NotNull val approve: Boolean?, @field:Size(max = 500) val reason: String? = null)

// ---- Price reductions ----

data class ReductionView(
    val id: Long, val product: ProductView, val price: BigDecimal, val reducedPrice: BigDecimal, val start: LocalDate, val end: LocalDate, val stock: Int?,
)

data class ReductionBody(
    @field:NotNull val productId: Long?,
    @field:NotNull @field:DecimalMin("0.01") @field:Digits(integer = 8, fraction = 2) val reducedPrice: BigDecimal?,
    @field:NotNull val start: LocalDate?,
    @field:NotNull val end: LocalDate?,
)

data class ReducedPriceBody(@field:NotNull @field:DecimalMin("0.01") @field:Digits(integer = 8, fraction = 2) val reducedPrice: BigDecimal?)

/** Products on sale with a price (the pickers of Bundle, Preferential and Reduce). */
@Service
class Candidates(private val products: ProductRepository, private val queries: Queries) {
    @Transactional(readOnly = true)
    fun page(shopId: Long, q: String?, page: Int, size: Int): PageResult<ProductView> {
        val where: Where<Product> = { r, _, cb ->
            listOfNotNull(
                cb.equal(r.get<Long>("shopId"), shopId), cb.equal(r.get<ListingStatus>("listingStatus"), ListingStatus.SELLING),
                cb.isNotNull(r.get<BigDecimal>("price")), q?.takeIf { it.isNotBlank() }?.let { cb.containsAny(r, it, "name", "productNo", "inventoryId") },
            )
        }
        return queries.page(Product::class.java, where, listOf(SortBy("id", false)), pageRequest(page, size)).toResult { it.view(withVariants = false) }
    }

    fun onSale(shopId: Long, ids: Collection<Long>): Map<Long, Product> {
        val found = products.findAllById(ids.distinct()).filter { it.shopId == shopId && it.listingStatus == ListingStatus.SELLING && it.price != null }
            .associateBy { it.id!! }
        val missing = ids.distinct() - found.keys
        if (missing.isNotEmpty()) throw ApiException.badRequest("UNKNOWN_PRODUCTS", "Not priced products on sale in this shop: ${missing.joinToString(",")}")
        return found
    }
}

@Service
class LowestService(
    private val requests: LowestRequestRepository,
    private val products: ProductRepository,
    private val finance: FinanceService,
    private val queries: Queries,
    private val audit: Auditor,
    private val clock: Clock,
) {
    @Transactional(readOnly = true)
    fun page(shopId: Long, page: Int, size: Int): PageResult<LowestRequestView> {
        val where: Where<LowestRequest> = { r, _, cb -> listOf(cb.equal(r.get<Long>("shopId"), shopId)) }
        return queries.page(LowestRequest::class.java, where, listOf(SortBy("id", false)), pageRequest(page, size)).toResult { it.view(null) }
    }

    /** Charged once per request: the position's price per day × days. A bill is issued. */
    @Transactional
    fun request(caller: Caller, shopId: Long, req: LowestRequestBody): LowestRequestView {
        val today = LocalDate.ofInstant(Instant.now(clock), FinanceService.ZONE)
        if (req.start!!.isBefore(today)) throw ApiException.badRequest("PAST_START", "The service cannot start in the past")
        val numbers = req.numbers.map { it.trim().uppercase() }.filter { it.isNotEmpty() }.distinct()
        val onSale = products.findAll(org.springframework.data.jpa.domain.Specification<Product> { r, _, cb ->
            cb.and(cb.equal(r.get<Long>("shopId"), shopId), cb.equal(r.get<ListingStatus>("listingStatus"), ListingStatus.SELLING), r.get<String>("productNo").`in`(numbers))
        }).map { it.productNo.uppercase() }.toSet()
        val unknown = numbers.filter { it !in onSale }
        if (unknown.isNotEmpty()) throw ApiException.badRequest("UNKNOWN_PRODUCTS", "Not products on sale in this shop: ${unknown.joinToString(",")}")
        val amount = req.position!!.perDay.multiply(BigDecimal(req.days))
        val r = requests.save(
            LowestRequest(shopId, req.position, req.days, req.start, req.start.plusDays(req.days - 1L), numbers.joinToString(","), amount, Instant.now(clock)),
        )
        val bill = finance.issue(shopId, BillKind.LOWEST_SERVICE, amount, "LOWEST", r.id!!)
        audit.record(caller, "LOWEST_REQUEST", "LowestRequest", r.id, shopId, "${r.position} ${r.days}d $amount")
        return r.view(bill.number)
    }
}

fun LowestRequest.view(bill: String?) = LowestRequestView(id!!, position, days, startDay, endDay, productNos.split(','), amount, requestedAt, bill)

@Service
class BundleService(
    private val bundles: BundleRepository,
    private val products: ProductRepository,
    private val candidates: Candidates,
    private val audit: Auditor,
    private val clock: Clock,
) {
    @Transactional(readOnly = true)
    fun list(shopId: Long, q: String?): List<BundleView> {
        val text = q?.trim().orEmpty()
        val all = bundles.allOfShop(shopId).filter { text.isEmpty() || it.bundleNo.contains(text, true) || it.name.contains(text, true) }
            .sortedWith(compareByDescending<Bundle> { it.updatedAt }.thenByDescending { it.id })
        val ps = products.findAllById(all.flatMap { b -> b.items.map { it.productId } }.distinct()).associateBy { it.id!! }
        return all.map { it.view(ps) }
    }

    @Transactional(readOnly = true)
    fun get(shopId: Long, id: Long): BundleView = bundle(shopId, id).let { b -> b.view(products.findAllById(b.items.map { it.productId }).associateBy { it.id!! }) }

    @Transactional
    fun create(caller: Caller, shopId: Long, req: BundleBody): BundleView {
        val ps = candidates.onSale(shopId, req.items.map { it.productId!! })
        val last = bundles.numbers(shopId).mapNotNull { it.removePrefix("BD-").toIntOrNull() }.maxOrNull() ?: 20480
        val b = Bundle(shopId, "BD-%05d".format(last + 1), req.name.trim(), true, Instant.now(clock))
        b.items = items(req)
        bundles.save(b)
        audit.record(caller, "BUNDLE_CREATE", "Bundle", b.id, shopId, b.name)
        return b.view(ps)
    }

    @Transactional
    fun update(caller: Caller, shopId: Long, id: Long, req: BundleBody): BundleView {
        val b = bundle(shopId, id)
        val ps = candidates.onSale(shopId, req.items.map { it.productId!! })
        b.name = req.name.trim()
        b.items.clear()
        b.items.addAll(items(req))
        b.updatedAt = Instant.now(clock)
        audit.record(caller, "BUNDLE_UPDATE", "Bundle", id, shopId, b.name)
        return b.view(ps)
    }

    @Transactional
    fun setInUse(caller: Caller, shopId: Long, id: Long, inUse: Boolean): BundleView {
        val b = bundle(shopId, id)
        b.inUse = inUse
        b.updatedAt = Instant.now(clock)
        audit.record(caller, "BUNDLE_IN_USE", "Bundle", id, shopId, inUse.toString())
        return b.view(products.findAllById(b.items.map { it.productId }).associateBy { it.id!! })
    }

    @Transactional
    fun delete(caller: Caller, shopId: Long, id: Long) {
        val b = bundle(shopId, id)
        bundles.delete(b)
        audit.record(caller, "BUNDLE_DELETE", "Bundle", id, shopId, b.name)
    }

    private fun items(req: BundleBody): MutableList<BundleItem> {
        if (req.items.map { it.productId }.toSet().size != req.items.size) throw ApiException.badRequest("DUPLICATE_PRODUCTS", "A product can be in a bundle once")
        return req.items.mapIndexed { i, it -> BundleItem(it.productId!!, it.count, it.reduction, it.display, i) }.toMutableList()
    }

    private fun bundle(shopId: Long, id: Long) = bundles.findByIdAndShopId(id, shopId) ?: throw ApiException.notFound("Bundle")
}

fun Bundle.view(products: Map<Long, Product>) = BundleView(
    id!!, bundleNo, name, updatedAt, inUse,
    items.mapNotNull { i ->
        val p = products[i.productId] ?: return@mapNotNull null
        BundleItemView(p.view(withVariants = false), p.inventoryId, p.stock ?: 0, p.price ?: BigDecimal.ZERO, p.costPrice ?: BigDecimal.ZERO, i.count, i.reduction, i.display)
    },
)

/**
 * Preferential service: a rate off or points for up to [MAX_DAYS] days; the platform reviews each entry. After a
 * period ends, the product must wait [MAX_DAYS] days before it can start again.
 */
@Service
class PreferentialService(
    private val entries: PreferentialRepository,
    private val products: ProductRepository,
    private val candidates: Candidates,
    private val queries: Queries,
    private val audit: Auditor,
    private val clock: Clock,
) {
    private fun today(): LocalDate = LocalDate.ofInstant(Instant.now(clock), FinanceService.ZONE)

    /** The shop's entries (every tab; the app filters and sorts), counts per tab and the products still waiting. */
    @Transactional(readOnly = true)
    fun list(shopId: Long): PreferentialPageView {
        val today = today()
        val all = entries.findByShopId(shopId)
        val ps = products.findAllById(all.map { it.productId }.distinct()).associateBy { it.id!! }
        val views = all.mapNotNull { it.view(ps[it.productId] ?: return@mapNotNull null, today) }
            .sortedWith(compareByDescending<PreferentialView> { it.addedAt }.thenByDescending { it.id })
        val counts = PreferentialStatus.values().associate { s -> s.name to views.count { it.status == s }.toLong() }
        val waits = all.groupBy { it.productId }.mapNotNull { (pid, list) -> waitUntil(list, today)?.let { pid to it } }.toMap()
        return PreferentialPageView(views, counts, waits)
    }

    @Transactional
    fun add(caller: Caller, shopId: Long, req: PreferentialBody): List<PreferentialView> {
        val ps = candidates.onSale(shopId, req.ids)
        val existing = entries.findByProductIdIn(req.ids)
        val today = today()
        val busy = existing.filter { it.status(today) !in setOf(PreferentialStatus.ENDED, PreferentialStatus.REJECTED) }.map { it.productId }.toSet()
        if (busy.isNotEmpty()) throw ApiException.conflict("PREFERENTIAL_BUSY", "Already in the service: ${busy.joinToString(",")}")
        check(req, existing.groupBy { it.productId }, today)
        val now = Instant.now(clock)
        val saved = entries.saveAll(req.ids.distinct().map { Preferential(shopId, it, req.type!!, req.value, req.start!!, req.end!!, addedAt = now) })
        audit.record(caller, "PREFERENTIAL_ADD", "Preferential", saved.joinToString(",") { it.id.toString() }, shopId, "${req.type} ${req.value} ${req.start}..${req.end}")
        return saved.map { it.view(ps.getValue(it.productId), today)!! }
    }

    /** Set together: the same reduction and period for entries [PreferentialBody.ids]; they go back to review. */
    @Transactional
    fun setTogether(caller: Caller, shopId: Long, req: PreferentialBody): List<PreferentialView> {
        val list = entries.findAllById(req.ids).filter { it.shopId == shopId }
        if (list.size != req.ids.distinct().size) throw ApiException.notFound("Preferential entry")
        val today = today()
        val others = entries.findByProductIdIn(list.map { it.productId }).filter { it.id !in req.ids }.groupBy { it.productId }
        check(req, others, today)
        val now = Instant.now(clock)
        list.forEach { it.type = req.type!!; it.value = req.value; it.startDay = req.start!!; it.endDay = req.end!!; it.review = PreferentialReview.PENDING; it.rejectReason = null; it.addedAt = now }
        val ps = products.findAllById(list.map { it.productId }).associateBy { it.id!! }
        audit.record(caller, "PREFERENTIAL_SET", "Preferential", req.ids.joinToString(","), shopId, "${req.type} ${req.value} ${req.start}..${req.end}")
        return list.mapNotNull { it.view(ps[it.productId] ?: return@mapNotNull null, today) }
    }

    @Transactional(readOnly = true)
    fun queue(review: PreferentialReview?, page: Int, size: Int): PageResult<PreferentialView> {
        val where: Where<Preferential> = { r, _, cb -> listOfNotNull(review?.let { cb.equal(r.get<PreferentialReview>("review"), it) }) }
        val result = queries.page(Preferential::class.java, where, listOf(SortBy("addedAt", false), SortBy("id", false)), pageRequest(page, size))
        val ps = products.findAllById(result.content.map { it.productId }).associateBy { it.id!! }
        val today = today()
        return PageResult(result.content.mapNotNull { e -> ps[e.productId]?.let { e.view(it, today) } }, result.totalElements, result.number + 1, result.size)
    }

    @Transactional
    fun decide(caller: Caller, id: Long, approve: Boolean, reason: String?) {
        val e = entries.findById(id).orElseThrow { ApiException.notFound("Preferential entry") }
        if (e.review != PreferentialReview.PENDING) throw ApiException.conflict("INVALID_STATE", "This entry was already reviewed")
        if (!approve && reason.isNullOrBlank()) throw ApiException.badRequest("VALIDATION_FAILED", "reason: required to reject")
        e.review = if (approve) PreferentialReview.APPROVED else PreferentialReview.REJECTED
        e.rejectReason = if (approve) null else reason!!.trim()
        audit.record(caller, if (approve) "PREFERENTIAL_APPROVE" else "PREFERENTIAL_REJECT", "Preferential", id, e.shopId, reason)
    }

    private fun check(req: PreferentialBody, history: Map<Long, List<Preferential>>, today: LocalDate) {
        val max = if (req.type == PreferentialType.RATE) MAX_RATE else MAX_POINTS
        if (req.value !in 1..max) throw ApiException.badRequest("VALUE", "The value must be 1–$max")
        val start = req.start!!
        val end = req.end!!
        if (start.isBefore(today)) throw ApiException.badRequest("PAST_START", "The period cannot start in the past")
        if (end.isBefore(start)) throw ApiException.badRequest("END_BEFORE_START", "The period ends before it starts")
        if (ChronoUnit.DAYS.between(start, end) + 1 > MAX_DAYS) throw ApiException.badRequest("TOO_LONG", "At most $MAX_DAYS days")
        val blocked = history.filter { (_, list) -> waitUntil(list, today)?.let { start.isBefore(it) } == true }.keys
        if (blocked.isNotEmpty()) throw ApiException.badRequest("COOLDOWN", "Waiting $MAX_DAYS days after the last period: ${blocked.joinToString(",")}")
    }

    /** The first day the product may start again: its last ended period's end + [MAX_DAYS] + 1, or null when free. */
    private fun waitUntil(list: List<Preferential>, today: LocalDate): LocalDate? =
        list.filter { it.status(today) == PreferentialStatus.ENDED }.maxOfOrNull { it.endDay }?.plusDays(MAX_DAYS + 1)?.takeIf { it.isAfter(today) }

    companion object {
        const val MAX_DAYS = 15L
        const val MAX_RATE = 90
        const val MAX_POINTS = 99_999
    }
}

fun Preferential.view(p: Product, today: LocalDate) =
    PreferentialView(id!!, p.view(withVariants = false), p.price ?: BigDecimal.ZERO, status(today), type, value, startDay, endDay, addedAt, rejectReason)

/** Normal reduce: a lower price for a period. Periods of the same product may not overlap. */
@Service
class ReductionService(
    private val reductions: PriceReductionRepository,
    private val products: ProductRepository,
    private val candidates: Candidates,
    private val audit: Auditor,
    private val clock: Clock,
) {
    /** The shop's reductions, the latest period first (the app filters by type, search and date range). */
    @Transactional(readOnly = true)
    fun list(shopId: Long): List<ReductionView> {
        val all = reductions.findByShopId(shopId)
        val ps = products.findAllById(all.map { it.productId }.distinct()).associateBy { it.id!! }
        return all.sortedWith(compareByDescending<PriceReduction> { it.startDay }.thenBy { it.id })
            .mapNotNull { r -> ps[r.productId]?.let { r.view(it) } }
    }

    @Transactional
    fun add(caller: Caller, shopId: Long, req: ReductionBody): ReductionView {
        val p = candidates.onSale(shopId, listOf(req.productId!!)).getValue(req.productId)
        val today = LocalDate.ofInstant(Instant.now(clock), FinanceService.ZONE)
        if (req.reducedPrice!! >= p.price!!) throw ApiException.badRequest("PRICE", "The reduced price must be below the price")
        if (req.start!!.isBefore(today)) throw ApiException.badRequest("PAST_START", "The period cannot start in the past")
        if (req.end!!.isBefore(req.start)) throw ApiException.badRequest("END_BEFORE_START", "The period ends before it starts")
        if (reductions.overlapping(p.id!!, req.start, req.end) > 0) throw ApiException.conflict("OVERLAP", "This product already has a reduction in this period")
        val r = reductions.save(PriceReduction(shopId, p.id, req.reducedPrice, req.start, req.end, Instant.now(clock)))
        audit.record(caller, "REDUCTION_ADD", "PriceReduction", r.id, shopId, "${p.productNo} ${r.reducedPrice} ${r.startDay}..${r.endDay}")
        return r.view(p)
    }

    @Transactional
    fun setReducedPrice(caller: Caller, shopId: Long, id: Long, price: BigDecimal): ReductionView {
        val r = reductions.findByIdAndShopId(id, shopId) ?: throw ApiException.notFound("Reduction")
        val p = products.findById(r.productId).orElseThrow { ApiException.notFound("Product") }
        if (p.price != null && price >= p.price) throw ApiException.badRequest("PRICE", "The reduced price must be below the price")
        r.reducedPrice = price
        audit.record(caller, "REDUCTION_PRICE", "PriceReduction", id, shopId, price.toPlainString())
        return r.view(p)
    }
}

fun PriceReduction.view(p: Product) = ReductionView(id!!, p.view(withVariants = false), p.price ?: BigDecimal.ZERO, reducedPrice, startDay, endDay, p.stock)
