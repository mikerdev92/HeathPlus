package com.healthplus.app.core

/** Result of a repository call. UI maps [Failure.kind] to a localized message. */
sealed interface ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>
    data class Failure(val kind: Kind, val code: String? = null, val message: String? = null) : ApiResult<Nothing>

    enum class Kind { NETWORK, UNAUTHORIZED, SERVER, UNKNOWN }
}

inline fun <T, R> ApiResult<T>.map(transform: (T) -> R): ApiResult<R> = when (this) {
    is ApiResult.Success -> ApiResult.Success(transform(data))
    is ApiResult.Failure -> this
}
