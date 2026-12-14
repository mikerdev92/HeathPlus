package com.healthplus.app.domain

/** A group of classification services for one kind of customer or occasion (For holiday, For farmers, For baby…). */
data class ClassificationTheme(val id: Long, val name: String, val description: String, val icon: String, val classifications: Int)

/**
 * One classification (category) the shop can advertise in. [group] is its top category; [kind] the product type
 * its products are; [products] how many of the shop's products are in it; [inService] whether the shop's ad runs
 * there now, until [until] ("yyyy-MM-dd").
 */
data class ClassificationService(
    val id: Long,
    val group: String,
    val name: String,
    val kind: ProductKind,
    val products: Int,
    val inService: Boolean,
    val until: String? = null,
)

/** Review state of a product put in a classification. */
enum class ClassProductStatus { APPROVED, SUBMITTED, REJECTED }

/** A product in a classification service and its review state. */
data class ClassProduct(val listing: Listing, val status: ClassProductStatus)

/** Stock filter of the classification products page. */
enum class ClassProductFilter { ALL, IN_STOCK, OUT_OF_STOCK, NO_PRICE }
