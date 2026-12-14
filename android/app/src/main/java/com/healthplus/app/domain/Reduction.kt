package com.healthplus.app.domain

/**
 * A price reduction of one listing (Normal reduce service). Prices are in yuan; [start] and [end] are the period's
 * first and last day ("yyyy-MM-dd"); [stock] is the listing's inventory (null = none set).
 */
data class PriceReduction(
    val id: Long,
    val product: ShopProduct,
    val price: Double,
    val reducedPrice: Double,
    val start: String,
    val end: String,
    val stock: Int?,
)

/** Date choices on Normal reduce service; a reduction matches when its period overlaps the range. */
enum class ReductionDateRange { TODAY, YESTERDAY, LAST_7_DAYS, THIS_WEEK, LAST_WEEK, LAST_30_DAYS, THIS_MONTH }
