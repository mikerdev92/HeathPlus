package com.healthplus.app.domain

/** Everything the Home dashboard shows for the signed-in user's shop. */
data class ShopOverview(
    val info: ShopInfo,
    /** Formatted, e.g. "¥12,480.50". */
    val balance: String,
    val questions: List<ProductQuestion>,
)

data class ShopInfo(
    val name: String,
    val owner: String,
    val phone: String,
    val address: String,
    val hours: String,
    val rating: String,
    /** Products: how many the shop may list, how many it lists now, and whether the listing is in use. */
    val productsPermitted: Int,
    val productsCurrent: Int,
    val productsInUse: Boolean,
    /** Stock status: products running low and products out of stock. */
    val lowStock: Int,
    val outOfStock: Int,
    /** Visitors today by connection type. */
    val visitorsWired: Int,
    val visitorsMobile: Int,
)

/** Order kinds shown as lines on the Order status chart (the checkboxes). */
enum class OrderSeries { SUBMITTED, COMPLETED, CANCELED }

/** Date ranges for the Order status and Sales status charts. */
enum class DateRange { TODAY, LAST_7_DAYS, THIS_WEEK, THIS_MONTH, LAST_30_DAYS }

/** One x-axis point of the chart: a time bucket and the order count per series. */
data class OrderChartPoint(val label: String, val counts: Map<OrderSeries, Int>)

/** Orders and products (items) for one series over the range. */
data class OrderTotals(val orders: Int, val products: Int)

/** Everything the Order status section shows for one [DateRange]. */
data class OrderStats(
    val range: DateRange,
    val points: List<OrderChartPoint>,
    val totals: Map<OrderSeries, OrderTotals>,
    /** Delivery fees charged, formatted. */
    val deliveryFee: String,
    /** Orders whose delivery fee is not yet paid (orders not completed). A count, not money. */
    val unpaidDeliveryOrders: Int,
    /** Orders shipped with free delivery. */
    val freeDeliveryOrders: Int,
)

/** One x-axis point of the Sales chart: a time bucket and the sales amount in it. */
data class SalesPoint(val label: String, val amount: Double)

/** Everything the Sales status section shows for one [DateRange]. */
data class SalesStats(
    val range: DateRange,
    val points: List<SalesPoint>,
    /** First and last day of the range, "yyyy-MM-dd". */
    val periodStart: String,
    val periodEnd: String,
    /** Turnover (流水): total sales amount in the period, formatted. */
    val turnover: String,
    val orders: Int,
)

/** Handling status of a customer's product question. */
enum class QuestionStatus { PENDING, ACCEPTED, DISCUSSING, RESOLVED }

/** A customer's message about a product ("Products ask"). */
data class ProductQuestion(
    val id: Long,
    val status: QuestionStatus,
    val userName: String,
    /** null when the asker's birthday is unknown. */
    val userAge: Int?,
    /** "yyyy-MM-dd HH:mm" */
    val askedAt: String,
    val product: String,
    /** The full message; the list shows a summary. */
    val content: String,
    /** The shop's reply (shown to every shopper on the product page); null while unanswered. */
    val answer: String? = null,
    /** "yyyy-MM-dd HH:mm" */
    val answeredAt: String? = null,
)

/** Product areas listed in the sidebar's Products bottom sheet. */
enum class ProductMenuItem { DUPLICATES, APPROVED, UNDER_REVIEW, PHOTOGRAPHY, LOWEST_PRICE }

/** Kind of product; picks the placeholder picture when a product has no image. */
enum class ProductKind { VITAMIN, DEVICE, MASK, CARE, MEDICINE }

/**
 * A product listed in the shop (e.g. a duplication search result).
 * [number] is the shop's product number; [price] is formatted; [imageUrl] is null when there is no photo.
 */
data class ShopProduct(
    val id: Long,
    val number: String,
    val name: String,
    val description: String,
    val price: String,
    val stock: Int,
    val kind: ProductKind,
    val imageUrl: String? = null,
    /** Gallery URLs, cover first. */
    val images: List<String> = emptyList(),
    /** The same product in other colours, sizes, etc. Each has its own price and stock. */
    val variants: List<ProductVariant> = emptyList(),
    val priceNumber: String = "",
    val approvalNumber: String = "",
    val priceApprovalDate: String = "",
)

/**
 * One option of a product (colour, size, flavour…). [spec] describes it, e.g. "Blue · M"; [price] is formatted;
 * [swatch] is an ARGB colour for the option's picture tint, or null.
 */
