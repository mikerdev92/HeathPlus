package com.healthplus.products.product

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.products.support.queued
import com.healthplus.products.domain.HistoryReason
import com.healthplus.products.domain.ListingStatus
import com.healthplus.products.domain.MinPriceRequest
import com.healthplus.products.domain.MinPriceRequestRepository
import com.healthplus.products.domain.PhotoRequest
import com.healthplus.products.domain.PhotoRequestRepository
import com.healthplus.products.domain.PhotoStatus
import com.healthplus.products.domain.PriceChange
import com.healthplus.products.domain.PriceChangeRepository
import com.healthplus.products.domain.PriceKind
import com.healthplus.products.domain.PriceRequestStatus
import com.healthplus.products.domain.Product
import com.healthplus.products.domain.ProductKind
import com.healthplus.products.domain.ProductRepository
import com.healthplus.products.domain.ProductVariant
import com.healthplus.products.domain.ReviewStatus
import com.healthplus.products.clients.ShopClient
import com.healthplus.products.domain.TrashSetting
import com.healthplus.products.domain.TrashSettingRepository
import com.healthplus.products.domain.TrashClass
import com.healthplus.products.domain.TrashClassRepository
import com.healthplus.products.support.Auditor
import com.healthplus.kit.Caller
import com.healthplus.kit.Queries
import com.healthplus.kit.SortBy
import com.healthplus.kit.Where
import com.healthplus.kit.containsAny
import com.healthplus.kit.counts
import com.healthplus.kit.likePattern
import com.healthplus.kit.pageRequest
import com.healthplus.kit.toResult
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import javax.persistence.EntityManager
import javax.persistence.criteria.Predicate
import javax.validation.Valid
import javax.validation.constraints.DecimalMax
import javax.validation.constraints.DecimalMin
import javax.validation.constraints.Digits
import javax.validation.constraints.Max
import javax.validation.constraints.Min
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Pattern
import javax.validation.constraints.Size

// ---- Trash classifications ----

/** id 0 = "Other": always there, cannot be renamed or deleted, and takes the listings of deleted classifications. */
data class TrashClassView(
    val id: Long, val name: String, val days: Int, val productCount: Long, val isOther: Boolean,
    val review: com.healthplus.products.domain.MessageReview? = null,
)

data class TrashClassRequest(
    @field:Size(max = 40) val name: String = "",
    @field:Min(1) @field:Max(365) val days: Int = 30,
)

data class ListingTrashClassRequest(@field:Min(0) val classId: Long = 0)

// ---- Photography ----

data class PhotoRequestView(
    val id: Long, val number: String, val status: PhotoStatus, val kind: ProductKind, val requestedAt: Instant,
    val expectedDate: LocalDate?, val contact: String, val note: String, val productCount: Int, val quantity: Int,
    val address: String, val building: String, val way: String, val shopId: Long,
    /** Set once the request is accepted; null before. */
    val photographerName: String? = null, val photographerPhone: String? = null,
)

data class PhotoRequestBody(
    @field:NotNull val kind: ProductKind?,
    @field:Min(1) @field:Max(9999) val productCount: Int = 1,
    @field:Min(1) @field:Max(9999) val quantity: Int? = null,
    @field:NotBlank @field:Size(max = 300) val address: String = "",
    @field:Size(max = 200) val building: String = "",
    @field:Size(max = 300) val way: String = "",
    @field:Size(max = 1000) val description: String = "",
    /** Contact phone; empty = the shop's phone. */
    @field:Pattern(regexp = "^$|^1\\d{10}$") val contact: String = "",
)

// ---- Lowest-price management ----

data class PriceRequestView(val price: BigDecimal, val status: PriceRequestStatus, val requestedAt: Instant, val rejectReason: String?, val reason: String)

data class LowestPriceItemView(val product: ProductView, val price: BigDecimal, val minPrice: BigDecimal?, val stock: Int?, val request: PriceRequestView?)

data class LowestPricePageView(val page: PageResult<LowestPriceItemView>, val productCount: Long, val requestCount: Long)

enum class LowestPriceSort { LATEST, PRICE, MIN_PRICE }

data class LowestPriceQuery(
    val requestsOnly: Boolean = false,
    val kind: ProductKind? = null,
    val requestStatus: PriceRequestStatus? = null,
    val q: String? = null,
    val sort: LowestPriceSort = LowestPriceSort.LATEST,
    val ascending: Boolean = false,
)

