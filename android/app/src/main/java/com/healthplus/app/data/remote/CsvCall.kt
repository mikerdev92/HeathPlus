package com.healthplus.app.data.remote

import com.healthplus.app.core.ApiResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ResponseBody
import retrofit2.Response

/**
 * A file download (CSV) on a worker thread: its bytes, or the failure with the server's error code (errors come
 * as the usual JSON envelope).
 */
suspend fun fileCall(call: suspend () -> Response<ResponseBody>): ApiResult<ByteArray> = withContext(Dispatchers.IO) {
    try {
        val r = call()
        val body = r.body()
        if (r.isSuccessful && body != null) ApiResult.Success(body.use { it.bytes() })
        else {
            val text = r.errorBody()?.use { it.string() }.orEmpty()
            val code = Regex("\"code\"\\s*:\\s*\"([A-Z_]+)\"").find(text)?.groupValues?.get(1) ?: "HTTP_${r.code()}"
            ApiResult.Failure(if (r.code() == 401) ApiResult.Kind.UNAUTHORIZED else ApiResult.Kind.SERVER, code, text.take(200))
        }
    } catch (e: java.io.IOException) {
        ApiResult.Failure(ApiResult.Kind.NETWORK, null, e.message)
    }
}
