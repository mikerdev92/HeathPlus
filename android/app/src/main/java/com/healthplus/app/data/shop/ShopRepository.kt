package com.healthplus.app.data.shop

import com.healthplus.app.domain.ListingStatus
import com.healthplus.app.domain.ListingSort
import com.healthplus.app.domain.ListingPage
import com.healthplus.app.domain.ListingFilter
import com.healthplus.app.domain.Currency
import com.healthplus.app.domain.LowestPriceItem
import com.healthplus.app.domain.LowestPricePage
import com.healthplus.app.domain.LowestPriceSort
import com.healthplus.app.domain.PriceRequest
import com.healthplus.app.domain.PriceRequestStatus
import com.healthplus.app.domain.PhotoRequest
import com.healthplus.app.domain.PhotoStatus
import com.healthplus.app.domain.Region
import com.healthplus.app.domain.DraftInput
import com.healthplus.app.domain.HistoryPeriod
import com.healthplus.app.domain.ListingDetails
import com.healthplus.app.domain.ListingVariant
import com.healthplus.app.domain.TrashClass
import com.healthplus.app.domain.HistoryReason
import com.healthplus.app.domain.InventoryChange
import com.healthplus.app.domain.InventoryHistory
import com.healthplus.app.domain.PriceHistory
import com.healthplus.app.domain.Listing
import com.healthplus.app.domain.ReviewStatus
import com.healthplus.app.domain.Submission
import com.healthplus.app.domain.SubmissionPage
import com.healthplus.app.domain.OrderChartPoint
import com.healthplus.app.domain.DateRange
import com.healthplus.app.domain.OrderSeries
import com.healthplus.app.domain.OrderStats
import com.healthplus.app.domain.OrderTotals
import java.util.Calendar
import java.util.Locale
import kotlin.random.Random
import com.healthplus.app.domain.ProductMenuItem
import com.healthplus.app.domain.ProductQuestion
import com.healthplus.app.domain.QuestionStatus
import com.healthplus.app.domain.SalesPoint
import com.healthplus.app.domain.SalesStats
import com.healthplus.app.domain.ShopInfo
import com.healthplus.app.domain.Page
import com.healthplus.app.domain.PriceChange
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.ProductVariant
import com.healthplus.app.domain.ShopProduct
import com.healthplus.app.domain.ShopOverview
import kotlinx.coroutines.delay
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Shop data for the Home dashboard.
 *
 * EXAMPLE DATA ONLY: there is no shop / order / sales backend yet. Replace [load] with API calls
 * when those services exist (see docs/requirements/home.md).
 */
@Singleton
class ShopRepository @Inject constructor() {
    suspend fun load(): ShopOverview {
        delay(200)
        return EXAMPLE
    }

    /**
     * One page of shop products whose name or number contains [query] (for duplication). Example catalogue.
     * [page] counts from 1 and is clamped to the last page.
     */
    fun searchProducts(query: String, page: Int, pageSize: Int = PAGE_SIZE): Page<ShopProduct> {
        val q = query.trim()
        val all = if (q.isEmpty()) emptyList()
        else CATALOGUE.filter { it.name.contains(q, ignoreCase = true) || it.number.contains(q, ignoreCase = true) }
        val totalPages = maxOf(1, (all.size + pageSize - 1) / pageSize)
        val p = page.coerceIn(1, totalPages)
        return Page(all.drop((p - 1) * pageSize).take(pageSize), p, totalPages, all.size)
    }

    /** Listings moved to Trash in this session (example data has no server yet). */
    private val trashed = java.util.Collections.synchronizedSet(mutableSetOf<Long>())

    /** Prices changed in this session, by product id (formatted "¥x.xx"). */
    private val priceOverrides = java.util.Collections.synchronizedMap(mutableMapOf<Long, String>())

    /** Set a listing's price. [yuan] must be positive. Recorded in the price history as a Request. */
    fun setListingPrice(productId: Long, yuan: Double) {
        val before = currentListing(productId)?.price?.removePrefix("¥")?.toDoubleOrNull()
        priceOverrides[productId] = formatYuan(yuan)
        priceChanges += PriceChange(productId, before, yuan, HistoryReason.REQUEST, null, System.currentTimeMillis())
    }

    /** Price changes made in this session, newest last. */
    private val priceChanges = java.util.Collections.synchronizedList(mutableListOf<PriceChange>())

    /** Inventory changed in this session, by product id. */
    private val stockOverrides = java.util.Collections.synchronizedMap(mutableMapOf<Long, Int>())

    /** Inventory changes made in this session, newest last. */
    private val inventoryChanges = java.util.Collections.synchronizedList(mutableListOf<InventoryChange>())

    /** Set a listing's inventory, recording [reason]. Recorded in the inventory history as an Inventory upgrade. */
    fun setListingStock(productId: Long, stock: Int, reason: String) {
        val before = currentListing(productId)?.stock
        stockOverrides[productId] = stock
        inventoryChanges += InventoryChange(productId, before, stock, HistoryReason.INVENTORY_UPGRADE, reason, System.currentTimeMillis())
    }

    /** Details saved on the Product Edit page in this session, by product id. */
    private val details = java.util.Collections.synchronizedMap(mutableMapOf<Long, ListingDetails>())

    /** A listing's details: saved ones, else example values. */
    fun listingDetails(productId: Long): ListingDetails = details[productId] ?: run {
        val r = Random(productId * 13)
        val p = LISTINGS.firstOrNull { it.product.id == productId }?.product
        ListingDetails(
            currency = Currency.RMB,
            priceNumber = "PN" + (20_260_000 + productId % 10_000),
            priceApprovalNumber = "PA-2026-" + (1000 + r.nextInt(9000)),
            priceApprovalDate = approvedDate(30 + r.nextInt(60)),
            additionalInfo = "",
            recommended = r.nextInt(4) == 0,
            noDuplication = false,
            collateralDate = "",
            minBuyCount = 1,
            searchQuery = p?.name?.substringBefore(" (").orEmpty(),
        )
    }

    /**
     * Saves the Product Edit page: details, price and inventory (null inventory = 1). Changed price / inventory
     * are recorded in their histories as product edits.
     */
    fun saveListing(productId: Long, value: ListingDetails, price: Double, stock: Int?) {
        details[productId] = value
        val now = currentListing(productId) ?: return
        if (now.price?.removePrefix("¥")?.toDoubleOrNull() != price) {
            val before = now.price?.removePrefix("¥")?.toDoubleOrNull()
            priceOverrides[productId] = formatYuan(price)
            priceChanges += PriceChange(productId, before, price, HistoryReason.REQUEST, "Product edit", System.currentTimeMillis())
        }
        val newStock = stock ?: 1
        if (now.stock != newStock) {
            stockOverrides[productId] = newStock
            inventoryChanges += InventoryChange(productId, now.stock, newStock, HistoryReason.INVENTORY_UPGRADE, "Product edit", System.currentTimeMillis())
        }
    }

