package com.healthplus.app.data.notice

import com.healthplus.app.core.ApiResult
import android.util.Log
import com.healthplus.app.data.remote.NoticeApi
import com.healthplus.app.data.remote.NoticeDto
import com.healthplus.app.data.remote.safeApiCall
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject

/**
 * DEV ONLY: the real notice API (GET /api/notices via the gateway), falling back to sample notices
 * when no backend is reachable (network error or a gateway/service that is down).
 * Staging/prod use the API only (src/remote).
 */
class DevNoticeSource @Inject constructor(private val api: NoticeApi) : NoticeSource {
    override suspend fun fetch(): ApiResult<List<NoticeDto>> {
        val result = safeApiCall { api.list() }
        if (result is ApiResult.Failure && result.kind in FALLBACK_KINDS) {
            Log.i(TAG, "Notice API unavailable (${result.kind}); using sample notices")
            return ApiResult.Success(SAMPLES)
        }
        return result
    }

    private companion object {
        const val TAG = "DevNoticeSource"
        val FALLBACK_KINDS = setOf(ApiResult.Kind.NETWORK, ApiResult.Kind.SERVER)
        val SAMPLES = listOf(
            NoticeDto(12, "System maintenance on Dec 20, 02:00–04:00",
                "Ordering and payment will be unavailable during scheduled maintenance on December 20 from 02:00 to 04:00. " +
                    "Orders placed before maintenance will be processed as normal.", true, "2026-12-13T09:00:00Z"),
            NoticeDto(11, "Updated privacy policy",
                "We have updated our privacy policy to explain how health and order data are stored. " +
                    "The new policy takes effect on January 1, 2027.", true, "2026-12-10T08:30:00Z"),
            NoticeDto(10, "Winter flu vaccine now available",
                "Flu vaccines are now in stock at all partner pharmacies. Book a slot from the Products tab.",
                false, "2026-12-09T10:00:00Z"),
            NoticeDto(9, "Free delivery on orders over ¥99",
                "Until December 31, orders over ¥99 ship free to all supported regions.", false, "2026-12-07T12:00:00Z"),
            NoticeDto(8, "New: order tracking",
                "You can now follow each order from dispatch to delivery on the Orders tab.", false, "2026-12-05T09:15:00Z"),
            NoticeDto(7, "Holiday opening hours",
                "Customer support hours change over the New Year holiday: 10:00–16:00 from Dec 31 to Jan 2.",
                false, "2026-12-03T11:00:00Z"),
            NoticeDto(6, "Share your suggestions",
                "Tell us what products or features you would like to see using the Suggestions tab.", false, "2026-11-28T14:00:00Z"),
            NoticeDto(5, "Chinese and English language support",
                "Switch the app language at any time from the Home tab. Notices are translated automatically.",
                false, "2026-11-25T09:00:00Z"),
            NoticeDto(4, "Prescription upload guidance",
                "Upload a clear photo of the full prescription, including the doctor's signature and date.",
                false, "2026-11-20T10:30:00Z"),
            NoticeDto(3, "Welcome to HealthPlus",
                "Thank you for registering. Your CID links your account to your health records.", false, "2026-11-15T08:00:00Z"),
        )
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class NoticeSourceModule {
    @Binds
    abstract fun source(impl: DevNoticeSource): NoticeSource
}
