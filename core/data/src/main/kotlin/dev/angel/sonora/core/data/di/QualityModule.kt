package dev.angel.sonora.core.data.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.core.data.quality.DefaultQualityImprover
import dev.angel.sonora.core.data.quality.QualityReviewWork
import dev.angel.sonora.core.data.quality.WorkManagerQualityReviewWork
import dev.angel.sonora.core.domain.streaming.QualityImprover

/** "Mejorar calidad": buscar y poner una versión mejor de cada canción. */
@Module
@InstallIn(SingletonComponent::class)
abstract class QualityModule {
    @Binds
    abstract fun bindQualityImprover(impl: DefaultQualityImprover): QualityImprover

    @Binds
    abstract fun bindQualityReviewWork(impl: WorkManagerQualityReviewWork): QualityReviewWork
}
