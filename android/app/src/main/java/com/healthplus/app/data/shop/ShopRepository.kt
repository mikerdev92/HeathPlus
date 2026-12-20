package com.healthplus.app.data.shop

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.remote.Synced
import com.healthplus.app.data.remote.safeApiCall
import com.healthplus.app.data.remote.shop.DuplicateBody
import com.healthplus.app.data.remote.shop.DuplicateItemBody
import com.healthplus.app.data.remote.shop.DuplicateVariantBody
import com.healthplus.app.data.remote.shop.LowestPriceItemDto
import com.healthplus.app.data.remote.shop.LowestPricePageDto
import com.healthplus.app.data.remote.shop.ListingTrashClassBody
import com.healthplus.app.data.remote.shop.MinPriceItemBody
import com.healthplus.app.data.remote.shop.MinPriceRequestBody
import com.healthplus.app.data.remote.shop.PageDto
import com.healthplus.app.data.remote.shop.PAGE_SIZE as SERVER_PAGE
import com.healthplus.app.data.remote.shop.PhotoRequestBody
import com.healthplus.app.data.remote.shop.PhotoRequestDto
import com.healthplus.app.data.remote.shop.ProductDto
import com.healthplus.app.data.remote.shop.ProductMenuDto
import com.healthplus.app.data.remote.shop.RequestReasonBody
import com.healthplus.app.data.remote.shop.ShopFeatureApi
import com.healthplus.app.data.remote.shop.TrashClassBody
import com.healthplus.app.data.remote.shop.TrashClassDto
import com.healthplus.app.data.remote.shop.allPages
import com.healthplus.app.data.remote.shop.enumOr
import com.healthplus.app.data.remote.shop.map
import com.healthplus.app.data.remote.shop.mapData
import com.healthplus.app.data.remote.write
import com.healthplus.app.domain.LowestPriceItem
import com.healthplus.app.domain.LowestPricePage
import com.healthplus.app.domain.LowestPriceSort
import com.healthplus.app.domain.Listing
import com.healthplus.app.domain.Page
import com.healthplus.app.domain.PhotoRequest
import com.healthplus.app.domain.PhotoStatus
import com.healthplus.app.domain.PriceRequest
import com.healthplus.app.domain.PriceRequestStatus
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.ProductMenuItem
import com.healthplus.app.domain.Region
import com.healthplus.app.domain.ShopProduct
import com.healthplus.app.domain.TrashClass
import kotlinx.serialization.builtins.ListSerializer
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The Products menu's extra features, from shops-service: Trash classifications, Photography requests, Lowest price
 * management (minimum price change requests), product duplication from other shops' catalogue, and the Products
 * menu counts. Reads are saved for offline viewing; changes need the network.
 */
