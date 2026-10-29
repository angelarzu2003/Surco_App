package dev.angel.sonora.core.security.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.core.security.AeadProvider
import dev.angel.sonora.core.security.KeystoreAeadProvider

@Module
@InstallIn(SingletonComponent::class)
abstract class SecurityModule {
    @Binds
    abstract fun bindAeadProvider(impl: KeystoreAeadProvider): AeadProvider
}