data class ProductVariant(
    val id: Long,
    val spec: String,
    val price: String,
    val stock: Int,
    val swatch: Long? = null,
    val imageUrl: String? = null,
    val inventoryId: String = "",
)

/** One option of a listing with its own price (yuan, null = no price) and inventory (null = none set). */
data class ListingVariant(val variant: ProductVariant, val price: Double?, val stock: Int?)

/**
 * A trash classification: listings in it that get no new inventory for [days] days are hidden (moved to Trash)
 * automatically, and shown again once inventory is added. [productCount] = listings using it.
 */
data class TrashClass(val id: Long, val name: String, val days: Int, val productCount: Int, val isOther: Boolean)

/** One page of a list. [page] counts from 1; [total] is the number of items over all pages. */
data class Page<T>(val items: List<T>, val page: Int, val totalPages: Int, val total: Int)

/** Where an approved product stands in the shop. */
enum class ListingStatus { SELLING, BANNED, TRASH }

/**
 * An approved product listing. [price] is formatted, or null when no price is set; [stock] is null when no
 * inventory is set (0 = out of stock). [approvedAt] is yyyy-MM-dd. [inventoryId] is the warehouse inventory id.
 */
data class Listing(
    val product: ShopProduct,
    val inventoryId: String,
    val status: ListingStatus,
    val price: String?,
    val stock: Int?,
    val sales: Int,
    val approvedAt: String,
    /** Why sales are banned (only for BANNED listings). */
    val banReason: String? = null,
    /** Featured (recommended) in the store. */
    val featured: Boolean = false,
    /** Hints customers see on the product. */
    val hints: List<String> = emptyList(),
    /** When the last edit was ("yyyy-MM-dd HH:mm"), while Reset can undo it; null = nothing to reset. */
    val resettableSince: String? = null,
    /** True while a price / inventory / edit / trash change waits for Administration Department approval. */
    val pending: Boolean = false,
    /** Gallery URLs, cover first. */
    val images: List<String> = emptyList(),
)

/** Sort orders for approved listings. */
enum class ListingSort { LATEST, SALES, PRICE, INVENTORY }

/** Filters for approved listings; a listing passes when it matches any ticked filter (none ticked = all). */
data class ListingFilter(val outOfStock: Boolean = false, val noInventory: Boolean = false, val noPrice: Boolean = false) {
    val active: Boolean get() = outOfStock || noInventory || noPrice
}

/** One page of listings plus how many listings each status tab holds (null key = All). */
data class ListingPage(val page: Page<Listing>, val counts: Map<ListingStatus?, Int>)

/** Why a listing's inventory or price changed (the History page's reason filter). */
enum class HistoryReason { REQUEST, PRODUCT_ADD, CANCEL, INVENTORY_UPGRADE, SUMMATION, ERROR }

/** Period filter of the History page. */
enum class HistoryPeriod { ALL, TODAY, THIS_WEEK, THIS_MONTH, LAST_30_DAYS }

/** One inventory change: from [before] (null = no inventory) to [after], at [at] (epoch millis). */
data class InventoryChange(
    val productId: Long,
    val before: Int?,
    val after: Int,
    val reason: HistoryReason,
    val note: String?,
    val at: Long,
) {
    val delta: Int get() = after - (before ?: 0)
}

/** One price change: from [before] (null = no price) to [after], in yuan. */
data class PriceChange(
    val productId: Long,
    val before: Double?,
    val after: Double,
    val reason: HistoryReason,
    val note: String?,
    val at: Long,
)

/**
 * Inventory history for the selected period and reason, newest first. Footer figures for the period:
 * units in from inbound (product add) and returns (cancel), units sold (request), and the current inventory.
 */
data class InventoryHistory(val entries: List<InventoryChange>, val inboundReturn: Int, val sale: Int, val current: Int?)

/** Price history, newest first. Footer figures for the period: rises, drops and the current price. */
data class PriceHistory(val entries: List<PriceChange>, val raised: Int, val lowered: Int, val current: String?)

/** Currency a listing is priced in. */
enum class Currency(val symbol: String) { RMB("¥"), USD("$") }

/**
 * Details of an approved listing shown on the Product Edit page (other than price and inventory, which live on
 * the listing). Dates are yyyy-MM-dd, empty when not set.
 */
