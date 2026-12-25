package dev.angel.sonora.engine.playback

import android.content.Context
import android.media.AudioFormat
import android.media.MediaFormat
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import dev.angel.sonora.engine.playback.silence.PcmSink
import dev.angel.sonora.engine.playback.silence.SurcoAudioRenderer

/**
 * Los formatos con pérdida (Opus, AAC, MP3, Vorbis) se decodifican en 16 bits, como en las demás apps.
 *
 * Con la salida en coma flotante encendida (para Hi-Res), Media3 le pide coma flotante a todos los decodificadores del
 * teléfono. Algunos de fabricante la entregan mal y se oye interferencia, "como de radio", en esas canciones, con
 * audífonos y descargadas también (reporte SR-W2KGT2: Xiaomi 15T, Android 15, Opus de YouTube). Opus, AAC y MP3 no
 * ganan nada con coma flotante; lo demás sigue igual que antes.
 *
 * El mismo reproductor de audio lleva "Saltar silencios" ([skipSilence], se consulta sobre la marcha).
 */
@OptIn(UnstableApi::class)
internal class LossyPcmRenderersFactory(context: Context, private val skipSilence: () -> Boolean) : DefaultRenderersFactory(context) {

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        val built = ArrayList<Renderer>()
        super.buildAudioRenderers(
            context,
            extensionRendererMode,
            mediaCodecSelector,
            enableDecoderFallback,
            audioSink,
            eventHandler,
            eventListener,
            built,
        )
        // El de Media3 se cambia por el mismo, con el ajuste de 16 bits; los demás (si los hay) quedan tal cual.
        built.mapTo(out) { renderer ->
            if (renderer.javaClass == MediaCodecAudioRenderer::class.java) {
                SurcoAudioRenderer(
                    context,
                    codecAdapterFactory,
                    mediaCodecSelector,
                    enableDecoderFallback,
                    eventHandler,
                    eventListener,
                    PcmSink(audioSink),
                    skipSilence,
                )
            } else {
                renderer
            }
        }
    }
}

/** La regla, aparte para probarla: a un decodificador con pérdida al que se le pidió coma flotante se le piden 16 bits. */
internal object LossyPcm {
    private val LOSSY = setOf(MimeTypes.AUDIO_OPUS, MimeTypes.AUDIO_AAC, MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_VORBIS)

    fun adjust(mediaFormat: MediaFormat, codecMimeType: String): MediaFormat {
        val float = mediaFormat.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
            mediaFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
        if (float && codecMimeType in LOSSY) mediaFormat.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        return mediaFormat
    }
}
