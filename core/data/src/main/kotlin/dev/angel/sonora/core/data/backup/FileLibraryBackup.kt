package dev.angel.sonora.core.data.backup

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.BackupPreview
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
        val output = context.contentResolver.openOutputStream(destination.toUri(), "wt") ?: throw IOException("No se pudo escribir")
        output.bufferedWriter().use { it.write(JSON.encodeToString(BackupFile.serializer(), file)) }
        BackupSummary(likes = file.likes.size, playlists = file.playlists.size)
    }

    @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.Q)
    override val canSaveToDevice: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    @RequiresApi(Build.VERSION_CODES.Q)
    override suspend fun saveToDevice(): BackupSummary = withContext(io) {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        // Solo la que guardó esta instalación: MediaStore no muestra las de otras, así que después de reinstalar se crea otra.
        val selection = "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} = ?"
        val args = arrayOf(FILE_NAME, DEVICE_FOLDER)
        val existing = resolver.query(collection, arrayOf(MediaStore.Downloads._ID), selection, args, null)?.use { cursor ->
            if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
        }
        val target = existing ?: resolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, FILE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, MIME)
                put(MediaStore.Downloads.RELATIVE_PATH, DEVICE_FOLDER)
            },
        ) ?: throw IOException("No se pudo crear la copia")
        export(target.toString())
    }

    override suspend fun inspect(source: String): BackupPreview = withContext(io) {
        val file = read(source)
        val all = file.likes + file.playlists.flatMap { it.tracks }
        BackupPreview(
            likes = file.likes.size,
            playlists = file.playlists.size,
            phoneSongs = all.filter { it.source == TrackSource.LOCAL.key }.distinctBy { it.id }.size,
        )
    }

    override suspend fun import(source: String): BackupSummary = withContext(io) { restore(read(source)) }

    private fun read(source: String): BackupFile {
        val text = readText(source)
        // Otro JSON se lee sin error (todo es opcional). No sirve mirar "app": las copias de hasta 1.8.0 no lo escriben.
        return if (CONTENT_KEYS.any(text::contains)) parse(text) else throw IOException("No es una copia de Surco")
    }

    private fun parse(text: String): BackupFile = try {
        JSON.decodeFromString(BackupFile.serializer(), text)
    } catch (
        e: SerializationException,
    ) {
        Faults.note(ErrorCode.DATA_READ, e)
        throw IOException("No es una copia de Surco")
    }

    private fun readText(source: String): String = context.contentResolver.openInputStream(source.toUri())?.use { input ->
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

    internal suspend fun snapshot(): BackupFile {
        val liked = library.observeTracks(TrackFilter.Liked).first()
        val lists = playlists.observePlaylists().first().map { playlist ->
            BackupPlaylist(
                playlist.name,
                playlist.description,
                playlists.getEntries(playlist.id).map {
                    it.track.toBackup()
                },
                playlist.sourceUrl,
                playlists.removedSongs(playlist.id).filter { RemoteTrack.parseUri(it) != null },
            )
        }
        return BackupFile(likes = liked.map { it.toBackup() }, playlists = lists)
    }

    /**
     * Cada referencia a su canción: las del teléfono por id o por título, artista y duración; las de un catálogo se
     * vuelven a guardar (todas juntas). null si no se encontró.
     */
    internal suspend fun resolve(refs: List<BackupTrack>): List<Track?> {
        val resolver = Resolver(library.observeTracks(TrackFilter.All).first())
        val remotes = refs.mapNotNull { it.remote() }.distinctBy { it.uri }
        val saved = if (remotes.isEmpty()) {
            emptyMap()
        } else {
            remotes.zip(catalog.save(remotes)).associate { (remote, track) ->
                remote.uri to
                    track
            }
        }
        return refs.map { ref -> resolver.local(ref) ?: ref.remote()?.let { saved[it.uri] } }
    }

    internal suspend fun restore(file: BackupFile): BackupSummary {
        var missing = 0
        suspend fun find(refs: List<BackupTrack>): List<Track> = resolve(refs).mapNotNull { track ->
            track ?: run {
                missing++
                null
            }
        }
        val likes = find(file.likes).filterNot { it.liked }
        library.likeAll(likes.map { it.id })
        val existing = playlists.observePlaylists().first().associateBy { it.name.lowercase() }
        var created = 0
        var completed = 0
        // Al revés: la última que se crea sale primero en Listas, y así quedan en el orden en que estaban.
        file.playlists.asReversed().forEach { backup ->
            val tracks = find(backup.tracks)
            val same = existing[backup.name.lowercase()]
            if (same != null) {
                // Ya hay una con ese nombre: se le agrega lo que le falte (antes se saltaba sin avisar). No se quita nada.
                val present = playlists.getEntries(same.id).map { it.track }
                val absent = tracks.map { it.id }.distinct() - present.mapTo(HashSet()) { it.id }
                if (absent.isNotEmpty()) {
                    playlists.addTracks(same.id, absent, allowDuplicates = false)
                    completed++
                }
                if (same.sourceUrl == backup.sourceUrl) {
                    playlists.rememberRemoved(same.id, backup.removed.toSet() - present.mapTo(HashSet()) { it.uri })
                }
                return@forEach
            }
            val id = playlists.create(backup.name, backup.description)
            // El enlace va antes que las canciones: si la app se cierra aquí, al repetir solo faltan ellas y se agregan.
            backup.sourceUrl?.let { playlists.setSource(id, it) }
            if (tracks.isNotEmpty()) playlists.addTracks(id, tracks.map { it.id }, allowDuplicates = true)
            playlists.rememberRemoved(id, backup.removed.toSet())
            created++
        }
        return BackupSummary(likes = likes.size, playlists = created, missing = missing, completed = completed)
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
            encodeDefaults = true
        }
        val CONTENT_KEYS = listOf("\"likes\"", "\"playlists\"")
        const val FILE_NAME = "surco-respaldo.json"
        const val MIME = "application/json"
        val DEVICE_FOLDER = "${Environment.DIRECTORY_DOWNLOADS}/Surco/"
        const val MAX_FILE_BYTES = 10 * 1024 * 1024
        const val BUFFER_BYTES = 8 * 1024
        const val DURATION_TOLERANCE_MS = 3_000L
        val DIACRITICS = Regex("\\p{Mn}+")
        val SPACES = Regex("\\s+")
    }
}

@Serializable
internal data class BackupFile(
    val app: String = "Surco",
    val version: Int = 1,
    val likes: List<BackupTrack> = emptyList(),
    val playlists: List<BackupPlaylist> = emptyList(),
)

@Serializable
internal data class BackupPlaylist(
    val name: String,
    val description: String = "",
    val tracks: List<BackupTrack> = emptyList(),
    /** Enlace del álbum o lista de internet de la que se guardó ("☁ En línea"); null si es propia. */
    val sourceUrl: String? = null,
    /** Las que se quitaron de una con enlace (su URI): sin esto, al recuperar la copia volvían a entrar al ponerse al día. */
    val removed: List<String> = emptyList(),
)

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
