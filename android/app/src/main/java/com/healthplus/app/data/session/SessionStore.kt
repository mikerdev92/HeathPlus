package com.healthplus.app.data.session

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.healthplus.app.data.remote.TokenPair
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.sessionDataStore by preferencesDataStore(name = "session")

/**
 * Holds the JWT pair in app-private storage (not backed up: allowBackup=false).
 * TODO: wrap values with an Android Keystore key before production release.
 */
@Singleton
class SessionStore @Inject constructor(@ApplicationContext private val context: Context) {

    private val store get() = context.sessionDataStore

    val isLoggedIn: Flow<Boolean> = store.data.map { it[ACCESS] != null }

    suspend fun accessToken(): String? = store.data.first()[ACCESS]
    suspend fun refreshToken(): String? = store.data.first()[REFRESH]

    suspend fun save(tokens: TokenPair) {
        store.edit {
            it[ACCESS] = tokens.accessToken
            it[REFRESH] = tokens.refreshToken
            it[EXPIRES_AT] = System.currentTimeMillis() + tokens.expiresIn * 1000
        }
    }

    suspend fun clear() {
        store.edit { it.clear() }
    }

    private companion object {
        val ACCESS = stringPreferencesKey("access_token")
        val REFRESH = stringPreferencesKey("refresh_token")
        val EXPIRES_AT = longPreferencesKey("expires_at")
    }
}
