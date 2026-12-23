package dev.angel.sonora.engine.streaming.download

import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.StreamCandidate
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

    /** Los planes de YouTube que respondieron sin el formato elegido; vacío si alguno lo trae o la fuente no es YouTube. */
    fun lackingFormat(source: TrackSource, options: List<StreamCandidate>, wantedMime: String): Set<ProviderId> {
        if (source != TrackSource.YOUTUBE || options.any { it.mimeType == wantedMime }) return emptySet()
        return options.map { it.provider }.filterTo(mutableSetOf()) { it.source == TrackSource.YOUTUBE }
    }

    private const val LOSSLESS = "flac"
}
