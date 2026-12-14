package com.healthplus.app.domain

/**
 * One product of a bundle. [count] is how many are in the bundle, [reduction] the percent off it gets there,
 * [display] whether the bundle is shown on this product's page. [stock] is the listing's inventory, [price] its
 * sale price and [cost] its cost price.
 */
data class BundleItem(
    val product: ShopProduct,
    val inventoryId: String,
    val stock: Int,
    val price: Double,
    val cost: Double,
    val count: Int,
    val reduction: Int,
    val display: Boolean = true,
) {
    /** Sale price after the bundle reduction. */
    val reducedPrice: Double get() = Math.round(price * (100 - reduction)) / 100.0
}

/** A bundle project (Reduce service → Bundle). [updatedAt] is "yyyy-MM-dd"; [inUse] is the status switch. */
data class ProductBundle(
    val id: Long,
    val number: String,
    val name: String,
    val updatedAt: String,
    val inUse: Boolean,
    val items: List<BundleItem>,
)
