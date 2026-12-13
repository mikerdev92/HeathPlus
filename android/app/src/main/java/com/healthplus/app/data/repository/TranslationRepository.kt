package com.healthplus.app.data.repository

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.local.TranslationDao
import com.healthplus.app.data.local.TranslationEntity
import com.healthplus.app.data.remote.TranslateRequest
import com.healthplus.app.data.remote.TranslationApi
import com.healthplus.app.data.remote.safeApiCall
import com.healthplus.app.domain.AppLanguage
import javax.inject.Inject
import javax.inject.Singleton

/** Translates dynamic content: Room cache first, then translation-service for the misses. */
@Singleton
class TranslationRepository @Inject constructor(
    private val api: TranslationApi,
    private val dao: TranslationDao,
) {
    suspend fun translate(texts: List<String>, to: AppLanguage): ApiResult<List<String>> {
        if (texts.isEmpty()) return ApiResult.Success(emptyList())
        val cached = dao.find(texts, to.tag).associate { it.source to it.translated }
        val missing = texts.filterNot(cached::containsKey).distinct()
        if (missing.isEmpty()) return ApiResult.Success(texts.map(cached::getValue))

        return when (val result = safeApiCall { api.translate(TranslateRequest(missing, to.tag)) }) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> {
                val now = System.currentTimeMillis()
                val fresh = missing.zip(result.data.texts).toMap()
                dao.upsert(fresh.map { (src, out) -> TranslationEntity(src, to.tag, out, now) })
                val all = cached + fresh
                ApiResult.Success(texts.map { all[it] ?: it })
            }
        }
    }
}
