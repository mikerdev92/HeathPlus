package com.healthplus.app.data.shop

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.ApiEnvelope
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.remote.safeApiCall
import com.healthplus.app.data.remote.fileCall
import com.healthplus.app.data.remote.shop.FeaturedBody
import com.healthplus.app.data.remote.shop.HintsBody
import com.healthplus.app.data.remote.shop.StoreProductDetailDto
import com.healthplus.app.data.remote.shop.DraftDto
import com.healthplus.app.data.remote.shop.InventoryDto
import com.healthplus.app.data.remote.shop.InventoryHistoryDto
import com.healthplus.app.data.remote.shop.ListingDetailDto
import com.healthplus.app.data.remote.shop.ListingDetailsDto
import com.healthplus.app.data.remote.shop.ListingVariantEditDto
import com.healthplus.app.data.remote.shop.DraftVariantDto
import com.healthplus.app.data.remote.shop.PriceDto
import com.healthplus.app.data.remote.shop.PriceHistoryDto
import com.healthplus.app.data.remote.shop.ProductDto
import com.healthplus.app.data.remote.shop.ShopProductApi
import com.healthplus.app.data.remote.shop.TabbedPageDto
import com.healthplus.app.data.remote.shop.VariantPriceDto
import com.healthplus.app.data.remote.shop.VariantStockDto
import com.healthplus.app.domain.Currency
import com.healthplus.app.domain.DraftInput
import com.healthplus.app.domain.DraftVariantInput
import com.healthplus.app.domain.HistoryPeriod
import com.healthplus.app.domain.HistoryReason
import com.healthplus.app.domain.InventoryChange
import com.healthplus.app.domain.InventoryHistory
import com.healthplus.app.domain.Listing
import com.healthplus.app.domain.ListingDetails
import com.healthplus.app.domain.ListingFilter
import com.healthplus.app.domain.ListingPage
import com.healthplus.app.domain.ListingSort
import com.healthplus.app.domain.ListingStatus
import com.healthplus.app.domain.ListingVariant
import com.healthplus.app.domain.Page
import com.healthplus.app.domain.PriceChange
import com.healthplus.app.domain.PriceHistory
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.ProductVariant
import com.healthplus.app.domain.ReviewStatus
import com.healthplus.app.domain.ShopProduct
import com.healthplus.app.domain.Submission
import com.healthplus.app.domain.SubmissionPage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil
import kotlin.math.max

/**
 * Products from shops-service: approved listings (price, inventory, options, Trash, Product Edit, histories) and the
 * Under review page (drafts and submissions). Lists are cached for offline viewing; listings and drafts seen are kept
 * in memory so a row's options or a draft's fields are at hand when its modal or page opens.
 */
