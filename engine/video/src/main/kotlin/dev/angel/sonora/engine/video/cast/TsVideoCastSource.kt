package dev.angel.sonora.engine.video.cast

import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.core.domain.playback.CastVideo
import dev.angel.sonora.core.domain.playback.VideoCastSource
import dev.angel.sonora.engine.video.VideoPlayerHolder
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.PriorityQueue
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Junta en el teléfono la imagen H.264 y el sonido AAC de YouTube en un solo video MPEG-TS ([TsMuxer]) para la Xbox o la
 * TV (pedido del dueño, 29/11: "desde nuestro propio reproductor, en 1080p al menos"). Lee con el mismo lector del
 * reproductor de videos (cabeceras de YouTube, por trozos): sin eso YouTube responde 403 o frena la descarga.
 *
 * Nada se vuelve a comprimir: el teléfono solo copia y empaqueta. Empieza en el cuadro clave anterior a [startMs].
 */
@OptIn(UnstableApi::class)
@Singleton
internal class TsVideoCastSource @Inject constructor(private val holder: VideoPlayerHolder) : VideoCastSource {

    override fun stream(video: CastVideo, startMs: Long, out: OutputStream) {
        // Lo abierto se suelta también si falla lo siguiente (se fue la red): cada intento dejaba un lector ocupado.
        val picture = MediaExtractor()
        val sound = MediaExtractor()
        try {
            val image = open(picture, video.videoUrl, "video/")
            Remux(image, open(sound, video.audioUrl, "audio/"), BufferedOutputStream(out, OUT_BUFFER)).run(startMs * US_PER_MS)
        } finally {
            picture.release()
            sound.release()
        }
    }

    private class Track(val extractor: MediaExtractor, val format: MediaFormat)

    private fun open(extractor: MediaExtractor, url: String, kind: String): Track {
        extractor.setDataSource(RangeSource(holder.chunked, url))
        val index = (0 until extractor.trackCount).firstOrNull { i ->
            extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith(kind) == true
        } ?: throw IOException("Sin pista $kind")
        extractor.selectTrack(index)
        return Track(extractor, extractor.getTrackFormat(index))
    }

    /**
     * Copia los cuadros en orden de tiempo. El DTS de la imagen (que MediaExtractor no da) se reconstruye: se guardan
     * unos cuadros por delante y a cada uno le toca el menor PTS de los guardados (así nunca pasa de su PTS y siempre
     * crece, aunque haya cuadros B).
     */
    private class Remux(private val picture: Track, private val sound: Track, private val out: OutputStream) {
        private val muxer = TsMuxer(out)
        private val pending = ArrayDeque<Frame>()
        private val presentation = PriorityQueue<Long>()
        private val buffer = ByteBuffer.allocate(MAX_SAMPLE)
        private val spsPps = csd(picture.format, "csd-0") + csd(picture.format, "csd-1")
        private val audioConfig = csd(sound.format, "csd-0").takeIf { it.size >= 2 } ?: throw IOException("Sonido sin configuración")
        private var baseUs = 0L
        private var pictureDone = false

        private class Frame(val ptsUs: Long, val data: ByteArray, val key: Boolean)

        fun run(startUs: Long) {
            picture.extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            baseUs = picture.extractor.sampleTime.takeIf { it >= 0 } ?: throw IOException("Más allá del final")
            sound.extractor.seekTo(baseUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            muxer.writeTables()
            while (true) {
                fill()
                val nextPicture = presentation.peek()
                val nextSound = sound.extractor.sampleTime.takeIf { it >= 0 }
                when {
                    nextPicture == null && nextSound == null -> break
                    nextSound != null && (nextPicture == null || nextSound <= nextPicture) -> writeSound(nextSound)
                    else -> writePicture()
                }
            }
            out.flush()
        }

        /** Mantiene [REORDER] cuadros de imagen por delante (los necesarios para el DTS). */
        private fun fill() {
            while (!pictureDone && pending.size <= REORDER) {
                val time = picture.extractor.sampleTime
                if (time < 0) {
                    pictureDone = true
                } else {
                    val key = picture.extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                    pending.addLast(Frame(time, TsMuxer.toAnnexB(read(picture.extractor)), key))
                    presentation.add(time)
                    picture.extractor.advance()
                }
            }
        }

        private fun writePicture() {
            val frame = pending.removeFirst()
            val dtsUs = presentation.poll() ?: frame.ptsUs
            if (frame.key) muxer.writeTables()
            muxer.writeVideo(to90k(frame.ptsUs), to90k(dtsUs), frame.data, frame.key, spsPps)
        }

        private fun writeSound(timeUs: Long) {
            val data = read(sound.extractor)
            sound.extractor.advance()
            // Lo de antes del primer cuadro de imagen no se manda (empezaría a sonar antes de verse).
            if (timeUs < baseUs) return
            muxer.writeAudio(to90k(timeUs), TsMuxer.adts(audioConfig, data.size) + data)
        }

        private fun read(extractor: MediaExtractor): ByteArray {
            buffer.clear()
            val size = extractor.readSampleData(buffer, 0)
            if (size <= 0) return ByteArray(0)
            return ByteArray(size).also { buffer.get(it, 0, size) }
        }

        /** Relativo al inicio, con un margen para que el primer DTS no quede en 0. */
        private fun to90k(timeUs: Long): Long = (timeUs - baseUs + START_OFFSET_US) * TICKS_90K / US_PER_SECOND

        private fun csd(format: MediaFormat, key: String): ByteArray {
            val data = format.getByteBuffer(key) ?: return ByteArray(0)
            val copy = data.duplicate()
            copy.position(0)
            return ByteArray(copy.remaining()).also { copy.get(it) }
        }
    }

    /**
     * Lo que MediaExtractor lee del archivo de YouTube, pidiendo cada trozo con el lector del reproductor de videos
     * (cabeceras, por partes). Si salta a otra posición (al buscar el índice del MP4), vuelve a pedir desde ahí.
     */
    private class RangeSource(private val factory: DataSource.Factory, private val url: String) : MediaDataSource() {
        private var source: DataSource? = null
        private var position = -1L
        private var size = -1L

        override fun getSize(): Long {
            if (size < 0) open(0)
            return size
        }

        override fun readAt(at: Long, buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (size in 0..at) return -1
            if (source == null || at != position) open(at)
            val read = source?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
            if (read == C.RESULT_END_OF_INPUT) return -1
            position += read
            return read
        }

        private fun open(at: Long) {
            close()
            val fresh = factory.createDataSource()
            val length = fresh.open(DataSpec.Builder().setUri(url).setPosition(at).build())
            if (length != C.LENGTH_UNSET.toLong()) size = maxOf(size, at + length)
            source = fresh
            position = at
        }

        override fun close() {
            try {
                source?.close()
            } catch (_: IOException) {
                // Ya estaba cerrado.
            }
            source = null
        }
    }

    private companion object {
        const val US_PER_MS = 1_000L
        const val US_PER_SECOND = 1_000_000L
        const val TICKS_90K = 90_000L
        const val START_OFFSET_US = 1_000_000L
        const val REORDER = 4
        const val OUT_BUFFER = 256 * 1024

        /** Un cuadro de 1080p de YouTube rara vez pasa de 1 MB; 4 MB de sobra. */
        const val MAX_SAMPLE = 4 * 1024 * 1024
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class VideoCastModule {
    @Binds
    abstract fun videoCastSource(impl: TsVideoCastSource): VideoCastSource
}