    /** The listing with this session's price / inventory / Trash changes applied. */
    fun currentListing(productId: Long): Listing? = LISTINGS.firstOrNull { it.product.id == productId }?.let { l ->
        var x = l
        if (productId in restored && x.status == ListingStatus.TRASH) x = x.copy(status = ListingStatus.SELLING)
        priceOverrides[productId]?.let { x = x.copy(price = it) }
        stockOverrides[productId]?.let { x = x.copy(stock = it) }
        if (productId in trashed) x = x.copy(status = ListingStatus.TRASH)
        x
    }

    /**
     * Inventory history of a listing (example history plus this session's changes) for [period] and [reason]
     * (null = all reasons), matching [query] (note or figures). The footer figures cover the whole period.
     */
    fun inventoryHistory(productId: Long, period: HistoryPeriod, reason: HistoryReason?, query: String): InventoryHistory {
        val listing = currentListing(productId)
        val all = (exampleInventoryHistory(productId) + synchronized(inventoryChanges) { inventoryChanges.filter { it.productId == productId } })
            .filter { it.at >= periodStart(period) }
            .sortedByDescending { it.at }
        val q = query.trim()
        val shown = all.filter { c ->
            (reason == null || c.reason == reason) &&
                (q.isEmpty() || c.note?.contains(q, ignoreCase = true) == true || c.after.toString() == q || c.delta.toString().contains(q))
        }
        val inbound = all.filter { it.reason == HistoryReason.PRODUCT_ADD || it.reason == HistoryReason.CANCEL }.sumOf { maxOf(0, it.delta) }
        val sale = all.filter { it.reason == HistoryReason.REQUEST }.sumOf { maxOf(0, -it.delta) }
        return InventoryHistory(shown, inbound, sale, listing?.stock)
    }

    /** Price history of a listing, like [inventoryHistory]. */
    fun priceHistory(productId: Long, period: HistoryPeriod, reason: HistoryReason?, query: String): PriceHistory {
        val listing = currentListing(productId)
        val all = (examplePriceHistory(productId) + synchronized(priceChanges) { priceChanges.filter { it.productId == productId } })
            .filter { it.at >= periodStart(period) }
            .sortedByDescending { it.at }
        val q = query.trim()
        val shown = all.filter { c ->
            (reason == null || c.reason == reason) &&
                (q.isEmpty() || c.note?.contains(q, ignoreCase = true) == true || formatYuan(c.after).contains(q))
        }
        val raised = all.count { c -> c.before != null && c.after > c.before }
        val lowered = all.count { c -> c.before != null && c.after < c.before }
        return PriceHistory(shown, raised, lowered, listing?.price)
    }

    private val exampleInventory = java.util.Collections.synchronizedMap(mutableMapOf<Long, List<InventoryChange>>())
    private val examplePrices = java.util.Collections.synchronizedMap(mutableMapOf<Long, List<PriceChange>>())

    /** Example inventory history ending at the listing's original inventory (none without inventory). */
    private fun exampleInventoryHistory(productId: Long): List<InventoryChange> = exampleInventory.getOrPut(productId) {
        val end = LISTINGS.firstOrNull { it.product.id == productId }?.stock ?: return@getOrPut emptyList()
        val r = Random(productId * 31)
        var at = sessionStart - r.nextLong(1, 4) * HOUR
        var after = end
        val out = mutableListOf<InventoryChange>()
        repeat(16) {
            var reason = INVENTORY_REASONS[r.nextInt(INVENTORY_REASONS.size)]
            var delta = when (reason) {
                HistoryReason.REQUEST -> -r.nextInt(1, 6)
                HistoryReason.PRODUCT_ADD -> r.nextInt(10, 51)
                HistoryReason.CANCEL -> r.nextInt(1, 4)
                HistoryReason.INVENTORY_UPGRADE -> r.nextInt(-10, 21)
                HistoryReason.SUMMATION -> r.nextInt(-3, 4)
                HistoryReason.ERROR -> if (r.nextBoolean()) 1 else -1
            }
            // Going back in time inventory cannot drop below zero: such a step was an inbound.
            if (after - delta < 0) { reason = HistoryReason.PRODUCT_ADD; delta = after }
            if (delta == 0) delta = 1
            val before = after - delta
            out += InventoryChange(productId, before, after, reason, INVENTORY_NOTES[reason], at)
            after = before
            at -= r.nextLong(3, 60) * HOUR
        }
        out
    }

    /** Example price history ending at the listing's original price (none without a price). */
    private fun examplePriceHistory(productId: Long): List<PriceChange> = examplePrices.getOrPut(productId) {
        val end = LISTINGS.firstOrNull { it.product.id == productId }?.price?.removePrefix("¥")?.toDoubleOrNull()
            ?: return@getOrPut emptyList()
        val r = Random(productId * 17)
        var at = sessionStart - r.nextLong(2, 30) * HOUR
        var after = end
        val out = mutableListOf<PriceChange>()
        val n = r.nextInt(3, 7)
        for (i in 0 until n) {
            val first = i == n - 1
            val reason = if (first) HistoryReason.PRODUCT_ADD else PRICE_REASONS[r.nextInt(PRICE_REASONS.size)]
            val before = if (first) null else Math.round(after * (1 + r.nextInt(-15, 16) / 100.0) * 10) / 10.0
            out += PriceChange(productId, before, after, reason, PRICE_NOTES[reason], at)
            after = before ?: break
            at -= r.nextLong(24, 240) * HOUR
        }
        out
    }

    /** Start of [period] (epoch millis); 0 for All. */
    private fun periodStart(period: HistoryPeriod): Long {
        val c = java.util.Calendar.getInstance()
        fun startOfDay() = c.apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }
        return when (period) {
            HistoryPeriod.ALL -> 0L
            HistoryPeriod.TODAY -> startOfDay().timeInMillis
            HistoryPeriod.THIS_WEEK -> startOfDay().apply {
                // Weeks start on Monday.
                val back = (get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7
                add(java.util.Calendar.DAY_OF_MONTH, -back)
            }.timeInMillis
            HistoryPeriod.THIS_MONTH -> startOfDay().apply { set(java.util.Calendar.DAY_OF_MONTH, 1) }.timeInMillis
            HistoryPeriod.LAST_30_DAYS -> System.currentTimeMillis() - 30 * 24 * HOUR
        }
    }

