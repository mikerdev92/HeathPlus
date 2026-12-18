package com.healthplus.app.data.order

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.remote.safeApiCall
import com.healthplus.app.data.remote.shop.CancelOrderDto
import com.healthplus.app.data.remote.shop.DeliveryFeeDto
import com.healthplus.app.data.remote.shop.DeliveryInfoDto
import com.healthplus.app.data.remote.shop.DeliveryTimeDto
import com.healthplus.app.data.remote.shop.OperationDto
import com.healthplus.app.data.remote.shop.OrderDto
import com.healthplus.app.data.remote.shop.OrderEditDto
import com.healthplus.app.data.remote.shop.OrderPageDto
import com.healthplus.app.data.remote.shop.PageDto
import com.healthplus.app.data.remote.shop.ProductsEditDto
import com.healthplus.app.data.remote.shop.ShopOrderApi
import com.healthplus.app.data.remote.shop.map
import com.healthplus.app.data.shop.IsoTime
import com.healthplus.app.data.shop.Money
import com.healthplus.app.domain.DeliveryInfo
import com.healthplus.app.domain.DeliveryMethod
import com.healthplus.app.domain.DeliveryStage
import com.healthplus.app.domain.Order
import com.healthplus.app.domain.OrderBadge
import com.healthplus.app.domain.OrderEvent
import com.healthplus.app.domain.OrderEventType
import com.healthplus.app.domain.OrderFilter
import com.healthplus.app.domain.OrderItem
import com.healthplus.app.domain.OrderPage
import com.healthplus.app.domain.OrderPayment
import com.healthplus.app.domain.OrderSort
import com.healthplus.app.domain.OrderStatus
import com.healthplus.app.domain.Page
import com.healthplus.app.domain.PaymentMethod
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.ShopOperation
import com.healthplus.app.domain.ShopProduct
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil
import kotlin.math.max

/**
 * The shop's orders from shop-service. Lists are cached (Room) for offline viewing; every order seen is kept
 * in memory so screens opened from a list ([order]) show it at once, and [refresh] fetches its full history.
 * Changes go to the server; on success the order is updated here and [changes] is bumped so lists reload.
 */
