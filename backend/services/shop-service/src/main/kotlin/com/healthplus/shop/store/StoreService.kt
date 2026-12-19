package com.healthplus.shop.store

import com.healthplus.shop.order.view as returnView
import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.common.validation.Patterns
import com.healthplus.shop.domain.DeliveryMethod
import com.healthplus.shop.domain.Feedback
import com.healthplus.shop.domain.FeedbackSource
import com.healthplus.shop.domain.FeedbackStatus
import com.healthplus.shop.domain.HistoryReason
import com.healthplus.shop.domain.ListingStatus
import com.healthplus.shop.domain.Order
import com.healthplus.shop.domain.OrderBadge
import com.healthplus.shop.domain.OrderEvent
import com.healthplus.shop.domain.OrderEventType
import com.healthplus.shop.domain.OrderItem
import com.healthplus.shop.domain.OrderRepository
import com.healthplus.shop.domain.OrderStatus
import com.healthplus.shop.domain.PaymentMethod
import com.healthplus.shop.domain.Product
import com.healthplus.shop.domain.ProductKind
import com.healthplus.shop.domain.ProductRepository
import com.healthplus.shop.domain.ScoreReason
import com.healthplus.shop.domain.Shop
import com.healthplus.shop.domain.ShopRepository
import com.healthplus.shop.domain.ShopStatus
import com.healthplus.shop.order.OrderService
import com.healthplus.shop.product.hintList
import com.healthplus.shop.score.ScoreService
import com.healthplus.shop.shop.UserClient
import com.healthplus.shop.support.Auditor
import com.healthplus.shop.support.Caller
import com.healthplus.shop.support.Queries
import com.healthplus.shop.support.SortBy
import com.healthplus.shop.support.Where
import com.healthplus.shop.support.containsAny
import com.healthplus.shop.support.pageRequest
import com.healthplus.shop.support.toResult
import org.slf4j.LoggerFactory
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ThreadLocalRandom
import javax.persistence.criteria.Predicate
import javax.validation.constraints.Max
import javax.validation.constraints.Min
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Pattern
import javax.validation.constraints.Size

// ---- Views (android data/remote/shop/StoreApi.kt) ----

/** Who the caller is in the store: every app user is a buyer (Normal user); [hasShop] when they also own a shop. */
data class StoreMeView(
    val userId: Long,
    val hasShop: Boolean,
    val shopName: String?,
    val shopStatus: ShopStatus?,
    val cartCount: Long,
    val favoriteCount: Long,
    val addressCount: Long,
    /** Order count per [BuyerTab] (ALL excluded). */
    val orderCounts: Map<String, Long>,
    /** Shops the user works for ("To my role page"); null when it could not be checked right now. */
    val roles: List<com.healthplus.shop.staff.MembershipView>? = null,
    /** Shops the user consigns goods to ("To my consignor page"); null when it could not be checked right now. */
    val consignments: List<com.healthplus.shop.consign.ConsignorMembershipView>? = null,
)

data class StoreProductView(
    val id: Long,
    val shopId: Long,
    val shopName: String,
    val name: String,
    val kind: ProductKind,
    val imageUrl: String?,
    /** Lowest price over the product and its options. */
    val price: BigDecimal,
    val stock: Int,
    val sales: Int,
    val rating: Double?,
    val reviews: Long,
    val favorite: Boolean,
)

data class VariantView(val id: Long, val spec: String, val price: BigDecimal, val stock: Int)

data class ReviewView(val userName: String, val rating: Int, val content: String, val createdAt: Instant)

data class StoreProductDetailView(
    val product: StoreProductView,
    val description: String?,
    val additionalInfo: String?,
    val minBuyCount: Int,
    val variants: List<VariantView>,
    val latestReviews: List<ReviewView>,
    /** True when the product is in the caller's own shop (they cannot buy it). */
    val ownShop: Boolean,
    /** Hints the shop gives with the product. */
    val hints: List<String> = emptyList(),
    /** Gallery URLs, cover first. */
    val images: List<String> = emptyList(),
)

data class CartLineView(
    val id: Long,
    val productId: Long,
    val variantId: Long?,
    val shopId: Long,
    val shopName: String,
    val name: String,
    val kind: ProductKind,
    val imageUrl: String?,
    val spec: String?,
    val unitPrice: BigDecimal,
    val quantity: Int,
    val stock: Int,
    /** False when the product is no longer sold (or its option is gone): it cannot be checked out. */
    val available: Boolean,
    val selected: Boolean,
)

data class CartView(val lines: List<CartLineView>, val selectedCount: Int, val selectedTotal: BigDecimal)

data class AddressView(
    val id: Long, val name: String, val phone: String, val address: String,
    val country: String, val province: String?, val city: String?, val district: String?,
    val building: String?, val isDefault: Boolean,
)

data class QuoteGroupView(
    val shopId: Long,
    val shopName: String,
    val lines: List<QuoteLineView>,
    val subtotal: BigDecimal,
    val deliveryFee: BigDecimal,
    val total: BigDecimal,
)

data class QuoteLineView(val productId: Long, val variantId: Long?, val name: String, val kind: ProductKind, val spec: String?, val imageUrl: String?, val unitPrice: BigDecimal, val quantity: Int)

data class QuoteView(val groups: List<QuoteGroupView>, val itemCount: Int, val subtotal: BigDecimal, val deliveryFee: BigDecimal, val total: BigDecimal)

data class BuyerOrderItemView(
    val productId: Long?, val name: String, val kind: ProductKind, val quantity: Int, val unitPrice: BigDecimal, val price: BigDecimal,
    /** The order line (for a return request) and how many of it went back already. */
    val itemId: Long? = null, val returnedQuantity: Int = 0,
)