@Singleton
class ProductRepository @Inject constructor(
    private val api: ShopProductApi,
    private val cached: CachedCall,
) {
    private val listings = ConcurrentHashMap<Long, Listing>()
    private val drafts = ConcurrentHashMap<Long, DraftInput>()
    private val _changes = MutableStateFlow(0)

    /** Bumped after every successful change: lists reload. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    /** Another page changed listings (Files → product picture): lists reload. */
    fun touched() { _changes.value++ }

    // ---- Approved listings ----

    suspend fun approvedListings(
        status: ListingStatus?, kind: ProductKind?, query: String, sort: ListingSort, ascending: Boolean,
        filter: ListingFilter, page: Int, pageSize: Int = PAGE_SIZE,
    ): Loaded<ListingPage> {
        val q = query.trim().ifEmpty { null }
        val key = "listings.$status.$kind.$q.$sort.$ascending.${filter.outOfStock}.${filter.noInventory}.${filter.noPrice}.$page.$pageSize"
        val l = cached.get(key, TabbedPageDto.serializer(ProductDto.serializer())) {
            api.listings(status?.name, kind?.name, q, sort.name, ascending, filter.outOfStock, filter.noInventory, filter.noPrice, page, pageSize)
        }
        val data = l.data?.let { dto ->
            val items = dto.page.items.map { it.toListing().also { x -> listings[x.product.id] = x } }
            ListingPage(
                dto.page.toPage(items, pageSize),
                // "ALL" is All (Trash excluded); the rest by status.
                mapOf<ListingStatus?, Int>(null to (dto.counts["ALL"] ?: 0L).toInt()) +
                    ListingStatus.entries.associateWith { (dto.counts[it.name] ?: 0L).toInt() },
            )
        }
        return Loaded(data, l.fromCache, l.savedAt, l.failure)
    }

    /** A listing seen on a list page, or null. */
    fun currentListing(productId: Long): Listing? = listings[productId]

    /** Trash classification of each loaded listing (0 = "Other"). */
    private val trashClassById = ConcurrentHashMap<Long, Long>()

    /** The trash classification a loaded listing uses (0 = "Other"). */
    fun trashClassOf(productId: Long): Long = trashClassById[productId] ?: OTHER_TRASH_CLASS

    /** Records a listing's new trash classification (after the server accepted it). */
    internal fun trashClassChanged(productId: Long, classId: Long) { trashClassById[productId] = classId }

    /** The listing (fresh from the server when online) and its Product Edit details. */
    suspend fun listingDetail(productId: Long): Loaded<Pair<Listing, ListingDetails>> {
        val l = cached.get("listing.$productId", ListingDetailDto.serializer()) { api.listing(productId) }
        val data = l.data?.let { d -> d.product.toListing().also { listings[productId] = it } to d.details.toDomain() }
        return Loaded(data, l.fromCache, l.savedAt, l.failure)
    }

    /** A listing's options with their current price and inventory (from the last load). */
    fun listingVariants(productId: Long): List<ListingVariant> =
        optionsById[productId].orEmpty().map { (v, price, stock) -> ListingVariant(v, price, stock) }

    /** Options by listing id: (variant, price or null, inventory or null). */
    private val optionsById = ConcurrentHashMap<Long, List<Triple<ProductVariant, Double?, Int?>>>()

    suspend fun setListingPrice(
        productId: Long, yuan: Double,
        priceNumber: String? = null, priceApprovalNumber: String? = null, priceApprovalDate: String? = null,
    ) = change {
        api.setPrice(productId, PriceDto(price = yuan, priceNumber = priceNumber, priceApprovalNumber = priceApprovalNumber, priceApprovalDate = priceApprovalDate))
    }

    suspend fun setListingStock(productId: Long, stock: Int, reason: String) =
        change { api.setInventory(productId, InventoryDto(stock = stock, reason = reason)) }

    /** Each option's price; the listing shows the lowest. */
    suspend fun setVariantPrices(
        productId: Long, prices: Map<Long, Double>,
        priceNumber: String? = null, priceApprovalNumber: String? = null, priceApprovalDate: String? = null,
    ) = change {
        api.setPrice(productId, PriceDto(
            variants = prices.map { (id, p) -> VariantPriceDto(id, p) },
            priceNumber = priceNumber, priceApprovalNumber = priceApprovalNumber, priceApprovalDate = priceApprovalDate,
        ))
    }

    /** Each option's inventory; the listing shows the total. */
    suspend fun setVariantStocks(productId: Long, stocks: Map<Long, Int>, reason: String) =
        change { api.setInventory(productId, InventoryDto(variants = stocks.map { (id, n) -> VariantStockDto(id, n) }, reason = reason)) }

    suspend fun moveToTrash(productId: Long) = change { api.trashListing(productId) }

    suspend fun restoreFromTrash(productId: Long) = change { api.restoreListing(productId) }

    suspend fun unbanListing(productId: Long) = change { api.unbanListing(productId) }

    /** Saves the Product Edit page: details, price and inventory (null inventory = 1, as the page explains). */
    suspend fun saveListing(
        productId: Long, value: ListingDetails, price: Double, stock: Int?,
        imageKey: String? = null, imageKeys: List<String>? = null, variants: List<ListingVariantEditDto> = emptyList(),
    ) = change {
        api.saveListing(productId, ListingDetailsDto(
            currency = value.currency.name,
            priceNumber = value.priceNumber.trim().ifEmpty { null },
            priceApprovalNumber = value.priceApprovalNumber.trim().ifEmpty { null },
            priceApprovalDate = value.priceApprovalDate.trim().ifEmpty { null },
            additionalInfo = value.additionalInfo.trim().ifEmpty { null },
            recommended = value.recommended,
            noDuplication = value.noDuplication,
            collateralDate = value.collateralDate.trim().ifEmpty { null },
            minBuyCount = value.minBuyCount,
            searchWords = value.searchQuery.trim().ifEmpty { null },
            price = price,
            stock = stock,
            imageKey = imageKey,
            imageKeys = imageKeys,
            variants = variants,
        ))
    }

    /** Inventory history for [period] and [reason] (null = all), matching [query]; the latest [HISTORY_SIZE]. */
    suspend fun inventoryHistory(productId: Long, period: HistoryPeriod, reason: HistoryReason?, query: String): Loaded<InventoryHistory> {
        val q = query.trim().ifEmpty { null }
        val l = cached.get("inventory.$productId.$period.$reason.$q", InventoryHistoryDto.serializer()) {
            api.inventoryHistory(productId, period.name, reason?.name, q, TimeZone.getDefault().id, 1, HISTORY_SIZE)
        }
        val data = l.data?.let { d ->
            InventoryHistory(
                d.entries.items.map { InventoryChange(productId, it.before, it.after, reason(it.reason), it.note, IsoTime.parse(it.at)?.time ?: 0L) },
                d.inboundReturn.toInt(), d.sale.toInt(), d.current,
            )
        }
        return Loaded(data, l.fromCache, l.savedAt, l.failure)
    }

    /** Price history, like [inventoryHistory]. */
    suspend fun priceHistory(productId: Long, period: HistoryPeriod, reason: HistoryReason?, query: String, minPrice: Boolean = false): Loaded<PriceHistory> {
        val q = query.trim().ifEmpty { null }
        val kind = if (minPrice) "MIN_PRICE" else "PRICE"
        val l = cached.get("price.$kind.$productId.$period.$reason.$q", PriceHistoryDto.serializer()) {
            api.priceHistory(productId, period.name, reason?.name, q, TimeZone.getDefault().id, 1, HISTORY_SIZE, kind)
        }
        val data = l.data?.let { d ->
            PriceHistory(
                d.entries.items.map { PriceChange(productId, it.before, it.after, reason(it.reason), it.note, IsoTime.parse(it.at)?.time ?: 0L) },
                d.raised.toInt(), d.lowered.toInt(), d.current?.let(::yuan),
            )
        }
        return Loaded(data, l.fromCache, l.savedAt, l.failure)
    }

    // ---- Under review ----

    suspend fun reviewProducts(
        status: ReviewStatus?, kind: ProductKind?, query: String, sort: ListingSort, ascending: Boolean,
        filter: ListingFilter, scheduledOnly: Boolean, page: Int, pageSize: Int = PAGE_SIZE,
    ): Loaded<SubmissionPage> {
        val q = query.trim().ifEmpty { null }
        val key = "submissions.$status.$kind.$q.$sort.$ascending.${filter.outOfStock}.${filter.noInventory}.${filter.noPrice}.$scheduledOnly.$page.$pageSize"
        val l = cached.get(key, TabbedPageDto.serializer(ProductDto.serializer())) {
            api.submissions(status?.name, kind?.name, q, scheduledOnly, sort.name, ascending,
                filter.outOfStock, filter.noInventory, filter.noPrice, page, pageSize)
        }
        val data = l.data?.let { dto ->
            val items = dto.page.items.map { p -> p.toSubmission().also { drafts[p.id] = p.toDraftInput() } }
            SubmissionPage(
                dto.page.toPage(items, pageSize),
                mapOf<ReviewStatus?, Int>(null to (dto.counts["ALL"] ?: 0L).toInt()) +
                    ReviewStatus.entries.associateWith { (dto.counts[it.name] ?: 0L).toInt() },
            )
        }
        return Loaded(data, l.fromCache, l.savedAt, l.failure)
    }

    /** A draft's fields, for editing it on the Create draft page (null if not loaded). */
    fun draftInput(id: Long): DraftInput? = drafts[id]

    /** Loads a draft's fields from the server (e.g. after the app was restarted on the edit page). */
    suspend fun loadDraft(id: Long): ApiResult<DraftInput> = when (val r = safeApiCall { api.submission(id) }) {
        is ApiResult.Success -> ApiResult.Success(r.data.toDraftInput().also { drafts[id] = it })
        is ApiResult.Failure -> r
    }

    /** Saves a new draft; returns its id. */
    suspend fun createDraft(input: DraftInput): ApiResult<Long> = when (val r = safeApiCall { api.createDraft(input.toDto()) }) {
        is ApiResult.Success -> { drafts[r.data.id] = input; _changes.value++; ApiResult.Success(r.data.id) }
        is ApiResult.Failure -> r
    }

    suspend fun updateDraft(id: Long, input: DraftInput) = change { api.updateDraft(id, input.toDto()) }.also {
        if (it is ApiResult.Success) drafts[id] = input
    }

    suspend fun setSubmissionPrice(
        productId: Long, yuan: Double,
        priceNumber: String? = null, priceApprovalNumber: String? = null, priceApprovalDate: String? = null,
    ) = change {
        api.setSubmissionPrice(productId, PriceDto(price = yuan, priceNumber = priceNumber, priceApprovalNumber = priceApprovalNumber, priceApprovalDate = priceApprovalDate))
    }

    suspend fun setSubmissionStock(productId: Long, stock: Int, reason: String) =
        change { api.setSubmissionInventory(productId, InventoryDto(stock = stock, reason = reason)) }

    suspend fun setSubmissionVariantPrices(
        productId: Long, prices: Map<Long, Double>,
        priceNumber: String? = null, priceApprovalNumber: String? = null, priceApprovalDate: String? = null,
    ) = change {
        api.setSubmissionPrice(productId, PriceDto(
            variants = prices.map { (id, p) -> VariantPriceDto(id, p) },
            priceNumber = priceNumber, priceApprovalNumber = priceApprovalNumber, priceApprovalDate = priceApprovalDate,
        ))
    }

    suspend fun setSubmissionVariantStocks(productId: Long, stocks: Map<Long, Int>, reason: String) =
        change { api.setSubmissionInventory(productId, InventoryDto(variants = stocks.map { (id, n) -> VariantStockDto(id, n) }, reason = reason)) }

    suspend fun submitForReview(productId: Long) = change { api.submissionAction(productId, "submit") }
    suspend fun withdrawReview(productId: Long) = change { api.submissionAction(productId, "withdraw") }
    suspend fun trashSubmission(productId: Long) = change { api.submissionAction(productId, "trash") }
    suspend fun restoreSubmission(productId: Long) = change { api.submissionAction(productId, "restore") }

    // ---- Delete, Featured, Hints, Reset, Preview, downloads (each its own permission) ----

    suspend fun deleteListing(productId: Long) = change { api.deleteListing(productId) }.also { if (it is ApiResult.Success) listings.remove(productId) }
    suspend fun deleteSubmission(productId: Long) = change { api.deleteSubmission(productId) }
    suspend fun setFeatured(productId: Long, featured: Boolean) = change { api.setFeatured(productId, FeaturedBody(featured)) }
    suspend fun setHints(productId: Long, hints: List<String>) = change { api.setHints(productId, HintsBody(hints)) }
    suspend fun resetChanges(productId: Long) = change { api.resetListing(productId) }
    suspend fun preview(productId: Long): ApiResult<StoreProductDetailDto> = safeApiCall { api.preview(productId) }
    suspend fun exportProducts(): ApiResult<ByteArray> = fileCall { api.exportProducts() }
    suspend fun exportInventory(): ApiResult<ByteArray> = fileCall { api.exportInventory() }

    private suspend fun <T> change(call: suspend () -> ApiEnvelope<T>): ApiResult<Any?> = when (val r = safeApiCall(call)) {
        is ApiResult.Success -> { _changes.value++; ApiResult.Success(r.data) }
        is ApiResult.Failure -> r
    }

    private fun ProductDto.toListing(): Listing {
        trashClassById[id] = trashClassId ?: OTHER_TRASH_CLASS
        optionsById[id] = this.variants.map { v ->
            Triple(ProductVariant(v.id, v.spec, v.price?.let(::yuan).orEmpty(), v.stock ?: 0, v.swatch, inventoryId = v.inventoryId, imageUrl = v.imageUrl), v.price, v.stock)
        }
        return Listing(
            product = toProduct(), inventoryId = inventoryId,
            status = runCatching { ListingStatus.valueOf(listingStatus.orEmpty()) }.getOrDefault(ListingStatus.SELLING),
            price = price?.let(::yuan), stock = stock, sales = sales, approvedAt = IsoTime.localDay(approvedAt ?: submittedAt),
            banReason = banReason, featured = featured, hints = hints, resettableSince = resettableSince?.let(IsoTime::localMinute),
            pending = review == "PENDING",
            images = images.ifEmpty { listOfNotNull(imageUrl) },
        )
    }

    companion object {
        const val PAGE_SIZE = 10
        /** The trash classification "Other" (it cannot be deleted). */
        const val OTHER_TRASH_CLASS = 0L
        private const val HISTORY_SIZE = 100

        /** "¥12.50" — no grouping, since price fields are filled from it. */
        fun yuan(v: Double): String = "¥" + String.format(Locale.US, "%.2f", v)
    }
}

