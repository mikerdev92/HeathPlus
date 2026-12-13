package com.healthplus.app.data.repository

import com.healthplus.app.core.ApiResult
import com.healthplus.app.core.map
import com.healthplus.app.data.remote.AuthApi
import com.healthplus.app.data.remote.LoginRequest
import com.healthplus.app.data.remote.RefreshRequest
import com.healthplus.app.data.remote.safeApiCall
import com.healthplus.app.data.session.SessionStore
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepository @Inject constructor(
    private val api: AuthApi,
    private val session: SessionStore,
) {
    val isLoggedIn: Flow<Boolean> = session.isLoggedIn

    suspend fun login(email: String, password: String): ApiResult<Unit> {
        val result = safeApiCall { api.login(LoginRequest(email.trim(), password)) }
        if (result is ApiResult.Success) session.save(result.data)
        return result.map { }
    }

    suspend fun logout() {
        session.refreshToken()?.let { safeApiCall { api.logout(RefreshRequest(it)) } }
        session.clear()
    }
}
