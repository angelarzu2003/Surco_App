package dev.angel.sonora.core.data.di

import android.os.Build
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.core.data.library.ContentPhoneFiles
import dev.angel.sonora.core.data.library.PhoneFiles
import dev.angel.sonora.core.data.quality.DefaultQualityImprover
import dev.angel.sonora.core.data.quality.JobQualityReviewWork
import dev.angel.sonora.core.data.quality.QualityReviewWork
import dev.angel.sonora.core.data.quality.WorkManagerQualityReviewWork
import dev.angel.sonora.core.domain.streaming.QualityImprover
import javax.inject.Provider

/** "Mejorar calidad": buscar y poner una versión mejor de cada canción. */
@Module
@InstallIn(SingletonComponent::class)
abstract class QualityModule {
    @Binds
    abstract fun bindQualityImprover(impl: DefaultQualityImprover): QualityImprover

    @Binds
    abstract fun bindPhoneFiles(impl: ContentPhoneFiles): PhoneFiles

    companion object {
        /** Antes de Android 14 no existen las transferencias pedidas por el usuario. */
        @Provides
        fun provideQualityReviewWork(
            job: Provider<JobQualityReviewWork>,
            worker: Provider<WorkManagerQualityReviewWork>,
        ): QualityReviewWork = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) job.get() else worker.get()
    }
}