data class BuyerOrderEventView(val type: OrderEventType, val at: Instant, val note: String?)

data class BuyerOrderView(
    val id: Long,
    val number: String,
    val shopId: Long,
    val shopName: String,
    val tab: BuyerTab,
    val status: OrderStatus,
    val createdAt: Instant,
    val paid: Boolean,
    val paymentMethod: PaymentMethod,
    val deliveryMethod: DeliveryMethod,
    val deliveryRequestAt: Instant,
    val acceptedAt: Instant?,
    val arrivedAt: Instant?,
    val canceledAt: Instant?,
    val reviewedAt: Instant?,
    val contactName: String,
    val contactPhone: String,
    val address: String,
    val country: String = "China",
    val province: String? = null,
    val city: String? = null,
    val district: String? = null,
    val building: String?,
    val note: String?,
    val salesPrice: BigDecimal,
    val deliveryFee: BigDecimal,
    val total: BigDecimal,
    val itemCount: Int,
    val items: List<BuyerOrderItemView>,
    val canPay: Boolean,
    val canCancel: Boolean,
    val canConfirm: Boolean,
    val canReview: Boolean,
    /** Only in the detail view. */
    val history: List<BuyerOrderEventView>?,
    /** Detail view: a return can be asked for now (delivered, within 7 days, nothing waiting). */
    val canRequestReturn: Boolean = false,
    /** Detail view: the latest return request and what the shop decided. */
    val returnRequest: com.healthplus.shop.order.ReturnRequestView? = null,
    /** Refunded after delivery. */
    val refundedAmount: BigDecimal = BigDecimal.ZERO,
)

data class BuyerOrderPageView(val page: PageResult<BuyerOrderView>, val counts: Map<String, Long>)

/** The buyer's My orders tabs. */
enum class BuyerTab { ALL, TO_PAY, TO_SHIP, TO_RECEIVE, TO_REVIEW, COMPLETED, CANCELED }

enum class StoreSort { LATEST, SALES, PRICE_ASC, PRICE_DESC }

// ---- Requests ----

data class CartAddRequest(@field:NotNull val productId: Long?, val variantId: Long? = null, @field:Min(1) @field:Max(999) val quantity: Int = 1)

data class CartChangeRequest(@field:Min(1) @field:Max(999) val quantity: Int? = null, val selected: Boolean? = null)

data class CartSelectRequest(val selected: Boolean = true)

data class AddressRequest(
    @field:NotBlank @field:Size(max = 100) val name: String,
    @field:NotBlank @field:Pattern(regexp = Patterns.MOBILE, message = "must be 11 digits starting with 199 or 197") val phone: String,
    @field:NotBlank @field:Size(max = 300) val address: String,
    @field:Size(max = 80) val country: String? = null,
    @field:Size(max = 80) val province: String? = null,
    @field:Size(max = 80) val city: String? = null,
    @field:Size(max = 80) val district: String? = null,
    @field:Size(max = 200) val building: String? = null,
    val isDefault: Boolean = false,
)

data class LineRequest(@field:NotNull val productId: Long?, val variantId: Long? = null, @field:Min(1) @field:Max(999) val quantity: Int = 1)

data class QuoteRequest(
    /** Buy now: these lines. Empty: the cart's selected lines. */
    val items: List<LineRequest> = emptyList(),
    @field:NotNull val deliveryMethod: DeliveryMethod? = DeliveryMethod.EXPRESS,
)

data class PlaceOrderRequest(
    val items: List<LineRequest> = emptyList(),
    @field:NotNull val addressId: Long?,
    @field:NotNull val deliveryMethod: DeliveryMethod?,
    @field:NotNull val paymentMethod: PaymentMethod?,
    @field:Size(max = 500) val note: String? = null,
)

data class PayRequest(val method: PaymentMethod? = null)

data class BuyerCancelRequest(@field:Size(max = 500) val reason: String? = null)

data class ReviewRequest(
    @field:Min(1) @field:Max(5) val rating: Int = 5,
    @field:Min(1) @field:Max(5) val explainScore: Int = 5,
    @field:Min(1) @field:Max(5) val priceScore: Int = 5,
    @field:Min(1) @field:Max(5) val deliveryScore: Int = 5,
    @field:NotBlank @field:Size(max = 2000) val content: String,
)

/**
 * The store for app users with the Normal user role: browse what shops sell, keep a cart, favourites and delivery
 * addresses, place orders (one per shop), pay, cancel before the shop accepts, confirm receipt and review. Orders land
 * in the shop's Orders page like any other; reviews go to its Product feedback (after moderation).
 */
