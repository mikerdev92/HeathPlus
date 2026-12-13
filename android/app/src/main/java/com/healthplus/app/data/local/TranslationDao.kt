package com.healthplus.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface TranslationDao {
    @Query("SELECT * FROM translations WHERE source IN (:sources) AND targetLang = :targetLang")
    suspend fun find(sources: List<String>, targetLang: String): List<TranslationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(items: List<TranslationEntity>)

    @Query("DELETE FROM translations WHERE updatedAt < :before")
    suspend fun deleteOlderThan(before: Long)
}
