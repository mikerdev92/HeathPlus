package com.healthplus.app.ui

import androidx.annotation.StringRes
import com.healthplus.app.R
import com.healthplus.app.core.ApiResult
import com.healthplus.app.domain.FieldError

/** Localized message for a failed call; backend error codes first, then the failure kind. */
@StringRes
fun ApiResult.Failure.messageRes(): Int = when (code) {
    "INVALID_CREDENTIALS" -> R.string.error_invalid_credentials
    "CID_NOT_ISSUED" -> R.string.error_cid_not_issued
    "CID_ALREADY_REGISTERED" -> R.string.error_cid_registered
    "NET_ID_TAKEN" -> R.string.error_net_id_taken
    "VALIDATION_FAILED" -> R.string.error_validation
    "INSUFFICIENT_BALANCE" -> R.string.error_insufficient_balance
    "UNKNOWN_PRODUCTS" -> R.string.error_unknown_products
    "PAST_START" -> R.string.error_past_start
    "END_BEFORE_START" -> R.string.error_end_before_start
    "TOO_LONG" -> R.string.error_period_too_long
    "OVERLAP" -> R.string.error_reduction_overlap
    "PRICE" -> R.string.error_reduced_price
    "PREFERENTIAL_BUSY", "COOLDOWN" -> R.string.error_preferential_busy
    "AD_DISPLAYING" -> R.string.error_ad_displaying
    "PHOTO_REQUEST_ACCEPTED" -> R.string.error_photo_accepted
    "TRASH_CLASS_NAME_TAKEN" -> R.string.error_trash_name_taken
    "DUPLICATE_PRODUCTS" -> R.string.error_duplicate_products
    "UNKNOWN_REGIONS" -> R.string.error_unknown_regions
    "NOT_DUPLICABLE" -> R.string.error_not_duplicable
    "UNKNOWN_VARIANTS" -> R.string.error_unknown_variants
    "PRICE_ABOVE_ORIGINAL" -> R.string.error_price_above_original
    "ORDERS_OVERDUE" -> R.string.error_orders_overdue
    "SHOP_SUSPENDED", "MAINTENANCE" -> R.string.error_shop_read_only
    else -> when (kind) {
        ApiResult.Kind.NETWORK -> R.string.error_network
        ApiResult.Kind.UNAUTHORIZED -> R.string.error_unauthorized
        ApiResult.Kind.SERVER, ApiResult.Kind.UNKNOWN -> R.string.error_unknown
    }
}

@StringRes
fun FieldError.messageRes(): Int = when (this) {
    FieldError.REQUIRED -> R.string.field_required
    FieldError.CID_FORMAT -> R.string.field_cid_format
    FieldError.MOBILE_FORMAT -> R.string.field_mobile_format
    FieldError.TOO_LONG -> R.string.field_too_long
    FieldError.BIRTHDAY_FUTURE -> R.string.field_birthday_past
    FieldError.NET_ID_FORMAT -> R.string.field_net_id_format
    FieldError.PASSWORD_SHORT -> R.string.field_password_short
    FieldError.PASSWORD_MISMATCH -> R.string.field_password_mismatch
}