private fun <T> com.healthplus.app.data.remote.shop.PageDto<*>.toPage(items: List<T>, pageSize: Int) =
    Page(items, page, max(1, ceil(total / pageSize.toDouble()).toInt()), total.toInt())

private fun reason(s: String) = runCatching { HistoryReason.valueOf(s) }.getOrDefault(HistoryReason.REQUEST)

internal fun currency(s: String) = runCatching { Currency.valueOf(s) }.getOrDefault(Currency.RMB)

internal fun ProductDto.toProduct() = ShopProduct(
    id = id, number = number, name = name, description = description,
    price = price?.let { currency(currency).symbol + String.format(Locale.US, "%.2f", it) }.orEmpty(),
    stock = stock ?: 0, kind = runCatching { ProductKind.valueOf(kind) }.getOrDefault(ProductKind.CARE), imageUrl = imageUrl,
    images = images.ifEmpty { listOfNotNull(imageUrl) },
    variants = variants.map { v -> ProductVariant(v.id, v.spec, v.price?.let(ProductRepository::yuan).orEmpty(), v.stock ?: 0, v.swatch, inventoryId = v.inventoryId, imageUrl = v.imageUrl) },
    priceNumber = priceNumber.orEmpty(),
    approvalNumber = approvalNumber.orEmpty(),
    priceApprovalDate = priceApprovalDate.orEmpty(),
)

