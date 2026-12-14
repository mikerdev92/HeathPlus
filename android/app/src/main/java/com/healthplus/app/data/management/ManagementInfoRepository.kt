package com.healthplus.app.data.management

import com.healthplus.app.domain.CurrencySetting
import com.healthplus.app.domain.ManagementInfo
import com.healthplus.app.domain.ProductKind
import com.healthplus.app.domain.ShopOrderStatus
import com.healthplus.app.domain.ShopPayMethod
import kotlinx.coroutines.delay
import javax.inject.Inject
import javax.inject.Singleton

/** Management Information Settings: in-memory example values (works offline) until the shop settings API exists. */
@Singleton
class ManagementInfoRepository @Inject constructor() {
    private var current = ManagementInfo(
        productKinds = setOf(ProductKind.MEDICINE, ProductKind.VITAMIN),
        customTypes = listOf("Herbal medicine"),
        selectedCustom = setOf("Herbal medicine"),
        currency = CurrencySetting.RMB_ONLY,
        contactNumbers = listOf("19912345678"),
        orderStatuses = ShopOrderStatus.entries.toSet(),
        payMethods = setOf(ShopPayMethod.WECHAT, ShopPayMethod.ALIPAY, ShopPayMethod.CASH_ON_DELIVERY),
        maxInventoryValue = 500_000,
        priceDiscussion = true,
        exceedDeliveryCapacity = false,
        storageManaged = true,
        returnsManaged = true,
    )

    /** Call off the main thread. */
    fun get(): ManagementInfo = synchronized(this) { current }

    /** Saves [info]; the currency always stays the platform's. Call off the main thread. */
    suspend fun save(info: ManagementInfo) {
        delay(400)
        synchronized(this) { current = info.copy(currency = current.currency) }
    }
}
