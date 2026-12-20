package com.healthplus.shops.shop

import com.healthplus.common.api.PageResult
import com.healthplus.common.error.ApiException
import com.healthplus.shops.domain.MessageReview
import com.healthplus.shops.domain.ProductRepository
import com.healthplus.shops.domain.ShopRepository
import com.healthplus.shops.support.pageRequest
import com.healthplus.shops.support.toResult
import org.springframework.cache.annotation.Cacheable
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.io.Serializable
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// ---- API views (android domain/Shop.kt) ----

data class ShopOverviewView(
    val id: Long,
    val name: String,
    val owner: String,
    val phone: String,
    val address: String,
    val hours: String,
    val rating: BigDecimal,
    val balance: BigDecimal,
    val status: String,
    val productsPermitted: Int,
    val productsCurrent: Long,
    val productsInUse: Boolean,
    val lowStock: Long,
    val outOfStock: Long,
    val visitorsWired: Int,
    val visitorsMobile: Int,
) : Serializable

@Service
class DashboardService(
    private val shops: ShopRepository,
    private val products: ProductRepository,
    private val statistics: com.healthplus.shops.stats.StatisticsLink,
    private val clock: Clock,
    private val settings: com.healthplus.shops.settings.SettingsService,
) {
    @Transactional(readOnly = true)
    @Cacheable(cacheNames = ["shopOverview"], key = "#shopId + ':' + #zone")
    fun overview(shopId: Long, zone: String): ShopOverviewView {
        val shop = shops.findById(shopId).orElseThrow { ApiException.notFound("Shop") }
        val today = LocalDate.now(clock.withZone(zoneOf(zone)))
        // Visitors are statistics-service's (0 while it cannot answer).
        val visits = statistics.visits(shopId, today)
        val selling = products.countSelling(shopId)
        return ShopOverviewView(
            id = shopId, name = shop.name, owner = shop.ownerName, phone = shop.phone, address = shop.address,
            hours = shop.hours, rating = shop.rating, balance = shop.balance, status = shop.status.name,
            productsPermitted = shop.productsPermitted, productsCurrent = selling, productsInUse = selling > 0,
            lowStock = products.countLowStock(shopId, settings.current().lowStockThreshold), outOfStock = products.countOutOfStock(shopId),
            visitorsWired = visits.first, visitorsMobile = visits.second,
        )
    }

    companion object {
        /** Stock at or below this counts as "running low". */
        const val LOW_STOCK = 5

        fun zoneOf(zone: String): ZoneId = try {
            ZoneId.of(zone)
        } catch (e: Exception) {
            throw ApiException.badRequest("VALIDATION_FAILED", "Unknown time zone: $zone")
        }
    }
}

