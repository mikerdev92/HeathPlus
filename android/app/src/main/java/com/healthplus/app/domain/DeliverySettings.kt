package com.healthplus.app.domain

/** Currency for delivery fees (the same two as product prices). */
enum class DeliveryCurrency(val symbol: String) { CNY("¥"), USD("$") }

/** How long delivery takes, for regions without their own setting. */
enum class DeliveryTime { SAME_DAY, NEXT_DAY, DAYS_2, DAYS_3, DAYS_5, DAYS_7 }

/** One way of delivering: the fee the customer pays (0 = free), what the delivery company charges, and when it arrives. */
data class DeliveryOption(
    val fee: Double,
    val companyFee: Double?,
    val days: DeliveryTime,
    /** Arrives by this time of day, "HH:mm". */
    val by: String,
)

/**
 * Service of Region: a named group of places with its normal delivery and, optionally, a paid (faster) delivery.
 * With [noDelivery] the shop does not deliver to these places at all.
 */
data class RegionService(
    val id: Long,
    val name: String,
    val places: Set<String>,
    val normal: DeliveryOption,
    val paid: DeliveryOption?,
    val noDelivery: Boolean,
)

/** What customers are told about free shipping. */
enum class FreeShipping { ALWAYS, CONDITIONAL }

/**
 * Delivery method: the currency and the places the shop delivers to; normal delivery (fee, delivery company fee,
 * out fee, day and time) and, with [usePaid], paid delivery; and the free shipping notice. The fees and times apply
 * to every place that Service of Region does not set.
 */
data class DeliverySettings(
    val currency: DeliveryCurrency = DeliveryCurrency.CNY,
    val regions: Set<String> = emptySet(),
    val normal: DeliveryOption = DeliveryOption(0.0, null, DeliveryTime.NEXT_DAY, "18:00"),
    val outFee: Double? = null,
    val usePaid: Boolean = false,
    val paid: DeliveryOption = DeliveryOption(0.0, null, DeliveryTime.SAME_DAY, "21:00"),
    val freeShipping: FreeShipping = FreeShipping.CONDITIONAL,
    /** CONDITIONAL: free for orders of this amount or more. */
    val freeFrom: Double? = null,
)
