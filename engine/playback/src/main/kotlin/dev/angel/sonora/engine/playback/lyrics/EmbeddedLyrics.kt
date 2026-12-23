package dev.angel.sonora.engine.playback.lyrics

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import androidx.media3.inspector.MetadataRetriever
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.repository.EmbeddedLyricsSource
import java.nio.charset.Charset
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Letras guardadas dentro del archivo: comentarios Vorbis (`LYRICS`, `UNSYNCEDLYRICS`, `SYNCEDLYRICS`) en
 * FLAC/Ogg/Opus y el marco ID3 `USLT` en MP3. Los `.lrc` sueltos no se pueden leer con el permiso de música.
 */
@OptIn(UnstableApi::class)
class Media3EmbeddedLyrics @Inject constructor(@ApplicationContext private val context: Context) : EmbeddedLyricsSource {

    override suspend fun read(track: Track): String? {
        if (track.isRemote) return null
        return withContext(Dispatchers.IO) {
            runCatching {
                MetadataRetriever.Builder(context, MediaItem.fromUri(track.uri)).build().use { retriever ->
                    val groups = retriever.retrieveTrackGroups().await()
                    (0 until groups.length).asSequence()
                        .map { groups[it] }
                        .flatMap { group -> (0 until group.length).asSequence().map { group.getFormat(it) } }
                        .mapNotNull { it.metadata }
                        .firstNotNullOfOrNull(::lyricsOf)
                }
            }.onFailure {
                if (it is CancellationException) throw it
                Faults.note(ErrorCode.LYRICS_EMBEDDED, it)
            }.getOrNull()
        }
    }

    private fun lyricsOf(metadata: Metadata): String? = (0 until metadata.length()).firstNotNullOfOrNull { index ->
        when (val entry = metadata.get(index)) {
            is VorbisComment -> entry.value.takeIf { entry.key.uppercase() in VORBIS_KEYS && it.isNotBlank() }
            is BinaryFrame -> if (entry.id == USLT) Uslt.decode(entry.data) else null
            else -> null
        }
    }

    private companion object {
        const val USLT = "USLT"
        val VORBIS_KEYS = setOf("LYRICS", "UNSYNCEDLYRICS", "SYNCEDLYRICS")
    }
}

/** Marco ID3 USLT: codificación (1 byte), idioma (3), descripción terminada en cero y el texto. */
internal object Uslt {
    private const val HEADER = 4
    private val ENCODINGS = listOf(Charsets.ISO_8859_1, Charsets.UTF_16, Charsets.UTF_16BE, Charsets.UTF_8)

    fun decode(data: ByteArray): String? {
        if (data.size <= HEADER) return null
        val charset: Charset = ENCODINGS.getOrNull(data[0].toInt()) ?: return null
        val wide = charset == Charsets.UTF_16 || charset == Charsets.UTF_16BE
        val textStart = descriptorEnd(data, HEADER, wide) ?: return null
        return String(data, textStart, data.size - textStart, charset).trim('\u0000', ' ', '\n').takeIf { it.isNotBlank() }
    }

    /** Índice donde empieza el texto, saltando la descripción y su terminador (1 o 2 bytes en cero). */
    private fun descriptorEnd(data: ByteArray, from: Int, wide: Boolean): Int? {
        var i = from
        val step = if (wide) 2 else 1
        while (i + step - 1 < data.size) {
            if (data[i].toInt() == 0 && (!wide || data[i + 1].toInt() == 0)) return i + step
            i += step
        }
        return null
    }
}

private suspend fun <T> ListenableFuture<T>.await(): T = suspendCancellableCoroutine { continuation ->
    addListener(
        {
            runCatching { get() }.fold(continuation::resume, continuation::resumeWithException)
        },
        Runnable::run,
    )
    continuation.invokeOnCancellation { cancel(true) }
}
