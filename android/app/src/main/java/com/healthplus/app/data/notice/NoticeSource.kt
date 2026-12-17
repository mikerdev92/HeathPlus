package com.healthplus.app.data.notice

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.NoticeDto

/** Where notices come from: the notice API (src/remote, every flavor). */
interface NoticeSource {
    suspend fun fetch(): ApiResult<List<NoticeDto>>
}
