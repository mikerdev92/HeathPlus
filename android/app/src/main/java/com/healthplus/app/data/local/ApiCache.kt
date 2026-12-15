package com.healthplus.app.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

/**
 * Last successful API response per key (JSON), so screens open with data when offline and show it
 * while a refresh runs. [savedAt] is epoch millis.
 */
@Entity(tableName = "api_cache")
data class ApiCacheEntity(@PrimaryKey val key: String, val json: String, val savedAt: Long)

@Dao
interface ApiCacheDao {
    @Query("SELECT * FROM api_cache WHERE `key` = :key")
    suspend fun get(key: String): ApiCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entry: ApiCacheEntity)

    /** Sign-out: another account must never see this one's shop. */
    @Query("DELETE FROM api_cache")
    suspend fun clear()
}
