package com.healthplus.app.data.remote

import com.healthplus.app.core.ApiResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class SafeApiCallTest {

    @Test
    fun `successful envelope maps to Success`() = runTest {
        val r = safeApiCall { ApiEnvelope(success = true, data = "ok") }
        assertEquals(ApiResult.Success("ok"), r)
    }

    @Test
    fun `error envelope maps to server Failure with code`() = runTest {
        val r = safeApiCall<String> { ApiEnvelope(false, null, ApiErrorDto("BAD", "nope")) }
        assertEquals(ApiResult.Failure(ApiResult.Kind.SERVER, "BAD", "nope"), r)
    }

    @Test
    fun `IOException maps to network Failure`() = runTest {
        val r = safeApiCall<String> { throw IOException("offline") }
        assertEquals(ApiResult.Kind.NETWORK, (r as ApiResult.Failure).kind)
    }
}
