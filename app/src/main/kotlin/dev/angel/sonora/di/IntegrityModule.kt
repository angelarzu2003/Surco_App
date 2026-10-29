package dev.angel.sonora.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.BuildConfig
import dev.angel.sonora.core.domain.model.DeviceIntegrity
import dev.angel.sonora.core.security.AndroidDeviceIntegrity
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object IntegrityModule {
    /** La huella esperada viene de la compilación (vacía en las de prueba). */
    @Provides
    @Singleton
    fun integrity(@ApplicationContext context: Context): DeviceIntegrity = AndroidDeviceIntegrity(context, BuildConfig.RELEASE_CERT_SHA256)
}
