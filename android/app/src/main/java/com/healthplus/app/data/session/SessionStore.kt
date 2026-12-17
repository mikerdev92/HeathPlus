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
 * Holds the JWT pair in app-private storage (not backed up: allowBackup=false), sealed with an Android Keystore key
 * ([TokenCipher]). Tokens saved by older versions in plain text are sealed the first time they are read. A value that
 * can no longer be opened (key store reset) counts as signed out.
 */
@Singleton
class SessionStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cipher: TokenCipher,
) {

    private val store get() = context.sessionDataStore

    val isLoggedIn: Flow<Boolean> = store.data.map { it[ACCESS] != null }

    suspend fun accessToken(): String? = read(ACCESS)
    suspend fun refreshToken(): String? = read(REFRESH)

    private suspend fun read(key: androidx.datastore.preferences.core.Preferences.Key<String>): String? {
        val stored = store.data.first()[key] ?: return null
        if (!TokenCipher.isSealed(stored)) {
            // Written before tokens were sealed: seal it now.
            store.edit { it[key] = seal(stored) }
            return stored
        }
        return cipher.open(stored) ?: run { clear(); null }
    }

    /** Sealed; plain only where the key store is broken (rare devices), so the user still stays signed in offline. */
    private fun seal(plain: String): String = try {
        cipher.seal(plain)
    } catch (e: Exception) {
        android.util.Log.w("SessionStore", "Key store unavailable; token kept unsealed", e)
        plain
    }

    suspend fun save(tokens: TokenPair) {
        store.edit {
            it[ACCESS] = seal(tokens.accessToken)
            it[REFRESH] = seal(tokens.refreshToken)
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
