package dev.angel.sonora.engine.youtube

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import dev.angel.sonora.core.domain.streaming.SourceProvider

@Module
@InstallIn(SingletonComponent::class)
abstract class YouTubeModule {
    @Binds
    @IntoSet
    abstract fun newPipe(impl: NewPipeProvider): SourceProvider
}
