package dev.angel.sonora.core.data.library

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.files.writeSafely
import dev.angel.sonora.core.domain.repository.ArtistGenreStore
import dev.angel.sonora.core.domain.repository.artistGenreKey
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * [ArtistGenreStore] en un archivo JSON de la app (unos cientos de artistas: no hace falta una tabla). Un archivo que no
 * se puede leer se toma como vacío: solo se vuelve a preguntar.
 */
@Singleton
class FileArtistGenreStore internal constructor(private val file: File, private val now: () -> Long) : ArtistGenreStore {

    @Inject
    constructor(@ApplicationContext context: Context) : this(File(context.filesDir, FILE_NAME), System::currentTimeMillis)

    private val mutex = Mutex()
    private var entries: MutableMap<String, Entry>? = null

    override suspend fun all(): Map<String, String> = locked { map ->
        map.mapNotNull { (artist, entry) -> entry.genre?.let { artist to it } }.toMap()
    }

    override suspend fun asked(artist: String): Boolean = locked { map ->
        val entry = map[artistGenreKey(artist)] ?: return@locked false
        entry.genre != null || now() - entry.askedAt < RETRY_UNKNOWN_MS
    }

    override suspend fun remember(artist: String, genre: String?) {
        val key = artistGenreKey(artist)
        if (key.isEmpty()) return
        locked { map ->
            if (genre.isNullOrBlank() && map[key]?.genre != null) return@locked
            map[key] = Entry(genre?.trim()?.takeIf { it.isNotEmpty() }, now())
            withContext(Dispatchers.IO) { write(map) }
        }
    }

    /** Sin espacio se queda en la memoria: solo se vuelve a preguntar la próxima vez que se abra la app. */
    private fun write(map: Map<String, Entry>) = try {
        file.writeSafely(JSON.encodeToString(Saved(map)))
    } catch (e: IOException) {
        Faults.note(ErrorCode.LIBRARY_GENRES, e)
    }

    private suspend fun <T> locked(block: suspend (MutableMap<String, Entry>) -> T): T = mutex.withLock {
        val map = entries ?: withContext(Dispatchers.IO) { read() }.also { entries = it }
        block(map)
    }

    private fun read(): MutableMap<String, Entry> = try {
        if (file.isFile) JSON.decodeFromString(Saved.serializer(), file.readText()).artists.toMutableMap() else HashMap()
    } catch (e: IOException) {
        Faults.note(ErrorCode.LIBRARY_GENRES, e)
        HashMap()
    } catch (e: SerializationException) {
        Faults.note(ErrorCode.LIBRARY_GENRES, e)
        HashMap()
    } catch (e: IllegalArgumentException) {
        Faults.note(ErrorCode.LIBRARY_GENRES, e)
        HashMap()
    }

    @Serializable
    internal data class Entry(val genre: String? = null, val askedAt: Long = 0)

    @Serializable
    internal data class Saved(val artists: Map<String, Entry> = emptyMap())

    private companion object {
        const val FILE_NAME = "artist-genres.json"

        /** Un artista que nadie conocía se vuelve a preguntar después de un mes (los catálogos crecen). */
        const val RETRY_UNKNOWN_MS = 30L * 24 * 60 * 60 * 1000
        val JSON = Json { ignoreUnknownKeys = true }
    }
}
