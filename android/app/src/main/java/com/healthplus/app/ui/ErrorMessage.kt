package com.healthplus.app.ui

import androidx.annotation.StringRes
import com.healthplus.app.R
import com.healthplus.app.core.ApiResult
import com.healthplus.app.domain.FieldError

/** Localized message for a failed call; backend error codes first, then the failure kind. */
@StringRes
fun ApiResult.Failure.messageRes(): Int = when (code) {
    "INVALID_CREDENTIALS" -> R.string.error_invalid_credentials
    "NOTHING_TO_RESET" -> R.string.error_nothing_to_reset
    "NO_PRICE" -> R.string.error_no_price
    "TOO_MANY_HINTS" -> R.string.error_too_many_hints
    "HINT_TOO_LONG" -> R.string.error_hint_too_long
    "PERMISSION_DENIED" -> R.string.error_permission_denied
    "UNKNOWN_DELIVERER" -> R.string.error_unknown_deliverer
    "TEAM_FULL" -> R.string.error_team_full
    "NOTHING_TO_PAY" -> R.string.error_nothing_to_pay
    "NOT_DELIVERED" -> R.string.error_not_delivered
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
    "ALREADY_DECIDED" -> R.string.error_already_decided
    "NOT_APPROVED" -> R.string.error_not_approved
    "NOT_PACKED" -> R.string.error_not_packed
    "NOT_SAME_ADDRESS" -> R.string.error_not_same_address
    "OTHER_SHIPMENT" -> R.string.error_other_shipment
    "TOO_MANY_RETURNED" -> R.string.error_too_many_returned
    "REFUND_TOO_HIGH" -> R.string.error_refund_too_high
    "UNKNOWN_ITEM" -> R.string.error_unknown_item
    "STORAGE_FULL" -> R.string.error_storage_full
    "FILE_IN_USE" -> R.string.error_file_in_use
    "BAD_TYPE" -> R.string.error_bad_type
    "BAD_SIZE" -> R.string.error_bad_size
    "IMAGE_NOT_APPROVED" -> R.string.error_image_not_approved
    "NOT_SUBMITTABLE", "NOT_UNDER_REVIEW" -> R.string.error_not_submittable
    "TOO_MANY_IMAGES" -> R.string.error_too_many_images
    "IMAGE_REQUIRED" -> R.string.error_image_required
    "LISTING_GONE" -> R.string.error_listing_gone
    "EXPIRED" -> R.string.error_expired
    "NOT_ENOUGH_STOCK" -> R.string.error_not_enough_stock
    "MORE_THAN_OWED" -> R.string.error_more_than_owed
    "HAS_OPTIONS" -> R.string.error_has_options
    "CONSIGNOR_DISABLED" -> R.string.error_consignor_disabled
    "NOT_CONSIGNOR" -> R.string.error_not_consignor
    "BELOW_MIN_PRICE" -> R.string.error_below_min_price
    "PENDING_CHANGE" -> R.string.change_sent
    "SAME_PRICE" -> R.string.error_same_price
    "CONSIGNOR_EXISTS" -> R.string.cs_exists
    "PAYMENT_PENDING" -> R.string.cp_payment_pending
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
    FieldError.MOBILE_PREFIX -> R.string.field_mobile_prefix
    FieldError.TOO_LONG -> R.string.field_too_long
    FieldError.BIRTHDAY_FUTURE -> R.string.field_birthday_past
    FieldError.NET_ID_FORMAT -> R.string.field_net_id_format
    FieldError.PASSWORD_SHORT -> R.string.field_password_short
    FieldError.PASSWORD_MISMATCH -> R.string.field_password_mismatch
}