    private val sessionStart = System.currentTimeMillis()

    /** Per-option prices (yuan) and inventory set in this session, by variant id. */
    private val variantPrices = java.util.Collections.synchronizedMap(mutableMapOf<Long, Double>())
    private val variantStocks = java.util.Collections.synchronizedMap(mutableMapOf<Long, Int>())

    /**
     * A listing's options (colour, size…) with their current price and inventory. A listing without a price or
     * inventory has none on its options either until they are set.
     */
    fun listingVariants(productId: Long): List<ListingVariant> {
        val l = currentListing(productId) ?: return emptyList()
        val n = l.product.variants.size
        return l.product.variants.mapIndexed { i, v ->
            // Until set, the listing's inventory is shared out over its options so that they add up to it.
            val share = l.stock?.let { it / n + if (i < it % n) 1 else 0 }
            ListingVariant(
                v,
                variantPrices[v.id] ?: if (l.price == null) null else v.price.removePrefix("¥").toDoubleOrNull(),
                variantStocks[v.id] ?: share,
            )
        }
    }

    /** Sets each option's price; the listing shows the lowest one (recorded in the price history if it changed). */
    fun setVariantPrices(productId: Long, prices: Map<Long, Double>) {
        variantPrices += prices
        val low = listingVariants(productId).mapNotNull { it.price }.minOrNull() ?: return
        if (currentListing(productId)?.price?.removePrefix("¥")?.toDoubleOrNull() != low) setListingPrice(productId, low)
    }

    /** Sets each option's inventory; the listing shows the total (recorded with [reason] if it changed). */
    fun setVariantStocks(productId: Long, stocks: Map<Long, Int>, reason: String) {
        variantStocks += stocks
        val total = listingVariants(productId).sumOf { it.stock ?: 0 }
        if (currentListing(productId)?.stock != total) setListingStock(productId, total, reason)
    }

    private data class TrashClassRow(val id: Long, val name: String, val days: Int)

    /** Trash classifications; id 0 is "Other", which cannot be deleted and receives the listings of deleted ones. */
    private val trashClasses = java.util.Collections.synchronizedList(mutableListOf(
        TrashClassRow(1, "Vitamins", 30), TrashClassRow(2, "Devices", 90), TrashClassRow(3, "Masks", 60),
        TrashClassRow(OTHER_CLASS, "Other", 30),
    ))
    private var nextTrashClassId = 4L

    /** Classification of each listing; example: by product type. */
    private val listingClass = java.util.Collections.synchronizedMap(LISTINGS.associate { l ->
        l.product.id to when (l.product.kind) {
            ProductKind.VITAMIN -> 1L
            ProductKind.DEVICE -> 2L
            ProductKind.MASK -> 3L
            else -> OTHER_CLASS
        }
    }.toMutableMap())

    /** Classifications with how many listings use each; "Other" last. */
    fun trashClasses(): List<TrashClass> = synchronized(trashClasses) {
        val counts = synchronized(listingClass) { listingClass.values.groupingBy { it }.eachCount() }
        trashClasses.sortedBy { it.id == OTHER_CLASS }.map { TrashClass(it.id, it.name, it.days, counts[it.id] ?: 0, it.id == OTHER_CLASS) }
    }

    /** Adds ([id] null) or changes a classification. False if another one already has this name. */
    fun saveTrashClass(id: Long?, name: String, days: Int): Boolean = synchronized(trashClasses) {
        if (trashClasses.any { it.id != id && it.name.equals(name, ignoreCase = true) }) return false
        if (id == null) trashClasses += TrashClassRow(nextTrashClassId++, name, days)
        else {
            // (List.replaceAll needs API 24.)
            val i = trashClasses.indexOfFirst { it.id == id }
            if (i >= 0) trashClasses[i] = trashClasses[i].let { it.copy(name = if (it.id == OTHER_CLASS) it.name else name, days = days) }
        }
        true
    }

    /** The trash classification a listing uses. */
    fun listingTrashClass(productId: Long): Long = listingClass[productId] ?: OTHER_CLASS

    fun setListingTrashClass(productId: Long, classId: Long) {
        listingClass[productId] = classId
    }

    /** Deletes a classification; its listings move to "Other". "Other" itself cannot be deleted. */
    fun deleteTrashClass(id: Long) {
        if (id == OTHER_CLASS) return
        synchronized(trashClasses) { trashClasses.removeAll { it.id == id } }
        synchronized(listingClass) { listingClass.entries.forEach { e -> if (e.value == id) e.setValue(OTHER_CLASS) } }
    }

    /** Move a listing to Trash. */
    fun moveToTrash(productId: Long) {
        restored -= productId
        trashed += productId
    }

    /** Listings taken back out of Trash in this session (they sell again). */
    private val restored = java.util.Collections.synchronizedSet(mutableSetOf<Long>())

    /** Take a listing out of Trash: it goes back to Selling. */
    fun restoreFromTrash(productId: Long) {
        trashed -= productId
        restored += productId
    }


    /**
     * Approved listings for the given status tab ([status] null = All, which excludes Trash), product [kind]
     * (null = all kinds) and search [query], sorted and filtered, one page at a time. Example data.
     */
    fun approvedListings(
        status: ListingStatus?,
        kind: ProductKind?,
        query: String,
        sort: ListingSort,
        ascending: Boolean,
        filter: ListingFilter,
        page: Int,
        pageSize: Int = PAGE_SIZE,
    ): ListingPage {
        val q = query.trim()
        val base = LISTINGS.mapNotNull { currentListing(it.product.id) }.filter { l ->
            (kind == null || l.product.kind == kind) &&
                (q.isEmpty() || l.product.name.contains(q, ignoreCase = true) || l.product.number.contains(q, ignoreCase = true)) &&
                (!filter.active ||
                    (filter.outOfStock && l.stock == 0) || (filter.noInventory && l.stock == null) || (filter.noPrice && l.price == null))
        }
        val counts: Map<ListingStatus?, Int> =
            mapOf<ListingStatus?, Int>(null to base.count { it.status != ListingStatus.TRASH }) +
                ListingStatus.entries.associateWith { st -> base.count { it.status == st } }
        val inTab = base.filter { if (status == null) it.status != ListingStatus.TRASH else it.status == status }
        val comparator: Comparator<Listing> = when (sort) {
            ListingSort.LATEST -> compareBy { it.approvedAt }
            ListingSort.SALES -> compareBy { it.sales }
            // Listings without a price or inventory always go last.
            ListingSort.PRICE -> compareBy { it.price?.removePrefix("¥")?.toDouble() }
            ListingSort.INVENTORY -> compareBy { it.stock }
        }
        val sorted = inTab.sortedWith(comparator).let { if (ascending) it else it.asReversed() }
            .let { list ->
                if (sort == ListingSort.PRICE) list.sortedBy { it.price == null }
                else if (sort == ListingSort.INVENTORY) list.sortedBy { it.stock == null } else list
            }
        val totalPages = maxOf(1, (sorted.size + pageSize - 1) / pageSize)
        val p = page.coerceIn(1, totalPages)
        return ListingPage(Page(sorted.drop((p - 1) * pageSize).take(pageSize), p, totalPages, sorted.size), counts)
    }

