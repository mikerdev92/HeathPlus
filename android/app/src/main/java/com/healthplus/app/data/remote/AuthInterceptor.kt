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
            // On the role page: the shop's calls act on the shop the user works for (the server checks the role).
            val shop = com.healthplus.app.data.store.AppMode.actingShopId
            val path = chain.request().url().encodedPath()
            if (shop != null && path.startsWith("/api/shop/") && SELF_PATHS.none { path.startsWith(it) }) header("X-Shop-Id", shop.toString())
        }.build()
        return chain.proceed(request)
    }

    private companion object {
        /** The user's own (store, inbox, roles, consignor page) calls never act for a shop. */
        val SELF_PATHS = listOf("/api/shop/store", "/api/shop/notifications", "/api/shop/me/roles", "/api/shop/consignor/")
    }
}
