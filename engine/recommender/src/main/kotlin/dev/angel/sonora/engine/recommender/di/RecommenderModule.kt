package dev.angel.sonora.engine.recommender.di

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.Multibinds
import dev.angel.sonora.core.domain.diagnostics.backgroundScope
import dev.angel.sonora.core.domain.recommendation.GenreDiscovery
import dev.angel.sonora.core.domain.recommendation.Recommender
import dev.angel.sonora.core.domain.streaming.PopularTracksSource
import dev.angel.sonora.core.domain.streaming.RelatedTracksSource
import dev.angel.sonora.engine.recommender.DefaultGenreDiscovery
import dev.angel.sonora.engine.recommender.DefaultRecommender
import dev.angel.sonora.engine.recommender.RecommenderEnvironment
import dev.angel.sonora.engine.recommender.RecommenderScope
import javax.inject.Singleton
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

@Module
@InstallIn(SingletonComponent::class)
abstract class RecommenderModule {
    @Binds
    abstract fun recommender(impl: DefaultRecommender): Recommender

    @Binds
    abstract fun genreDiscovery(impl: DefaultGenreDiscovery): GenreDiscovery

    /** Fuentes de "a continuación": puede no haber ninguna (sin el módulo de YouTube se recomienda con lo demás). */
    @Multibinds
    abstract fun relatedTracks(): Set<RelatedTracksSource>

    /** Lo más escuchado con sus reproducciones ("Música popular" de la cola): también puede no haber ninguna. */
    @Multibinds
    abstract fun popularTracks(): Set<PopularTracksSource>

    companion object {
        @Provides
        @Singleton
        fun environment(): RecommenderEnvironment = RecommenderEnvironment(System::currentTimeMillis, Random.Default)

        @Provides
        @Singleton
        @RecommenderScope
        fun scope(): CoroutineScope = backgroundScope(Dispatchers.Default)
    }
}