data class MinPriceItem(
    @field:NotNull val productId: Long?,
    @field:NotNull @field:DecimalMin("0.01") @field:DecimalMax("99999999.99") @field:Digits(integer = 8, fraction = 2) val price: BigDecimal?,
)

data class MinPriceRequestBody(
    @field:Size(min = 1, max = 200) @field:Valid val prices: List<MinPriceItem> = emptyList(),
    @field:Size(max = 500) val reason: String = "",
)

data class RequestReasonBody(@field:Size(min = 1, max = 200) val productIds: List<Long> = emptyList(), @field:Size(max = 500) val reason: String = "")

/** Admin queue row. */
data class MinPriceRequestView(
    val id: Long, val shopId: Long, val productId: Long, val productNo: String, val productName: String, val currentMin: BigDecimal?,
    val price: BigDecimal, val status: PriceRequestStatus, val reason: String?, val rejectReason: String?, val requestedAt: Instant,
)

// ---- Product duplication ----

data class DuplicateVariant(
    @field:NotNull val variantId: Long?,
    @field:NotNull @field:DecimalMin("0.01") @field:Digits(integer = 8, fraction = 2) val price: BigDecimal?,
    /** 0 (not set) becomes 1. */
    @field:Min(0) @field:Max(9_999_999) val stock: Int = 0,
)

data class DuplicateItem(@field:NotNull val productId: Long?, @field:Size(max = 50) @field:Valid val variants: List<DuplicateVariant> = emptyList())

data class DuplicateRequest(@field:Size(min = 1, max = 50) @field:Valid val items: List<DuplicateItem> = emptyList())

data class DuplicateResult(val created: List<ProductView>)

/** Products bottom sheet of the sidebar. */
data class ProductMenuView(val duplicates: Long, val approved: Long, val underReview: Long, val photography: Long, val lowestPrice: Long)