@Singleton
class OrderRepository @Inject constructor(
    private val api: ShopOrderApi,
    private val cached: CachedCall,
) {
    private val known = ConcurrentHashMap<Long, Order>()
    private val _changes = MutableStateFlow(0)

    /** Bumped when an order changes (cancelled, awaiting service, edited): lists reload. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    private val tz: String get() = TimeZone.getDefault().id

    /** One page of a status tab whose number contains [query], plus every tab's count. */
    suspend fun orders(
        status: OrderStatus, query: String, page: Int, pageSize: Int = PAGE_SIZE,
        sort: OrderSort = OrderSort.CREATED, ascending: Boolean = false, filter: OrderFilter = OrderFilter(),
    ): Loaded<OrderPage> {
        val q = query.trim().ifEmpty { null }
        val key = "orders.$status.$q.$page.$pageSize.$sort.$ascending.${filter.period}.${filter.product}.${filter.preferentialOnly}.${filter.bundledOnly}"
        val loaded = cached.get(key, OrderPageDto.serializer()) {
            api.orders(
                status.name, q, sort.name, ascending, filter.period.name, filter.product.trim().ifEmpty { null },
                filter.preferentialOnly, filter.bundledOnly, tz, page, pageSize,
            )
        }
        val result = loaded.data?.let { dto ->
            val items = dto.page.items.map { remember(it.toDomain()) }
            val totalPages = max(1, ceil(dto.page.total / pageSize.toDouble()).toInt())
            OrderPage(
                Page(items, dto.page.page, totalPages, dto.page.total.toInt()),
                OrderStatus.entries.associateWith { (dto.counts[it.name] ?: 0L).toInt() },
                dto.notProcessed.toInt(),
            )
        }
        return Loaded(result, loaded.fromCache, loaded.savedAt, loaded.failure)
    }

    /** The order as last seen (from a list or [refresh]); null if it has not been loaded. */
    fun order(id: Long): Order? = known[id]

    /** Fetches one order with its full history. */
    suspend fun refresh(id: Long): Loaded<Order> {
        val loaded = cached.get("order.$id", OrderDto.serializer()) { api.order(id) }
        return Loaded(loaded.data?.let { remember(it.toDomain()) }, loaded.fromCache, loaded.savedAt, loaded.failure)
    }

    /** The orders before and after [id] in its tab's list (same [query]), for Previous / Next. */
    suspend fun neighbours(id: Long, query: String): Pair<Long?, Long?> =
        when (val r = safeApiCall { api.neighbours(id, query.trim().ifEmpty { null }) }) {
            is ApiResult.Success -> r.data.previous to r.data.next
            is ApiResult.Failure -> null to null
        }

    /** Service of an Order: every order in delivery [stage] (all pages) whose number contains [query]. */
    suspend fun deliveries(stage: DeliveryStage, query: String, sort: OrderSort, ascending: Boolean, onlyPaid: Boolean): Loaded<List<Order>> {
        val q = query.trim().ifEmpty { null }
        val all = mutableListOf<OrderDto>()
        var page = 1
        while (true) {
            val loaded = cached.get("deliveries.$stage.$q.$sort.$ascending.$onlyPaid.$page", PageDto.serializer(OrderDto.serializer())) {
                api.deliveries(stage.name, q, sort.name, ascending, onlyPaid, page, DELIVERY_PAGE)
            }
            val data = loaded.data ?: return Loaded(all.map { remember(it.toDomain()) }.takeIf { page > 1 }, loaded.fromCache, loaded.savedAt, loaded.failure)
            all += data.items
            if (all.size >= data.total || data.items.isEmpty() || page >= MAX_DELIVERY_PAGES) {
                return Loaded(all.map { remember(it.toDomain()) }, loaded.fromCache, loaded.savedAt, loaded.failure)
            }
            page++
        }
    }

    /** The same delivery fee for several orders at once (all or nothing). */
    suspend fun editDeliveryFees(ids: Collection<Long>, fee: Double): ApiResult<Unit> =
        safeApiCall { api.editDeliveryFees(DeliveryFeeDto(ids.toList(), fee)) }.done { list -> list.forEach { remember(it.toDomain()) } }

    suspend fun editDeliveryFee(id: Long, fee: Double) = editDeliveryFees(listOf(id), fee)

    /** Cancel order: it leaves the order lists. */
    suspend fun cancel(id: Long, reason: String? = null): ApiResult<Unit> =
        safeApiCall { api.cancel(id, CancelOrderDto(reason)) }.done { known.remove(id) }

    /** Awaiting Service: the order is accepted (if not yet) and moves to Progressing. */
    suspend fun awaitService(id: Long): ApiResult<Unit> = safeApiCall { api.awaitService(id) }.done { remember(it.toDomain()) }

    /** Assign a deliverer (before delivery) or change them (during delivery); null takes the assignment away. */
    suspend fun setDeliverer(id: Long, delivererId: Long?): ApiResult<Unit> =
        safeApiCall { api.setDeliverer(id, com.healthplus.app.data.remote.shop.DelivererBody(delivererId)) }.done { touched(); remember(it.toDomain()) }

    /** The shop's deliverers an order can go to. */
    suspend fun delivererOptions(): ApiResult<List<com.healthplus.app.data.remote.shop.DelivererOptionDto>> = safeApiCall { api.delivererOptions() }

    /** Accept a new or paid order (it stays in the shop until Awaiting service). */
    suspend fun accept(id: Long): ApiResult<Unit> = safeApiCall { api.accept(id) }.done { remember(it.toDomain()) }

    /** Delivery completed: arrived (cash on delivery now paid); orders shipped together arrive together. */
    suspend fun arrive(id: Long): ApiResult<Unit> = safeApiCall { api.arrive(id) }.done { touched(); remember(it.toDomain()) }

    /** Order edit: the additional info and the delivery method (the server recomputes the fee). */
    suspend fun editOrder(id: Long, additionalInfo: String?, method: DeliveryMethod): ApiResult<Unit> =
        safeApiCall { api.edit(id, OrderEditDto(additionalInfo?.takeIf(String::isNotBlank), method.name)) }.done { remember(it.toDomain()) }

    /** Edit delivery info: contact, address, special building, two phones and the admin's note (blank = none). */
    suspend fun editDelivery(id: Long, info: DeliveryInfo): ApiResult<Unit> = safeApiCall {
        api.editDelivery(
            id,
            DeliveryInfoDto(
                info.name, info.address, info.country, info.province, info.city, info.district,
                info.building?.takeIf(String::isNotBlank), info.phone,
                info.phone2?.takeIf(String::isNotBlank), info.adminInfo?.takeIf(String::isNotBlank),
            ),
        )
    }.done { remember(it.toDomain()) }

    /** Edit Order Product: unit prices and amounts by inventory ID, delivery method and fee, exception flag and why. */
    suspend fun editProducts(
        id: Long, prices: Map<String, Double>, amounts: Map<String, Int>, method: DeliveryMethod, deliveryFee: Double,
        exception: Boolean, reason: String,
    ): ApiResult<Unit> = safeApiCall {
        api.editProducts(id, ProductsEditDto(prices, amounts, method.name, deliveryFee, exception, reason))
    }.done { remember(it.toDomain()) }

    /** Delivery time edit: [at] is "yyyy-MM-dd HH:mm" in the phone's time zone. */
    suspend fun editDeliveryTime(id: Long, at: String): ApiResult<Unit> {
        val iso = IsoTime.fromLocalMinute(at) ?: return ApiResult.Failure(ApiResult.Kind.UNKNOWN, "VALIDATION_FAILED", "bad time")
        return safeApiCall { api.editDeliveryTime(id, DeliveryTimeDto(iso)) }.done { remember(it.toDomain()) }
    }

    /** Whether the shop is running (the Orders page notice); saved for offline use like the lists. */
    suspend fun operation(): Loaded<ShopOperation> =
        cached.get("orders.operation", OperationDto.serializer()) { api.operations() }.map { it.toDomain() }

    /** Return to Operations; on success the lists and the notice reload. */
    suspend fun resumeOperations(): ApiResult<ShopOperation> = when (val r = safeApiCall { api.resumeOperations() }) {
        is ApiResult.Success -> { _changes.value++; ApiResult.Success(r.data.toDomain()) }
        is ApiResult.Failure -> r
    }

    /** Another screen changed orders (Order processing): lists reload and cached orders are fetched again. */
    fun touched() {
        known.clear()
        _changes.value++
    }

    private fun remember(o: Order): Order {
        // A list row has no history; keep the one a detail fetch brought.
        val keep = if (o.history.isEmpty()) known[o.id]?.history.orEmpty() else o.history
        return o.copy(history = keep).also { known[o.id] = it }
    }

    private inline fun <T> ApiResult<T>.done(onSuccess: (T) -> Unit): ApiResult<Unit> = when (this) {
        is ApiResult.Success -> {
            onSuccess(data)
            _changes.value++
            ApiResult.Success(Unit)
        }
        is ApiResult.Failure -> this
    }

    internal companion object {
        const val PAGE_SIZE = 10
        private const val DELIVERY_PAGE = 100
        /** Service of an Order shows at most 1,000 orders per stage. */
        private const val MAX_DELIVERY_PAGES = 10
    }
}

