package dev.angel.sonora.engine.video.download

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * Une la imagen y el sonido en un solo archivo sin recodificar (rápido y sin perder calidad): copia las muestras de
 * los dos, intercaladas por tiempo, como hace cualquier reproductor al leerlo.
 */
internal object VideoMuxer {

    fun mux(video: File, audio: File, out: File, webm: Boolean) {
        val format = if (webm) MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM else MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
        // Lo que se abre se suelta también si el siguiente paso falla (un archivo cortado): los lectores son contados.
        val inputs = listOf(MediaExtractor(), MediaExtractor())
        var muxer: MediaMuxer? = null
        try {
            inputs.zip(listOf(video, audio)).forEach { (input, file) ->
                input.setDataSource(file.path)
                input.selectTrack(0)
            }
            muxer = MediaMuxer(out.path, format)
            join(inputs, muxer)
        } finally {
            inputs.forEach { it.release() }
            muxer?.release()
        }
    }

    private fun join(inputs: List<MediaExtractor>, muxer: MediaMuxer) {
        val tracks = inputs.map { muxer.addTrack(it.getTrackFormat(0)) }
        val buffers = inputs.map { ByteBuffer.allocate(maxSampleSize(it.getTrackFormat(0))) }
        muxer.start()
        copyInterleaved(inputs, tracks, buffers, muxer)
        muxer.stop()
    }

    /** Siempre la muestra más temprana de las dos pistas: el archivo queda intercalado y se puede ver mientras carga. */
    private fun copyInterleaved(inputs: List<MediaExtractor>, tracks: List<Int>, buffers: List<ByteBuffer>, muxer: MediaMuxer) {
        val info = MediaCodec.BufferInfo()
        val done = BooleanArray(inputs.size)
        while (!done.all { it }) {
            val next = inputs.indices.filter { !done[it] }.minBy { inputs[it].sampleTime }
            val extractor = inputs[next]
            val size = extractor.readSampleData(buffers[next], 0)
            if (size < 0) {
                done[next] = true
                continue
            }
            val keyFrame = extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
            info.set(0, size, extractor.sampleTime, if (keyFrame) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
            muxer.writeSampleData(tracks[next], buffers[next], info)
            extractor.advance()
        }
    }

    private fun maxSampleSize(format: MediaFormat): Int = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
        maxOf(format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE), MIN_BUFFER)
    } else {
        MAX_BUFFER
    }

    private const val MIN_BUFFER = 256 * 1024
    private const val MAX_BUFFER = 4 * 1024 * 1024
}
