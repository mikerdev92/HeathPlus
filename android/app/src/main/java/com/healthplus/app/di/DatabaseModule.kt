package com.healthplus.app.di

import android.content.Context
import androidx.room.Room
import com.healthplus.app.data.local.ApiCacheDao
import com.healthplus.app.data.local.AppDatabase
import com.healthplus.app.data.local.NoticeDao
import com.healthplus.app.data.local.TranslationDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "healthplus.db").build()

    @Provides
    fun translationDao(db: AppDatabase): TranslationDao = db.translationDao()

    @Provides
    fun noticeDao(db: AppDatabase): NoticeDao = db.noticeDao()

    @Provides
    fun apiCacheDao(db: AppDatabase): ApiCacheDao = db.apiCacheDao()
}
