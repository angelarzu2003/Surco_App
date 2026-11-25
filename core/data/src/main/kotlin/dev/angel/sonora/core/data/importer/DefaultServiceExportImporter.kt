package dev.angel.sonora.core.data.importer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.data.di.ApplicationScope
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.ExportImportError
import dev.angel.sonora.core.domain.repository.ExportImportState
import dev.angel.sonora.core.domain.repository.ExportedSong
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.repository.ServiceExport
import dev.angel.sonora.core.domain.repository.ServiceExportImporter
import dev.angel.sonora.core.domain.repository.SongFinder
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Importar de YouTube Music o Spotify" ([ServiceExportParser] lee el archivo). Cada canción se vuelve una pista en
 * línea de YouTube: las de YouTube Music ya traen su ID (solo se completa el título si falta); las de Spotify se buscan
 * como al importar una lista por enlace. Luego se crean las listas y "Música que me gusta" / las canciones guardadas
 * de Spotify pasan a "Me gusta". Corre en el alcance de la app: sigue aunque se salga de la pantalla.
 */
@Singleton
class DefaultServiceExportImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val finder: SongFinder,
    private val catalog: OnlineCatalog,
    private val playlists: PlaylistRepository,
    private val library: LibraryRepository,
    private val network: NetworkStatus,
    @ApplicationScope private val scope: CoroutineScope,
    @IoDispatcher private val io: CoroutineDispatcher,
) : ServiceExportImporter {

    private val _state = MutableStateFlow<ExportImportState>(ExportImportState.Idle)
    override val state: StateFlow<ExportImportState> = _state.asStateFlow()

    private var job: Job? = null

    override fun start(uri: String) {
        if (job?.isActive == true) return
        _state.value = ExportImportState.Reading
        job = scope.launch { _state.value = import(uri) }
    }

    override fun reset() {
        if (job?.isActive != true) _state.value = ExportImportState.Idle
    }

    private suspend fun import(uri: String): ExportImportState = try {
        val export = withContext(io) { read(Uri.parse(uri)) }
        when {
            export == null -> ExportImportState.Failed(ExportImportError.NOT_AN_EXPORT)
            export.isEmpty -> ExportImportState.Failed(ExportImportError.EMPTY)
            !network.canStream.value -> ExportImportState.Failed(ExportImportError.OFFLINE)
            else -> save(export)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (
        // Un .zip dañado, un archivo que no es texto o un error al guardar: se avisa sin cerrar la app.
        @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
    ) {
        ExportImportState.Failed(ExportImportError.UNREADABLE)
    }

    private fun read(uri: Uri): ServiceExport? {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("No se pudo abrir")
        return input.use { ServiceExportParser.read(it, name) }
    }

    private suspend fun save(export: ServiceExport): ExportImportState {
        val wanted = (export.playlists.flatMap { it.songs } + export.liked).distinctBy(::key).take(MAX_SONGS)
        val found = HashMap<String, RemoteTrack>()
        var done = 0
        _state.value = ExportImportState.Matching(export.service, 0, wanted.size)
        // De a poco y en paralelo: miles de canciones no deben tardar horas, pero tampoco saturar a YouTube.
        wanted.chunked(PARALLEL).forEach { batch ->
            coroutineScope {
                batch.map { song -> async { song to resolve(song, export) } }.awaitAll()
            }.forEach { (song, remote) -> remote?.let { found[key(song)] = it } }
            done += batch.size
            _state.value = ExportImportState.Matching(export.service, done, wanted.size)
        }
        if (found.isEmpty()) return ExportImportState.Failed(ExportImportError.EMPTY)

        val tracks = catalog.save(found.values.distinctBy { it.source to it.sourceId })
            .associateBy { track -> RemoteTrack.parseUri(track.uri) }
        fun trackOf(song: ExportedSong) = found[key(song)]?.let { tracks[it.source to it.sourceId] }

        var created = 0
        export.playlists.forEach { list ->
            val ids = list.songs.mapNotNull(::trackOf).map { it.id }
            if (ids.isEmpty()) return@forEach
            val id = playlists.create(list.name.take(MAX_NAME))
            playlists.addTracks(id, ids, allowDuplicates = true)
            created++
        }
        val liked = export.liked.mapNotNull(::trackOf).distinctBy { it.id }
        liked.forEach { library.setLiked(it.id, true) }
        return ExportImportState.Done(export.service, created, found.size, wanted.size, liked.size)
    }

    /** La canción como pista de YouTube: con su ID (y el título que se sepa) o buscándola por título y artista. */
    private suspend fun resolve(song: ExportedSong, export: ServiceExport): RemoteTrack? = try {
        val id = song.youtubeId
        if (id != null) {
            fromYouTube(id, song, export.known[id])
        } else {
            val title = song.title ?: return null
            finder.find(title, song.artist.orEmpty(), song.durationMs)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (
        // Una canción que no se encuentra (o una búsqueda que falla) no detiene las demás.
        @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
    ) {
        null
    }

    /**
     * Un video de YouTube por su ID. Con título y artista conocidos no se pregunta nada; si falta alguno (la biblioteca de
     * YouTube Music de Takeout trae solo el título), se completa con el oEmbed de YouTube, quedándose con el título que
     * ya se tenía.
     */
    private suspend fun fromYouTube(id: String, song: ExportedSong, info: ExportedSong?): RemoteTrack? {
        val title = song.title ?: info?.title
        val artist = (song.artist ?: info?.artist)?.takeIf { it.isNotBlank() }
        val album = song.album ?: info?.album.orEmpty()
        if (title != null && artist != null) {
            return RemoteTrack(TrackSource.YOUTUBE, id, title, artist, album, durationMs = song.durationMs, artworkUrl = thumbnail(id))
        }
        val described = finder.describe(id)
        return when {
            described != null -> described.copy(
                title = title ?: described.title,
                artist = artist ?: described.artist,
                album = album,
                artworkUrl = described.artworkUrl ?: thumbnail(id),
            )

            title != null -> RemoteTrack(
                TrackSource.YOUTUBE,
                id,
                title,
                "",
                album,
                durationMs = song.durationMs,
                artworkUrl = thumbnail(id),
            )

            else -> null
        }
    }

    /** La misma canción en varias listas se busca una sola vez. */
    private fun key(song: ExportedSong): String =
        song.youtubeId ?: "${song.title.orEmpty().lowercase().trim()}|${song.artist.orEmpty().lowercase().trim()}"

    private companion object {
        /** La miniatura de un video de YouTube por su ID (la misma que muestra YouTube). */
        fun thumbnail(id: String) = "https://i.ytimg.com/vi/$id/hqdefault.jpg"

        const val MAX_SONGS = 5_000
        const val PARALLEL = 4
        const val MAX_NAME = 100
    }
}
