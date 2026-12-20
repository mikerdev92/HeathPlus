package com.healthplus.store.store

import com.fasterxml.jackson.databind.JsonNode
import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.common.validation.Patterns
import com.healthplus.kit.Caller
import com.healthplus.kit.pageRequest
import com.healthplus.store.clients.CatalogProduct
import com.healthplus.store.clients.CatalogVariant
import com.healthplus.store.clients.PlaceAddress
import com.healthplus.store.clients.PlaceGroup
import com.healthplus.store.clients.PlaceLine
import com.healthplus.store.clients.PlaceOrdersRequest
import com.healthplus.store.geo.Locations
import com.healthplus.store.outbox.Outbox
import com.healthplus.store.support.DeliveryMethod
import com.healthplus.store.support.PaymentMethod
import com.healthplus.store.support.ProductKind
import com.healthplus.store.support.Sources
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import javax.validation.constraints.Max
import javax.validation.constraints.Min
import javax.validation.constraints.NotBlank
import javax.validation.constraints.NotNull
import javax.validation.constraints.Pattern
import javax.validation.constraints.Size

// ---- Views (android data/remote/shop/StoreApi.kt; unchanged by the move out of shops-service) ----

/** Who the caller is in the store: every app user is a buyer (Normal user); [hasShop] when they also own a shop. */
data class StoreMeView(
    val userId: Long,
    val hasShop: Boolean,
    val shopName: String?,
    val shopStatus: String?,
    val cartCount: Long,
    val favoriteCount: Long,
    val addressCount: Long,
    /** Order count per My orders tab (order-service's; empty when it could not be counted right now). */
    val orderCounts: Map<String, Long>,
    /** Shops the user works for ("To my role page"); null when it could not be checked right now. */
    val roles: List<JsonNode>? = null,
    /** Shops the user consigns goods to ("To my consignor page"); null when it could not be checked right now. */
    val consignments: List<JsonNode>? = null,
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

/**
 * The store for app users with the Normal user role: browse what open shops sell, keep a cart, favourites and delivery
 * addresses, and check out (order-service makes one order per shop and takes the stock). The products, shops, ratings
 * and orders it shows belong to the other services ([Sources]).
 */
@Service
class StoreService(
    private val cart: CartItemRepository,
    private val addresses: BuyerAddressRepository,
    private val favorites: FavoriteRepository,
    private val sources: Sources,
    private val outbox: Outbox,
    private val clock: Clock,
) {
    // ---- Me ----

    @Transactional(readOnly = true)
    fun me(caller: Caller): StoreMeView {
        val userId = caller.requireUser()
        val shop = sources.ownShop(userId)?.takeIf { it.status != "CLOSED" }
        return StoreMeView(
            userId, shop != null, shop?.name, shop?.status,
            cart.countByUserId(userId), favorites.countByUserId(userId), addresses.countByUserId(userId), sources.orderCounts(userId),
            sources.staffRoles(userId), sources.consignments(userId),
        )
    }

    // ---- Products ----

    @Transactional(readOnly = true)
    fun products(caller: Caller, q: String?, kind: ProductKind?, shopId: Long?, sort: StoreSort, page: Int, size: Int): PageResult<StoreProductView> {
        val userId = caller.requireUser()
        val result = sources.search(sources.openShopIds(), q, kind, shopId, sort.name, page, size)
        return PageResult(views(userId, result.items()), result.total(), result.page(), result.size())
    }

    @Transactional(readOnly = true)
    fun product(caller: Caller, id: Long): StoreProductDetailView {
        val userId = caller.requireUser()
        val p = sources.products(listOf(id))[id]?.takeIf { sellable(it) } ?: throw ApiException.notFound("Product")
        val own = sources.ownShop(userId)?.id == p.shopId
        return detail(userId, p, own)
    }

    /**
     * Preview: the shop's own listing as customers see it in the store, whatever its state (it cannot be bought from
     * here). It needs a price, as the store shows one.
     */
    @Transactional(readOnly = true)
    fun preview(caller: Caller, shopId: Long, id: Long): StoreProductDetailView {
        val userId = caller.requireUser()
        val p = sources.products(listOf(id))[id]?.takeIf { it.shopId == shopId && it.listingStatus != null } ?: throw ApiException.notFound("Listing")
        if (p.price == null) throw ApiException.conflict("NO_PRICE", "Set a price before previewing the product")
        return detail(userId, p, true)
    }

    private fun detail(userId: Long, p: CatalogProduct, own: Boolean): StoreProductDetailView {
        val view = views(userId, listOf(p), sellableOnly = false).first()
        val reviews = sources.latestReviews(p.id).map { ReviewView(maskName(it.userName), it.rating, it.content, it.createdAt) }
        return StoreProductDetailView(
            view, p.description, p.additionalInfo, p.minBuyCount.coerceAtLeast(1),
            p.variants.map { VariantView(it.id, it.spec, it.price ?: p.price!!, variantStock(p, it.stock)) }, reviews, own,
            p.hints, p.images.ifEmpty { listOfNotNull(p.imageUrl) },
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
        val line = cart.findByUserIdAndProductIdAndVariantId(userId, p.id, variantKey)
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
            val p = sources.products(listOf(line.productId))[line.productId]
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
        outbox.addressesChanged(userId)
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
        outbox.addressesChanged(userId)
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
        outbox.addressesChanged(userId)
    }

    // ---- Favorites ----

    @Transactional(readOnly = true)
    fun favorites(caller: Caller, page: Int, size: Int): PageResult<StoreProductView> {
        val userId = caller.requireUser()
        val result = favorites.findByUserId(userId, pageRequest(page, size, Sort.by(Sort.Direction.DESC, "createdAt")))
        val byId = sources.products(result.content.map { it.productId })
        // A favourite whose product is no longer sold still shows (with its last price), so it can be removed.
        val items = result.content.mapNotNull { byId[it.productId] }
        return PageResult(views(userId, items, sellableOnly = false), result.totalElements, result.number + 1, result.size)
    }

    @Transactional
    fun setFavorite(caller: Caller, productId: Long, on: Boolean): Boolean {
        val userId = caller.requireUser()
        val exists = favorites.existsByUserIdAndProductId(userId, productId)
        if (on && !exists) {
            sources.products(listOf(productId))[productId]?.takeIf { sellable(it) } ?: throw ApiException.notFound("Product")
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

    /**
     * Places one order per shop for the lines (or the cart's selected lines): order-service makes the orders and takes
     * the stock (all or nothing); the ordered lines then leave the cart. Returns the orders as My orders shows them.
     */
    @Transactional
    fun placeOrders(caller: Caller, req: PlaceOrderRequest): List<JsonNode> {
        val userId = caller.requireUser()
        val address = addresses.findByIdAndUserId(req.addressId!!, userId) ?: throw ApiException.badRequest("NO_ADDRESS", "Choose a delivery address")
        val fromCart = req.items.isEmpty()
        val groups = groups(userId, req.items)
        val names = sources.shops(groups.keys)
        val placed = sources.place(
            PlaceOrdersRequest(
                userId, caller.rolesHeader, sources.buyerName(userId),
                PlaceAddress(address.name, address.phone, address.address, address.country, address.province, address.city, address.district, address.building),
                req.deliveryMethod!!.name, req.paymentMethod!!.name, req.note?.trim()?.ifEmpty { null },
                groups.map { (shopId, lines) ->
                    PlaceGroup(shopId, names[shopId]?.name.orEmpty(), lines.map { l ->
                        PlaceLine(
                            l.product.id, l.variant?.id, l.product.productNo, (l.product.name + (l.spec?.let { " ($it)" } ?: "")).take(200),
                            l.product.kind, l.inventoryId, l.quantity, l.unitPrice,
                        )
                    })
                },
            ),
        )
        if (fromCart) {
            val ordered = groups.values.flatten().map { it.cartLineId }.toSet()
            cart.findByUserIdOrderByUpdatedAtDescIdDesc(userId).filter { it.id in ordered }.forEach { cart.delete(it) }
        }
        return placed
    }

    // ---- helpers ----

    private class Line(val cartLineId: Long?, val product: CatalogProduct, val variant: CatalogVariant?, val quantity: Int) {
        val spec: String? get() = variant?.spec
        val unitPrice: BigDecimal get() = variant?.price ?: product.price!!
        val inventoryId: String get() = variant?.inventoryId?.takeIf { it.isNotBlank() } ?: product.inventoryId
    }

    /** Lines by shop, checked: sellable in an open shop, not the caller's own shop, enough stock, at least the minimum count. */
    private fun groups(userId: Long, items: List<LineRequest>): Map<Long, List<Line>> {
        val wanted: List<Triple<Long?, Long, Pair<Long?, Int>>> = if (items.isEmpty()) {
            cart.findByUserIdOrderByUpdatedAtDescIdDesc(userId).filter { it.selected }.map { Triple(it.id, it.productId, (it.variantId.takeIf { v -> v != 0L }) to it.quantity) }
        } else {
            items.map { Triple(null, it.productId!!, it.variantId to it.quantity) }
        }
        if (wanted.isEmpty()) throw ApiException.badRequest("NOTHING_TO_ORDER", "Choose at least one product")
        if (wanted.size > MAX_CART_LINES) throw ApiException.badRequest("TOO_MANY_ITEMS", "At most $MAX_CART_LINES products in one checkout")
        val byId = sources.products(wanted.map { it.second })
        val shops = sources.shops(byId.values.map { it.shopId })
        val ownShopId = sources.ownShop(userId)?.id
        val lines = wanted.map { (cartId, productId, vq) ->
            val p = byId[productId]?.takeIf { sellable(it) && shops[it.shopId]?.open == true }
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
        val names = sources.shops(groups.keys)
        val views = groups.map { (shopId, lines) ->
            val subtotal = lines.fold(BigDecimal.ZERO) { acc, l -> acc + l.unitPrice.times(l.quantity) }
            val fee = deliveryFee(method, subtotal)
            QuoteGroupView(
                shopId, names[shopId]?.name.orEmpty(),
                lines.map { QuoteLineView(it.product.id, it.variant?.id, it.product.name, it.product.kindOf(), it.spec, it.product.imageUrl, it.unitPrice, it.quantity) },
                subtotal, fee, subtotal + fee,
            )
        }
        val subtotal = views.fold(BigDecimal.ZERO) { a, g -> a + g.subtotal }
        val fee = views.fold(BigDecimal.ZERO) { a, g -> a + g.deliveryFee }
        return QuoteView(views, groups.values.flatten().sumOf { it.quantity }, subtotal, fee, subtotal + fee)
    }

    private fun cartView(userId: Long): CartView {
        val rows = cart.findByUserIdOrderByUpdatedAtDescIdDesc(userId)
        val byId = sources.products(rows.map { it.productId })
        val shops = sources.shops(byId.values.map { it.shopId })
        val lines = rows.mapNotNull { row ->
            val p = byId[row.productId] ?: return@mapNotNull null
            val v = p.variants.firstOrNull { it.id == row.variantId }
            val variantGone = row.variantId != 0L && v == null
            val shopOpen = shops[p.shopId]?.open == true
            val available = sellable(p) && shopOpen && !variantGone
            CartLineView(
                row.id!!, p.id, v?.id, p.shopId, shops[p.shopId]?.name.orEmpty(), p.name, p.kindOf(), p.imageUrl, v?.spec,
                v?.price ?: p.price ?: BigDecimal.ZERO, row.quantity, if (available) variantStock(p, v?.stock) else 0, available, row.selected && available,
            )
        }
        val picked = lines.filter { it.selected }
        return CartView(lines, picked.sumOf { it.quantity }, picked.fold(BigDecimal.ZERO) { a, l -> a + l.unitPrice.times(l.quantity) })
    }

    private fun views(userId: Long, items: List<CatalogProduct>, sellableOnly: Boolean = true): List<StoreProductView> {
        if (items.isEmpty()) return emptyList()
        val ids = items.map { it.id }
        val names = sources.shops(items.map { it.shopId })
        val ratings = sources.ratings(ids)
        val favs = favorites.favoriteIds(userId, ids).toSet()
        return items.filter { !sellableOnly || sellable(it) }.map { p ->
            val prices = p.variants.mapNotNull { it.price } + listOfNotNull(p.price)
            StoreProductView(
                p.id, p.shopId, names[p.shopId]?.name.orEmpty(), p.name, p.kindOf(), p.imageUrl, prices.minOrNull() ?: BigDecimal.ZERO,
                if (sellable(p)) (p.stock ?: 0).coerceAtLeast(0) else 0, p.sales, ratings[p.id]?.average, ratings[p.id]?.total ?: 0, p.id in favs,
            )
        }
    }

    private fun sellable(p: CatalogProduct) = p.listingStatus == "SELLING" && p.price != null

    private fun CatalogProduct.kindOf(): ProductKind = ProductKind.valueOf(kind)

    private fun buyable(userId: Long, productId: Long): CatalogProduct {
        val p = sources.products(listOf(productId))[productId]?.takeIf { sellable(it) } ?: throw ApiException.notFound("Product")
        if (sources.shops(listOf(p.shopId))[p.shopId]?.open != true) throw ApiException.conflict("NOT_AVAILABLE", "This shop is not selling now")
        if (sources.ownShop(userId)?.id == p.shopId) throw ApiException.conflict("OWN_SHOP", "You cannot buy from your own shop")
        return p
    }

    /** The chosen option; a product with options needs one. */
    private fun variantOf(p: CatalogProduct, variantId: Long?): CatalogVariant? {
        if (p.variants.isEmpty()) return null
        val id = variantId ?: throw ApiException.badRequest("CHOOSE_OPTION", "Choose an option of ${p.name}")
        return p.variants.firstOrNull { it.id == id } ?: throw ApiException.conflict("NOT_AVAILABLE", "This option of ${p.name} is no longer sold")
    }

    /** An option's own stock when it has one, never more than the product's. */
    private fun variantStock(p: CatalogProduct, variantStock: Int?): Int {
        val product = (p.stock ?: 0).coerceAtLeast(0)
        return variantStock?.coerceAtLeast(0)?.coerceAtMost(product) ?: product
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
            Locations.require(country, province, city, district)
            a.country = country; a.province = province; a.city = city; a.district = district
        } else {
            Locations.inferChina(a.address)?.let { g ->
                a.country = g.country; a.province = g.province; a.city = g.city; a.district = g.district
            }
        }
    }

    private fun BuyerAddress.view() = AddressView(id!!, name, phone, address, country, province, city, district, building, isDefault)

    companion object {
        /** The buyer's delivery fee (order-service charges the same when it makes the order). */
        fun deliveryFee(method: DeliveryMethod, salesPrice: BigDecimal): BigDecimal = when (method) {
            DeliveryMethod.EXPRESS -> if (salesPrice >= BigDecimal(99)) BigDecimal.ZERO else BigDecimal("8.00")
            DeliveryMethod.SAME_DAY -> BigDecimal("15.00")
            DeliveryMethod.PICKUP -> BigDecimal.ZERO
        }

        const val MAX_CART_LINES = 50
        const val MAX_ADDRESSES = 20
    }
}