private fun ProductDto.toSubmission() = Submission(
    product = toProduct(),
    status = runCatching { ReviewStatus.valueOf(reviewStatus.orEmpty()) }.getOrDefault(ReviewStatus.DRAFT),
    price = price?.let { currency(currency).symbol + String.format(Locale.US, "%.2f", it) },
    stock = stock,
    submittedAt = IsoTime.localDay(submittedAt),
    rejectReason = rejectReason,
    scheduledShipment = scheduledShipment,
    inventoryId = inventoryId,
)

private fun ProductDto.toDraftInput() = DraftInput(
    name = name, kind = runCatching { ProductKind.valueOf(kind) }.getOrDefault(ProductKind.CARE), description = description,
    currency = currency(currency), price = price, stock = stock,
    approvalNumber = approvalNumber.orEmpty(),
    imageKey = mediaKeyOf(imageUrl),
    imageUrl = imageUrl,
    imageKeys = images.mapNotNull { mediaKeyOf(it) }.ifEmpty { listOfNotNull(mediaKeyOf(imageUrl)) },
    imageUrls = images.ifEmpty { listOfNotNull(imageUrl) },
    variants = variants.map { DraftVariantInput(it.spec, it.price, it.stock, mediaKeyOf(it.imageUrl), it.imageUrl) },
    priceNumber = priceNumber.orEmpty(),
    priceApprovalDate = priceApprovalDate.orEmpty(),
)