private inline fun <reified E : Enum<E>> enumOr(name: String, fallback: E): E =
    runCatching { enumValueOf<E>(name) }.getOrDefault(fallback)

internal fun OperationDto.toDomain() = ShopOperation(
    running = running, stoppedAt = stoppedAt?.let(IsoTime::localMinute), stoppedWithOrders = stoppedWithOrders ?: 0,
    overdueOrders = overdueOrders.toInt(), dueSoon = dueSoon.toInt(), processHours = processHours, suspended = suspended,
)

internal fun OrderDto.toDomain() = Order(
    id = id,
    number = number,
    status = enumOr(status, OrderStatus.NOT_PROCESSED),
    createdAt = IsoTime.localMinute(createdAt),
    acceptedAt = acceptedAt?.let(IsoTime::localMinute),
    price = price,
    deliveryRequestAt = IsoTime.localMinute(deliveryRequestAt),
    reason = reason,
    badges = badges.mapNotNull { b -> runCatching { OrderBadge.valueOf(b) }.getOrNull() },
    items = items.map { i ->
        OrderItem(
            product = ShopProduct(
                id = i.productId ?: -i.id, number = i.productNo, name = i.name, description = "",
                price = Money.yuan(i.unitPrice), stock = 0, kind = enumOr(i.kind, ProductKind.CARE),
            ),
            inventoryId = i.inventoryId, quantity = i.quantity, unitPrice = i.unitPrice, preferential = i.preferential,
            returnedQuantity = i.returnedQuantity,
        )
    },
    history = history.orEmpty().mapNotNull { e ->
        runCatching { OrderEvent(OrderEventType.valueOf(e.type), IsoTime.localMinute(e.at), e.note) }.getOrNull()
    },
    contactName = contactName,
    contactPhone = contactPhone,
    contactPhone2 = contactPhone2,
    address = address,
    country = country,
    province = province,
    city = city,
    district = district,
    building = building,
    adminInfo = adminInfo,
    additionalInfo = additionalInfo,
    clientName = clientName,
    payment = OrderPayment(enumOr(paymentMethod, PaymentMethod.CARD), paid),
    deliveryMethod = enumOr(deliveryMethod, DeliveryMethod.EXPRESS),
    arrivedAt = arrivedAt?.let(IsoTime::localMinute),
    deliveryFee = deliveryFee,
    printedAt = printedAt?.let(IsoTime::localMinute),
    printCount = printCount,
    packedAt = packedAt?.let(IsoTime::localMinute),
    packedBy = packedBy,
    shipmentNo = shipmentNo,
    refundedAmount = refundedAmount,
    delivererId = delivererId,
    delivererName = delivererName,
    shippingCost = shippingCost,
)
