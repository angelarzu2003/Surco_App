package dev.angel.sonora.engine.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Ventana mono en f32 little-endian, lista para `analyzePcm`. */
internal class Pcm(val bytes: ByteArray, val sampleRate: Int, val durationMs: Long)

/**
 * Respaldo con los decodificadores de Android (MediaCodec) para lo que Symphonia no decodifica, sobre todo Opus
 * (archivos .opus y descargas webm de YouTube). Decodifica solo la ventana central, igual que el motor en Rust.
 */
internal class PlatformDecoder(private val context: Context) {

    /** [fromStart]: archivo parcial (muestra de un stream), no se salta al centro porque no está. */
    fun decode(uri: Uri?, path: String?, windowMs: Long, fromStart: Boolean = false): Pcm? {
        val extractor = MediaExtractor()
        try {
            if (path != null) extractor.setDataSource(path) else extractor.setDataSource(context, uri ?: return null, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            val format = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            val startUs = (durationUs / 2 - windowMs * US_PER_MS / 2).coerceAtLeast(0)
            if (startUs > 0 && !fromStart) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            return decodeTrack(extractor, format, windowMs, durationUs / US_PER_MS)
        } finally {
            extractor.release()
        }
    }

    private fun decodeTrack(extractor: MediaExtractor, format: MediaFormat, windowMs: Long, durationMs: Long): Pcm? {
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME) ?: return null)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            val mono = MonoCollector()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var idle = 0
            while (idle < MAX_IDLE_POLLS) {
                if (!inputDone) inputDone = feed(codec, extractor)
                val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> mono.setFormat(codec.outputFormat)

                    index >= 0 -> {
                        idle = 0
                        codec.getOutputBuffer(index)?.let { buffer -> mono.add(buffer, info) }
                        codec.releaseOutputBuffer(index, false)
                        val done = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        if (done || mono.durationMs() >= windowMs) break
                    }

                    else -> idle++
                }
            }
            return mono.toPcm(durationMs)
        } finally {
            codec.release()
        }
    }

    /** Pasa un paquete al decodificador; true cuando ya no quedan. */
    private fun feed(codec: MediaCodec, extractor: MediaExtractor): Boolean {
        val index = codec.dequeueInputBuffer(TIMEOUT_US)
        if (index < 0) return false
        val buffer = codec.getInputBuffer(index) ?: return false
        val size = extractor.readSampleData(buffer, 0)
        return if (size < 0) {
            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            true
        } else {
            codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
            extractor.advance()
            false
        }
    }

    /** Junta la salida (PCM 16 bits o float, cualquier número de canales) mezclada a mono. */
    private class MonoCollector {
        private var sampleRate = 0
        private var channels = 1
        private var float = false
        private var out = ByteBuffer.allocate(INITIAL_BYTES).order(ByteOrder.LITTLE_ENDIAN)

        fun setFormat(format: MediaFormat) {
            sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            float = format.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                format.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
        }

        fun add(buffer: ByteBuffer, info: MediaCodec.BufferInfo) {
            if (sampleRate == 0 || info.size <= 0) return
            val data = buffer.duplicate().order(ByteOrder.nativeOrder())
            data.position(info.offset)
            data.limit(info.offset + info.size)
            val bytesPerSample = if (float) Float.SIZE_BYTES else Short.SIZE_BYTES
            val frames = info.size / (bytesPerSample * channels)
            ensure(frames * Float.SIZE_BYTES)
            repeat(frames) {
                var sum = 0f
                repeat(channels) { sum += if (float) data.float else data.short / SHORT_SCALE }
                out.putFloat(sum / channels)
            }
        }

        fun durationMs(): Long = if (sampleRate == 0) 0 else out.position().toLong() / Float.SIZE_BYTES * MS_PER_S / sampleRate

        fun toPcm(durationMs: Long): Pcm? {
            if (sampleRate == 0 || out.position() == 0) return null
            return Pcm(out.array().copyOf(out.position()), sampleRate, durationMs)
        }

        private fun ensure(extra: Int) {
            if (out.remaining() >= extra) return
            val bigger = ByteBuffer.allocate(maxOf(out.capacity() * 2, out.position() + extra)).order(ByteOrder.LITTLE_ENDIAN)
            out.flip()
            bigger.put(out)
            out = bigger
        }
    }

    private companion object {
        const val TIMEOUT_US = 10_000L
        const val MAX_IDLE_POLLS = 500
        const val US_PER_MS = 1_000L
        const val MS_PER_S = 1_000L
        const val SHORT_SCALE = 32_768f
        const val INITIAL_BYTES = 1 shl 20
    }
}