    /** Drafts created on the Create draft page in this session (oldest first), with their dates. */
    private val createdDrafts = java.util.Collections.synchronizedMap(linkedMapOf<Long, Pair<DraftInput, String>>())
    private var nextDraftId = 900_001L

    /** Save a new draft; it shows under Draft on the Under review page. Returns its id. */
    fun createDraft(input: DraftInput): Long = synchronized(createdDrafts) {
        val id = nextDraftId++
        createdDrafts[id] = input to todayIso()
        id
    }

    /** A draft made on the Create draft page, for editing it there again (null for any other product). */
    fun draftInput(id: Long): DraftInput? = createdDrafts[id]?.first

    fun updateDraft(id: Long, input: DraftInput) {
        synchronized(createdDrafts) { createdDrafts[id]?.let { (_, date) -> createdDrafts[id] = input to date } }
    }

    private fun createdSubmissions(): List<Submission> = synchronized(createdDrafts) {
        createdDrafts.entries.toList().asReversed().map { (id, v) ->
            val (d, date) = v
            val price = d.price?.let { d.currency.symbol + String.format(Locale.US, "%.2f", it) }
            Submission(
                product = ShopProduct(id, "D-$id", d.name, d.description, price ?: "", d.stock ?: 0, d.kind),
                status = ReviewStatus.DRAFT,
                price = price,
                stock = d.stock,
                submittedAt = date,
            )
        }
    }

    /** Example submissions plus the drafts created in this session, with this session's status changes. */
    private fun allSubmissions(): List<Submission> = (createdSubmissions() + SUBMISSIONS).map(::currentSubmission)

