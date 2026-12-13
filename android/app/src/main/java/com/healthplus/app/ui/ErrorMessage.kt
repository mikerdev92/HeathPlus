package com.healthplus.app.ui

import androidx.annotation.StringRes
import com.healthplus.app.R
import com.healthplus.app.core.ApiResult

@StringRes
fun ApiResult.Failure.messageRes(): Int = when (kind) {
    ApiResult.Kind.NETWORK -> R.string.error_network
    ApiResult.Kind.UNAUTHORIZED -> R.string.error_unauthorized
    ApiResult.Kind.SERVER, ApiResult.Kind.UNKNOWN -> R.string.error_unknown
}
