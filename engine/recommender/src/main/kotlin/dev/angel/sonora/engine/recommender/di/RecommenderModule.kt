package dev.angel.sonora.engine.recommender.di

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.core.domain.recommendation.Recommender
import dev.angel.sonora.engine.recommender.DefaultRecommender
import dev.angel.sonora.engine.recommender.RecommenderEnvironment
import dev.angel.sonora.engine.recommender.RecommenderScope
import javax.inject.Singleton
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

@Module
@InstallIn(SingletonComponent::class)
abstract class RecommenderModule {
    @Binds
    abstract fun recommender(impl: DefaultRecommender): Recommender

    companion object {
        @Provides
        @Singleton
        fun environment(): RecommenderEnvironment = RecommenderEnvironment(System::currentTimeMillis, Random.Default)

        @Provides
        @Singleton
        @RecommenderScope
        fun scope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
