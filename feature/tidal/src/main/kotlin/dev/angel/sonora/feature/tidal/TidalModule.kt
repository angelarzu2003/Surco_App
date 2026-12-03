package dev.angel.sonora.feature.tidal

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class TidalModule {
    @Binds
    abstract fun account(impl: SdkTidal): TidalAccount

    @Binds
    abstract fun player(impl: SdkTidal): TidalPlayer

    @Binds
    abstract fun catalog(impl: ApiTidalCatalog): TidalCatalog
}