    private fun todayIso(): String {
        val c = Calendar.getInstance()
        return String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    /** The shop's phone number (the default contact for a photography request). */
    fun shopPhone(): String = EXAMPLE.info.phone

    /** Photography requests made or cancelled in this session. */
    private val newPhotoRequests = java.util.Collections.synchronizedList(mutableListOf<PhotoRequest>())
    private val cancelledPhotoRequests = java.util.Collections.synchronizedSet(mutableSetOf<Long>())

    /** Photography requests edited in this session, by id. */
    private val editedPhotoRequests = java.util.Collections.synchronizedMap(mutableMapOf<Long, PhotoRequest>())

    private fun allPhotoRequests(): List<PhotoRequest> =
        (synchronized(newPhotoRequests) { newPhotoRequests.toList() }.asReversed() + PHOTO_REQUESTS)
            .filter { it.id !in cancelledPhotoRequests }
            .map { editedPhotoRequests[it.id] ?: it }

    /**
     * Photography requests for a tab ([status] null = All), newest first, and how many each tab holds
     * (null key = All). Example data.
     */
    fun photoRequests(status: PhotoStatus?): Pair<List<PhotoRequest>, Map<PhotoStatus?, Int>> {
        val all = allPhotoRequests()
        val counts: Map<PhotoStatus?, Int> = mapOf<PhotoStatus?, Int>(null to all.size) +
            PhotoStatus.entries.associateWith { st -> all.count { it.status == st } }
        return all.filter { status == null || it.status == status }.sortedByDescending { it.requestedAt } to counts
    }

    /** Send a shoot request; it starts as Submitted, with the shop's phone as the contact. */
    fun createPhotoRequest(
        kind: ProductKind,
        productCount: Int,
        quantity: Int,
        address: String,
        building: String,
        way: String,
        description: String,
    ) {
        synchronized(newPhotoRequests) {
            val id = 800_001L + newPhotoRequests.size
            newPhotoRequests += PhotoRequest(
                id = id, number = "PH-$id", status = PhotoStatus.SUBMITTED, kind = kind, requestedAt = todayIso(),
                expectedDate = null, contact = shopPhone(), note = description, productCount = productCount,
                quantity = quantity, address = address, building = building, way = way,
            )
        }
    }

    /** Change a request that is still Submitted (accepted ones can no longer be edited). */
    fun updatePhotoRequest(
        id: Long,
        kind: ProductKind,
        productCount: Int,
        quantity: Int,
        address: String,
        building: String,
        way: String,
        description: String,
    ) {
        val current = allPhotoRequests().firstOrNull { it.id == id && it.status == PhotoStatus.SUBMITTED } ?: return
        editedPhotoRequests[id] = current.copy(
            kind = kind, productCount = productCount, quantity = quantity, address = address,
            building = building, way = way, note = description,
        )
    }

    /** Provinces with their cities and districts, for the shoot address. Example data. */
    fun regions(): List<Region> = REGIONS

    /** Withdraw a request that has not been accepted yet. */
    fun cancelPhotoRequest(id: Long) {
        cancelledPhotoRequests += id
    }

    /** Minimum price change requests sent in this session, by product id. */
    private val priceRequests = java.util.Collections.synchronizedMap(mutableMapOf<Long, PriceRequest>())

    private fun allLowestPriceItems(): List<LowestPriceItem> =
        LOWEST_PRICE_ITEMS.map { item -> priceRequests[item.product.id]?.let { item.copy(request = it) } ?: item }

    /** One product of Lowest-price management, as it stands now. */
    fun lowestPriceItem(productId: Long): LowestPriceItem? = allLowestPriceItems().firstOrNull { it.product.id == productId }

    /**
     * Lowest-price management: the Product list tab ([requestsOnly] false, every priced product) or the Request
     * change tab (products with a change request). Narrowed by product type, request status and a name/number
     * search; Latest sorts by request date. Example data.
     */
    fun lowestPriceItems(
        requestsOnly: Boolean,
        kind: ProductKind?,
        requestStatus: PriceRequestStatus?,
        query: String,
        sort: LowestPriceSort,
        ascending: Boolean,
        page: Int,
        pageSize: Int = PAGE_SIZE,
    ): LowestPricePage {
        val q = query.trim()
        val matching = allLowestPriceItems().filter { i ->
            (kind == null || i.product.kind == kind) &&
                (requestStatus == null || i.request?.status == requestStatus) &&
                (q.isEmpty() || i.product.name.contains(q, ignoreCase = true) || i.product.number.contains(q, ignoreCase = true))
        }
        val shown = if (requestsOnly) matching.filter { it.request != null } else matching
        val sorted = when (sort) {
            LowestPriceSort.LATEST -> shown.sortedWith(compareBy<LowestPriceItem> { it.request?.requestedAt ?: "" }.thenBy { -it.product.id })
            LowestPriceSort.PRICE -> shown.sortedBy { it.price }
            LowestPriceSort.MIN_PRICE -> shown.sortedBy { it.minPrice ?: -1.0 }
        }.let { if (ascending) it else it.asReversed() }
        val totalPages = maxOf(1, (sorted.size + pageSize - 1) / pageSize)
        val p = page.coerceIn(1, totalPages)
        return LowestPricePage(Page(sorted.drop((p - 1) * pageSize).take(pageSize), p, totalPages, sorted.size),
            matching.size, matching.count { it.request != null })
    }

    /** Set the shop's reason on a product's change request (nothing happens when it has no request). */
    fun setRequestReason(productId: Long, reason: String) {
        val request = lowestPriceItem(productId)?.request ?: return
        priceRequests[productId] = request.copy(reason = reason.trim())
    }

    /**
     * Ask the platform to change these products' minimum prices (yuan), all for the same [reason]; each request
     * starts as Submitted.
     */
    fun requestPriceChanges(prices: Map<Long, Double>, reason: String) {
        val today = todayIso()
        prices.forEach { (id, price) -> priceRequests[id] = PriceRequest(price, PriceRequestStatus.SUBMITTED, today, reason = reason.trim()) }
    }

    /** Status changes made in this session on the Under review page. */
    private val reviewOverrides = java.util.Collections.synchronizedMap(mutableMapOf<Long, ReviewStatus>())

    private fun currentSubmission(s: Submission): Submission =
        reviewOverrides[s.product.id]?.let { st -> s.copy(status = st, rejectReason = s.rejectReason.takeIf { st == ReviewStatus.REJECTED }) } ?: s

    /** Send a draft or rejected product (back) for review. */
    fun submitForReview(productId: Long) { reviewOverrides[productId] = ReviewStatus.REVIEWING }

    /** Take a product out of review: it goes back to Draft. */
    fun withdrawReview(productId: Long) { reviewOverrides[productId] = ReviewStatus.DRAFT }

    fun trashSubmission(productId: Long) { reviewOverrides[productId] = ReviewStatus.TRASH }

    /** Take a product out of Trash: it goes back to Draft. */
    fun restoreSubmission(productId: Long) { reviewOverrides[productId] = ReviewStatus.DRAFT }

    /**
     * Products under review for the given status tab ([status] null = All, which excludes Trash), product [kind] and
     * search [query], filtered ([filter] plus [scheduledOnly] for products with a shipment scheduled) and sorted, one page at a time. Example
     * data. Sales sorts as Latest (none sold yet).
     */
    fun reviewProducts(
        status: ReviewStatus?,
        kind: ProductKind?,
        query: String,
        sort: ListingSort,
        ascending: Boolean,
        filter: ListingFilter,
        scheduledOnly: Boolean,
        page: Int,
        pageSize: Int = PAGE_SIZE,
    ): SubmissionPage {
        val q = query.trim()
        val base = allSubmissions().filter { s ->
            (kind == null || s.product.kind == kind) &&
                (q.isEmpty() || s.product.name.contains(q, ignoreCase = true) || s.product.number.contains(q, ignoreCase = true)) &&
                // A product passes when it matches any ticked filter (none ticked = all).
                (!(filter.active || scheduledOnly) ||
                    (filter.outOfStock && s.stock == 0) || (filter.noInventory && s.stock == null) ||
                    (filter.noPrice && s.price == null) || (scheduledOnly && s.scheduledShipment))
        }
        val counts: Map<ReviewStatus?, Int> =
            mapOf<ReviewStatus?, Int>(null to base.count { it.status != ReviewStatus.TRASH }) +
                ReviewStatus.entries.associateWith { st -> base.count { it.status == st } }
        val inTab = base.filter { if (status == null) it.status != ReviewStatus.TRASH else it.status == status }
        val comparator: Comparator<Submission> = when (sort) {
            ListingSort.LATEST, ListingSort.SALES -> compareBy { it.submittedAt }
            ListingSort.PRICE -> compareBy { it.price?.removePrefix("¥")?.toDouble() }
            ListingSort.INVENTORY -> compareBy { it.stock }
        }
        val sorted = inTab.sortedWith(comparator).let { if (ascending) it else it.asReversed() }
            .let { list ->
                if (sort == ListingSort.PRICE) list.sortedBy { it.price == null }
                else if (sort == ListingSort.INVENTORY) list.sortedBy { it.stock == null } else list
            }
        val totalPages = maxOf(1, (sorted.size + pageSize - 1) / pageSize)
        val p = page.coerceIn(1, totalPages)
        return SubmissionPage(Page(sorted.drop((p - 1) * pageSize).take(pageSize), p, totalPages, sorted.size), counts)
    }

    /** Catalogue products with the given ids, in catalogue order. */
    fun productsByIds(ids: Set<Long>): List<ShopProduct> = CATALOGUE.filter { it.id in ids }

    /** Counts for the sidebar's Products bottom sheet. Example numbers. */
    fun productMenuCounts(): List<Pair<ProductMenuItem, Int>> = listOf(
        ProductMenuItem.DUPLICATES to 3,
        ProductMenuItem.APPROVED to 78,
        ProductMenuItem.UNDER_REVIEW to allSubmissions().count { it.status != ReviewStatus.TRASH },
        ProductMenuItem.PHOTOGRAPHY to allPhotoRequests().size,
        ProductMenuItem.LOWEST_PRICE to LOWEST_PRICE_ITEMS.size,
    )

    /** Order chart and totals for [range]. Example numbers, stable per range and day. */
    suspend fun orderStats(range: DateRange): OrderStats {
        delay(150)
        val now = Calendar.getInstance()
        val day = now.get(Calendar.YEAR) * 1000 + now.get(Calendar.DAY_OF_YEAR)
        val random = Random(day * 10 + range.ordinal)
        val labels = buckets(now, range).labels
        val perBucket = if (range == DateRange.TODAY) 3 else 14
        val points = labels.map { label ->
            val submitted = random.nextInt(perBucket / 2, perBucket * 2 + 1)
            val completed = (submitted * random.nextDouble(0.6, 0.95)).toInt()
            val canceled = random.nextInt(0, maxOf(1, submitted / 5) + 1)
            OrderChartPoint(label, mapOf(OrderSeries.SUBMITTED to submitted, OrderSeries.COMPLETED to completed,
                OrderSeries.CANCELED to canceled))
        }
        val totals = OrderSeries.entries.associateWith { series ->
            val orders = points.sumOf { it.counts.getValue(series) }
            OrderTotals(orders, (orders * random.nextDouble(1.3, 2.4)).toInt())
        }
        val submitted = totals.getValue(OrderSeries.SUBMITTED).orders
        val free = (submitted * 0.35).toInt()
        val paidOrders = submitted - free
        val unpaidOrders = (submitted - totals.getValue(OrderSeries.COMPLETED).orders - totals.getValue(OrderSeries.CANCELED).orders)
            .coerceAtLeast(0).coerceAtMost(paidOrders)
        return OrderStats(
            range = range,
            points = points,
            totals = totals,
            deliveryFee = money(paidOrders * 6.0),
            unpaidDeliveryOrders = unpaidOrders,
            freeDeliveryOrders = free,
        )
    }

    /** Sales chart, period and turnover for [range]. Example numbers, stable per range and day. */
    suspend fun salesStats(range: DateRange): SalesStats {
        delay(150)
        val now = Calendar.getInstance()
        val day = now.get(Calendar.YEAR) * 1000 + now.get(Calendar.DAY_OF_YEAR)
        val random = Random(day * 10 + range.ordinal + 5)
        val b = buckets(now, range)
        val avg = if (range == DateRange.TODAY) 110.0 else 1300.0
        val points = b.labels.map { SalesPoint(it, (avg * random.nextDouble(0.4, 1.6)).roundCents()) }
        val total = points.sumOf { it.amount }
        return SalesStats(
            range = range,
            points = points,
            periodStart = b.start,
            periodEnd = b.end,
            turnover = money(total),
            orders = (total / random.nextDouble(55.0, 85.0)).toInt(),
        )
    }

    private class Buckets(val labels: List<String>, val start: String, val end: String)

    /** Chart buckets for [range]: hours for Today, otherwise days; plus the period's first and last day. */
    private fun buckets(now: Calendar, range: DateRange): Buckets {
        val daysBack = when (range) {
            DateRange.TODAY -> 0
            DateRange.LAST_7_DAYS -> 6
            DateRange.THIS_WEEK -> (now.get(Calendar.DAY_OF_WEEK) + 5) % 7 // Monday .. today
            DateRange.THIS_MONTH -> now.get(Calendar.DAY_OF_MONTH) - 1
            DateRange.LAST_30_DAYS -> 29
        }
        val labels = if (range == DateRange.TODAY) {
            (0..now.get(Calendar.HOUR_OF_DAY)).map { "%02d".format(Locale.ROOT, it) }
        } else {
            daysBack(now, daysBack)
        }
        val start = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -daysBack) }
        return Buckets(labels, isoDay(start), isoDay(now))
    }

    private fun isoDay(c: Calendar) = "%04d-%02d-%02d".format(
        Locale.ROOT, c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH),
    )

    private fun Double.roundCents() = kotlin.math.round(this * 100) / 100

    /** "MM-dd" labels from [count] days ago up to today. */
    private fun daysBack(now: Calendar, count: Int): List<String> = (count downTo 0).map { back ->
        val c = now.clone() as Calendar
        c.add(Calendar.DAY_OF_YEAR, -back)
        "%02d-%02d".format(Locale.ROOT, c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    private fun money(v: Double) = "¥" + "%,.2f".format(Locale.ROOT, v)

    internal companion object {
        const val PAGE_SIZE = 50

        private val BASE = listOf(
            ShopProduct(1, "P-100231", "Vitamin C 1000mg (60 tablets)", "Effervescent vitamin C for daily immune support. One tablet a day dissolved in water.", "¥39.00", 120, ProductKind.VITAMIN),
            ShopProduct(2, "P-100232", "Vitamin D3 2000IU (90 capsules)", "Softgel vitamin D3 for bones and teeth. Take one capsule with a meal.", "¥58.00", 64, ProductKind.VITAMIN),
            ShopProduct(3, "P-200114", "Digital thermometer", "Fast 10-second reading with fever alarm and memory of the last result.", "¥29.90", 35, ProductKind.DEVICE),
            ShopProduct(4, "P-200118", "Ear thermometer (infrared)", "One-second infrared ear reading, suitable for children and adults.", "¥129.00", 8, ProductKind.DEVICE),
            ShopProduct(5, "P-300401", "Face masks (50 pcs)", "Three-layer disposable masks, individually wrapped, with soft ear loops.", "¥19.90", 300, ProductKind.MASK),
            ShopProduct(6, "P-300405", "N95 face masks (10 pcs)", "N95 filtering masks with nose clip for a close fit.", "¥45.00", 0, ProductKind.MASK),
            ShopProduct(7, "P-200150", "Blood pressure monitor", "Upper-arm monitor with large display, two users and 120 memories each.", "¥199.00", 12, ProductKind.DEVICE),
            ShopProduct(8, "P-400022", "Hand sanitizer 500ml", "75% alcohol gel that dries quickly without a sticky feel.", "¥15.80", 90, ProductKind.CARE),
            ShopProduct(9, "P-500310", "Ibuprofen 200mg (24 tablets)", "Pain and fever relief. Read the leaflet before use.", "¥12.50", 4, ProductKind.MEDICINE),
            ShopProduct(10, "P-100260", "Calcium + Vitamin D (100 tablets)", "Calcium with vitamin D3 for bone health. Two tablets a day.", "¥49.00", 40, ProductKind.VITAMIN),
        )

        /** Pack sizes for the example catalogue: 10 base products × 13 = 130 products, so lists run to several pages. */
        private val PACKS = listOf(2, 3, 4, 5, 6, 8, 10, 12, 15, 20, 24, 30)

        /** The base products plus "pack of n" variants (see [PACKS]). */
        val CATALOGUE: List<ShopProduct> = (BASE + PACKS.flatMapIndexed { i, n ->
            BASE.map { p ->
                val unit = p.price.removePrefix("¥").toDouble()
                p.copy(
                    id = p.id + (i + 1) * 100,
                    number = "${p.number}-$n",
                    name = "${p.name} × $n",
                    price = "¥" + String.format(java.util.Locale.US, "%.2f", unit * n * 0.95),
                    stock = p.stock / n,
                )
            }
        }).map { it.copy(variants = variantsFor(it)) }

        private const val HOUR = 3_600_000L
        const val OTHER_CLASS = 0L
        /** Example reasons a listing's sales were banned. */
        private val BAN_REASONS = listOf(
            "The product licence on file has expired. Upload a valid licence to lift the ban.",
            "The product photos do not match the approved product. Replace them and ask for a review.",
            "Buyers reported a price far above the approved price. Correct the price to lift the ban.",
            "The listing is missing the required health-product approval number.",
        )
        private val INVENTORY_REASONS = listOf(
            HistoryReason.REQUEST, HistoryReason.REQUEST, HistoryReason.REQUEST, HistoryReason.REQUEST,
            HistoryReason.PRODUCT_ADD, HistoryReason.CANCEL, HistoryReason.INVENTORY_UPGRADE, HistoryReason.SUMMATION, HistoryReason.ERROR,
        )
        private val PRICE_REASONS = listOf(HistoryReason.REQUEST, HistoryReason.REQUEST, HistoryReason.INVENTORY_UPGRADE, HistoryReason.ERROR)
        private val INVENTORY_NOTES = mapOf(
            HistoryReason.REQUEST to "Order shipped",
            HistoryReason.PRODUCT_ADD to "Stock received from supplier",
            HistoryReason.CANCEL to "Order cancelled, item returned",
            HistoryReason.INVENTORY_UPGRADE to "Inventory adjusted",
            HistoryReason.SUMMATION to "Monthly stock count",
            HistoryReason.ERROR to "Correction of a counting error",
        )
        private val PRICE_NOTES = mapOf(
            HistoryReason.REQUEST to "Price change requested",
            HistoryReason.PRODUCT_ADD to "Product added",
            HistoryReason.INVENTORY_UPGRADE to "New stock price",
            HistoryReason.ERROR to "Price correction",
        )

        /** Example approved listings: every catalogue product, with a status, price/stock gaps and sales. */
        val LISTINGS: List<Listing> = CATALOGUE.mapIndexed { i, p ->
            val r = Random(p.id)
            Listing(
                product = p,
                status = when (i % 9) { 7 -> ListingStatus.BANNED; 8 -> ListingStatus.TRASH; else -> ListingStatus.SELLING },
                price = if (i % 11 == 5) null else p.price,
                stock = when { i % 13 == 6 -> null; i % 6 == 2 -> 0; else -> p.stock },
                sales = r.nextInt(0, 400),
                approvedAt = approvedDate((i * 7) % 60),
                banReason = if (i % 9 == 7) BAN_REASONS[(i / 9) % BAN_REASONS.size] else null,
                inventoryId = "INV" + (8_100_000_000L + p.id * 7_919L + i).toString(),
            )
        }

        /** Example provinces, cities and districts. */
        private val REGIONS: List<Region> = listOf(
            Region("Beijing", "北京市", listOf(
                Region("Beijing", "北京市", listOf(
                    Region("Dongcheng", "东城区"), Region("Xicheng", "西城区"), Region("Chaoyang", "朝阳区"), Region("Haidian", "海淀区"),
                )),
            )),
            Region("Shanghai", "上海市", listOf(
                Region("Shanghai", "上海市", listOf(
                    Region("Huangpu", "黄浦区"), Region("Xuhui", "徐汇区"), Region("Jing'an", "静安区"), Region("Pudong", "浦东新区"),
                )),
            )),
            Region("Guangdong", "广东省", listOf(
                Region("Guangzhou", "广州市", listOf(Region("Tianhe", "天河区"), Region("Yuexiu", "越秀区"), Region("Haizhu", "海珠区"))),
                Region("Shenzhen", "深圳市", listOf(Region("Futian", "福田区"), Region("Nanshan", "南山区"), Region("Luohu", "罗湖区"))),
                Region("Dongguan", "东莞市", listOf(Region("Nancheng", "南城街道"), Region("Dongcheng", "东城街道"))),
            )),
            Region("Zhejiang", "浙江省", listOf(
                Region("Hangzhou", "杭州市", listOf(Region("Shangcheng", "上城区"), Region("Xihu", "西湖区"), Region("Binjiang", "滨江区"))),
                Region("Ningbo", "宁波市", listOf(Region("Haishu", "海曙区"), Region("Yinzhou", "鄞州区"))),
            )),
            Region("Jiangsu", "江苏省", listOf(
                Region("Nanjing", "南京市", listOf(Region("Xuanwu", "玄武区"), Region("Gulou", "鼓楼区"), Region("Jianye", "建邺区"))),
                Region("Suzhou", "苏州市", listOf(Region("Gusu", "姑苏区"), Region("Wuzhong", "吴中区"), Region("Industrial Park", "工业园区"))),
            )),
            Region("Sichuan", "四川省", listOf(
                Region("Chengdu", "成都市", listOf(Region("Jinjiang", "锦江区"), Region("Wuhou", "武侯区"), Region("Qingyang", "青羊区"))),
            )),
        )

        /** Example photography requests. */
        val PHOTO_REQUESTS: List<PhotoRequest> = listOf(
            PhotoStatus.SUBMITTED to ProductKind.VITAMIN,
            PhotoStatus.SUBMITTED to ProductKind.MEDICINE,
            PhotoStatus.ACCEPTED to ProductKind.DEVICE,
            PhotoStatus.ACCEPTED to ProductKind.CARE,
            PhotoStatus.PROGRESSING to ProductKind.MASK,
            PhotoStatus.PROGRESSING to ProductKind.VITAMIN,
        ).mapIndexed { i, (status, kind) ->
            PhotoRequest(
                id = 700_001L + i,
                number = "PH-${700_001 + i}",
                status = status,
                kind = kind,
                requestedAt = approvedDate(2 + i * 3),
                expectedDate = if (i % 3 == 1) null else approvedDate(-(3 + i)),
                contact = "1990000" + (1001 + i * 37),
                note = if (i % 3 == 0) "Please show the label on the front clearly." else "",
                productCount = 3 + i * 2,
                quantity = 10 + i * 6,
                address = listOf("Guangdong / Shenzhen / Nanshan", "Zhejiang / Hangzhou / Xihu", "Beijing / Beijing / Haidian")[i % 3],
            )
        }

        /**
         * Example Lowest-price management products: every priced listing outside Trash, most with a minimum price;
         * some have a change request.
         */
        val LOWEST_PRICE_ITEMS: List<LowestPriceItem> = LISTINGS.filter { it.price != null && it.status != ListingStatus.TRASH }
            .mapIndexed { i, l ->
                val price = l.price!!.removePrefix("¥").toDouble()
                val factor = listOf(0.82, 0.9, 0.95, 0.88, 0.93, 0.85, 0.97, 0.91, 0.8, 0.94)[i % 10]
                val min = if (i % 7 == 3) null else kotlin.math.round(price * factor * 10) / 10
                val request = when (i % 6) {
                    1 -> PriceRequest(kotlin.math.round(price * 0.86 * 10) / 10, PriceRequestStatus.SUBMITTED, approvedDate(i % 20),
                        reason = if (i % 12 == 1) "Other shops sell this product for less. We want to stay competitive." else "")
                    4 -> PriceRequest(kotlin.math.round(price * 0.6 * 10) / 10, PriceRequestStatus.REJECTED, approvedDate(3 + i % 15),
                        "The minimum price is too far below the selling price. Set it at 70% of the price or more.")
                    else -> null
                }
                LowestPriceItem(l.product, price, min, l.stock, request)
            }

        /** Example reasons a product was rejected in review. */
        private val REJECT_REASONS = listOf(
            "The approval number does not match the product. Check it and submit again.",
            "The main photo is blurred. Upload a clear photo of the product and its box.",
            "The description makes medical claims that are not allowed. Remove them and submit again.",
        )

        /** Example products under review: 26 catalogue products spread over the review statuses. */
        val SUBMISSIONS: List<Submission> = CATALOGUE.filterIndexed { i, _ -> i % 3 != 1 }.take(26).mapIndexed { i, p ->
            val status = when (i % 8) {
                0, 4 -> ReviewStatus.DRAFT
                1 -> ReviewStatus.UPDATING
                2, 5 -> ReviewStatus.REVIEWING
                3, 6 -> ReviewStatus.REJECTED
                else -> ReviewStatus.TRASH
            }
            Submission(
                product = p,
                status = status,
                price = if (status == ReviewStatus.DRAFT && i % 3 == 0) null else p.price,
                stock = if (status == ReviewStatus.DRAFT && i % 5 == 4) null else p.stock,
                submittedAt = approvedDate((i * 3) % 30),
                rejectReason = if (status == ReviewStatus.REJECTED) REJECT_REASONS[i % REJECT_REASONS.size] else null,
                scheduledShipment = i % 4 == 1 || i % 7 == 3,
            )
        }

        /** yyyy-MM-dd for [daysAgo] days before 2026-12-12 (Calendar keeps API 23 support). */
        private fun approvedDate(daysAgo: Int): String {
            val c = java.util.Calendar.getInstance().apply {
                clear()
                set(2026, java.util.Calendar.DECEMBER, 12)
                add(java.util.Calendar.DAY_OF_MONTH, -daysAgo)
            }
            return String.format(java.util.Locale.US, "%04d-%02d-%02d",
                c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
        }

        /** Example options per kind of product: (spec, price factor, swatch colour). */
        private fun variantsFor(p: ShopProduct): List<ProductVariant> {
            val options: List<Triple<String, Double, Long?>> = when (p.kind) {
                ProductKind.VITAMIN -> listOf(
                    Triple("Orange · Regular", 1.0, 0xFFFFE0B2), Triple("Lemon · Regular", 1.0, 0xFFFFF9C4),
                    Triple("Orange · Large", 1.8, 0xFFFFE0B2),
                )
                ProductKind.DEVICE -> listOf(
                    Triple("White", 1.0, 0xFFF1F3F5), Triple("Blue", 1.0, 0xFFD0E2FF), Triple("Pink", 1.05, 0xFFFFD6E0),
                )
                ProductKind.MASK -> listOf(
                    Triple("Blue · S", 1.0, 0xFFD0E2FF), Triple("Blue · M", 1.0, 0xFFD0E2FF),
                    Triple("Black · M", 1.1, 0xFFCED4DA), Triple("Black · L", 1.1, 0xFFCED4DA),
                )
                ProductKind.CARE -> listOf(Triple("250 ml", 0.6, null), Triple("500 ml", 1.0, null), Triple("1 L", 1.8, null))
                ProductKind.MEDICINE -> listOf(Triple("Box of 24", 1.0, null), Triple("Box of 48", 1.8, null))
            }
            val unit = p.price.removePrefix("¥").toDouble()
            return options.mapIndexed { i, (spec, factor, swatch) ->
                ProductVariant(
                    id = p.id * 10 + i,
                    spec = spec,
                    price = "¥" + String.format(java.util.Locale.US, "%.2f", unit * factor),
                    stock = maxOf(0, p.stock / options.size - i),
                    swatch = swatch,
                )
            }
        }

        val EXAMPLE = ShopOverview(
            info = ShopInfo(
                name = "Green Cross Pharmacy",
                owner = "Example Owner",
                phone = "19900000000",
                address = "No. 1 Example Road, Example City",
                hours = "08:00 – 22:00",
                rating = "4.8",
                productsPermitted = 100,
                productsCurrent = 86,
                productsInUse = true,
                lowStock = 5,
                outOfStock = 2,
                visitorsWired = 112,
                visitorsMobile = 152,
            ),
            balance = "¥12,480.50",
            questions = listOf(
                ProductQuestion(1, QuestionStatus.PENDING, "Li Na", 34, "2026-12-13 10:42", "Vitamin C 1000mg",
                    "Hello, can children take this? My son is 8 years old and catches colds often in winter. " +
                        "If he can, how many tablets a day, and should he take it before or after meals?"),
                ProductQuestion(2, QuestionStatus.DISCUSSING, "Wang Wei", 52, "2026-12-13 09:15", "Digital thermometer",
                    "Does the thermometer come with a battery, and how long does it last? I would also like to know " +
                        "whether it can switch between Celsius and Fahrenheit."),
                ProductQuestion(3, QuestionStatus.ACCEPTED, "Zhang Min", 27, "2026-12-12 18:03", "Face masks (50 pcs)",
                    "Are these masks individually wrapped? I need them for travel and want to keep them clean in my bag."),
                ProductQuestion(4, QuestionStatus.RESOLVED, "Chen Jie", 41, "2026-12-11 14:27", "Blood pressure monitor",
                    "Thanks for the reply about the cuff size. I ordered the large cuff and it fits well."),
            ),
        )
    }
}

private fun formatYuan(v: Double) = "¥" + String.format(java.util.Locale.US, "%.2f", v)
