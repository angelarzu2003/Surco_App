package dev.angel.sonora.feature.player

import android.content.IntentSender
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.SentAudio
import dev.angel.sonora.core.domain.playback.AudioRouteMonitor
import dev.angel.sonora.core.domain.playback.PlaybackInsights
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

/** Lo que "Calidad de audio" cuenta aparte de la canción: cómo sale del teléfono y qué pedirles a los audífonos. */
@HiltViewModel
class AudioPathViewModel @Inject constructor(insights: PlaybackInsights, private val monitor: AudioRouteMonitor) :
    ViewModel(screenScope()) {
    val sent: StateFlow<SentAudio?> = insights.sent

    suspend fun prepareLink(): IntentSender? = monitor.linkHeadphones()

    fun useBestCodec() = monitor.askBestCodec()
}
