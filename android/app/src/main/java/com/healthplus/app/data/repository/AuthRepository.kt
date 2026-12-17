package com.healthplus.app.data.repository

import com.healthplus.app.core.ApiResult
import com.healthplus.app.core.map
import com.healthplus.app.data.remote.AuthApi
import com.healthplus.app.data.remote.CachedCall
import com.healthplus.app.data.remote.ChangePasswordRequest
import com.healthplus.app.data.remote.LoginRequest
import com.healthplus.app.data.remote.RefreshRequest
import com.healthplus.app.data.remote.RegisterRequest
import com.healthplus.app.data.remote.TokenPair
import com.healthplus.app.data.remote.safeApiCall
import com.healthplus.app.data.session.SessionStore
import com.healthplus.app.domain.AppLanguage
import com.healthplus.app.domain.RegistrationForm
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepository @Inject constructor(
    private val api: AuthApi,
    private val session: SessionStore,
    private val users: UserRepository,
    private val cache: CachedCall,
    private val store: com.healthplus.app.data.store.StoreRepository,
    private val notifications: com.healthplus.app.data.notify.NotificationRepository,
) {
    val isLoggedIn: Flow<Boolean> = session.isLoggedIn

    /** Signs in with the issued CID, the Net ID chosen at registration and the password. */
    suspend fun login(cid: String, netId: String, password: String): ApiResult<Unit> =
        safeApiCall { api.login(LoginRequest(cid.trim().uppercase(), netId.trim(), password)) }.saveSession()

    /** Registers with an issued CID; signs the user in on success. Call only with a validated form. */
    suspend fun register(form: RegistrationForm): ApiResult<Unit> = safeApiCall {
        api.register(
            RegisterRequest(
                cid = form.cid.trim().uppercase(),
                mobile = form.mobile,
                name = form.name.trim(),
                gender = requireNotNull(form.gender).name,
                birthday = requireNotNull(form.birthday).toIso(),
                job = form.job.trim(),
                netId = form.netId.trim(),
                password = form.password,
                passwordConfirm = form.passwordConfirm,
                locale = AppLanguage.current().tag,
            ),
        )
    }.saveSession()

    /**
     * Changes the signed-in user's password. The server ends every other sign-in and returns new tokens for this
     * device, which are kept (the user stays signed in here; nothing else changes).
     */
    suspend fun changePassword(current: String, next: String, confirm: String): ApiResult<Unit> {
        val r = safeApiCall { api.changePassword(ChangePasswordRequest(current, next, confirm)) }
        if (r is ApiResult.Success) session.save(r.data)
        return r.map { }
    }

    suspend fun logout() {
        session.refreshToken()?.let { safeApiCall { api.logout(RefreshRequest(it)) } }
        session.clear()
        users.clear()
        cache.clear()
        store.clear()
        notifications.clear()
        com.healthplus.app.data.store.AppMode.clear()
    }

    private suspend fun ApiResult<TokenPair>.saveSession(): ApiResult<Unit> {
        if (this is ApiResult.Success) {
            // A new sign-in: the role (owns a shop or not) is asked again before the pages open.
            com.healthplus.app.data.store.AppMode.clear()
            store.clear()
            notifications.clear()
            session.save(data)
        }
        return map { }
    }
}
