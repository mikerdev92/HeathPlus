package com.healthplus.app.data.remote

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.session.SessionStore
import dagger.Lazy
import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import javax.inject.Inject

/** On 401, refreshes the access token once and retries; clears the session if the server refuses the refresh. */
class TokenAuthenticator @Inject constructor(
    private val session: SessionStore,
    private val authApi: Lazy<AuthApi>,
) : Authenticator {

    private val lock = Any()

    override fun authenticate(route: Route?, response: Response): Request? {
        // Decided before taking the lock: the refresh call itself can answer 401 while another request holds the
        // lock waiting for it, and waiting for the lock here would then hang both (and every request behind them).
        if (response.request().url().encodedPath().startsWith("/api/auth/")) return null
        if (response.priorResponse() != null) return null // already retried once
        // One refresh at a time; parallel 401s wait and reuse the new token.
        return synchronized(lock) { refreshAndRetry(response) }
    }

    private fun refreshAndRetry(response: Response): Request? = runBlocking {
        val sent = response.request().header("Authorization")?.removePrefix("Bearer ")
        val current = session.accessToken()
        if (current != null && current != sent) {
            return@runBlocking response.request().withToken(current) // another call already refreshed
        }

        val refresh = session.refreshToken() ?: return@runBlocking null
        when (val result = safeApiCall { authApi.get().refresh(RefreshRequest(refresh)) }) {
            is ApiResult.Success -> {
                session.save(result.data)
                response.request().withToken(result.data.accessToken)
            }
            is ApiResult.Failure -> {
                // Offline: keep the session so the app still opens; sign out only when the server refuses the token.
                if (result.kind != ApiResult.Kind.NETWORK) session.clear()
                null
            }
        }
    }

    private fun Request.withToken(token: String) =
        newBuilder().header("Authorization", "Bearer $token").build()
}
