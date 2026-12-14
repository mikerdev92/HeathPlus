package com.healthplus.app.domain

/**
 * Where a preferential product stands: shown now (Manifestation), approved but not started (Waiting
 * manifestation), submitted for review (Waiting request), or rejected. [ENDED] periods are kept only for the
 * 15-day rule and listed in no tab.
 */
enum class PreferentialStatus { ACTIVE, WAITING_DISPLAY, WAITING_REQUEST, REJECTED, ENDED }

/** How the price is reduced: by a rate (percent off) or by preferential points. */
enum class PreferentialType { RATE, POINTS }

/**
 * A product in the preferential (By preferential points) service. [value] is the percent off for RATE, the
 * points for POINTS. [start] / [end] are the period's first and last day ("yyyy-MM-dd"); [addedAt] is
 * "yyyy-MM-dd HH:mm". [rejectReason] is set for REJECTED.
 */
data class PreferentialProduct(
    val id: Long,
    val product: ShopProduct,
    val price: Double,
    val status: PreferentialStatus,
    val type: PreferentialType,
    val value: Int,
    val start: String,
    val end: String,
    val addedAt: String,
    val rejectReason: String? = null,
)

enum class PreferentialSort { LATEST, START, REDUCTION }

/** List filter: reduction type and product type (null = all). */
data class PreferentialFilter(val type: PreferentialType? = null, val kind: ProductKind? = null) {
    val active: Boolean get() = type != null || kind != null
}

/** Why a preferential cannot be saved (see the 15-day rule). */
enum class PreferentialProblem { NO_PRODUCT, VALUE, NO_PERIOD, PAST_START, END_BEFORE_START, TOO_LONG, COOLDOWN }
