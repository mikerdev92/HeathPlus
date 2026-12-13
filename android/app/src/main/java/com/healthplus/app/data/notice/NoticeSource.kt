package com.healthplus.app.data.notice

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.NoticeDto

/** Where notices come from. Bound per flavor: sample data in dev, the API in staging/prod. */
interface NoticeSource {
    suspend fun fetch(): ApiResult<List<NoticeDto>>
}
