package dev.angel.sonora.engine.playback.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.core.domain.playback.AudioRouteMonitor
import dev.angel.sonora.core.domain.playback.AudioSpectrum
import dev.angel.sonora.core.domain.playback.CastController
import dev.angel.sonora.core.domain.playback.PlayQueue
import dev.angel.sonora.core.domain.playback.PlaybackController
import dev.angel.sonora.core.domain.playback.PlaybackInsights
import dev.angel.sonora.core.domain.repository.EmbeddedLyricsSource
import dev.angel.sonora.core.domain.streaming.AudioPreloader
import dev.angel.sonora.engine.playback.LiveQueue
import dev.angel.sonora.engine.playback.MediaControllerPlaybackController
import dev.angel.sonora.engine.playback.PlaybackInsightsRecorder
import dev.angel.sonora.engine.playback.cast.DlnaCastController
import dev.angel.sonora.engine.playback.effects.VisualizerSpectrum
import dev.angel.sonora.engine.playback.lyrics.Media3EmbeddedLyrics
import dev.angel.sonora.engine.playback.route.AndroidAudioRouteMonitor
import dev.angel.sonora.engine.playback.streaming.CacheAudioPreloader

@Module
@InstallIn(SingletonComponent::class)
abstract class PlaybackModule {
    @Binds
    abstract fun bindPlaybackController(impl: MediaControllerPlaybackController): PlaybackController

    @Binds
    abstract fun bindPlayQueue(impl: LiveQueue): PlayQueue

    /** Cómo suena por dentro, para "Reportar un problema". */
    @Binds
    abstract fun bindPlaybackInsights(impl: PlaybackInsightsRecorder): PlaybackInsights

    @Binds
    abstract fun bindAudioRouteMonitor(impl: AndroidAudioRouteMonitor): AudioRouteMonitor

    @Binds
    abstract fun bindAudioSpectrum(impl: VisualizerSpectrum): AudioSpectrum

    @Binds
    abstract fun bindCastController(impl: DlnaCastController): CastController

    @Binds
    abstract fun bindEmbeddedLyrics(impl: Media3EmbeddedLyrics): EmbeddedLyricsSource

    /** Inicio, Búsqueda y la cola dejan listo el comienzo de las canciones que probablemente se toquen. */
    @Binds
    abstract fun bindAudioPreloader(impl: CacheAudioPreloader): AudioPreloader
}
