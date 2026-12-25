package dev.angel.sonora.engine.audio

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.AcousticFingerprint
import dev.angel.sonora.core.domain.model.TagSuggestion
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.UnsupportedFormatException
import dev.angel.sonora.core.domain.recommendation.AudioFingerprinter
import dev.angel.sonora.engine.rust.AnalysisException
import dev.angel.sonora.engine.rust.InternalException
import dev.angel.sonora.engine.rust.TagEdit
import dev.angel.sonora.engine.rust.fingerprintFd
import dev.angel.sonora.engine.rust.fingerprintPcm
import dev.angel.sonora.engine.rust.writeTagsFd
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Huella acústica y escritura de etiquetas con el motor en Rust (Chromaprint y lofty). El archivo se abre por el
 * MediaStore y Rust recibe el descriptor, igual que en el análisis (FUSE no deja reabrirlo por ruta).
 */
@Singleton
class NativeFingerprinter @Inject constructor(@ApplicationContext private val context: Context, private val unlock: EngineLock) :
    AudioFingerprinter {

    private val platform = PlatformDecoder(context)

    override suspend fun fingerprint(track: Track): AcousticFingerprint = withContext(Dispatchers.Default) {
        unlock.ensure()
        val uri = track.uri.toUri()
        val descriptor = context.openSong(uri, "r")
        val result = try {
            native { fingerprintFd(descriptor.detachFd(), NativeAudioAnalyzer.extensionFor(track.mimeType)) }
        } catch (e: IOException) {
            // Symphonia no trae Opus: decodifica Android desde el inicio y Rust saca la huella del PCM.
            if (e.cause !is AnalysisException.Unsupported) throw e
            val pcm = platformPcm(uri) ?: throw UnsupportedFormatException()
            native { fingerprintPcm(pcm.bytes, pcm.sampleRate.toUInt(), pcm.durationMs.coerceAtLeast(0).toULong()) }
        }
        AcousticFingerprint(result.fingerprint, result.durationS.toInt())
    }

    private fun platformPcm(uri: Uri): Pcm? = try {
        platform.decode(uri, null, FINGERPRINT_MS, fromStart = true)
    } catch (
        // MediaCodec lanza IllegalStateException / IllegalArgumentException con archivos que no entiende.
        @Suppress("TooGenericExceptionCaught") e: RuntimeException,
    ) {
        Faults.note(ErrorCode.LIBRARY_RECOGNITION, e)
        null
    }

    override suspend fun writeTags(track: Track, tags: TagSuggestion) = withContext(Dispatchers.IO) {
        unlock.ensure()
        val uri = track.uri.toUri()
        editWithBackup(
            backup = File.createTempFile("etiquetas", null, context.cacheDir),
            read = { ParcelFileDescriptor.AutoCloseInputStream(context.openSong(uri, "r")) },
            write = { ParcelFileDescriptor.AutoCloseOutputStream(context.openSong(uri, "rwt")) },
        ) {
            // "rw" sin truncar: el motor lo lee primero y luego lo vuelve a escribir con las etiquetas nuevas.
            native { writeTagsFd(context.openSong(uri, "rw").detachFd(), TagEdit(tags.title, tags.artist, tags.album)) }
        }
    }

    private inline fun <T> native(block: () -> T): T = try {
        block()
    } catch (e: AnalysisException) {
        throw IOException(e.message, e)
    } catch (e: InternalException) {
        // Fallo dentro del motor con este archivo: un error de lectura más, no un cierre de la app.
        throw IOException(e.message, e)
    }

    private companion object {
        /** Como `fpcalc`: los primeros 2 minutos. */
        const val FINGERPRINT_MS = 120_000L
    }
}
