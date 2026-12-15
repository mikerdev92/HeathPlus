package com.healthplus.app.data.local

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [TranslationEntity::class, NoticeEntity::class, NoticeReadEntity::class, ApiCacheEntity::class],
    version = 3,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun translationDao(): TranslationDao
    abstract fun noticeDao(): NoticeDao
    abstract fun apiCacheDao(): ApiCacheDao
}