@Service
class ProductExtrasService(
    private val products: ProductRepository,
    private val shops: ShopClient,
    private val trashSettings: TrashSettingRepository,
    private val trashClasses: TrashClassRepository,
    private val photos: PhotoRequestRepository,
    private val minRequests: MinPriceRequestRepository,
    private val priceChanges: PriceChangeRepository,
    private val numbers: Numbers,
    private val queries: Queries,
    private val em: EntityManager,
    private val audit: Auditor,
    private val clock: Clock,
    private val files: com.healthplus.products.support.Pictures,
    @org.springframework.context.annotation.Lazy private val changes: com.healthplus.products.support.ChangeGate,
) {
    // ---- Trash classifications ----

    @Transactional(readOnly = true)
    fun trashClasses(shopId: Long): List<TrashClassView> {
        val otherDays = trashSettings.findById(shopId).map { it.otherDays }.orElse(TrashSetting.DEFAULT_DAYS)
        val rows = em.createQuery(
            "select p.trashClassId, count(p) from Product p where p.shopId = :shopId and p.listingStatus is not null group by p.trashClassId",
            Array<Any?>::class.java,
        ).setParameter("shopId", shopId).resultList
        val used = rows.associate { (it[0] as Long?) to (it[1] as Long) }
        val classes = trashClasses.findByShopIdOrderById(shopId)
        val known = classes.mapNotNull { it.id }.toSet()
        // Listings pointing at a deleted classification count as "Other".
        val other = used.filterKeys { it == null || it !in known }.values.sum()
        return classes.map { TrashClassView(it.id!!, it.name, it.days, used[it.id] ?: 0, false) } +
            TrashClassView(OTHER, OTHER_NAME, otherDays, other, true)
    }

    @Transactional
    fun saveTrashClass(caller: Caller, shopId: Long, id: Long?, req: TrashClassRequest, applyApproved: Boolean = false): List<TrashClassView> {
        if (changes.shouldQueue(applyApproved)) {
            val ack = changes.submit(caller, shopId, "TRASH_CLASS_SAVE", "TrashClass", id, req.name.ifBlank { "Other days=${req.days}" }, req)
            return trashClasses(shopId).map { it.copy(review = com.healthplus.products.domain.MessageReview.valueOf(ack.review)) }
        }
        if (id == OTHER) {
            trashSettings.findById(shopId).orElse(null)?.apply { otherDays = req.days } ?: trashSettings.save(TrashSetting(shopId, req.days))
            audit.record(caller, "TRASH_CLASS_SAVE", "TrashClass", OTHER, shopId, "days=${req.days}")
            return trashClasses(shopId)
        }
        val name = req.name.trim()
        if (name.isEmpty()) throw ApiException.badRequest("VALIDATION_FAILED", "name: must not be blank")
        if (name.equals(OTHER_NAME, ignoreCase = true)) throw ApiException.conflict("TRASH_CLASS_NAME_TAKEN", "This name is already used")
        val existing = id?.let { trashClasses.findByIdAndShopId(it, shopId) ?: throw ApiException.notFound("Trash classification") }
        if ((existing == null || !existing.name.equals(name, ignoreCase = true)) && trashClasses.existsByShopIdAndNameIgnoreCase(shopId, name)) {
            throw ApiException.conflict("TRASH_CLASS_NAME_TAKEN", "This name is already used")
        }
        val saved = if (existing == null) trashClasses.save(TrashClass(shopId, name, req.days))
        else existing.apply { this.name = name; days = req.days }
        audit.record(caller, "TRASH_CLASS_SAVE", "TrashClass", saved.id, shopId, "$name days=${req.days}")
        return trashClasses(shopId)
    }

    /** Its listings move to "Other". */
    @Transactional
    fun deleteTrashClass(caller: Caller, shopId: Long, id: Long, applyApproved: Boolean = false): List<TrashClassView> {
        if (id == OTHER) throw ApiException.conflict("TRASH_CLASS_OTHER", "\"Other\" cannot be deleted")
        val c = trashClasses.findByIdAndShopId(id, shopId) ?: throw ApiException.notFound("Trash classification")
        if (changes.shouldQueue(applyApproved)) {
            val ack = changes.submit(caller, shopId, "TRASH_CLASS_DELETE", "TrashClass", id, c.name, null)
            return trashClasses(shopId).map { it.copy(review = com.healthplus.products.domain.MessageReview.valueOf(ack.review)) }
        }
        em.createQuery("update Product p set p.trashClassId = null where p.shopId = :shopId and p.trashClassId = :id")
            .setParameter("shopId", shopId).setParameter("id", id).executeUpdate()
        trashClasses.delete(c)
        audit.record(caller, "TRASH_CLASS_DELETE", "TrashClass", id, shopId, c.name)
        return trashClasses(shopId)
    }

    @Transactional
    fun setListingTrashClass(caller: Caller, shopId: Long, productId: Long, classId: Long, applyApproved: Boolean = false): ProductView {
        val p = products.findByIdAndShopId(productId, shopId)?.takeIf { it.listingStatus != null } ?: throw ApiException.notFound("Listing")
        if (classId != OTHER) trashClasses.findByIdAndShopId(classId, shopId) ?: throw ApiException.notFound("Trash classification")
        if (changes.shouldQueue(applyApproved)) {
            return p.view(withVariants = false).queued(
                changes.submit(caller, shopId, "LISTING_TRASH_CLASS", "Product", productId, "${p.name}: trash class", ListingTrashClassRequest(classId)),
            )
        }
        p.trashClassId = classId.takeIf { it != OTHER }
        audit.record(caller, "LISTING_TRASH_CLASS", "Product", productId, shopId, "class=$classId")
        return p.view(withVariants = false)
    }

    // ---- Photography ----

    @Transactional(readOnly = true)
    fun photoRequests(shopId: Long, status: PhotoStatus?, page: Int, size: Int): TabbedPage<PhotoRequestView> {
        val base: Where<PhotoRequest> = { r, _, cb -> listOf(cb.equal(r.get<Long>("shopId"), shopId)) }
        val tab: Where<PhotoRequest> = { r, q, cb -> base(r, q, cb) + listOfNotNull(status?.let { cb.equal(r.get<PhotoStatus>("status"), it) }) }
        val result = queries.page(PhotoRequest::class.java, tab, listOf(SortBy("requestedAt", false), SortBy("id", false)), pageRequest(page, size))
        val byStatus = counts(PhotoStatus.values().asList(), photos.countByStatus(shopId)) { it.name }
        return TabbedPage(result.toResult { it.view() }, linkedMapOf("ALL" to byStatus.values.sum()) + byStatus.mapKeys { it.key.name })
    }

    @Transactional
    fun createPhotoRequest(caller: Caller, shopId: Long, req: PhotoRequestBody): PhotoRequestView {
        val shop = shops.shop(shopId)
        val p = photos.save(
            PhotoRequest(
                shopId = shopId, requestNo = "PH-pending", status = PhotoStatus.SUBMITTED, kind = req.kind!!, productCount = req.productCount,
                quantity = req.quantity ?: req.productCount, address = req.address.trim(), building = req.building.trim().ifEmpty { null },
                way = req.way.trim().ifEmpty { null }, note = req.description.trim().ifEmpty { null },
                contact = req.contact.ifEmpty { shop.phone.orEmpty() }, requestedAt = Instant.now(clock),
            ),
        )
        p.requestNo = "PH-%06d".format(p.id)
        audit.record(caller, "PHOTO_REQUEST_CREATE", "PhotoRequest", p.id, shopId, p.requestNo)
        return p.view()
    }

    /** Only a request that is still Submitted can be changed or withdrawn. */
    @Transactional
    fun updatePhotoRequest(caller: Caller, shopId: Long, id: Long, req: PhotoRequestBody): PhotoRequestView {
        val p = submittedPhoto(shopId, id)
        p.kind = req.kind!!; p.productCount = req.productCount; p.quantity = req.quantity ?: req.productCount; p.address = req.address.trim()
        p.building = req.building.trim().ifEmpty { null }; p.way = req.way.trim().ifEmpty { null }
        p.note = req.description.trim().ifEmpty { null }
        if (req.contact.isNotEmpty()) p.contact = req.contact
        audit.record(caller, "PHOTO_REQUEST_UPDATE", "PhotoRequest", id, shopId, p.requestNo)
        return p.view()
    }

    @Transactional
    fun cancelPhotoRequest(caller: Caller, shopId: Long, id: Long) {
        val p = submittedPhoto(shopId, id)
        photos.delete(p)
        audit.record(caller, "PHOTO_REQUEST_CANCEL", "PhotoRequest", id, shopId, p.requestNo)
    }

    /** Admin: accept (with the expected shoot date) or start a request. */
    @Transactional
    fun movePhotoRequest(
        caller: Caller, id: Long, to: PhotoStatus, expected: LocalDate?,
        photographerName: String? = null, photographerPhone: String? = null,
    ): PhotoRequestView {
        val p = photos.findById(id).orElseThrow { ApiException.notFound("Photography request") }
        val allowed = (p.status == PhotoStatus.SUBMITTED && to == PhotoStatus.ACCEPTED) || (p.status == PhotoStatus.ACCEPTED && to == PhotoStatus.PROGRESSING)
        if (!allowed) throw ApiException.conflict("INVALID_STATE", "A ${p.status} request cannot become $to")
        if (to == PhotoStatus.ACCEPTED) {
            // The shop sees who is coming, so accepting needs the photographer's name and phone.
            val name = photographerName?.trim().orEmpty()
            val phone = photographerPhone?.trim().orEmpty()
            if (name.isEmpty()) throw ApiException.badRequest("PHOTOGRAPHER_REQUIRED", "Enter the photographer's name")
            if (!PHONE.matches(phone)) throw ApiException.badRequest("PHOTOGRAPHER_PHONE_INVALID", "Enter the photographer's phone number")
            p.photographerName = name
            p.photographerPhone = phone
        }
        p.status = to
        expected?.let { p.expectedDate = it }
        audit.record(caller, "PHOTO_REQUEST_$to", "PhotoRequest", id, p.shopId,
            listOfNotNull(expected?.toString(), p.photographerName?.takeIf { to == PhotoStatus.ACCEPTED }?.let { "photographer=$it ${p.photographerPhone}" }).joinToString(" "))
        return p.view()
    }

    @Transactional(readOnly = true)
    fun allPhotoRequests(status: PhotoStatus?, q: String?, page: Int, size: Int): PageResult<PhotoRequestView> {
        val where: Where<PhotoRequest> = { r, _, cb ->
            listOfNotNull(status?.let { cb.equal(r.get<PhotoStatus>("status"), it) }, q?.takeIf { it.isNotBlank() }?.let { cb.containsAny(r, it, "requestNo", "address", "contact") })
        }
        return queries.page(PhotoRequest::class.java, where, listOf(SortBy("requestedAt", false), SortBy("id", false)), pageRequest(page, size)).toResult { it.view() }
    }

    private fun submittedPhoto(shopId: Long, id: Long): PhotoRequest {
        val p = photos.findByIdAndShopId(id, shopId) ?: throw ApiException.notFound("Photography request")
        if (p.status != PhotoStatus.SUBMITTED) throw ApiException.conflict("PHOTO_REQUEST_ACCEPTED", "An accepted request can no longer be changed")
        return p
    }

    // ---- Lowest-price management ----

    /**
     * Product list (every priced listing not in the trash) or Request change tab (those with a change request).
     * One JPQL query with an outer join on the request; every value is a bound parameter.
     */
    @Transactional(readOnly = true)
    fun lowestPrice(shopId: Long, query: LowestPriceQuery, page: Int, size: Int): LowestPricePageView {
        val filters = StringBuilder("p.shopId = :shopId and p.listingStatus in :statuses and p.price is not null")
        val params = mutableMapOf<String, Any>("shopId" to shopId, "statuses" to listOf(ListingStatus.SELLING, ListingStatus.BANNED))
        query.kind?.let { filters.append(" and p.kind = :kind"); params["kind"] = it }
        query.requestStatus?.let { filters.append(" and r.status = :rs"); params["rs"] = it }
        query.q?.takeIf { it.isNotBlank() }?.let {
            filters.append(" and (lower(p.name) like :q escape '\\' or lower(p.productNo) like :q escape '\\')"); params["q"] = likePattern(it)
        }
        val from = " from Product p left join MinPriceRequest r on r.productId = p.id where $filters"
        fun count(extra: String): Long = em.createQuery("select count(p)$from$extra", java.lang.Long::class.java)
            .also { q -> params.forEach { (k, v) -> q.setParameter(k, v) } }.singleResult.toLong()
        val productCount = count("")
        val requestCount = count(" and r.id is not null")
        val dir = if (query.ascending) "asc" else "desc"
        val order = when (query.sort) {
            LowestPriceSort.LATEST -> "case when r.requestedAt is null then 1 else 0 end, r.requestedAt $dir, p.id desc"
            LowestPriceSort.PRICE -> "p.price $dir, p.id desc"
            LowestPriceSort.MIN_PRICE -> "case when p.minPrice is null then 1 else 0 end, p.minPrice $dir, p.id desc"
        }
        val pr = pageRequest(page, size)
        val rows = em.createQuery("select p, r$from${if (query.requestsOnly) " and r.id is not null" else ""} order by $order", Array<Any?>::class.java)
            .also { q -> params.forEach { (k, v) -> q.setParameter(k, v) } }
            .setFirstResult(pr.offset.toInt()).setMaxResults(pr.pageSize).resultList
        val items = rows.map { row ->
            val p = row[0] as Product
            val r = row[1] as MinPriceRequest?
            LowestPriceItemView(p.view(withVariants = false), p.price!!, p.minPrice, p.stock, r?.view())
        }
        val total = if (query.requestsOnly) requestCount else productCount
        return LowestPricePageView(PageResult(items, total, pr.pageNumber + 1, pr.pageSize), productCount, requestCount)
    }

    @Transactional(readOnly = true)
    fun lowestPriceItem(shopId: Long, productId: Long): LowestPriceItemView {
        val p = products.findByIdAndShopId(productId, shopId)?.takeIf { it.listingStatus != null && it.price != null } ?: throw ApiException.notFound("Listing")
        return LowestPriceItemView(p.view(withVariants = false), p.price!!, p.minPrice, p.stock, minRequests.findByProductId(productId)?.view())
    }

    /** Ask the platform to change minimum prices; a product's earlier request is replaced and starts as Submitted. */
    @Transactional
    fun requestMinPrices(caller: Caller, shopId: Long, req: MinPriceRequestBody): Int {
        val ids = req.prices.map { it.productId!! }
        val owned = products.findAllById(ids).filter { it.shopId == shopId && it.listingStatus != null && it.listingStatus != ListingStatus.TRASH && it.price != null }
            .associateBy { it.id!! }
        val missing = ids.filter { it !in owned }
        if (missing.isNotEmpty()) throw ApiException.badRequest("UNKNOWN_PRODUCTS", "Not priced listings of this shop: ${missing.joinToString(",")}")
        val now = Instant.now(clock)
        val reason = req.reason.trim().ifEmpty { null }
        req.prices.forEach { item ->
            val existing = minRequests.findByProductId(item.productId!!)
            if (existing == null) minRequests.save(MinPriceRequest(shopId, item.productId, item.price!!, PriceRequestStatus.SUBMITTED, reason, requestedAt = now))
            else existing.apply { price = item.price!!; status = PriceRequestStatus.SUBMITTED; this.reason = reason; rejectReason = null; requestedAt = now }
        }
        audit.record(caller, "MIN_PRICE_REQUEST", "Product", ids.joinToString(","), shopId, reason)
        return ids.size
    }

    @Transactional
    fun setRequestReason(caller: Caller, shopId: Long, req: RequestReasonBody): Int {
        val reason = req.reason.trim().ifEmpty { null }
        var n = 0
        minRequests.findByShopId(shopId).filter { it.productId in req.productIds }.forEach { it.reason = reason; n++ }
        audit.record(caller, "MIN_PRICE_REASON", "Product", req.productIds.joinToString(","), shopId, reason)
        return n
    }

    @Transactional(readOnly = true)
    fun minPriceQueue(status: PriceRequestStatus?, page: Int, size: Int): PageResult<MinPriceRequestView> {
        val where: Where<MinPriceRequest> = { r, _, cb -> listOfNotNull(status?.let { cb.equal(r.get<PriceRequestStatus>("status"), it) }) }
        val result = queries.page(MinPriceRequest::class.java, where, listOf(SortBy("requestedAt", false), SortBy("id", false)), pageRequest(page, size))
        val byId = products.findAllById(result.content.map { it.productId }).associateBy { it.id!! }
        return result.toResult { r ->
            val p = byId[r.productId]
            MinPriceRequestView(r.id!!, r.shopId, r.productId, p?.productNo.orEmpty(), p?.name.orEmpty(), p?.minPrice, r.price, r.status, r.reason, r.rejectReason, r.requestedAt)
        }
    }

    /** Admin: approve sets the product's minimum price (recorded in its minimum price history); reject keeps the request with a reason. */
    @Transactional
    fun decideMinPrice(caller: Caller, id: Long, approve: Boolean, reason: String?) {
        val r = minRequests.findById(id).orElseThrow { ApiException.notFound("Minimum price request") }
        if (r.status != PriceRequestStatus.SUBMITTED) throw ApiException.conflict("INVALID_STATE", "This request was already decided")
        if (approve) {
            val p = products.findById(r.productId).orElseThrow { ApiException.notFound("Product") }
            priceChanges.save(PriceChange(p.shopId, p.id!!, p.minPrice, r.price, HistoryReason.REQUEST, r.reason?.take(200), Instant.now(clock), PriceKind.MIN_PRICE))
            p.minPrice = r.price
            minRequests.delete(r)
        } else {
            r.status = PriceRequestStatus.REJECTED
            r.rejectReason = reason?.trim()?.take(500)?.ifEmpty { null }
        }
        audit.record(caller, if (approve) "MIN_PRICE_APPROVE" else "MIN_PRICE_REJECT", "MinPriceRequest", id, r.shopId, reason)
    }

    // ---- Product duplication ----

    /** Platform catalogue: other shops' products on sale that allow duplication. An empty search finds nothing. */
    @Transactional(readOnly = true)
    fun catalogue(shopId: Long, q: String?, page: Int, size: Int): PageResult<ProductView> {
        if (q.isNullOrBlank()) return PageResult(emptyList(), 0, 1, size.coerceIn(1, 100))
        val where: Where<Product> = { r, _, cb ->
            listOf(
                cb.notEqual(r.get<Long>("shopId"), shopId), cb.equal(r.get<ListingStatus>("listingStatus"), ListingStatus.SELLING),
                cb.isFalse(r.get("noDuplication")), cb.containsAny(r, q, "name", "productNo"),
            )
        }
        val result = queries.page(Product::class.java, where, listOf(SortBy("sales", false), SortBy("id", false)), pageRequest(page, size))
        if (result.content.isEmpty()) return result.toResult { it.view() }
        val withVariants = products.findWithVariants(result.content.map { it.id!! }).associateBy { it.id!! }
        return result.toResult { (withVariants[it.id] ?: it).view() }
    }

    @Transactional(readOnly = true)
    fun catalogueByIds(shopId: Long, ids: List<Long>): List<ProductView> =
        products.findWithVariants(ids.take(100)).filter { it.shopId != shopId && it.listingStatus == ListingStatus.SELLING && !it.noDuplication }
            .sortedBy { ids.indexOf(it.id) }.map { it.view() }

    /** Copies catalogue products into this shop as submissions under review, with the options and prices chosen. */
    @Transactional
    fun duplicate(caller: Caller, shopId: Long, req: DuplicateRequest): DuplicateResult {
        val sources = products.findWithVariants(req.items.map { it.productId!! }).associateBy { it.id!! }
        val now = Instant.now(clock)
        val created = req.items.map { item ->
            val src = sources[item.productId]?.takeIf { it.shopId != shopId && it.listingStatus == ListingStatus.SELLING && !it.noDuplication }
                ?: throw ApiException.badRequest("NOT_DUPLICABLE", "Product ${item.productId} cannot be duplicated")
            val chosen = item.variants.associateBy { it.variantId!! }
            val unknown = chosen.keys - src.variants.mapNotNull { it.id }.toSet()
            if (unknown.isNotEmpty()) throw ApiException.badRequest("UNKNOWN_VARIANTS", "Unknown options: ${unknown.joinToString(",")}")
            // A duplicated option's price cannot be higher than the original's.
            val above = src.variants.filter { v -> val p = chosen[v.id]?.price; val o = v.price; p != null && o != null && p > o }
            if (above.isNotEmpty()) throw ApiException.badRequest("PRICE_ABOVE_ORIGINAL", "The price cannot be higher than the original product's price")
            val copy = Product(
                shopId = shopId, productNo = numbers.productNo(), name = src.name, description = src.description, kind = src.kind,
                imageUrl = src.imageUrl, reviewStatus = ReviewStatus.REVIEWING, price = src.price, stock = 1, inventoryId = numbers.inventoryId(),
                currency = src.currency, submittedAt = now, createdAt = now, updatedAt = now, duplicatedFrom = src.id,
            )
            // Without options chosen, every option is kept at its own price; inventory not set is 1.
            val kept = if (chosen.isEmpty()) src.variants else src.variants.filter { it.id in chosen }
            copy.variants = kept.mapIndexed { i, v ->
                val c = chosen[v.id]
                ProductVariant(v.spec, v.swatch, c?.price ?: v.price, c?.stock?.takeIf { it > 0 } ?: 1, i, numbers.inventoryId(), v.imageUrl)
            }.toMutableList()
            products.save(copy)
            files.copyImages(src.id!!, copy.id!!)
            copy
        }
        audit.record(caller, "PRODUCT_DUPLICATE", "Product", created.joinToString(",") { it.id.toString() }, shopId, "from=" + req.items.joinToString(",") { it.productId.toString() })
        return DuplicateResult(created.map { it.view() })
    }

    @Transactional(readOnly = true)
    fun menuCounts(shopId: Long): ProductMenuView {
        fun count(jpql: String) = em.createQuery(jpql, java.lang.Long::class.java).setParameter("shopId", shopId).singleResult.toLong()
        return ProductMenuView(
            duplicates = count("select count(p) from Product p where p.shopId = :shopId and p.duplicatedFrom is not null and p.reviewStatus is not null and p.reviewStatus <> 'TRASH'"),
            approved = count("select count(p) from Product p where p.shopId = :shopId and p.listingStatus is not null and p.listingStatus <> 'TRASH'"),
            underReview = count("select count(p) from Product p where p.shopId = :shopId and p.reviewStatus is not null and p.reviewStatus <> 'TRASH'"),
            photography = count("select count(r) from PhotoRequest r where r.shopId = :shopId"),
            lowestPrice = count("select count(p) from Product p where p.shopId = :shopId and p.listingStatus in ('SELLING', 'BANNED') and p.price is not null"),
        )
    }

    companion object {
        const val OTHER = 0L
        const val OTHER_NAME = "Other"
    }
}

/** A phone number: digits, optionally a leading + and spaces or hyphens between, 6 to 20 characters. */
private val PHONE = Regex("""^\+?[0-9][0-9 -]{4,18}[0-9]$""")

fun PhotoRequest.view() = PhotoRequestView(
    id!!, requestNo, status, kind, requestedAt, expectedDate, contact, note.orEmpty(), productCount, quantity, address, building.orEmpty(), way.orEmpty(), shopId,
    photographerName, photographerPhone,
)

fun MinPriceRequest.view() = PriceRequestView(price, status, requestedAt, rejectReason, reason.orEmpty())
