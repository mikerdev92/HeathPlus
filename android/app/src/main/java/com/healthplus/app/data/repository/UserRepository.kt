package com.healthplus.app.data.repository

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.UserApi
import com.healthplus.app.data.remote.UserDto
import com.healthplus.app.data.remote.safeApiCall
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.profileCache by preferencesDataStore(name = "profile_cache")
private val PROFILE = stringPreferencesKey("me")

/**
 * The signed-in user's profile (user-service GET /api/users/me) for the drawer and User page.
 * The last profile fetched is kept on the device, so it still shows when the app starts offline;
 * a failed refresh keeps it.
 */
@Singleton
class UserRepository @Inject constructor(
    private val api: UserApi,
    @ApplicationContext private val context: Context,
    private val json: Json,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _profile = MutableStateFlow<UserDto?>(null)
    val profile: StateFlow<UserDto?> = _profile.asStateFlow()

    init {
        scope.launch {
            val cached = context.profileCache.data.first()[PROFILE] ?: return@launch
            val dto = runCatching { json.decodeFromString(UserDto.serializer(), cached) }.getOrNull()
            if (_profile.value == null) _profile.value = dto
        }
    }

    suspend fun refresh(): ApiResult<Unit> {
        val result = safeApiCall { api.me() }
        if (result is ApiResult.Success) {
            _profile.value = result.data
            context.profileCache.edit { it[PROFILE] = json.encodeToString(UserDto.serializer(), result.data) }
        }
        return if (result is ApiResult.Failure) result else ApiResult.Success(Unit)
    }

    /** On sign-out: forget the profile, on the device too. */
    fun clear() {
        _profile.value = null
        scope.launch { context.profileCache.edit { it.clear() } }
    }
}
