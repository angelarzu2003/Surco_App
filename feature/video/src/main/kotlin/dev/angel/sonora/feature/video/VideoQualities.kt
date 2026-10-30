package dev.angel.sonora.feature.video

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import dev.angel.sonora.core.domain.model.VideoStream
import android.content.Context
import android.net.ConnectivityManager

/**
 * Qué calidades ofrecer. YouTube da cada resolución en varios códecs; se deja uno por resolución: H.264 primero (todos
 * los teléfonos lo decodifican por hardware y gasta menos batería), luego VP9 y AV1 (los únicos arriba de 1080p).
 */
object VideoQualities {

    /** Una por etiqueta ("1080p", "1080p60"), de mayor a menor, solo las que [decodable] acepta. */
    fun options(streams: List<VideoStream>, decodable: (VideoStream) -> Boolean): List<VideoStream> = streams
        .filter(decodable)
        .groupBy { it.label }
        .map { (_, same) -> same.minBy { codecRank(it.codec) } }
        .sortedWith(compareByDescending<VideoStream> { it.height }.thenByDescending { it.fps })

    /** "Automática": la mejor hasta [maxHeight] (1080p con Wi-Fi, 480p con datos); si ninguna cabe, la menor. */
    fun auto(options: List<VideoStream>, maxHeight: Int): VideoStream? =
        options.firstOrNull { it.height <= maxHeight } ?: options.lastOrNull()

    /** La que eligió el usuario para el video anterior, o la más cercana por debajo (no todos tienen 4K). */
    fun closest(options: List<VideoStream>, height: Int): VideoStream? = auto(options, height)

    private fun codecRank(codec: String): Int = when {
        codec.startsWith("avc") -> 0
        codec.startsWith("vp9") || codec.startsWith("vp09") -> 1
        codec.startsWith("av01") -> 2
        else -> OTHER_CODEC
    }

    fun mimeFor(codec: String): String? = when {
        codec.startsWith("avc") -> "video/avc"
        codec.startsWith("vp9") || codec.startsWith("vp09") -> "video/x-vnd.on2.vp9"
        codec.startsWith("av01") -> "video/av01"
        else -> null
    }

    private const val OTHER_CODEC = 3
}

/** "Automática": con Wi-Fi hasta 1080p; con datos móviles 480p para no gastar el plan. */
internal fun autoHeight(context: Context): Int {
    val metered = context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true
    return if (metered) METERED_HEIGHT else UNMETERED_HEIGHT
}

private const val METERED_HEIGHT = 480
private const val UNMETERED_HEIGHT = 1080

/** Pregunta a los decodificadores del teléfono si pueden con ese códec, tamaño y cuadros por segundo. */
class DeviceDecoders {
    private val decoders: List<MediaCodecInfo> by lazy {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filterNot { it.isEncoder }
    }
    private val cache = mutableMapOf<Triple<String, Int, Int>, Boolean>()

    fun canPlay(stream: VideoStream): Boolean {
        val mime = VideoQualities.mimeFor(stream.codec) ?: return false
        val fps = stream.fps.coerceAtLeast(1)
        return cache.getOrPut(Triple(mime, stream.height, fps)) {
            // Los videos son 16:9 casi siempre; el ancho se deduce del alto.
            val width = stream.height * WIDE / TALL
            decoders.any { info ->
                info.supportedTypes.any { it.equals(mime, ignoreCase = true) } &&
                    runCatching {
                        val video = info.getCapabilitiesForType(mime).videoCapabilities
                        video != null && (
                            video.areSizeAndRateSupported(width, stream.height, fps.toDouble()) ||
                                video.areSizeAndRateSupported(stream.height, width, fps.toDouble())
                            )
                    }.getOrDefault(false)
            }
        }
    }

    private companion object {
        const val WIDE = 16
        const val TALL = 9
    }
}
