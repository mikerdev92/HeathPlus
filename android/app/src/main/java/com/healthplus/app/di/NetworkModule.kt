package com.healthplus.app.di

import com.healthplus.app.BuildConfig
import com.healthplus.app.data.remote.AuthApi
import com.healthplus.app.data.remote.AuthInterceptor
import com.healthplus.app.data.remote.NoticeApi
import com.healthplus.app.data.remote.UserApi
import com.healthplus.app.data.remote.TokenAuthenticator
import com.healthplus.app.data.remote.TranslationApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import com.healthplus.app.data.remote.JsonConverterFactory
import com.healthplus.app.data.remote.enableTls12OnOldAndroid
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun json(): Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    @Provides
    @Singleton
    fun okHttp(auth: AuthInterceptor, authenticator: TokenAuthenticator): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor(auth)
            .authenticator(authenticator)
            .enableTls12OnOldAndroid()
            .apply {
                if (BuildConfig.DEBUG) {
                    addInterceptor(HttpLoggingInterceptor().setLevel(HttpLoggingInterceptor.Level.BASIC))
                }
            }
            .build()

    @Provides
    @Singleton
    fun retrofit(client: OkHttpClient, json: Json): Retrofit = Retrofit.Builder()
        .baseUrl(BuildConfig.API_BASE_URL)
        .client(client)
        .addConverterFactory(JsonConverterFactory(json))
        .build()

    @Provides
    @Singleton
    fun authApi(retrofit: Retrofit): AuthApi = retrofit.create(AuthApi::class.java)

    @Provides
    @Singleton
    fun translationApi(retrofit: Retrofit): TranslationApi = retrofit.create(TranslationApi::class.java)

    @Provides
    @Singleton
    fun userApi(retrofit: Retrofit): UserApi = retrofit.create(UserApi::class.java)

    @Provides
    @Singleton
    fun noticeApi(retrofit: Retrofit): NoticeApi = retrofit.create(NoticeApi::class.java)
}
