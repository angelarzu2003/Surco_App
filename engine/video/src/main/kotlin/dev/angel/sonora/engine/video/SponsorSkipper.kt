package dev.angel.sonora.engine.video

import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.SkipSegment

/**
 * Salta solos los tramos de SponsorBlock: un mensaje del reproductor al inicio de cada tramo lleva al final. Los
 * mensajes no se borran al usarse, así que si se regresa antes del tramo se vuelve a saltar.
 */
@OptIn(UnstableApi::class)
class SponsorSkipper(private val player: ExoPlayer, private val onSkipped: (SkipSegment) -> Unit) {

    private var segments = emptyList<SkipSegment>()
    private val messages = mutableListOf<PlayerMessage>()

    fun set(segments: List<SkipSegment>) {
        this.segments = segments
        schedule()
    }

    /** Al cambiar la fuente (otra calidad, un respaldo) los mensajes anteriores se pierden: se vuelven a poner. */
    fun schedule() {
        cancelMessages()
        if (player.currentTimeline.isEmpty) return
        segments.forEach { segment ->
            runCatching {
                player.createMessage { _, _ -> skip(segment) }
                    .setLooper(Looper.getMainLooper())
                    .setPosition(segment.startMs)
                    .setDeleteAfterDelivery(false)
                    .send()
            }.onSuccess { messages += it }.onFailure { Faults.note(ErrorCode.VIDEO_SKIP_PARTS, it) }
        }
    }

    fun clear() {
        segments = emptyList()
        cancelMessages()
    }

    private fun skip(segment: SkipSegment) {
        // Si ya casi termina el tramo (o se buscó a mano dentro de él cerca del final), no vale la pena saltar.
        if (player.currentPosition < segment.endMs - MIN_WORTH_SKIPPING_MS) {
            player.seekTo(segment.endMs)
            onSkipped(segment)
        }
    }

    private fun cancelMessages() {
        messages.forEach { it.cancel() }
        messages.clear()
    }

    private companion object {
        const val MIN_WORTH_SKIPPING_MS = 1_000L
    }
}
