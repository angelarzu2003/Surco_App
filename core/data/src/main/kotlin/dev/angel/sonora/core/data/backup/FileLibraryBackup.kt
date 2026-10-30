package dev.angel.sonora.core.data.backup

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.domain.model.Feedback
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.BackupSummary
import dev.angel.sonora.core.domain.repository.LibraryBackup
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.text.Normalizer
import javax.inject.Inject
import kotlin.math.abs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** [LibraryBackup] en un archivo JSON legible ("sonora-respaldo.json"). */
class FileLibraryBackup @Inject constructor(
    @ApplicationContext private val context: Context,
    private val library: LibraryRepository,
    private val playlists: PlaylistRepository,
    private val catalog: OnlineCatalog,
    @IoDispatcher private val io: CoroutineDispatcher,
) : LibraryBackup {

    override suspend fun export(destination: String): BackupSummary = withContext(io) {
        val file = snapshot()
        val output = context.contentResolver.openOutputStream(Uri.parse(destination), "wt") ?: throw IOException("No se pudo escribir")
        output.bufferedWriter().use { it.write(JSON.encodeToString(BackupFile.serializer(), file)) }
        BackupSummary(likes = file.likes.size, playlists = file.playlists.size)
    }

    override suspend fun import(source: String): BackupSummary = withContext(io) {
        val text = context.contentResolver.openInputStream(Uri.parse(source))?.use { input ->
            // Una copia pesa unos KB: algo enorme no es una copia (y no se carga entero en memoria).
            val bytes = ByteArrayOutputStream()
            val buffer = ByteArray(BUFFER_BYTES)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                bytes.write(buffer, 0, read)
                if (bytes.size() > MAX_FILE_BYTES) throw IOException("Archivo demasiado grande")
            }
            bytes.toByteArray().decodeToString()
        } ?: throw IOException("No se pudo leer")
        val file = try {
            JSON.decodeFromString(BackupFile.serializer(), text)
        } catch (
            @Suppress("SwallowedException") e: SerializationException,
        ) {
            throw IOException("No es una copia de Sonora")
        }
        restore(file)
    }

    internal suspend fun snapshot(): BackupFile {
        val liked = library.observeTracks(TrackFilter.Liked).first()
        val lists = playlists.observePlaylists().first().map { playlist ->
            BackupPlaylist(playlist.name, playlist.description, playlists.getEntries(playlist.id).map { it.track.toBackup() })
        }
        return BackupFile(likes = liked.map { it.toBackup() }, playlists = lists)
    }

    internal suspend fun restore(file: BackupFile): BackupSummary {
        val resolver = Resolver(library.observeTracks(TrackFilter.All).first())
        var missing = 0
        suspend fun find(refs: List<BackupTrack>): List<Track> = refs.mapNotNull { ref ->
            resolver.local(ref) ?: ref.remote()?.let { catalog.save(listOf(it)).single() } ?: run {
                missing++
                null
            }
        }
        val likes = find(file.likes).filterNot { it.liked }
        likes.forEach { library.setFeedback(it.id, Feedback.LIKE) }
        val existing = playlists.observePlaylists().first().mapTo(HashSet()) { it.name.lowercase() }
        var created = 0
        file.playlists.filter { it.name.lowercase() !in existing }.forEach { backup ->
            val tracks = find(backup.tracks)
            val id = playlists.create(backup.name, backup.description)
            if (tracks.isNotEmpty()) playlists.addTracks(id, tracks.map { it.id }, allowDuplicates = true)
            created++
        }
        return BackupSummary(likes = likes.size, playlists = created, missing = missing)
    }

    /** Canciones del teléfono: por su id de MediaStore (mismo teléfono) o por título, artista y duración. */
    private class Resolver(tracks: List<Track>) {
        private val local = tracks.filter { it.source == TrackSource.LOCAL }
        private val byId = local.associateBy { it.uri.substringAfterLast('/') }
        private val byName = local.groupBy { key(it.title, it.artist) }

        fun local(ref: BackupTrack): Track? {
            if (ref.source != TrackSource.LOCAL.key) return null
            byId[ref.id]?.takeIf { key(it.title, it.artist) == key(ref.title, ref.artist) }?.let { return it }
            return byName[key(ref.title, ref.artist)]?.minByOrNull { abs(it.durationMs - ref.durationMs) }
                ?.takeIf { abs(it.durationMs - ref.durationMs) <= DURATION_TOLERANCE_MS }
        }

        private fun key(title: String, artist: String): String = Normalizer.normalize("$title|$artist", Normalizer.Form.NFD)
            .replace(DIACRITICS, "")
            .lowercase()
            .replace(SPACES, " ")
            .trim()
    }

    private companion object {
        val JSON = Json {
            prettyPrint = true
            ignoreUnknownKeys = true
        }
        const val MAX_FILE_BYTES = 10 * 1024 * 1024
        const val BUFFER_BYTES = 8 * 1024
        const val DURATION_TOLERANCE_MS = 3_000L
        val DIACRITICS = Regex("\\p{Mn}+")
        val SPACES = Regex("\\s+")
    }
}

@Serializable
internal data class BackupFile(
    val app: String = "Sonora",
    val version: Int = 1,
    val likes: List<BackupTrack> = emptyList(),
    val playlists: List<BackupPlaylist> = emptyList(),
)

@Serializable
internal data class BackupPlaylist(val name: String, val description: String = "", val tracks: List<BackupTrack> = emptyList())

/** Una canción: "local" con su id de MediaStore, o de un catálogo con su id y lo necesario para volver a guardarla. */
@Serializable
internal data class BackupTrack(
    val source: String,
    val id: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0,
    val artworkUrl: String? = null,
) {
    fun remote(): RemoteTrack? {
        val catalogSource = TrackSource.fromKey(source).takeIf { it.isRemote } ?: return null
        return RemoteTrack(catalogSource, id, title, artist, album, durationMs, artworkUrl)
    }
}

internal fun Track.toBackup() = BackupTrack(
    source = source.key,
    id = if (isRemote) RemoteTrack.parseUri(uri)?.second ?: uri else uri.substringAfterLast('/'),
    title = title,
    artist = artist,
    album = album,
    durationMs = durationMs,
    artworkUrl = artworkUri?.takeIf { isRemote },
)
