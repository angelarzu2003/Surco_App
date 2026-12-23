package dev.angel.sonora.engine.recommender.identify

import android.content.Context
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.files.writeSafely
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.SongMatch
import dev.angel.sonora.core.domain.model.SongNames
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.recommendation.SongIdentities
import dev.angel.sonora.core.domain.recommendation.SongIdentity
import dev.angel.sonora.core.domain.repository.Diagnostics
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Las identidades se buscan en YouTube por el nombre limpio y se confirman con [SongMatch] (palabras y duración). Se
 * guardan en `identidades.json` (en la app, nunca sale del teléfono) por id + nombre: si el nombre cambia, se busca otra
 * vez. Lo que no se encontró se reintenta a los [RETRY_MS].
 */
@Singleton
internal class OnlineSongIdentities @Inject constructor(
    @ApplicationContext private val context: Context,
    private val catalog: OnlineCatalog,
    private val diagnostics: Diagnostics,
) : SongIdentities {

    @Serializable
    private data class Entry(
        val artist: String = "",
        val title: String = "",
        val youtubeId: String? = null,
        val checkedAtMs: Long = 0,
        /** Con qué versión de la búsqueda se anotó: lo no encontrado con una vieja se vuelve a buscar. */
        val version: Int = 1,
    )

    private val file by lazy { File(context.filesDir, FILE) }
    private val lock = Mutex()

    @Volatile private var entries: Map<String, Entry>? = null

    override fun known(track: Track): SongIdentity? = loaded()[key(track)]?.takeIf { it.title.isNotBlank() && it.version >= VERSION }
        ?.let { SongIdentity(it.artist, it.title, it.youtubeId) }

    override suspend fun identify(track: Track): SongIdentity? {
        if (track.isRemote) return null
        val previous = loaded()[key(track)]
        if (previous != null && !needsSearch(previous)) return known(track)
        val query = SongNames.searchQuery(track.artist, track.title).takeIf { it.isNotBlank() } ?: return null
        // Sin red o si YouTube falla (pasa al buscar cientos seguidas): se reintenta; si sigue, la próxima vez.
        val results = search(query) ?: return null
        val now = System.currentTimeMillis()
        val found = SongMatch.best(track.artist, track.title, track.durationMs, results)
        // Si internet no la confirma pero el nombre ya está limpio y trae artista, ese es su nombre real.
        val entry = when {
            found != null -> Entry(found.artist, found.title, found.youtubeId, now, VERSION)

            !SongNames.isMessy(track.artist, track.title) ->
                Entry(SongNames.cleanArtist(track.artist), SongNames.cleanTitle(track.title), null, now, VERSION)

            else -> Entry(checkedAtMs = now, version = VERSION)
        }
        save(key(track), entry)
        return known(track)
    }

    private fun needsSearch(entry: Entry): Boolean =
        // Lo encontrado con una versión vieja también: podía ser un karaoke o un cover (versión 3, 2/12).
        entry.version < VERSION || (entry.title.isBlank() && System.currentTimeMillis() - entry.checkedAtMs >= RETRY_MS)

    private suspend fun search(query: String): List<RemoteTrack>? {
        repeat(ATTEMPTS) { attempt ->
            if (attempt > 0) delay(RETRY_DELAY_MS * attempt)
            // null = falló la búsqueda (se reintenta); vacía = YouTube no tiene nada con ese nombre.
            val results = runCatching { catalog.searchIn(TrackSource.YOUTUBE, query) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
            if (results != null) return results.take(RESULTS)
        }
        return null
    }

    override suspend fun identifyAll(tracks: List<Track>, limit: Int) {
        val local = tracks.filterNot { it.isRemote }.distinctBy { it.id }
        if (local.isEmpty()) return
        local.filter { track -> loaded()[key(track)]?.let(::needsSearch) ?: true }.take(limit).forEach { identify(it) }
        val named = local.count { known(it) != null }
        diagnostics.event(AREA, "canciones del teléfono con nombre real: $named de ${local.size} (${named * PERCENT / local.size} %)")
    }

    // Lo que se encontró para esta canción cuando se llamaba de otra forma es justo el nombre que tiene ahora.
    override fun renamedByCleanup(track: Track): Boolean = loaded().any { (key, entry) ->
        key.startsWith("${track.id.value}|") && key != key(track) && entry.title == track.title && entry.artist == track.artist
    }

    private fun key(track: Track): String = "${track.id.value}|${track.artist}|${track.title}"

    private fun loaded(): Map<String, Entry> = entries ?: read().also { entries = it }

    private fun read(): Map<String, Entry> = try {
        if (file.isFile) JSON.decodeFromString(SERIALIZER, file.readText()) else emptyMap()
    } catch (e: SerializationException) {
        Faults.note(ErrorCode.LIBRARY_IDENTITY, e)
        emptyMap()
    } catch (e: IOException) {
        Faults.note(ErrorCode.LIBRARY_IDENTITY, e)
        emptyMap()
    }

    private suspend fun save(key: String, entry: Entry) = lock.withLock {
        val updated = loaded() + (key to entry)
        entries = updated
        withContext(Dispatchers.IO) {
            try {
                file.writeSafely(JSON.encodeToString(SERIALIZER, updated))
            } catch (e: IOException) {
                // Sin espacio: se queda en memoria y se vuelve a buscar la próxima vez que se abra la app.
                Faults.note(ErrorCode.LIBRARY_IDENTITY, e)
            }
        }
    }

    private companion object {
        const val FILE = "identidades.json"
        const val AREA = "ia"
        const val PERCENT = 100
        const val RESULTS = 8
        const val RETRY_MS = 7L * 24 * 60 * 60 * 1000

        /** Versión de la búsqueda (2: reintentos, errores de escritura y nombres ya limpios, 29/11). */
        const val VERSION = 3
        const val ATTEMPTS = 3
        const val RETRY_DELAY_MS = 1_500L
        val JSON = Json { ignoreUnknownKeys = true }
        val SERIALIZER = MapSerializer(String.serializer(), Entry.serializer())
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class SongIdentitiesModule {
    @Binds
    abstract fun songIdentities(impl: OnlineSongIdentities): SongIdentities
}
