package com.healthplus.app.data.delivery

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Synced
import com.healthplus.app.data.remote.shop.DeliveryOptionDto
import com.healthplus.app.data.remote.shop.DeliverySettingsDto
import com.healthplus.app.data.remote.shop.RegionServiceBody
import com.healthplus.app.data.remote.shop.RegionServiceDto
import com.healthplus.app.data.remote.shop.ShopFeatureApi
import com.healthplus.app.data.remote.shop.enumOr
import com.healthplus.app.data.remote.shop.map
import com.healthplus.app.data.remote.write
import com.healthplus.app.domain.DeliveryCurrency
import com.healthplus.app.domain.DeliveryOption
import com.healthplus.app.domain.DeliverySettings
import com.healthplus.app.domain.DeliveryTime
import com.healthplus.app.domain.FreeShipping
import com.healthplus.app.domain.RegionService
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.builtins.ListSerializer
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The shop's delivery method and Service of Region settings from shops-service (defaults until first saved). Saved for
 * offline viewing; saving needs the network. The server checks the regions (UNKNOWN_REGIONS) and the times.
 */
@Singleton
class DeliveryRepository @Inject constructor(private val api: ShopFeatureApi, cached: CachedCall) {
    val settingsSync = Synced(DeliverySettings()) {
        cached.get("delivery.settings", DeliverySettingsDto.serializer()) { api.delivery() }.map { it.toDomain() }
    }
    val regionSync = Synced(emptyList<RegionService>()) {
        cached.get("delivery.regions", ListSerializer(RegionServiceDto.serializer())) { api.regions() }.map { l -> l.map { it.toDomain() } }
    }

    val settings: StateFlow<DeliverySettings> = settingsSync.value

    /** Service of Region settings, in the order they were added. */
    val regionServices: StateFlow<List<RegionService>> = regionSync.value

    fun regionService(id: Long): RegionService? = regionSync.current.firstOrNull { it.id == id }

    suspend fun save(s: DeliverySettings): ApiResult<*> = settingsSync.write { api.saveDelivery(s.toDto()) }

    /** Adds [s] (id 0) or replaces the one with its id. */
    suspend fun saveRegion(s: RegionService): ApiResult<*> {
        val body = RegionServiceBody(s.name, REGIONS.filter { it in s.places }, s.normal.toDto(), s.paid?.toDto(), s.noDelivery)
        return regionSync.write { if (s.id == 0L) api.addRegion(body) else api.editRegion(s.id, body) }
    }

    suspend fun deleteRegion(id: Long): ApiResult<*> = regionSync.write { api.deleteRegion(id) }

    companion object {
        /** Regions the shop can choose from (the server accepts the same list). */
        val REGIONS = listOf(
            "Beijing", "Shanghai", "Tianjin", "Chongqing", "Guangdong", "Zhejiang", "Jiangsu", "Shandong", "Fujian",
            "Henan", "Hebei", "Hubei", "Hunan", "Sichuan", "Anhui", "Jiangxi", "Shaanxi", "Liaoning", "Jilin",
            "Heilongjiang", "Yunnan", "Guizhou", "Guangxi", "Shanxi", "Hainan", "Inner Mongolia", "Gansu", "Ningxia",
            "Qinghai", "Xinjiang", "Tibet",
        )
        const val FEE_MAX = 9999.99
    }
}

private fun DeliveryOptionDto.toDomain() = DeliveryOption(fee, companyFee, enumOr(days, DeliveryTime.NEXT_DAY), by)
private fun DeliveryOption.toDto() = DeliveryOptionDto(fee, companyFee, days.name, by)

private fun DeliverySettingsDto.toDomain() = DeliverySettings(
    currency = if (currency == "USD") DeliveryCurrency.USD else DeliveryCurrency.CNY, regions = regions.toSet(), normal = normal.toDomain(),
    outFee = outFee, usePaid = usePaid, paid = paid.toDomain(), freeShipping = enumOr(freeShipping, FreeShipping.CONDITIONAL), freeFrom = freeFrom,
)

private fun DeliverySettings.toDto() = DeliverySettingsDto(
    currency = if (currency == DeliveryCurrency.USD) "USD" else "RMB", regions = DeliveryRepository.REGIONS.filter { it in regions },
    normal = normal.toDto(), outFee = outFee, usePaid = usePaid, paid = paid.toDto(), freeShipping = freeShipping.name, freeFrom = freeFrom,
)

private fun RegionServiceDto.toDomain() = RegionService(id, name, places.toSet(), normal.toDomain(), paid?.toDomain(), noDelivery)
