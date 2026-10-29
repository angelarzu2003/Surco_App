package dev.angel.sonora.engine.audio.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.core.domain.recommendation.AnalysisScheduler
import dev.angel.sonora.core.domain.recommendation.AudioAnalyzer
import dev.angel.sonora.core.domain.recommendation.AudioFingerprinter
import dev.angel.sonora.core.domain.recommendation.VectorEngine
import dev.angel.sonora.engine.audio.NativeAudioAnalyzer
import dev.angel.sonora.engine.audio.NativeFingerprinter
import dev.angel.sonora.engine.audio.NativeVectorEngine
import dev.angel.sonora.engine.audio.WorkManagerAnalysisScheduler

@Module
@InstallIn(SingletonComponent::class)
abstract class AudioAnalysisModule {
    @Binds
    abstract fun analyzer(impl: NativeAudioAnalyzer): AudioAnalyzer

    @Binds
    abstract fun vectors(impl: NativeVectorEngine): VectorEngine

    @Binds
    abstract fun scheduler(impl: WorkManagerAnalysisScheduler): AnalysisScheduler

    @Binds
    abstract fun fingerprinter(impl: NativeFingerprinter): AudioFingerprinter
}
