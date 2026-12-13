package com.healthplus.app.data.remote

import com.healthplus.app.core.ApiResult
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import retrofit2.HttpException
import java.io.IOException

private val errorJson = Json { ignoreUnknownKeys = true }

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
    // 4xx bodies carry the backend's error code (e.g. CID_NOT_ISSUED); keep it for the UI.
    val error = e.errorEnvelope()?.error
    val kind = if (e.code() == 401) ApiResult.Kind.UNAUTHORIZED else ApiResult.Kind.SERVER
    ApiResult.Failure(kind, error?.code ?: "HTTP_${e.code()}", error?.message ?: e.message())
} catch (e: IOException) {
    ApiResult.Failure(ApiResult.Kind.NETWORK, message = e.message)
} catch (e: SerializationException) {
    ApiResult.Failure(ApiResult.Kind.UNKNOWN, message = e.message)
}

private fun HttpException.errorEnvelope(): ApiEnvelope<JsonElement>? = runCatching {
    response()?.errorBody()?.string()?.let {
        errorJson.decodeFromString(ApiEnvelope.serializer(JsonElement.serializer()), it)
    }
}.getOrNull()
