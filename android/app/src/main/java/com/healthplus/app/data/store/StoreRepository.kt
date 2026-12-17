package com.healthplus.app.data.store

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.remote.safeApiCall
import com.healthplus.app.data.remote.shop.AddressBodyDto
import com.healthplus.app.data.remote.shop.AddressDto
import com.healthplus.app.data.remote.shop.BuyerCancelDto
import com.healthplus.app.data.remote.shop.BuyerOrderDto
import com.healthplus.app.data.remote.shop.BuyerOrderPageDto
import com.healthplus.app.data.remote.shop.CartAddDto
import com.healthplus.app.data.remote.shop.CartChangeDto
import com.healthplus.app.data.remote.shop.CartDto
import com.healthplus.app.data.remote.shop.CartSelectDto
import com.healthplus.app.data.remote.shop.LineDto
import com.healthplus.app.data.remote.shop.PageDto
import com.healthplus.app.data.remote.shop.PayDto
import com.healthplus.app.data.remote.shop.PlaceOrderDto
import com.healthplus.app.data.remote.shop.QuoteBodyDto
import com.healthplus.app.data.remote.shop.QuoteDto
import com.healthplus.app.data.remote.shop.ReviewDto
import com.healthplus.app.data.remote.shop.StoreApi
import com.healthplus.app.data.remote.shop.StoreMeDto
import com.healthplus.app.data.remote.shop.StoreProductDetailDto
import com.healthplus.app.data.remote.shop.StoreProductDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import javax.inject.Inject
import javax.inject.Singleton

/** What to check out: one product now (Buy now), or the cart's selected lines when [line] is null. */
data class Checkout(val line: LineDto?)

/**
 * The store (Normal user role): products, cart, addresses, favourites and My orders. Reads go through [CachedCall]
 * (network first, the saved copy offline); writes go to the server and update [me] / [cart] for the badges.
 */
@Singleton
class StoreRepository @Inject constructor(private val api: StoreApi, private val cached: CachedCall) {
    private val _me = MutableStateFlow<StoreMeDto?>(null)
    /** Counts for My page and the sidebar (cart, favourites, My orders tabs). */
    val me: StateFlow<StoreMeDto?> = _me.asStateFlow()

    private val _cart = MutableStateFlow<CartDto?>(null)
    val cart: StateFlow<CartDto?> = _cart.asStateFlow()

    /** The address chosen on the Addresses page for the checkout in progress (null = the default one). */
    val checkoutAddressId = MutableStateFlow<Long?>(null)

    /** The store's view of the user; also records whether they own a shop ([AppMode.hasShop]). */
    suspend fun refreshMe(): Loaded<StoreMeDto> {
        val l = cached.get(KEY_ME, StoreMeDto.serializer()) { api.me() }
        l.data?.let {
            _me.value = it
            AppMode.hasShop = it.hasShop
            // Fresh from the server only: a saved copy may predate a change of role.
            if (!l.fromCache && it.roles != null) AppMode.role = it.roles.firstOrNull()
        }
        return l
    }

    /** Records that the user opened their role page (best effort; nothing depends on it). */
    suspend fun joinRole(shopId: Long) {
        safeApiCall { api.joinRole(shopId) }
    }

    suspend fun products(q: String?, kind: String?, sort: String, page: Int, size: Int = 20): Loaded<PageDto<StoreProductDto>> =
        cached.get("store.products.${q.orEmpty()}.${kind.orEmpty()}.$sort.$page.$size", PageDto.serializer(StoreProductDto.serializer())) {
            api.products(q?.takeIf { it.isNotBlank() }, kind, null, sort, page, size)
        }

    suspend fun product(id: Long): Loaded<StoreProductDetailDto> =
        cached.get("store.product.$id", StoreProductDetailDto.serializer()) { api.product(id) }

    /** Questions & answers on a product (saved for offline reading). */
    suspend fun questions(productId: Long): Loaded<com.healthplus.app.data.remote.shop.PageDto<com.healthplus.app.data.remote.shop.StoreQuestionDto>> =
        cached.get("store.questions.$productId", com.healthplus.app.data.remote.shop.PageDto.serializer(com.healthplus.app.data.remote.shop.StoreQuestionDto.serializer())) {
            api.productQuestions(productId, 1, QUESTIONS)
        }

    suspend fun ask(productId: Long, text: String): ApiResult<com.healthplus.app.data.remote.shop.StoreQuestionDto> =
        safeApiCall { api.ask(productId, com.healthplus.app.data.remote.shop.AskDto(text.trim())) }

    // ---- Cart ----

    suspend fun loadCart(): Loaded<CartDto> = cached.get(KEY_CART, CartDto.serializer()) { api.cart() }.also { l -> l.data?.let { setCart(it) } }

    suspend fun addToCart(productId: Long, variantId: Long?, quantity: Int): ApiResult<CartDto> =
        cartWrite { api.addToCart(CartAddDto(productId, variantId, quantity)) }