private fun DraftInput.toDto() = DraftDto(
    name.trim(), kind.name, description.trim(), currency.name, price, stock, approvalNumber.trim(),
    imageKey = imageKey,
    imageKeys = imageKeys,
    variants = variants.map { DraftVariantDto(it.spec, it.price, it.stock, it.imageKey) },
    priceNumber = priceNumber,
    priceApprovalDate = priceApprovalDate.ifEmpty { null },
)

internal fun mediaKeyOf(url: String?): String? {
    if (url.isNullOrBlank()) return null
    val marker = "/api/shop/media/"
    val i = url.indexOf(marker)
    return if (i >= 0) url.substring(i + marker.length).substringBefore('?').ifEmpty { null } else null
}

private fun ListingDetailsDto.toDomain() = ListingDetails(
    currency = currency(currency),
    priceNumber = priceNumber.orEmpty(),
    priceApprovalNumber = priceApprovalNumber.orEmpty(),
    priceApprovalDate = priceApprovalDate.orEmpty(),
    additionalInfo = additionalInfo.orEmpty(),
    recommended = recommended,
    noDuplication = noDuplication,
    collateralDate = collateralDate.orEmpty(),
    minBuyCount = minBuyCount ?: 1,
    searchQuery = searchWords.orEmpty(),
)

/** A listing from a product, without the variant bookkeeping of [ProductRepository] (promotion pickers, statistics). */
internal fun ProductDto.toPlainListing() = Listing(
    product = toProduct(), inventoryId = inventoryId,
    status = runCatching { ListingStatus.valueOf(listingStatus.orEmpty()) }.getOrDefault(ListingStatus.SELLING),
    price = price?.let(ProductRepository::yuan), stock = stock, sales = sales, approvedAt = IsoTime.localDay(approvedAt ?: submittedAt),
    banReason = banReason, pending = review == "PENDING",
)
