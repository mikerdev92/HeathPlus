package com.healthplus.app.di

import com.healthplus.app.data.session.KeystoreTokenCipher
import com.healthplus.app.data.session.TokenCipher
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class SessionModule {
    @Binds
    abstract fun tokenCipher(impl: KeystoreTokenCipher): TokenCipher
}
