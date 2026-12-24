package io.github.intelgigabyte.xiaomitool.core.adb.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.intelgigabyte.xiaomitool.core.adb.AdbClient
import io.github.intelgigabyte.xiaomitool.core.adb.XiaomiAdbManager
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class AdbModule {
    @Binds
    @Singleton
    abstract fun bindAdbClient(impl: XiaomiAdbManager): AdbClient
}
