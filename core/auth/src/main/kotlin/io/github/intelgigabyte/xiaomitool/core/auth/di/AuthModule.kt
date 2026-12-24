package io.github.intelgigabyte.xiaomitool.core.auth.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.intelgigabyte.xiaomitool.core.auth.AuthGate
import io.github.intelgigabyte.xiaomitool.core.auth.AuthRepository
import io.github.intelgigabyte.xiaomitool.core.auth.NoOpAuthGate
import io.github.intelgigabyte.xiaomitool.core.auth.NoOpAuthRepository
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class AuthModule {
    @Binds
    @Singleton
    abstract fun bindAuthRepository(impl: NoOpAuthRepository): AuthRepository

    @Binds
    @Singleton
    abstract fun bindAuthGate(impl: NoOpAuthGate): AuthGate
}