    suspend fun setQuantity(lineId: Long, quantity: Int) = cartWrite { api.changeCart(lineId, CartChangeDto(quantity = quantity)) }
    suspend fun setSelected(lineId: Long, selected: Boolean) = cartWrite { api.changeCart(lineId, CartChangeDto(selected = selected)) }
    suspend fun selectAll(selected: Boolean) = cartWrite { api.selectAll(CartSelectDto(selected)) }
    suspend fun removeFromCart(lineId: Long) = cartWrite { api.removeFromCart(lineId) }

    private suspend fun cartWrite(call: suspend () -> com.healthplus.app.data.remote.ApiEnvelope<CartDto>): ApiResult<CartDto> {
        val r = safeApiCall(call)
        if (r is ApiResult.Success) setCart(r.data)
        return r
    }

    private fun setCart(c: CartDto) {
        _cart.value = c
        _me.value = _me.value?.copy(cartCount = c.lines.size.toLong())
    }

    // ---- Addresses ----

    suspend fun addresses(): Loaded<List<AddressDto>> = cached.get(KEY_ADDRESSES, ListSerializer(AddressDto.serializer())) { api.addresses() }

    suspend fun saveAddress(id: Long?, body: AddressBodyDto): ApiResult<AddressDto> =
        safeApiCall { if (id == null) api.addAddress(body) else api.editAddress(id, body) }.also { if (it is ApiResult.Success) refreshMeQuietly() }

    suspend fun deleteAddress(id: Long): ApiResult<Boolean> =
        safeApiCall { api.deleteAddress(id) }.also {
            if (it is ApiResult.Success) {
                if (checkoutAddressId.value == id) checkoutAddressId.value = null
                refreshMeQuietly()
            }
        }

    // ---- Favorites ----

    suspend fun favorites(page: Int, size: Int = 20): Loaded<PageDto<StoreProductDto>> =
        cached.get("store.favorites.$page.$size", PageDto.serializer(StoreProductDto.serializer())) { api.favorites(page, size) }

    suspend fun setFavorite(productId: Long, on: Boolean): ApiResult<Boolean> =
        safeApiCall { if (on) api.addFavorite(productId) else api.removeFavorite(productId) }.also {
            if (it is ApiResult.Success) _me.value = _me.value?.let { m -> m.copy(favoriteCount = (m.favoriteCount + if (on) 1 else -1).coerceAtLeast(0)) }
        }

    // ---- Checkout and My orders ----

    suspend fun quote(checkout: Checkout, deliveryMethod: String): ApiResult<QuoteDto> =
        safeApiCall { api.quote(QuoteBodyDto(listOfNotNull(checkout.line), deliveryMethod)) }

    suspend fun placeOrders(checkout: Checkout, addressId: Long, deliveryMethod: String, paymentMethod: String, note: String?): ApiResult<List<BuyerOrderDto>> {
        val r = safeApiCall { api.placeOrders(PlaceOrderDto(listOfNotNull(checkout.line), addressId, deliveryMethod, paymentMethod, note?.trim()?.ifEmpty { null })) }
        if (r is ApiResult.Success) {
            if (checkout.line == null) loadCart()
            refreshMeQuietly()
        }
        return r
    }

    suspend fun orders(tab: String, page: Int, size: Int = 20): Loaded<BuyerOrderPageDto> =
        cached.get("store.orders.$tab.$page.$size", BuyerOrderPageDto.serializer()) { api.orders(tab, page, size) }
            .also { l -> l.data?.let { d -> _me.value = _me.value?.copy(orderCounts = d.counts) } }

    suspend fun order(id: Long): Loaded<BuyerOrderDto> = cached.get("store.order.$id", BuyerOrderDto.serializer()) { api.order(id) }

    suspend fun pay(id: Long, method: String?) = orderWrite { api.pay(id, PayDto(method)) }
    suspend fun cancel(id: Long, reason: String?) = orderWrite { api.cancel(id, BuyerCancelDto(reason?.trim()?.ifEmpty { null })) }
    suspend fun confirmReceipt(id: Long) = orderWrite { api.receive(id) }
    suspend fun review(id: Long, body: ReviewDto) = orderWrite { api.review(id, body) }
    suspend fun requestReturn(id: Long, body: com.healthplus.app.data.remote.shop.BuyerReturnDto) = orderWrite { api.requestReturn(id, body) }
    suspend fun withdrawReturn(id: Long) = orderWrite { api.withdrawReturn(id) }

    private suspend fun orderWrite(call: suspend () -> com.healthplus.app.data.remote.ApiEnvelope<BuyerOrderDto>): ApiResult<BuyerOrderDto> =
        safeApiCall(call).also { if (it is ApiResult.Success) refreshMeQuietly() }

    private suspend fun refreshMeQuietly() {
        refreshMe()
    }

    /** Sign-out. */
    fun clear() {
        _me.value = null
        _cart.value = null
        checkoutAddressId.value = null
    }

    private companion object {
        const val KEY_ME = "store.me"
        const val KEY_CART = "store.cart"
        const val KEY_ADDRESSES = "store.addresses"
    }
}

/** Questions loaded on a product page. */
private const val QUESTIONS = 30
