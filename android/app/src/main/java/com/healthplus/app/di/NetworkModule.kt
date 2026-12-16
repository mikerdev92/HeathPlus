package com.healthplus.app.di

import com.healthplus.app.BuildConfig
import com.healthplus.app.data.remote.AuthApi
import com.healthplus.app.data.remote.AuthInterceptor
import com.healthplus.app.data.remote.NoticeApi
import com.healthplus.app.data.remote.UserApi
import com.healthplus.app.data.remote.shop.ShopApi
import com.healthplus.app.data.remote.shop.ShopFeedbackApi
import com.healthplus.app.data.remote.shop.ShopFeatureApi
import com.healthplus.app.data.remote.shop.ShopProductApi
import com.healthplus.app.data.remote.shop.ShopStaffApi
import com.healthplus.app.data.remote.shop.ShopThreadApi
import com.healthplus.app.data.remote.shop.ShopOrderApi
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

    @Provides
    @Singleton
    fun shopApi(retrofit: Retrofit): ShopApi = retrofit.create(ShopApi::class.java)

    @Provides
    @Singleton
    fun storeApi(retrofit: Retrofit): com.healthplus.app.data.remote.shop.StoreApi =
        retrofit.create(com.healthplus.app.data.remote.shop.StoreApi::class.java)

    @Provides
    @Singleton
    fun notificationApi(retrofit: Retrofit): com.healthplus.app.data.remote.shop.NotificationApi =
        retrofit.create(com.healthplus.app.data.remote.shop.NotificationApi::class.java)

    @Provides
    @Singleton
    fun shopOrderApi(retrofit: Retrofit): ShopOrderApi = retrofit.create(ShopOrderApi::class.java)

    @Provides
    @Singleton
    fun shopFeedbackApi(retrofit: Retrofit): ShopFeedbackApi = retrofit.create(ShopFeedbackApi::class.java)

    @Provides
    @Singleton
    fun shopStaffApi(retrofit: Retrofit): ShopStaffApi = retrofit.create(ShopStaffApi::class.java)

    @Provides
    @Singleton
    fun shopThreadApi(retrofit: Retrofit): ShopThreadApi = retrofit.create(ShopThreadApi::class.java)

    @Provides
    @Singleton
    fun shopProductApi(retrofit: Retrofit): ShopProductApi = retrofit.create(ShopProductApi::class.java)

    @Provides
    @Singleton
    fun shopFeatureApi(retrofit: Retrofit): ShopFeatureApi = retrofit.create(ShopFeatureApi::class.java)

    @Provides
    @Singleton
    fun warehouseApi(retrofit: Retrofit): com.healthplus.app.data.remote.shop.WarehouseApi =
        retrofit.create(com.healthplus.app.data.remote.shop.WarehouseApi::class.java)

    @Provides
    @Singleton
    fun orderProcessingApi(retrofit: Retrofit): com.healthplus.app.data.remote.shop.OrderProcessingApi =
        retrofit.create(com.healthplus.app.data.remote.shop.OrderProcessingApi::class.java)

    @Provides
    @Singleton
    fun filesApi(retrofit: Retrofit): com.healthplus.app.data.remote.shop.FilesApi =
        retrofit.create(com.healthplus.app.data.remote.shop.FilesApi::class.java)

    @Provides
    @Singleton
    fun analysisApi(retrofit: Retrofit): com.healthplus.app.data.remote.shop.AnalysisApi =
        retrofit.create(com.healthplus.app.data.remote.shop.AnalysisApi::class.java)

    @Provides
    @Singleton
    fun siteApi(retrofit: Retrofit): com.healthplus.app.data.remote.shop.SiteApi =
        retrofit.create(com.healthplus.app.data.remote.shop.SiteApi::class.java)
}