@Service
class StoreService(
    private val shops: ShopRepository,
    private val products: ProductRepository,
    private val orders: OrderRepository,
    private val cart: CartItemRepository,
    private val addresses: BuyerAddressRepository,
    private val favorites: FavoriteRepository,
    private val feedback: StoreFeedbackRepository,
    private val feedbackRows: com.healthplus.shop.domain.FeedbackRepository,
    private val catalog: com.healthplus.shop.catalog.ProductCatalog,
    private val orderService: OrderService,
    private val score: ScoreService,
    private val users: UserClient,
    private val queries: Queries,
    private val audit: Auditor,
    private val clock: Clock,
    private val memberships: com.healthplus.shop.staff.StaffDirectory,
    private val consignment: com.healthplus.shop.consign.ConsignmentService,
    private val returnRequests: com.healthplus.shop.order.ReturnRequestService,
    private val returnRows: com.healthplus.shop.order.ReturnRequestRepository,
    private val files: com.healthplus.shop.media.FileService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // ---- Me ----

    @Transactional(readOnly = true)
    fun me(caller: Caller): StoreMeView {
        val userId = caller.requireUser()
        val shop = shops.findByOwnerUserId(userId)?.takeIf { it.status != ShopStatus.CLOSED }
        return StoreMeView(
            userId, shop != null, shop?.name, shop?.status,
            cart.countByUserId(userId), favorites.countByUserId(userId), addresses.countByUserId(userId), orderCounts(userId),
            try { memberships.memberships(userId) } catch (e: Exception) { null },
            try { consignment.memberships(userId) } catch (e: Exception) { null },
        )
    }

    // ---- Products ----

    @Transactional(readOnly = true)
    fun products(caller: Caller, q: String?, kind: ProductKind?, shopId: Long?, sort: StoreSort, page: Int, size: Int): PageResult<StoreProductView> {
        val userId = caller.requireUser()
        val where: Where<Product> = { r, cq, cb ->
            val p = mutableListOf<Predicate>(
                cb.equal(r.get<ListingStatus>("listingStatus"), ListingStatus.SELLING),
                cb.isNotNull(r.get<BigDecimal>("price")),
            )
            // Only shops that are open: a subquery keeps the page query on products alone.
            val sub = cq.subquery(Long::class.javaObjectType)
            val s = sub.from(Shop::class.java)
            sub.select(s.get("id")).where(cb.equal(s.get<ShopStatus>("status"), ShopStatus.ACTIVE))
            p += r.get<Long>("shopId").`in`(sub)
            kind?.let { p += cb.equal(r.get<ProductKind>("kind"), it) }
            shopId?.let { p += cb.equal(r.get<Long>("shopId"), it) }
            q?.takeIf { it.isNotBlank() }?.let { p += cb.containsAny(r, it, "name", "productNo", "searchWords") }
            p
        }
        val order = when (sort) {
            StoreSort.LATEST -> listOf(SortBy("approvedAt", false, nullsLast = true))
            StoreSort.SALES -> listOf(SortBy("sales", false))
            StoreSort.PRICE_ASC -> listOf(SortBy("price", true))
            StoreSort.PRICE_DESC -> listOf(SortBy("price", false))
        } + SortBy("id", false)
        val result = queries.page(Product::class.java, where, order, pageRequest(page, size))
        val views = views(userId, result.content)
        return PageResult(views, result.totalElements, result.number + 1, result.size)
    }

    @Transactional(readOnly = true)
    fun product(caller: Caller, id: Long): StoreProductDetailView {
        val userId = caller.requireUser()
        val p = products.findWithVariants(listOf(id)).firstOrNull()?.takeIf { sellable(it) } ?: throw ApiException.notFound("Product")
        val view = views(userId, listOf(p)).first()
        val reviews = feedback.latest(id, PageRequest.of(0, 3)).map { ReviewView(maskName(it.userName), it.rating, it.content, it.createdAt) }
        val own = shops.findByOwnerUserId(userId)?.id == p.shopId
        return StoreProductDetailView(
            view, p.description, p.additionalInfo, p.minBuyCount.coerceAtLeast(1),
            p.variants.map { VariantView(it.id!!, it.spec, it.price ?: p.price!!, variantStock(p, it.stock)) }, reviews, own,
            p.hintList(), files.imagesOf(id).ifEmpty { listOfNotNull(p.imageUrl) },
        )
    }

    /**
     * Preview: the shop's own listing as customers see it in the store, whatever its state (it cannot be bought from
     * here). It needs a price, as the store shows one.
     */
    @Transactional(readOnly = true)
    fun preview(caller: Caller, shopId: Long, id: Long): StoreProductDetailView {
        val userId = caller.requireUser()
        val p = products.findWithVariants(listOf(id)).firstOrNull()?.takeIf { it.shopId == shopId && it.listingStatus != null }
            ?: throw ApiException.notFound("Listing")
        if (p.price == null) throw ApiException.conflict("NO_PRICE", "Set a price before previewing the product")
        val view = views(userId, listOf(p)).first()
        val reviews = feedback.latest(id, PageRequest.of(0, 3)).map { ReviewView(maskName(it.userName), it.rating, it.content, it.createdAt) }
        return StoreProductDetailView(
            view, p.description, p.additionalInfo, p.minBuyCount.coerceAtLeast(1),
            p.variants.map { VariantView(it.id!!, it.spec, it.price ?: p.price!!, variantStock(p, it.stock)) }, reviews, true, p.hintList(),
            files.imagesOf(id).ifEmpty { listOfNotNull(p.imageUrl) },
        )
    }

    // ---- Cart ----

    @Transactional(readOnly = true)
    fun cart(caller: Caller): CartView = cartView(caller.requireUser())

    @Transactional
    fun addToCart(caller: Caller, req: CartAddRequest): CartView {
        val userId = caller.requireUser()
        val p = buyable(userId, req.productId!!)
        val variant = variantOf(p, req.variantId)
        val variantKey = variant?.id ?: 0L
        val now = Instant.now(clock)
        val line = cart.findByUserIdAndProductIdAndVariantId(userId, p.id!!, variantKey)
        val quantity = ((line?.quantity ?: 0) + req.quantity).coerceAtMost(999)
        val stock = variantStock(p, variant?.stock)
        if (quantity > stock) throw ApiException.conflict("OUT_OF_STOCK", "Only $stock left in stock")
        if (line == null) {
            if (cart.countByUserId(userId) >= MAX_CART_LINES) throw ApiException.conflict("CART_FULL", "The cart can hold $MAX_CART_LINES products")
            cart.save(CartItem(userId, p.id, variantKey, quantity, true, now, now))
        } else {
            line.quantity = quantity
            line.selected = true
            line.updatedAt = now
        }
        return cartView(userId)
    }

    @Transactional
    fun changeCart(caller: Caller, id: Long, req: CartChangeRequest): CartView {
        val userId = caller.requireUser()
        val line = cart.findByIdAndUserId(id, userId) ?: throw ApiException.notFound("Cart item")
        req.quantity?.let { q ->
            val p = products.findWithVariants(listOf(line.productId)).firstOrNull()
            val stock = p?.let { variantStock(it, it.variants.firstOrNull { v -> v.id == line.variantId }?.stock) } ?: 0
            if (q > stock) throw ApiException.conflict("OUT_OF_STOCK", "Only $stock left in stock")
            line.quantity = q
        }
        req.selected?.let { line.selected = it }
        line.updatedAt = Instant.now(clock)
        return cartView(userId)
    }

    @Transactional
    fun selectAll(caller: Caller, selected: Boolean): CartView {
        val userId = caller.requireUser()
        cart.findByUserIdOrderByUpdatedAtDescIdDesc(userId).forEach { it.selected = selected }
        return cartView(userId)
    }

    @Transactional
    fun removeFromCart(caller: Caller, id: Long): CartView {
        val userId = caller.requireUser()
        cart.findByIdAndUserId(id, userId)?.let { cart.delete(it) }
        return cartView(userId)
    }

    // ---- Addresses ----

    @Transactional(readOnly = true)
    fun addresses(caller: Caller): List<AddressView> = addresses.findByUserIdOrderByIsDefaultDescUpdatedAtDesc(caller.requireUser()).map { it.view() }

    @Transactional
    fun addAddress(caller: Caller, req: AddressRequest): AddressView {
        val userId = caller.requireUser()
        if (addresses.countByUserId(userId) >= MAX_ADDRESSES) throw ApiException.conflict("TOO_MANY_ADDRESSES", "You can keep up to $MAX_ADDRESSES addresses")
        val now = Instant.now(clock)
        // The first address is the default.
        val first = addresses.countByUserId(userId) == 0L
        val a = addresses.save(
            BuyerAddress(
                userId, req.name.trim(), req.phone, req.address.trim(),
                building = req.building?.trim()?.ifEmpty { null },
                isDefault = req.isDefault || first, createdAt = now, updatedAt = now,
            ).also { applyLocation(it, req) },
        )
        if (a.isDefault) addresses.clearDefault(userId, a.id!!)
        return a.view()
    }

    @Transactional
    fun editAddress(caller: Caller, id: Long, req: AddressRequest): AddressView {
        val userId = caller.requireUser()
        val a = addresses.findByIdAndUserId(id, userId) ?: throw ApiException.notFound("Address")
        a.name = req.name.trim(); a.phone = req.phone; a.address = req.address.trim(); a.building = req.building?.trim()?.ifEmpty { null }
        applyLocation(a, req)
        if (req.isDefault) a.isDefault = true
        a.updatedAt = Instant.now(clock)
        if (a.isDefault) addresses.clearDefault(userId, a.id!!)
        return a.view()
    }

    @Transactional
    fun deleteAddress(caller: Caller, id: Long) {
        val userId = caller.requireUser()
        val a = addresses.findByIdAndUserId(id, userId) ?: return
        addresses.delete(a)
        addresses.flush()
        // Keep one default while any address is left.
        if (a.isDefault) addresses.findByUserIdOrderByIsDefaultDescUpdatedAtDesc(userId).firstOrNull()?.isDefault = true
    }

    // ---- Favorites ----

    @Transactional(readOnly = true)
    fun favorites(caller: Caller, page: Int, size: Int): PageResult<StoreProductView> {
        val userId = caller.requireUser()
        val result = favorites.findByUserId(userId, pageRequest(page, size, Sort.by(Sort.Direction.DESC, "createdAt")))
        val byId = products.findAllById(result.content.map { it.productId }).associateBy { it.id }
        // A favourite whose product is no longer sold still shows (with its last price), so it can be removed.
        val items = result.content.mapNotNull { byId[it.productId] }
        return PageResult(views(userId, items, sellableOnly = false), result.totalElements, result.number + 1, result.size)
    }

    @Transactional
    fun setFavorite(caller: Caller, productId: Long, on: Boolean): Boolean {
        val userId = caller.requireUser()
        val exists = favorites.existsByUserIdAndProductId(userId, productId)
        if (on && !exists) {
            products.findById(productId).orElse(null)?.takeIf { sellable(it) } ?: throw ApiException.notFound("Product")
            favorites.save(Favorite(userId, productId, Instant.now(clock)))
        } else if (!on && exists) {
            favorites.deleteById(FavoriteKey(userId, productId))
        }
        return on
    }

    // ---- Checkout ----

    @Transactional(readOnly = true)
    fun quote(caller: Caller, req: QuoteRequest): QuoteView {
        val userId = caller.requireUser()
        return quoteOf(groups(userId, req.items), req.deliveryMethod ?: DeliveryMethod.EXPRESS)
    }

    /** Places one order per shop for the lines (or the cart's selected lines); stock is taken at once. */
    @Transactional
    fun placeOrders(caller: Caller, req: PlaceOrderRequest): List<BuyerOrderView> {
        val userId = caller.requireUser()
        val address = addresses.findByIdAndUserId(req.addressId!!, userId) ?: throw ApiException.badRequest("NO_ADDRESS", "Choose a delivery address")
        val method = req.deliveryMethod!!
        val payment = req.paymentMethod!!
        val fromCart = req.items.isEmpty()
        val groups = groups(userId, req.items)
        val buyerName = buyerName(userId)
        val now = Instant.now(clock)
        val shopNames = shops.findAllById(groups.keys).associate { it.id!! to it.name }
        val placed = groups.map { (shopId, lines) ->
            val sales = lines.fold(BigDecimal.ZERO) { acc, l -> acc + l.unitPrice.times(l.quantity) }
            val firstOrder = queries.count(Order::class.java) { r, _, cb ->
                listOf(cb.equal(r.get<Long>("shopId"), shopId), cb.equal(r.get<Long>("buyerUserId"), userId))
            } == 0L
            val badges = buildSet {
                if (payment == PaymentMethod.CASH_ON_DELIVERY) add(OrderBadge.CASH_ON_DELIVERY)
                if (firstOrder) add(OrderBadge.FIRST_ORDER)
            }
            val o = Order(
                shopId = shopId, orderNo = newOrderNo(), status = OrderStatus.NOT_PROCESSED,
                clientName = buyerName, contactName = address.name, contactPhone = address.phone,
                address = address.address, country = address.country, province = address.province, city = address.city, district = address.district,
                building = address.building, additionalInfo = req.note?.trim()?.ifEmpty { null },
                paymentMethod = payment, paid = false, deliveryMethod = method, salesPrice = sales,
                deliveryFee = OrderService.deliveryFee(method, sales), itemCount = lines.sumOf { it.quantity },
                createdAt = now, updatedAt = now, deliveryRequestAt = now.plus(deliveryWindow(method)),
            )
            o.badgeSet = badges
            o.buyerUserId = userId
            lines.forEach { l ->
                o.items += OrderItem(l.product.id, l.product.productNo, (l.product.name + (l.spec?.let { " ($it)" } ?: "")).take(200), l.product.kind, l.inventoryId, l.quantity, l.unitPrice)
            }
            // Stock leaves the shop now (products-service; all lines or none); a cancel puts it back (OrderService.cancel).
            catalog.move(
                "order:${o.orderNo}:place", shopId, HistoryReason.REQUEST, "Order ${o.orderNo}",
                lines.map { l -> com.healthplus.shop.catalog.StockLine(l.product.id!!, l.variant?.id, -l.quantity, l.quantity) },
            )
            o.events += OrderEvent(OrderEventType.CREATED, null, now)
            val saved = orders.save(o)
            audit.record(caller, "STORE_ORDER_PLACE", "Order", saved.id, shopId, "${saved.orderNo} total=${saved.total}")
            saved
        }
        if (fromCart) {
            val ordered = groups.values.flatten().map { it.cartLineId }.toSet()
            cart.findByUserIdOrderByUpdatedAtDescIdDesc(userId).filter { it.id in ordered }.forEach { cart.delete(it) }
        }
        return placed.map { it.buyerView(shopNames[it.shopId].orEmpty(), withHistory = false) }
    }

    // ---- My orders ----

    @Transactional(readOnly = true)
    fun orders(caller: Caller, tab: BuyerTab, q: String?, page: Int, size: Int): BuyerOrderPageView {
        val userId = caller.requireUser()
        val where: Where<Order> = { r, cq, cb ->
            listOfNotNull(cb.equal(r.get<Long>("buyerUserId"), userId), q?.takeIf { it.isNotBlank() }?.let { cb.containsAny(r, it, "orderNo") }) +
                tabPredicates(tab, r, cb)
        }
        val result = queries.page(Order::class.java, where, listOf(SortBy("createdAt", false), SortBy("id", false)), pageRequest(page, size))
        val withItems = if (result.content.isEmpty()) emptyMap() else orders.findWithItems(result.content.map { it.id!! }).associateBy { it.id }
        val names = shops.findAllById(result.content.map { it.shopId }.toSet()).associate { it.id!! to it.name }
        return BuyerOrderPageView(result.toResult { (withItems[it.id] ?: it).buyerView(names[it.shopId].orEmpty(), withHistory = false) }, orderCounts(userId))
    }

    @Transactional(readOnly = true)
    fun order(caller: Caller, id: Long): BuyerOrderView {
        val o = mine(caller, id)
        return o.buyerView(shopName(o.shopId), withHistory = true)
    }

    /** Online payment (simulated: the app has no payment provider yet), only for unpaid online orders. */
    @Transactional
    fun pay(caller: Caller, id: Long, req: PayRequest): BuyerOrderView = change(caller, id, "STORE_ORDER_PAY") { o, now ->
        if (tabOf(o) != BuyerTab.TO_PAY) conflict("This order does not wait for payment")
        req.method?.takeIf { it != PaymentMethod.CASH_ON_DELIVERY }?.let { o.paymentMethod = it }
        o.paid = true
        o.status = OrderStatus.PAID
        o.events += OrderEvent(OrderEventType.PAID, null, now)
    }

    /** Cancel before the shop accepts: stock goes back, a paid order is refunded. */
    @Transactional
    fun cancel(caller: Caller, id: Long, reason: String?): BuyerOrderView {
        val o = mine(caller, id)
        if (!canCancel(o)) conflict("The shop has already accepted this order; contact the shop to cancel it")
        val note = listOfNotNull("Canceled by the buyer", reason?.trim()?.ifEmpty { null }).joinToString(": ")
        orderService.cancel(caller, o.shopId, id, note)
        if (o.paid) o.events += OrderEvent(OrderEventType.MESSAGE, "Payment refunded to the buyer", Instant.now(clock))
        return o.buyerView(shopName(o.shopId), withHistory = true)
    }

    /** Ask the shop to take products back; the shop approves (and refunds) or rejects. */
    @Transactional
    fun requestReturn(caller: Caller, id: Long, req: com.healthplus.shop.order.BuyerReturnRequest): BuyerOrderView {
        returnRequests.request(caller, id, req)
        val o = mine(caller, id)
        return o.buyerView(shopName(o.shopId), withHistory = true)
    }

    @Transactional
    fun withdrawReturn(caller: Caller, id: Long): BuyerOrderView {
        returnRequests.withdraw(caller, id)
        val o = mine(caller, id)
        return o.buyerView(shopName(o.shopId), withHistory = true)
    }

    /** Confirm receipt of a delivered order (the shop's delivery completes). */
    @Transactional
    fun confirmReceipt(caller: Caller, id: Long): BuyerOrderView {
        val o = mine(caller, id)
        if (tabOf(o) != BuyerTab.TO_RECEIVE) conflict("Only orders on their way can be confirmed")
        orderService.arrive(caller, o.shopId, id)
        return o.buyerView(shopName(o.shopId), withHistory = true)
    }

    /** One review per order: each product in it gets the review in the shop's Product feedback (after moderation). */
    @Transactional
    fun review(caller: Caller, id: Long, req: ReviewRequest): BuyerOrderView = change(caller, id, "STORE_ORDER_REVIEW") { o, now ->
        if (tabOf(o) != BuyerTab.TO_REVIEW) conflict("Only received orders that are not reviewed yet can be reviewed")
        val name = o.clientName
        o.items.forEach { item ->
            feedbackRows.save(
                Feedback(
                    shopId = o.shopId, source = FeedbackSource.PRODUCT, productId = item.productId, productNo = item.productNo,
                    productName = item.productName, kind = item.kind, orderNo = o.orderNo, userName = name, rating = req.rating,
                    explainScore = req.explainScore, priceScore = req.priceScore, deliveryScore = req.deliveryScore,
                    content = req.content.trim(), paidPrice = item.unitPrice.times(item.quantity), status = FeedbackStatus.UNDER_REVIEW, createdAt = now,
                ),
            )
        }
        o.reviewedAt = now
        score.record(o, ScoreReason.REVIEW, now)
    }

    // ---- helpers ----

    private class Line(val cartLineId: Long?, val product: Product, val variant: com.healthplus.shop.domain.ProductVariant?, val quantity: Int) {
        val spec: String? get() = variant?.spec
        val unitPrice: BigDecimal get() = variant?.price ?: product.price!!
        val inventoryId: String get() = variant?.inventoryId?.takeIf { it.isNotBlank() } ?: product.inventoryId
    }

    /** Lines by shop, checked: sellable, not the caller's own shop, enough stock, at least the minimum count. */
    private fun groups(userId: Long, items: List<LineRequest>): Map<Long, List<Line>> {
        val wanted: List<Triple<Long?, Long, Pair<Long?, Int>>> = if (items.isEmpty()) {
            cart.findByUserIdOrderByUpdatedAtDescIdDesc(userId).filter { it.selected }.map { Triple(it.id, it.productId, (it.variantId.takeIf { v -> v != 0L }) to it.quantity) }
        } else {
            items.map { Triple(null, it.productId!!, it.variantId to it.quantity) }
        }
        if (wanted.isEmpty()) throw ApiException.badRequest("NOTHING_TO_ORDER", "Choose at least one product")
        if (wanted.size > MAX_CART_LINES) throw ApiException.badRequest("TOO_MANY_ITEMS", "At most $MAX_CART_LINES products in one checkout")
        val byId = products.findWithVariants(wanted.map { it.second }.distinct()).associateBy { it.id }
        val ownShopId = shops.findByOwnerUserId(userId)?.id
        val lines = wanted.map { (cartId, productId, vq) ->
            val p = byId[productId]?.takeIf { sellable(it) }
                ?: throw ApiException.conflict("NOT_AVAILABLE", "A product in your order is no longer sold")
            if (p.shopId == ownShopId) throw ApiException.conflict("OWN_SHOP", "You cannot buy from your own shop")
            val v = variantOf(p, vq.first)
            val stock = variantStock(p, v?.stock)
            if (vq.second > stock) throw ApiException.conflict("OUT_OF_STOCK", "${p.name}: only $stock left in stock")
            if (vq.second < p.minBuyCount) throw ApiException.conflict("BELOW_MIN_COUNT", "${p.name}: buy at least ${p.minBuyCount}")
            Line(cartId, p, v, vq.second)
        }
        // The same product twice (e.g. two options) must still fit the product's stock.
        lines.groupBy { it.product.id }.forEach { (_, same) ->
            val p = same.first().product
            if (same.sumOf { it.quantity } > (p.stock ?: 0)) throw ApiException.conflict("OUT_OF_STOCK", "${p.name}: only ${p.stock ?: 0} left in stock")
        }
        return lines.groupBy { it.product.shopId }
    }

    private fun quoteOf(groups: Map<Long, List<Line>>, method: DeliveryMethod): QuoteView {
        val names = shops.findAllById(groups.keys).associate { it.id!! to it.name }
        val views = groups.map { (shopId, lines) ->
            val subtotal = lines.fold(BigDecimal.ZERO) { acc, l -> acc + l.unitPrice.times(l.quantity) }
            val fee = OrderService.deliveryFee(method, subtotal)
            QuoteGroupView(
                shopId, names[shopId].orEmpty(),
                lines.map { QuoteLineView(it.product.id!!, it.variant?.id, it.product.name, it.product.kind, it.spec, it.product.imageUrl, it.unitPrice, it.quantity) },
                subtotal, fee, subtotal + fee,
            )
        }
        val subtotal = views.fold(BigDecimal.ZERO) { a, g -> a + g.subtotal }
        val fee = views.fold(BigDecimal.ZERO) { a, g -> a + g.deliveryFee }
        return QuoteView(views, groups.values.flatten().sumOf { it.quantity }, subtotal, fee, subtotal + fee)
    }

    private fun cartView(userId: Long): CartView {
        val rows = cart.findByUserIdOrderByUpdatedAtDescIdDesc(userId)
        val byId = if (rows.isEmpty()) emptyMap() else products.findWithVariants(rows.map { it.productId }.distinct()).associateBy { it.id }
        val names = shops.findAllById(byId.values.map { it.shopId }.toSet()).associate { it.id!! to (it.name to it.status) }
        val lines = rows.mapNotNull { row ->
            val p = byId[row.productId] ?: return@mapNotNull null
            val v = p.variants.firstOrNull { it.id == row.variantId }
            val variantGone = row.variantId != 0L && v == null
            val shopOpen = names[p.shopId]?.second == ShopStatus.ACTIVE
            val available = sellable(p) && shopOpen && !variantGone
            CartLineView(
                row.id!!, p.id!!, v?.id, p.shopId, names[p.shopId]?.first.orEmpty(), p.name, p.kind, p.imageUrl, v?.spec,
                v?.price ?: p.price ?: BigDecimal.ZERO, row.quantity, if (available) variantStock(p, v?.stock) else 0, available, row.selected && available,
            )
        }
        val picked = lines.filter { it.selected }
        return CartView(lines, picked.sumOf { it.quantity }, picked.fold(BigDecimal.ZERO) { a, l -> a + l.unitPrice.times(l.quantity) })
    }

    private fun views(userId: Long, items: List<Product>, sellableOnly: Boolean = true): List<StoreProductView> {
        if (items.isEmpty()) return emptyList()
        val ids = items.map { it.id!! }
        val withVariants = products.findWithVariants(ids).associateBy { it.id }
        val names = shops.findAllById(items.map { it.shopId }.toSet()).associate { it.id!! to it.name }
        val ratings = feedback.ratings(ids).associateBy { it.productId }
        val favs = favorites.favoriteIds(userId, ids).toSet()
        return items.filter { !sellableOnly || sellable(it) }.map { p ->
            val full = withVariants[p.id] ?: p
            val prices = full.variants.mapNotNull { it.price } + listOfNotNull(full.price)
            StoreProductView(
                p.id!!, p.shopId, names[p.shopId].orEmpty(), p.name, p.kind, p.imageUrl, prices.minOrNull() ?: BigDecimal.ZERO,
                if (sellable(p)) (p.stock ?: 0).coerceAtLeast(0) else 0, p.sales, ratings[p.id]?.average, ratings[p.id]?.total ?: 0, p.id in favs,
            )
        }
    }

    private fun orderCounts(userId: Long): Map<String, Long> =
        BuyerTab.values().filter { it != BuyerTab.ALL }.associate { tab ->
            tab.name to queries.count(Order::class.java) { r, _, cb -> listOf(cb.equal(r.get<Long>("buyerUserId"), userId)) + tabPredicates(tab, r, cb) }
        }

    private fun tabPredicates(tab: BuyerTab, r: javax.persistence.criteria.Root<Order>, cb: javax.persistence.criteria.CriteriaBuilder): List<Predicate> {
        val status = r.get<OrderStatus>("status")
        val arrived = r.get<Instant>("arrivedAt")
        val reviewed = r.get<Instant>("reviewedAt")
        val unpaidOnline = cb.and(cb.equal(status, OrderStatus.NOT_PROCESSED), cb.isFalse(r.get<Boolean>("paid")), cb.notEqual(r.get<PaymentMethod>("paymentMethod"), PaymentMethod.CASH_ON_DELIVERY))
        return when (tab) {
            BuyerTab.ALL -> emptyList()
            BuyerTab.TO_PAY -> listOf(unpaidOnline)
            BuyerTab.TO_SHIP -> listOf(status.`in`(OrderStatus.NOT_PROCESSED, OrderStatus.PAID, OrderStatus.ACCEPTED, OrderStatus.REQUEST), cb.not(unpaidOnline))
            BuyerTab.TO_RECEIVE -> listOf(cb.equal(status, OrderStatus.PROGRESSING), cb.isNull(arrived))
            BuyerTab.TO_REVIEW -> listOf(cb.notEqual(status, OrderStatus.CANCELED), cb.isNotNull(arrived), cb.isNull(reviewed))
            BuyerTab.COMPLETED -> listOf(cb.notEqual(status, OrderStatus.CANCELED), cb.isNotNull(arrived), cb.isNotNull(reviewed))
            BuyerTab.CANCELED -> listOf(cb.equal(status, OrderStatus.CANCELED))
        }
    }

    private fun tabOf(o: Order): BuyerTab = when {
        o.status == OrderStatus.CANCELED -> BuyerTab.CANCELED
        o.arrivedAt != null -> if (o.reviewedAt == null) BuyerTab.TO_REVIEW else BuyerTab.COMPLETED
        o.status == OrderStatus.PROGRESSING -> BuyerTab.TO_RECEIVE
        o.status == OrderStatus.NOT_PROCESSED && !o.paid && o.paymentMethod != PaymentMethod.CASH_ON_DELIVERY -> BuyerTab.TO_PAY
        else -> BuyerTab.TO_SHIP
    }

    private fun canCancel(o: Order) = o.status in setOf(OrderStatus.NOT_PROCESSED, OrderStatus.PAID) && o.acceptedAt == null

    private fun Order.buyerView(shopName: String, withHistory: Boolean): BuyerOrderView {
        val tab = tabOf(this)
        val request = if (withHistory) returnRows.findFirstByOrderIdOrderByCreatedAtDescIdDesc(id!!) else null
        return BuyerOrderView(
            id!!, orderNo, shopId, shopName, tab, status, createdAt, paid, paymentMethod, deliveryMethod, deliveryRequestAt, acceptedAt,
            arrivedAt, canceledAt, reviewedAt, contactName, contactPhone, address, country, province, city, district, building, additionalInfo, salesPrice, deliveryFee, total, itemCount,
            items.map { BuyerOrderItemView(it.productId, it.productName, it.kind, it.quantity, it.unitPrice, it.unitPrice.times(it.quantity), it.id, it.returnedQuantity) },
            canPay = tab == BuyerTab.TO_PAY, canCancel = canCancel(this), canConfirm = tab == BuyerTab.TO_RECEIVE, canReview = tab == BuyerTab.TO_REVIEW,
            history = if (withHistory) events.map { BuyerOrderEventView(it.type, it.createdAt, it.note) } else null,
            canRequestReturn = withHistory && returnRequests.canRequest(this, Instant.now(clock)) && request?.status != com.healthplus.shop.order.ReturnRequestStatus.PENDING,
            returnRequest = request?.returnView(),
            refundedAmount = refundedAmount,
        )
    }

    private fun change(caller: Caller, id: Long, action: String, block: (Order, Instant) -> Unit): BuyerOrderView {
        val o = mine(caller, id)
        val now = Instant.now(clock)
        block(o, now)
        o.updatedAt = now
        audit.record(caller, action, "Order", id, o.shopId, o.status.name)
        return o.buyerView(shopName(o.shopId), withHistory = true)
    }

    private fun mine(caller: Caller, id: Long): Order {
        val userId = caller.requireUser()
        return orders.findById(id).orElse(null)?.takeIf { it.buyerUserId == userId } ?: throw ApiException.notFound("Order")
    }

    private fun shopName(id: Long) = shops.findById(id).map { it.name }.orElse("")

    private fun sellable(p: Product) = p.listingStatus == ListingStatus.SELLING && p.price != null

    private fun buyable(userId: Long, productId: Long): Product {
        val p = products.findWithVariants(listOf(productId)).firstOrNull()?.takeIf { sellable(it) } ?: throw ApiException.notFound("Product")
        if (shops.findById(p.shopId).map { it.status }.orElse(null) != ShopStatus.ACTIVE) throw ApiException.conflict("NOT_AVAILABLE", "This shop is not selling now")
        if (shops.findByOwnerUserId(userId)?.id == p.shopId) throw ApiException.conflict("OWN_SHOP", "You cannot buy from your own shop")
        return p
    }

    /** The chosen option; a product with options needs one. */
    private fun variantOf(p: Product, variantId: Long?): com.healthplus.shop.domain.ProductVariant? {
        if (p.variants.isEmpty()) return null
        val id = variantId ?: throw ApiException.badRequest("CHOOSE_OPTION", "Choose an option of ${p.name}")
        return p.variants.firstOrNull { it.id == id } ?: throw ApiException.conflict("NOT_AVAILABLE", "This option of ${p.name} is no longer sold")
    }

    /** An option's own stock when it has one, never more than the product's. */
    private fun variantStock(p: Product, variantStock: Int?): Int {
        val product = (p.stock ?: 0).coerceAtLeast(0)
        return variantStock?.coerceAtLeast(0)?.coerceAtMost(product) ?: product
    }

    private fun buyerName(userId: Long): String = try {
        users.get(userId).displayName?.takeIf { it.isNotBlank() } ?: "User $userId"
    } catch (e: Exception) {
        log.warn("user-service unavailable while placing an order for user {}: {}", userId, e.message)
        "User $userId"
    }.take(100)

    private fun newOrderNo(): String = "W" + Instant.now(clock).toEpochMilli() + ThreadLocalRandom.current().nextInt(100, 1000)

    private fun deliveryWindow(method: DeliveryMethod): Duration = when (method) {
        DeliveryMethod.SAME_DAY -> Duration.ofHours(6)
        DeliveryMethod.EXPRESS -> Duration.ofDays(2)
        DeliveryMethod.PICKUP -> Duration.ofDays(1)
    }

    /** Reviewers are shown as "D***n" to other buyers. */
    private fun maskName(name: String): String = when {
        name.length <= 1 -> "*"
        name.length == 2 -> "${name.first()}*"
        else -> "${name.first()}***${name.last()}"
    }

    private fun applyLocation(a: BuyerAddress, req: AddressRequest) {
        val country = req.country?.trim().orEmpty().ifEmpty { a.country }
        val province = req.province?.trim().orEmpty()
        val city = req.city?.trim().orEmpty()
        val district = req.district?.trim().orEmpty()
        if (province.isNotEmpty() && city.isNotEmpty() && district.isNotEmpty()) {
            com.healthplus.shop.geo.Locations.require(country, province, city, district)
            a.country = country; a.province = province; a.city = city; a.district = district
        } else {
            com.healthplus.shop.geo.Locations.inferChina(a.address)?.let { g ->
                a.country = g.country; a.province = g.province; a.city = g.city; a.district = g.district
            }
        }
    }

    private fun BuyerAddress.view() = AddressView(id!!, name, phone, address, country, province, city, district, building, isDefault)

    private fun conflict(message: String): Nothing = throw ApiException.conflict("INVALID_ORDER_STATE", message)

    companion object {
        const val MAX_CART_LINES = 50
        const val MAX_ADDRESSES = 20
    }
}
