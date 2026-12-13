package com.healthplus.app.data.remote

import com.healthplus.app.data.session.SessionStore
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Response
import javax.inject.Inject

/** Adds the bearer token and the user's language to every request. */
class AuthInterceptor @Inject constructor(private val session: SessionStore) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val token = runBlocking { session.accessToken() }
        val request = chain.request().newBuilder().apply {
            token?.let { header("Authorization", "Bearer $it") }
            header("Accept-Language", androidx.core.os.LocaleListCompat.getDefault().toLanguageTags().substringBefore(','))
        }.build()
        return chain.proceed(request)
    }
}
