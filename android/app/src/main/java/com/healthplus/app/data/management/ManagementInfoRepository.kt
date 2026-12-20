package com.healthplus.app.data.management

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.Loaded
import com.healthplus.app.data.remote.safeApiCall
import com.healthplus.app.data.remote.shop.ManagementInfoDto
import com.healthplus.app.data.remote.shop.ShopFeatureApi
import com.healthplus.app.data.remote.shop.enumOr
import com.healthplus.app.data.remote.shop.enumOrNull
import com.healthplus.app.data.remote.shop.map
import com.healthplus.app.domain.CurrencySetting
import com.healthplus.app.domain.ManagementInfo
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.ShopOrderStatus
import com.healthplus.app.domain.ShopPayMethod
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Management Information Settings from shops-service (defaults until the shop first saves them). The currency is set by
 * the platform: the server keeps it whatever is sent. Saved for offline viewing; saving needs the network.
 */
@Singleton
class ManagementInfoRepository @Inject constructor(private val api: ShopFeatureApi, private val cached: CachedCall) {

    suspend fun get(): Loaded<ManagementInfo> = cached.get(KEY, ManagementInfoDto.serializer()) { api.managementInfo() }.map { it.toDomain() }

    /** Saves [info]; on success returns what the server kept (its currency). */
    suspend fun save(info: ManagementInfo): ApiResult<ManagementInfo> =
        when (val r = safeApiCall { api.saveManagementInfo(info.toDto()) }) {
            is ApiResult.Success -> ApiResult.Success(r.data.toDomain())
            is ApiResult.Failure -> r
        }

    private companion object {
        const val KEY = "management.info"
    }
}

private fun ManagementInfoDto.toDomain() = ManagementInfo(
    productKinds = productKinds.mapNotNull { enumOrNull<ProductKind>(it) }.toSet(),
    customTypes = customTypes,
    selectedCustom = selectedCustom.toSet(),
    currency = enumOr(currency, CurrencySetting.RMB_ONLY),
    contactNumbers = contactNumbers,
    orderStatuses = orderStatuses.mapNotNull { enumOrNull<ShopOrderStatus>(it) }.toSet(),
    payMethods = payMethods.mapNotNull { enumOrNull<ShopPayMethod>(it) }.toSet(),
    maxInventoryValue = maxInventoryValue,
    priceDiscussion = priceDiscussion,
    exceedDeliveryCapacity = exceedDeliveryCapacity,
    storageManaged = storageManaged,
    returnsManaged = returnsManaged,
    packingRequired = packingRequired,
)

private fun ManagementInfo.toDto() = ManagementInfoDto(
    productKinds = productKinds.map { it.name }, customTypes = customTypes, selectedCustom = selectedCustom.toList(), currency = currency.name,
    contactNumbers = contactNumbers, orderStatuses = orderStatuses.map { it.name }, payMethods = payMethods.map { it.name },
    maxInventoryValue = maxInventoryValue, priceDiscussion = priceDiscussion, exceedDeliveryCapacity = exceedDeliveryCapacity,
    storageManaged = storageManaged, returnsManaged = returnsManaged, packingRequired = packingRequired,
)
