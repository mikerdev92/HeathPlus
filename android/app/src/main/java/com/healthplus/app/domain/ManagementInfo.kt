package com.healthplus.app.domain

/** Order statuses the shop uses (Management Information Settings → Order status). */
enum class ShopOrderStatus { SUBMITTED, ACCEPTED, AWAITING_PACKAGING, DELIVERING, COMPLETED, CANCELED }

/** Currencies the shop trades in; set by the platform (the shop can't change it). */
enum class CurrencySetting(val symbol: String) { RMB_ONLY("¥"), USD_ONLY("$"), RMB_AND_USD("¥") }

/** Ways customers can pay the shop (Management Information Settings → Pay method). */
enum class ShopPayMethod { PAYPAL, PAYONEER, WECHAT, ALIPAY, BANK_CARD, CASH_ON_DELIVERY }

/**
 * Management Information Settings.
 * - [productKinds], [selectedCustom]: the shop's main product types, built-in ones and ones the shop added
 *   ([customTypes], by name).
 * - [currency]: set by the platform; the shop can't change it.
 * - [contactNumbers]: shown to customers on the order page.
 * - [orderStatuses], [payMethods]: the ones the shop uses.
 * - [maxInventoryValue]: the most stock value (in [currency]) the shop may hold; null = not set.
 * - [priceDiscussion]: customers may discuss prices on the Suggestions page.
 * - [exceedDeliveryCapacity]: orders are taken beyond what the deliverers can carry; customers are told delivery may be late.
 * - [storageManaged]: every product's stock is managed through Storage.
 * - [returnsManaged]: returns are managed; a delivery cancelled because the product was edited does not change stock at
 *   once, it goes through the return process.
 */
data class ManagementInfo(
    val productKinds: Set<ProductKind>,
    val customTypes: List<String>,
    val selectedCustom: Set<String>,
    val currency: CurrencySetting,
    val contactNumbers: List<String>,
    val orderStatuses: Set<ShopOrderStatus>,
    val payMethods: Set<ShopPayMethod>,
    val maxInventoryValue: Long?,
    val priceDiscussion: Boolean,
    val exceedDeliveryCapacity: Boolean,
    val storageManaged: Boolean,
    val returnsManaged: Boolean,
    /** Orders go out for delivery only once packed (Order processing → Packing). */
    val packingRequired: Boolean = false,
)
