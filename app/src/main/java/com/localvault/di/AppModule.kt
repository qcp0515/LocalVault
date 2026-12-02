package com.localvault.di

import com.localvault.data.repository.EncryptedVaultRepository
import com.localvault.data.security.AndroidDeviceKeyProtector
import com.localvault.data.security.AtomicMetadataStore
import com.localvault.data.security.DeviceKeyProtector
import com.localvault.data.security.MetadataStore
import com.localvault.domain.repository.VaultRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

@Module
@InstallIn(SingletonComponent::class)
abstract class AppModule {
    @Binds abstract fun keyProtector(impl: AndroidDeviceKeyProtector): DeviceKeyProtector
    @Binds abstract fun metadataStore(impl: AtomicMetadataStore): MetadataStore
    @Binds abstract fun repository(impl: EncryptedVaultRepository): VaultRepository

    companion object {
        @Provides
        @Singleton
        @ApplicationScope
        fun appScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
