package dev.angel.sonora.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.BuildConfig
import dev.angel.sonora.core.domain.config.StreamingConfig
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object ConfigModule {
    /** Las claves de AcoustID, Last.fm y Jamendo vienen de la compilación (`secrets.properties`, vacías si no está). */
    @Provides
    @Singleton
    fun streamingConfig(): StreamingConfig = StreamingConfig(
        acoustIdBuiltInKey = BuildConfig.ACOUSTID_CLIENT_KEY,
        lastFmBuiltInKey = BuildConfig.LASTFM_API_KEY,
        jamendoBuiltInClientId = BuildConfig.JAMENDO_CLIENT_ID,
        ownedFlacCatalogUrl = BuildConfig.OWNED_FLAC_CATALOG_URL,
    )
}
