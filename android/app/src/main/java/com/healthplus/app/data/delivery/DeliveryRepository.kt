package com.healthplus.app.data.delivery

import com.healthplus.app.domain.DeliveryOption
import com.healthplus.app.domain.DeliverySettings
import com.healthplus.app.domain.DeliveryTime
import com.healthplus.app.domain.FreeShipping
import com.healthplus.app.domain.RegionService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** The shop's delivery method (example data, in memory until the delivery service exists). */
@Singleton
class DeliveryRepository @Inject constructor() {
    private val _settings = MutableStateFlow(
        DeliverySettings(
            regions = setOf("Beijing", "Shanghai", "Guangdong", "Zhejiang", "Jiangsu"),
            normal = DeliveryOption(8.0, 6.0, DeliveryTime.NEXT_DAY, "18:00"),
            outFee = 2.0,
            usePaid = true,
            paid = DeliveryOption(15.0, 10.0, DeliveryTime.SAME_DAY, "21:00"),
            freeShipping = FreeShipping.CONDITIONAL,
            freeFrom = 99.0,
        ),
    )
    val settings: StateFlow<DeliverySettings> = _settings.asStateFlow()

    fun save(s: DeliverySettings) { _settings.value = s }

    private val _regions = MutableStateFlow(
        listOf(
            RegionService(1, "Major cities", setOf("Beijing", "Shanghai"),
                DeliveryOption(0.0, 4.0, DeliveryTime.NEXT_DAY, "18:00"), DeliveryOption(10.0, 6.0, DeliveryTime.SAME_DAY, "21:00"), false),
            RegionService(2, "Eastern coast", setOf("Zhejiang", "Jiangsu", "Fujian", "Shandong"),
                DeliveryOption(6.0, 5.0, DeliveryTime.NEXT_DAY, "20:00"), DeliveryOption(15.0, 9.0, DeliveryTime.SAME_DAY, "22:00"), false),
            RegionService(3, "South", setOf("Guangdong", "Guangxi", "Hainan"),
                DeliveryOption(10.0, 7.0, DeliveryTime.DAYS_2, "18:00"), DeliveryOption(20.0, 12.0, DeliveryTime.NEXT_DAY, "12:00"), false),
            RegionService(4, "Central", setOf("Henan", "Hubei", "Hunan", "Anhui", "Jiangxi"),
                DeliveryOption(8.0, 6.0, DeliveryTime.DAYS_2, "18:00"), null, false),
            RegionService(5, "Southwest", setOf("Sichuan", "Chongqing", "Yunnan", "Guizhou"),
                DeliveryOption(12.0, 9.0, DeliveryTime.DAYS_3, "18:00"), DeliveryOption(25.0, 15.0, DeliveryTime.DAYS_2, "18:00"), false),
            RegionService(6, "Remote west", setOf("Xinjiang", "Tibet", "Qinghai"),
                DeliveryOption(0.0, null, DeliveryTime.DAYS_7, "18:00"), null, true),
        ),
    )
    /** Service of Region settings, in the order they were added. */
    val regionServices: StateFlow<List<RegionService>> = _regions.asStateFlow()

    fun regionService(id: Long): RegionService? = _regions.value.firstOrNull { it.id == id }

    /** Adds [s] (id 0 gets a new id) or replaces the one with its id. */
    fun saveRegion(s: RegionService) {
        val list = _regions.value
        _regions.value = if (s.id == 0L) list + s.copy(id = (list.maxOfOrNull { it.id } ?: 0) + 1)
        else list.map { if (it.id == s.id) s else it }
    }

    fun deleteRegion(id: Long) { _regions.value = _regions.value.filter { it.id != id } }

    companion object {
        /** Regions the shop can choose from. */
        val REGIONS = listOf(
            "Beijing", "Shanghai", "Tianjin", "Chongqing", "Guangdong", "Zhejiang", "Jiangsu", "Shandong", "Fujian",
            "Henan", "Hebei", "Hubei", "Hunan", "Sichuan", "Anhui", "Jiangxi", "Shaanxi", "Liaoning", "Jilin",
            "Heilongjiang", "Yunnan", "Guizhou", "Guangxi", "Shanxi", "Hainan", "Inner Mongolia", "Gansu", "Ningxia",
            "Qinghai", "Xinjiang", "Tibet",
        )
        const val FEE_MAX = 9999.99
    }
}