@Singleton
class ShopRepository @Inject constructor(
    private val api: ShopFeatureApi,
    private val cached: CachedCall,
    private val products: ProductRepository,
) {
    // ---- Products menu ----

    /** Counts for the sidebar's Products bottom sheet (null when unknown: offline with nothing saved). */
    suspend fun productMenuCounts(): List<Pair<ProductMenuItem, Int>>? =
        cached.get("product.menu", ProductMenuDto.serializer()) { api.productMenu() }.data?.let { m ->
            listOf(
                ProductMenuItem.DUPLICATES to m.duplicates.toInt(),
                ProductMenuItem.APPROVED to m.approved.toInt(),
                ProductMenuItem.UNDER_REVIEW to m.underReview.toInt(),
                ProductMenuItem.PHOTOGRAPHY to m.photography.toInt(),
                ProductMenuItem.LOWEST_PRICE to m.lowestPrice.toInt(),
            )
        }

    // ---- Trash classifications ----

    /** Classifications with how many listings use each; "Other" (id 0) last. */
    val trashSync = Synced(emptyList<TrashClass>()) {
        cached.get("trash.classes", ListSerializer(TrashClassDto.serializer())) { api.trashClasses() }.map { l ->
            l.map { TrashClass(it.id, it.name, it.days, it.productCount.toInt(), it.isOther) }.sortedBy { it.isOther }
        }
    }

    fun trashClasses(): List<TrashClass> = trashSync.also { it.loadIfNeeded() }.current

    /** Adds ([id] null) or changes a classification; the server refuses a name in use (TRASH_CLASS_NAME_TAKEN). */
    suspend fun saveTrashClass(id: Long?, name: String, days: Int): ApiResult<*> = trashSync.write {
        val body = TrashClassBody(name.trim(), days)
        if (id == null) api.addTrashClass(body) else api.editTrashClass(id, body)
    }

    /** Deletes a classification; its listings move to "Other" (which cannot be deleted). */
    suspend fun deleteTrashClass(id: Long): ApiResult<*> = trashSync.write { api.deleteTrashClass(id) }

    /** The trash classification a loaded listing uses (0 = "Other"). */
    fun listingTrashClass(productId: Long): Long = products.trashClassOf(productId)

    suspend fun setListingTrashClass(productId: Long, classId: Long): ApiResult<*> =
        trashSync.write { api.setTrashClass(productId, ListingTrashClassBody(classId)) }.also {
            if (it is ApiResult.Success) products.trashClassChanged(productId, classId)
        }

    // ---- Photography ----

    val photoSync = Synced(emptyList<PhotoRequest>()) {
        cached.allPages("photo.requests", PhotoRequestDto.serializer(), maxPages = 20) { p -> api.photoRequests(p, SERVER_PAGE).mapData { it.page } }
            .map { l -> l.map { it.toDomain() } }
    }

    /** Requests for a tab ([status] null = All), newest first, and how many each tab holds (null key = All). */
    fun photoRequests(status: PhotoStatus?): Pair<List<PhotoRequest>, Map<PhotoStatus?, Int>> {
        val all = photoSync.also { it.loadIfNeeded() }.current
        val counts: Map<PhotoStatus?, Int> = mapOf<PhotoStatus?, Int>(null to all.size) +
            PhotoStatus.entries.associateWith { st -> all.count { it.status == st } }
        return all.filter { status == null || it.status == status }.sortedByDescending { it.requestedAt } to counts
    }

    /** Sends a shoot request (Submitted). Quantity is stored as the product count (the form no longer collects it). */
    suspend fun createPhotoRequest(kind: ProductKind, productCount: Int, address: String, building: String, way: String,
                                   description: String, contact: String): ApiResult<*> =
        photoSync.write { api.createPhoto(PhotoRequestBody(kind.name, productCount, productCount, address, building, way, description, contact)) }

    /** Changes a request that is still Submitted (PHOTO_REQUEST_ACCEPTED once accepted). */
    suspend fun updatePhotoRequest(id: Long, kind: ProductKind, productCount: Int, address: String, building: String, way: String,
                                   description: String, contact: String): ApiResult<*> =
        photoSync.write { api.updatePhoto(id, PhotoRequestBody(kind.name, productCount, productCount, address, building, way, description, contact)) }

    /** Withdraws a request that has not been accepted yet. */
    suspend fun cancelPhotoRequest(id: Long): ApiResult<*> = photoSync.write { api.cancelPhoto(id) }

    /** China provinces with cities and districts, for every address picker. */
    fun regions(): List<Region> = ShootRegions.ALL

    // ---- Lowest price management ----

    /** Every item seen on a loaded page, by product id (the change requests are built from them). */
    private val lowestSeen = ConcurrentHashMap<Long, LowestPriceItem>()

    /** One product of Lowest-price management, as last loaded. */
    fun lowestPriceItem(productId: Long): LowestPriceItem? = lowestSeen[productId]

    /**
     * The Product list tab ([requestsOnly] false, every priced product) or the Request change tab, narrowed by
     * product type, request status and a name/number search, sorted and paged by the server.
     */
    suspend fun lowestPriceItems(
        requestsOnly: Boolean, kind: ProductKind?, requestStatus: PriceRequestStatus?, query: String, sort: LowestPriceSort, ascending: Boolean,
        page: Int, pageSize: Int = PAGE_SIZE,
    ): Loaded<LowestPricePage> {
        val q = query.trim().ifEmpty { null }
        val l = cached.get("lowest.$requestsOnly.$kind.$requestStatus.$q.$sort.$ascending.$page.$pageSize", LowestPricePageDto.serializer()) {
            api.lowestPrice(requestsOnly, kind?.name, requestStatus?.name, q, sort.name, ascending, page, pageSize)
        }
        return l.map { d ->
            val items = d.page.items.map { it.toDomain().also { i -> lowestSeen[i.product.id] = i } }
            LowestPricePage(d.page.toPage(items, pageSize), d.productCount.toInt(), d.requestCount.toInt())
        }
    }

    /** A Lowest-price product as a listing (the minimum price history page's header). */
    suspend fun lowestPriceListing(productId: Long): Loaded<Listing> =
        cached.get("lowest.item.$productId", LowestPriceItemDto.serializer()) { api.lowestPriceItem(productId) }.map { it.product.toPlainListing() }

    /** Sets the shop's reason on these products' change requests. */
    suspend fun setRequestReason(productIds: Collection<Long>, reason: String): ApiResult<*> =
        safeApiCall { api.setRequestReason(RequestReasonBody(productIds.toList(), reason.trim())) }

    /** Asks the platform to change these products' minimum prices (yuan), all for the same [reason]; each starts Submitted. */
    suspend fun requestPriceChanges(prices: Map<Long, Double>, reason: String): ApiResult<*> =
        safeApiCall { api.requestMinPrices(MinPriceRequestBody(prices.map { (id, p) -> MinPriceItemBody(id, p) }, reason.trim())) }

    // ---- Product duplication ----

    /** Products seen in the duplication search, by id (the review step shows the ticked ones). */
    private val catalogueSeen = ConcurrentHashMap<Long, ShopProduct>()

    /** One page of other shops' products whose name or number contains [query] (none for a blank query). */
    suspend fun searchProducts(query: String, page: Int, pageSize: Int = PAGE_SIZE): Loaded<Page<ShopProduct>> {
        val q = query.trim()
        if (q.isEmpty()) return Loaded(Page(emptyList(), 1, 1, 0), false, 0L, null)
        val l = cached.get("catalogue.$q.$page.$pageSize", PageDto.serializer(ProductDto.serializer())) { api.catalogue(q, page, pageSize) }
        return l.map { d -> d.toPage(d.items.map { it.toProduct().also { p -> catalogueSeen[p.id] = p } }, pageSize) }
    }

    /** Catalogue products with the given ids (as seen in the search). */
    fun productsByIds(ids: Set<Long>): List<ShopProduct> = ids.mapNotNull { catalogueSeen[it] }

    /**
     * Duplicates catalogue products into this shop (they go to review). [settings] are the options kept per product
     * (variant id, price, stock); a product without an entry keeps all its options at their own prices, 1 in stock.
     */
    suspend fun duplicate(ids: Collection<Long>, settings: Map<Long, List<Triple<Long, Double, Int>>>): ApiResult<Int> {
        val items = ids.map { id ->
            DuplicateItemBody(id, settings[id].orEmpty().map { (vid, price, stock) -> DuplicateVariantBody(vid, price, stock) })
        }
        return when (val r = safeApiCall { api.duplicate(DuplicateBody(items)) }) {
            is ApiResult.Success -> ApiResult.Success(r.data.created.size)
            is ApiResult.Failure -> r
        }
    }

    companion object {
        const val PAGE_SIZE = 50
        const val OTHER_CLASS = ProductRepository.OTHER_TRASH_CLASS
    }
}

private fun <T> PageDto<*>.toPage(items: List<T>, pageSize: Int): Page<T> {
    val pages = maxOf(1, ((total + pageSize - 1) / pageSize).toInt())
    return Page(items, page.coerceIn(1, pages), pages, total.toInt())
}

private fun PhotoRequestDto.toDomain() = PhotoRequest(
    id = id, number = number, status = enumOr(status, PhotoStatus.SUBMITTED), kind = enumOr(kind, ProductKind.MEDICINE),
    requestedAt = IsoTime.localDay(requestedAt), expectedDate = expectedDate, contact = contact, note = note, productCount = productCount,
    quantity = quantity, address = address, building = building, way = way,
    photographerName = photographerName.orEmpty(), photographerPhone = photographerPhone.orEmpty(),
)

private fun LowestPriceItemDto.toDomain() = LowestPriceItem(
    product = product.toProduct(), price = price, minPrice = minPrice, stock = stock,
    request = request?.let { PriceRequest(it.price, enumOr(it.status, PriceRequestStatus.SUBMITTED), IsoTime.localDay(it.requestedAt), it.rejectReason, it.reason) },
)
