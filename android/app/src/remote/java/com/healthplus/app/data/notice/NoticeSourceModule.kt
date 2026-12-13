package com.healthplus.app.data.notice

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.NoticeApi
import com.healthplus.app.data.remote.NoticeDto
import com.healthplus.app.data.remote.safeApiCall
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject

class RemoteNoticeSource @Inject constructor(private val api: NoticeApi) : NoticeSource {
    override suspend fun fetch(): ApiResult<List<NoticeDto>> = safeApiCall { api.list() }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class NoticeSourceModule {
    @Binds
    abstract fun source(impl: RemoteNoticeSource): NoticeSource
}