data class ListingDetails(
    val currency: Currency,
    val priceNumber: String,
    val priceApprovalNumber: String,
    val priceApprovalDate: String,
    val additionalInfo: String,
    val recommended: Boolean,
    val noDuplication: Boolean,
    val collateralDate: String,
    val minBuyCount: Int,
    val searchQuery: String,
)

/** Where a product submitted for review stands (the Under review page's status tabs). */
enum class ReviewStatus { DRAFT, UPDATING, REVIEWING, REJECTED, TRASH }

/**
 * A product on the Under review page. [price] is formatted, or null when no price is set; [stock] is null when no
 * inventory is set. [submittedAt] is yyyy-MM-dd (the date it was saved or sent for review). [rejectReason] is only
 * set for REJECTED products.
 */
data class Submission(
    val product: ShopProduct,
    val status: ReviewStatus,
    val price: String?,
    val stock: Int?,
    val submittedAt: String,
    val rejectReason: String? = null,
    /** The product already has a shipment scheduled (the Filter sidebar's "Only items scheduled for shipment"). */
    val scheduledShipment: Boolean = false,
    val inventoryId: String = "",
)

/** One page of products under review plus how many each status tab holds (null key = All, which excludes Trash). */
data class SubmissionPage(val page: Page<Submission>, val counts: Map<ReviewStatus?, Int>)

/**
 * What the Create draft page collects. [price] is in [currency] (null = not set); [stock] null = not set yet.
 */
data class DraftInput(
    val name: String,
    val kind: ProductKind,
    val description: String,
    val currency: Currency,
    val price: Double?,
    val stock: Int?,
    val approvalNumber: String,
    val imageKey: String? = null,
    val imageUrl: String? = null,
    val imageKeys: List<String> = emptyList(),
    val imageUrls: List<String> = emptyList(),
    val variants: List<DraftVariantInput> = emptyList(),
    val priceNumber: String = "",
    val priceApprovalDate: String = "",
)

data class DraftVariantInput(
    val spec: String,
    val price: Double?,
    val stock: Int?,
    val imageKey: String? = null,
    val imageUrl: String? = null,
)

/** Where a photography request stands (the Photography page's tabs). */
enum class PhotoStatus { SUBMITTED, ACCEPTED, PROGRESSING }

/**
 * A request for a shoot at the shop. [requestedAt] and [expectedDate] are yyyy-MM-dd ([expectedDate] null = any
 * day). [productCount] is how many different products. [address] is "province / city / district"; [building] and
 * [way] say where exactly and how to get there. [contact] is the 11-digit mobile number for the shoot.
 * [photographerName] and [photographerPhone] are set by the Administration Department when it accepts the request
 * (empty before).
 */
data class PhotoRequest(
    val id: Long,
    val number: String,
    val status: PhotoStatus,
    val kind: ProductKind,
    val requestedAt: String,
    val expectedDate: String?,
    val contact: String,
    val note: String,
    val productCount: Int = 1,
    val quantity: Int = 1,
    val address: String = "",
    val building: String = "",
    val way: String = "",
    val photographerName: String = "",
    val photographerPhone: String = "",
)

/** A province, city or district for the shoot address; [children] are the next level down. */
data class Region(val en: String, val zh: String, val children: List<Region> = emptyList())

/** Where a request to change a product's minimum price stands. */
enum class PriceRequestStatus { SUBMITTED, REJECTED }

/**
 * A minimum price change request: the requested [price] in yuan, sent on [requestedAt] (yyyy-MM-dd), with the
 * shop's [reason] for it (blank = none given) and, when rejected, why.
 */
data class PriceRequest(
    val price: Double,
    val status: PriceRequestStatus,
    val requestedAt: String,
    val rejectReason: String? = null,
    val reason: String = "",
)

/**
 * A product on the Lowest-price management page: its selling [price], the [minPrice] it may not be sold below
 * (yuan, null = not set), its inventory and the latest change [request], if any.
 */
data class LowestPriceItem(
    val product: ShopProduct,
    val price: Double,
    val minPrice: Double?,
    val stock: Int?,
    val request: PriceRequest?,
)

/** Sort orders of the Lowest-price management page. */
enum class LowestPriceSort { LATEST, PRICE, MIN_PRICE }

/** One page of a Lowest-price management tab plus how many products each tab holds. */
data class LowestPricePage(val page: Page<LowestPriceItem>, val productCount: Int, val requestCount: Int)
