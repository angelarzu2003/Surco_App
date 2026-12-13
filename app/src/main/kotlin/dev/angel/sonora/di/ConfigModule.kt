package dev.angel.sonora.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.BuildConfig
import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.DeviceIntegrity
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object ConfigModule {
    /**
     * Las claves de AcoustID, Last.fm y Jamendo vienen de la compilación (`secrets.properties`, vacías si no está). En
     * la de producción van escondidas con la huella de la firma ([HiddenSecrets]).
     */
    @Provides
    @Singleton
    fun streamingConfig(integrity: DeviceIntegrity): StreamingConfig {
        val cert = integrity.report.certSha256
        return StreamingConfig(
            acoustIdBuiltInKey = HiddenSecrets.reveal(BuildConfig.ACOUSTID_CLIENT_KEY, cert),
            lastFmBuiltInKey = HiddenSecrets.reveal(BuildConfig.LASTFM_API_KEY, cert),
            jamendoBuiltInClientId = HiddenSecrets.reveal(BuildConfig.JAMENDO_CLIENT_ID, cert),
            ownedFlacCatalogUrl = HiddenSecrets.reveal(BuildConfig.OWNED_FLAC_CATALOG_URL, cert),
        )
    }
}
