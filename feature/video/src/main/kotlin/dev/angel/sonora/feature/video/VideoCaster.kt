package dev.angel.sonora.feature.video

import dev.angel.sonora.core.domain.model.AudioKind
import dev.angel.sonora.core.domain.model.VideoDetails
import dev.angel.sonora.core.domain.model.VideoStream
import dev.angel.sonora.core.domain.playback.CastController
import dev.angel.sonora.core.domain.playback.CastDevice
import dev.angel.sonora.core.domain.playback.CastStatus
import dev.angel.sonora.core.domain.playback.CastVideo
import dev.angel.sonora.core.domain.playback.VideoCastStatus
import dev.angel.sonora.engine.video.VideoPlayerHolder
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.StateFlow

/** "Transmitir" el video abierto a la Xbox o a una TV de la red. */
@Singleton
class VideoCaster @Inject constructor(private val cast: CastController, private val holder: VideoPlayerHolder) {

    /** Aparatos de la red y el video que se está transmitiendo (si hay). */
    val devices: StateFlow<CastStatus> = cast.status
    val casting: StateFlow<VideoCastStatus?> = cast.videoStatus

    fun search() = cast.search()

    /**
     * Manda el video al aparato en la mejor calidad que entienden la Xbox y las TV: imagen H.264 hasta 1080p (más arriba
     * YouTube solo da VP9/AV1) y sonido AAC. En el teléfono se pausa. false si este video no tiene esas versiones.
     */
    fun castTo(device: CastDevice, details: VideoDetails?): Boolean {
        val stream = details?.streams.orEmpty().filter { it.codec.startsWith(H264) && it.height <= MAX_CAST_HEIGHT }
            .maxWithOrNull(compareBy<VideoStream>({ it.height }, { it.fps }))
        val sound = details?.allAudio.orEmpty().filter { it.mimeType?.contains(MP4) == true }
        val audio =
            sound.filter { it.kind == AudioKind.ORIGINAL }.maxByOrNull { it.bitrateKbps ?: 0 } ?: sound.maxByOrNull { it.bitrateKbps ?: 0 }
        if (details == null || stream == null || audio == null) return false
        cast.castVideo(
            device,
            CastVideo(
                id = details.id,
                title = details.title,
                channel = details.channel,
                thumbnailUrl = details.thumbnailUrl,
                durationMs = details.durationMs,
                videoUrl = stream.url,
                audioUrl = audio.url,
                height = stream.height,
                fps = stream.fps,
                startMs = holder.player.currentPosition,
            ),
        )
        holder.player.pause()
        return true
    }

    fun toggle() = cast.toggleVideo()

    fun seek(positionMs: Long) = cast.seekVideo(positionMs)

    /** Deja de transmitir; el video sigue en el teléfono donde iba en el aparato (en pausa). */
    fun stop() {
        casting.value?.let { holder.player.seekTo(it.positionMs) }
        cast.stopVideo()
    }

    private companion object {
        /** Lo que entienden la Xbox y las TV: H.264 hasta 1080p y sonido AAC (en MP4). */
        const val H264 = "avc1"
        const val MP4 = "mp4"
        const val MAX_CAST_HEIGHT = 1080
    }
}
