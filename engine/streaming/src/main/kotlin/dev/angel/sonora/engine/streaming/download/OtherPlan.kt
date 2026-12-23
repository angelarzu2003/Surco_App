package dev.angel.sonora.engine.streaming.download

import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.TrackSource

/**
 * Cuándo vale la pena pedir una descarga rechazada a otro plan. Solo con las canciones y los planes de YouTube: sus
 * direcciones las puede rechazar según el plan y la red; en las demás fuentes hay un solo lugar de donde bajarla.
 */
internal object OtherPlan {
    /** [wantedMime]: el formato elegido. Sin pérdida no se cambia por otra cosa: falla como siempre. */
    fun worthAsking(source: TrackSource, provider: ProviderId, refused: Set<ProviderId>, wantedMime: String? = null): Boolean {
        val fromYouTube = source == TrackSource.YOUTUBE && provider.source == TrackSource.YOUTUBE
        return fromYouTube && provider !in refused && wantedMime?.contains(LOSSLESS, ignoreCase = true) != true
    }

    private const val LOSSLESS = "flac"
}
