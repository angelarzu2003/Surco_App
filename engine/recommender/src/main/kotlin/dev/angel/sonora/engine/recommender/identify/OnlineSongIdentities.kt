package dev.angel.sonora.engine.recommender.identify

import android.content.Context
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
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
    private data class Entry(val artist: String = "", val title: String = "", val youtubeId: String? = null, val checkedAtMs: Long = 0)

    private val file by lazy { File(context.filesDir, FILE) }
    private val lock = Mutex()

    @Volatile private var entries: Map<String, Entry>? = null

    override fun known(track: Track): SongIdentity? =
        loaded()[key(track)]?.takeIf { it.title.isNotBlank() }?.let { SongIdentity(it.artist, it.title, it.youtubeId) }

    override suspend fun identify(track: Track): SongIdentity? {
        if (track.isRemote) return null
        val previous = loaded()[key(track)]
        if (previous != null && (previous.title.isNotBlank() || System.currentTimeMillis() - previous.checkedAtMs < RETRY_MS)) {
            return known(track)
        }
        val query = SongNames.searchQuery(track.artist, track.title).takeIf { it.isNotBlank() } ?: return null
        // Sin red o si YouTube falla: no se anota nada y se intenta la próxima vez.
        val results = runCatching { catalog.search(query) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()?.bySource?.get(TrackSource.YOUTUBE)?.take(RESULTS) ?: return null
        val found = SongMatch.best(track.artist, track.title, track.durationMs, results)
        val entry = found?.let { Entry(it.artist, it.title, it.youtubeId, System.currentTimeMillis()) }
            ?: Entry(checkedAtMs = System.currentTimeMillis())
        save(key(track), entry)
        return found?.let { SongIdentity(it.artist, it.title, it.youtubeId) }
    }

    override suspend fun identifyAll(tracks: List<Track>, limit: Int) {
        val local = tracks.filterNot { it.isRemote }.distinctBy { it.id }
        if (local.isEmpty()) return
        local.filter { known(it) == null }.take(limit).forEach { identify(it) }
        val named = local.count { known(it) != null }
        diagnostics.event(AREA, "canciones del teléfono con nombre real: $named de ${local.size} (${named * PERCENT / local.size} %)")
    }

    private fun key(track: Track): String = "${track.id.value}|${track.artist}|${track.title}"

    private fun loaded(): Map<String, Entry> = entries ?: read().also { entries = it }

    private fun read(): Map<String, Entry> = try {
        if (file.isFile) JSON.decodeFromString(SERIALIZER, file.readText()) else emptyMap()
    } catch (_: SerializationException) {
        emptyMap()
    } catch (_: IOException) {
        emptyMap()
    }

    private suspend fun save(key: String, entry: Entry) = lock.withLock {
        val updated = loaded() + (key to entry)
        entries = updated
        withContext(Dispatchers.IO) {
            try {
                file.writeText(JSON.encodeToString(SERIALIZER, updated))
            } catch (_: IOException) {
                // Sin espacio: se queda en memoria y se vuelve a buscar la próxima vez que se abra la app.
            }
        }
    }

    private companion object {
        const val FILE = "identidades.json"
        const val AREA = "ia"
        const val PERCENT = 100
        const val RESULTS = 8
        const val RETRY_MS = 7L * 24 * 60 * 60 * 1000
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
