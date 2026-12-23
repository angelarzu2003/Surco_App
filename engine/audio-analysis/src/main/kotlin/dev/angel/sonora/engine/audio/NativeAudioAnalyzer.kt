package dev.angel.sonora.engine.audio

import android.content.Context
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFeatures
import dev.angel.sonora.core.domain.recommendation.AnalysisResult
import dev.angel.sonora.core.domain.recommendation.AudioAnalyzer
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.security.DownloadCipher
import dev.angel.sonora.engine.rust.AnalysisException
import dev.angel.sonora.engine.rust.AudioFeatures
import dev.angel.sonora.engine.rust.InternalException
import dev.angel.sonora.engine.rust.analysisVersion
import dev.angel.sonora.engine.rust.analyzeFd
import dev.angel.sonora.engine.rust.analyzeFile
import dev.angel.sonora.engine.rust.analyzePartialFile
import dev.angel.sonora.engine.rust.analyzePcm
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Análisis con el motor en Rust (Symphonia + RealFFT). Las canciones de MediaStore se abren con el
 * `ContentResolver` y Rust recibe el descriptor; las descargas, por su ruta en el almacenamiento privado.
 */
@Singleton
class NativeAudioAnalyzer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val downloads: DownloadStore,
    private val sampler: StreamSampler,
    private val unlock: EngineLock,
    private val cipher: DownloadCipher,
) : AudioAnalyzer {

    override val version: Int by lazy { analysisVersion().toInt() }

    private val platform = PlatformDecoder(context)

    override suspend fun analyze(track: Track): AnalysisResult = withContext(LowPriority) {
        unlock.ensure()
        try {
            val features = when {
                !track.isRemote -> analyzeMediaStore(track)
                else -> downloads.file(track.id)?.path?.let { analyzeDownloaded(track, it) } ?: analyzeStreamSample(track)
            } ?: return@withContext AnalysisResult.Failed("formato sin decodificador", permanent = true)
            AnalysisResult.Done(features.toDomain(track))
        } catch (_: AnalysisException.TooShort) {
            AnalysisResult.Failed("demasiado corto", permanent = true)
        } catch (e: AnalysisException) {
            AnalysisResult.Failed(e.message.orEmpty(), permanent = false)
        } catch (e: IOException) {
            AnalysisResult.Failed(e.message.orEmpty(), permanent = false)
        } catch (e: SecurityException) {
            AnalysisResult.Failed(e.message.orEmpty(), permanent = false)
        } catch (e: InternalException) {
            // El motor falló por dentro con este archivo (antes cerraba la app): volvería a fallar, no se reintenta.
            AnalysisResult.Failed("fallo del motor: ${e.message.orEmpty()}", permanent = true)
        }
    }

    /** Canción del teléfono: Rust recibe el descriptor (no se reabre por ruta: FUSE lo negaría). */
    private fun analyzeMediaStore(track: Track): AudioFeatures? = withPlatformFallback(
        primary = {
            val descriptor = context.contentResolver.openFileDescriptor(track.uri.toUri(), "r")
                ?: throw FileNotFoundException("no se pudo abrir")
            analyzeFd(descriptor.detachFd(), extensionFor(track.mimeType))
        },
        fallback = { platform.decode(track.uri.toUri(), null, WINDOW_MS) },
    )

    private fun analyzeDownloaded(track: Track, path: String): AudioFeatures? {
        if (!DownloadCipher.isEncrypted(path)) return analyzePlainFile(track, path)
        // Descarga cifrada: copia descifrada en la caché privada solo mientras dura el análisis. Si el proceso murió a
        // mitad de uno anterior, su copia se borra ahora (el trabajo de análisis es único: no hay otro en curso).
        val folder = File(context.cacheDir, DECRYPTED_DIR).apply { mkdirs() }
        folder.listFiles()?.forEach { it.delete() }
        val plain = File(folder, "analysis-${track.id.value}.tmp")
        return try {
            cipher.openDecrypting(File(path)).use { channel ->
                plain.outputStream().channel.use { out -> out.transferFrom(channel, 0, channel.size()) }
            }
            analyzePlainFile(track, plain.path)
        } finally {
            plain.delete()
        }
    }

    private fun analyzePlainFile(track: Track, path: String): AudioFeatures? = withPlatformFallback(
        primary = { analyzeFile(path, extensionFor(track.mimeType)) },
        fallback = { platform.decode(null, path, WINDOW_MS) },
    )

    /** En línea y sin descargar: el comienzo del stream (solo lo pide el trabajo con red sin límite de datos). */
    private suspend fun analyzeStreamSample(track: Track): AudioFeatures? {
        val sample = try {
            sampler.sample(track) ?: return null
        } catch (e: CancellationException) {
            throw e
        } catch (
            // La cadena de proveedores lanza sus propios errores (sin red, sin versión disponible…): se reintenta luego.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            throw IOException(e.message ?: "sin stream", e)
        }
        return sample.use {
            withPlatformFallback(
                primary = { analyzePartialFile(it.file.path, it.extension) },
                fallback = { platform.decode(null, it.file.path, WINDOW_MS, fromStart = true) },
            )
        }
    }

    /** Si Symphonia no tiene decodificador (Opus…), MediaCodec decodifica y Rust analiza el PCM. */
    private fun withPlatformFallback(primary: () -> AudioFeatures, fallback: () -> Pcm?): AudioFeatures? = try {
        primary()
    } catch (_: AnalysisException.Unsupported) {
        val pcm = try {
            fallback()
        } catch (
            // MediaCodec lanza IllegalStateException / IllegalArgumentException con archivos que no entiende.
            @Suppress("TooGenericExceptionCaught") e: RuntimeException,
        ) {
            Faults.note(ErrorCode.LIBRARY_ANALYSIS, e)
            null
        }
        pcm?.let { analyzePcm(it.bytes, it.sampleRate.toUInt(), it.durationMs.coerceAtLeast(0).toULong()) }
    }

    private fun AudioFeatures.toDomain(track: Track) = TrackFeatures(
        trackId = track.id,
        bpm = bpm,
        beatStrength = beatStrength,
        key = key.toInt(),
        major = major,
        keyConfidence = keyConfidence,
        energy = energy,
        loudnessLufs = loudnessLufs.takeIf { it.isFinite() },
        brightness = brightness,
        spectralCutoffHz = spectralCutoffHz,
        suspectedLossy = suspectedLossy,
        suspectedUpsampled = suspectedUpsampled,
        embedding = embedding.toFloatArray(),
        version = version.toInt(),
        analyzedAtMs = System.currentTimeMillis(),
        mixInMs = mixInMs?.toLong(),
        mixOutMs = mixOutMs?.toLong(),
        mixFadeMs = mixFadeMs?.toLong(),
    )

    internal companion object {
        /**
         * El análisis corre a veces con la app abierta: en un solo hilo de prioridad mínima, para que la interfaz y el audio
         * tengan siempre el procesador primero.
         */
        private val LowPriority = Executors.newSingleThreadExecutor { task ->
            Thread(task, "sonora-analysis").apply { priority = Thread.MIN_PRIORITY }
        }.asCoroutineDispatcher()

        /** Igual que la ventana del motor en Rust. */
        private const val WINDOW_MS = 30_000L

        /** Copias descifradas temporales de descargas cifradas (se borran al terminar cada análisis). */
        private const val DECRYPTED_DIR = "analysis"

        /** Pista de formato para Symphonia (la ruta del descriptor no tiene extensión). */
        fun extensionFor(mimeType: String?): String? {
            val mime = mimeType?.lowercase() ?: return null
            return EXTENSIONS.firstOrNull { (_, words) -> words.any { it in mime } }?.first
        }

        private val EXTENSIONS = listOf(
            "flac" to listOf("flac"),
            "mp3" to listOf("mpeg", "mp3"),
            "m4a" to listOf("mp4", "m4a", "aac", "alac"),
            "wav" to listOf("wav"),
            "ogg" to listOf("ogg", "vorbis"),
            "webm" to listOf("webm", "matroska"),
        )
    }
}
