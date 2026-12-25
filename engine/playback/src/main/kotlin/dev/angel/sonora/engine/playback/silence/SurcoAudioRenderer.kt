package dev.angel.sonora.engine.playback.silence

import android.content.Context
import android.media.MediaFormat
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import dev.angel.sonora.engine.playback.LossyPcm
import java.nio.ByteBuffer

/**
 * El de Media3 con dos cosas de Surco: los formatos con pérdida en 16 bits ([LossyPcm]) y "Saltar silencios"
 * ([SilenceTrimmer]).
 *
 * Los silencios se quitan aquí y no con el procesador de Media3 porque aquel solo funciona en 16 bits (Hi-Res sale en coma
 * flotante) y también se come las pausas de en medio de la canción. Con [skipSilence] apagado, todo pasa como siempre.
 */
@OptIn(UnstableApi::class)
internal class SurcoAudioRenderer(
    context: Context,
    codecAdapterFactory: MediaCodecAdapter.Factory,
    mediaCodecSelector: MediaCodecSelector,
    enableDecoderFallback: Boolean,
    eventHandler: Handler,
    eventListener: AudioRendererEventListener,
    private val sink: PcmSink,
    private val skipSilence: () -> Boolean,
) : MediaCodecAudioRenderer(
    context,
    codecAdapterFactory,
    mediaCodecSelector,
    enableDecoderFallback,
    eventHandler,
    eventListener,
    sink,
) {
    private val trimmer = SilenceTrimmer()

    /** El trozo de ahora ya se revisó y va a sonar: la salida estaba llena y Media3 lo vuelve a traer. */
    private var decided = false

    /** Cuadros de una pausa de la canción que faltan por reponer antes del trozo de ahora, y el pedazo que se está dando. */
    private var gapFrames = 0L
    private var gapChunk: ByteBuffer? = null

    /** Dónde retoma la canción después de lo que se quitó (tiempo del reproductor); ver [hasSkippedSilenceSinceLastCall]. */
    private var jumpUs = C.TIME_UNSET
    private var jumpReached = false

    override fun getMediaFormat(format: Format, codecMimeType: String, codecMaxInputSize: Int, codecOperatingRate: Float): MediaFormat =
        LossyPcm.adjust(super.getMediaFormat(format, codecMimeType, codecMaxInputSize, codecOperatingRate), codecMimeType)

    override fun processOutputBuffer(
        positionUs: Long,
        elapsedRealtimeUs: Long,
        codec: MediaCodecAdapter?,
        buffer: ByteBuffer?,
        bufferIndex: Int,
        bufferFlags: Int,
        sampleCount: Int,
        bufferPresentationTimeUs: Long,
        isDecodeOnlyBuffer: Boolean,
        isLastBuffer: Boolean,
        format: Format,
    ): Boolean {
        if (buffer != null && !isDecodeOnlyBuffer) {
            if (!decided && !decide(codec, buffer, bufferPresentationTimeUs)) {
                codec?.releaseOutputBuffer(bufferIndex, false)
                return true
            }
            decided = true
            if (!restorePause(positionUs, elapsedRealtimeUs, bufferPresentationTimeUs, format)) return false
        }
        val done = super.processOutputBuffer(
            positionUs,
            elapsedRealtimeUs,
            codec,
            buffer,
            bufferIndex,
            bufferFlags,
            sampleCount,
            bufferPresentationTimeUs,
            isDecodeOnlyBuffer,
            isLastBuffer,
            format,
        )
        if (done) decided = false
        return done
    }

    /** Si este trozo suena; antes de él puede ir una pausa que se había apartado. Sin [codec]: un WAV, que ya viene decodificado. */
    private fun decide(codec: MediaCodecAdapter?, buffer: ByteBuffer, atUs: Long): Boolean {
        val pcm = sink.pcm ?: return true
        var silent = false
        val look = { silent = SilentPcm.isSilent(buffer, pcm.encoding) }
        when {
            !skipSilence() -> Unit

            codec == null -> look()

            // Se lee con el mismo resguardo que usa Media3: el decodificador no puede soltar el trozo a la mitad.
            else -> codec.useBuffer<RuntimeException> { look() }
        }
        val verdict = trimmer.onBuffer(
            songTimeUs = atUs - outputStreamOffsetUs,
            frames = buffer.remaining() / pcm.frameBytes,
            sampleRate = pcm.sampleRate,
            silent = silent,
            delayFrames = pcm.delayFrames,
        )
        if (verdict == SilenceTrimmer.Verdict.RESTORE) gapFrames = trimmer.heldFrames
        if (verdict == SilenceTrimmer.Verdict.JUMP) {
            sink.handleDiscontinuity()
            jumpUs = atUs
            jumpReached = false
        }
        return verdict != SilenceTrimmer.Verdict.DROP
    }

    /** Repone la pausa apartada, en silencio y con su duración exacta; false si la salida está llena por ahora. */
    private fun restorePause(positionUs: Long, elapsedRealtimeUs: Long, untilUs: Long, format: Format): Boolean {
        val pcm = sink.pcm ?: return true
        while (gapFrames > 0) {
            val chunk = gapChunk
                ?: SilentPcm.silence(minOf(gapFrames, GAP_CHUNK_FRAMES).toInt() * pcm.frameBytes).also { gapChunk = it }
            val atUs = untilUs - gapFrames * C.MICROS_PER_SECOND / pcm.sampleRate
            // Sin decodificador: Media3 lo entrega y atiende los fallos de la salida igual que con uno de la canción.
            if (!super.processOutputBuffer(positionUs, elapsedRealtimeUs, null, chunk, 0, 0, 1, atUs, false, false, format)) return false
            gapFrames -= chunk.capacity() / pcm.frameBytes
            gapChunk = null
        }
        return true
    }

    override fun onPositionReset(positionUs: Long, joining: Boolean, sampleStreamIsResetToKeyFrame: Boolean) {
        startOver()
        jumpUs = C.TIME_UNSET
        super.onPositionReset(positionUs, joining, sampleStreamIsResetToKeyFrame)
    }

    override fun onProcessedStreamChange() {
        startOver()
        super.onProcessedStreamChange()
    }

    private fun startOver() {
        trimmer.reset()
        decided = false
        gapFrames = 0
        gapChunk = null
    }

    /**
     * Le avisa al reproductor que la canción saltó, para que la barra y la letra vayan a donde suena. Una vuelta después de
     * llegar: si el salto es al principio de la siguiente canción, primero tiene que haber cambiado de canción.
     */
    override fun hasSkippedSilenceSinceLastCall(): Boolean {
        val skipped = super.hasSkippedSilenceSinceLastCall()
        if (jumpUs == C.TIME_UNSET || positionUs < jumpUs) return skipped
        if (!jumpReached) {
            jumpReached = true
            return skipped
        }
        jumpUs = C.TIME_UNSET
        return true
    }

    private companion object {
        const val GAP_CHUNK_FRAMES = 4_096L
    }
}
