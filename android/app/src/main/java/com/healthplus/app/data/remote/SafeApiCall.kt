package com.healthplus.app.data.remote

import com.healthplus.app.core.ApiResult
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import java.io.IOException

/** Runs a Retrofit call and turns the envelope / exceptions into an [ApiResult]. */
suspend fun <T> safeApiCall(call: suspend () -> ApiEnvelope<T>): ApiResult<T> = try {
    val envelope = call()
    val data = envelope.data
    if (envelope.success && data != null) {
        ApiResult.Success(data)
    } else {
        ApiResult.Failure(ApiResult.Kind.SERVER, envelope.error?.code, envelope.error?.message)
    }
} catch (e: CancellationException) {
    throw e
} catch (e: HttpException) {
    val kind = if (e.code() == 401) ApiResult.Kind.UNAUTHORIZED else ApiResult.Kind.SERVER
    ApiResult.Failure(kind, "HTTP_${e.code()}", e.message())
} catch (e: IOException) {
    ApiResult.Failure(ApiResult.Kind.NETWORK, message = e.message)
} catch (e: SerializationException) {
    ApiResult.Failure(ApiResult.Kind.UNKNOWN, message = e.message)
}
