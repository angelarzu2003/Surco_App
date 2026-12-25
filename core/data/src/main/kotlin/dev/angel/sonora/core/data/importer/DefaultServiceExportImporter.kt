package dev.angel.sonora.core.data.importer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.data.di.ApplicationScope
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.ImportedPlay
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.ExportImportError
import dev.angel.sonora.core.domain.repository.ExportImportState
import dev.angel.sonora.core.domain.repository.ExportedSong
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.PlaybackHistoryRepository
import dev.angel.sonora.core.domain.repository.PlaylistChoice
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.repository.ServiceExport
import dev.angel.sonora.core.domain.repository.ServiceExportImporter
import dev.angel.sonora.core.domain.repository.SongFinder
import dev.angel.sonora.core.domain.repository.SongPreview
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import java.io.IOException
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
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
 * como al importar una lista por enlace. Luego se crean las listas, "Música que me gusta" / las canciones guardadas
 * de Spotify pasan a "Me gusta" y el historial de YouTube Music pasa a las escuchas (sin repetir las que ya estaban).
 * Corre en el alcance de la app: sigue aunque se salga de la pantalla.
 */
@Singleton
class DefaultServiceExportImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val finder: SongFinder,
    private val catalog: OnlineCatalog,
    private val playlists: PlaylistRepository,
    private val library: LibraryRepository,
    private val history: PlaybackHistoryRepository,
    private val network: NetworkStatus,
    @ApplicationScope private val scope: CoroutineScope,
    @IoDispatcher private val io: CoroutineDispatcher,
) : ServiceExportImporter {

    private val _state = MutableStateFlow<ExportImportState>(ExportImportState.Idle)
    override val state: StateFlow<ExportImportState> = _state.asStateFlow()

    private var job: Job? = null

    /** Lo leído del archivo mientras la persona elige; se suelta al importar o al cancelar. */
    @Volatile private var pending: ServiceExport? = null

    /** Cada canción ya buscada (para ver el contenido y luego importar sin preguntar dos veces). null = no está. */
    private val resolved = ConcurrentHashMap<String, Optional<RemoteTrack>>()

    override fun start(uri: String) {
        if (job?.isActive == true) return
        _state.value = ExportImportState.Reading
        job = scope.launch { _state.value = read(uri) }
    }

    override fun reset() {
        if (job?.isActive == true) return
        pending = null
        resolved.clear()
        _state.value = ExportImportState.Idle
    }

    override suspend fun preview(index: Int): List<SongPreview?> {
        val export = pending ?: return emptyList()
        val songs = export.playlists.getOrNull(index)?.songs.orEmpty().take(MAX_PREVIEW)
        return songs.chunked(PARALLEL).flatMap { batch ->
            coroutineScope { batch.map { song -> async { cached(song, export) } }.awaitAll() }
        }.map { track -> track?.let { SongPreview(it.title, it.artist) } }
    }

    override fun confirm(playlists: Set<Int>, liked: Boolean, history: Boolean) {
        val export = pending ?: return
        if (job?.isActive == true) return
        val chosen = export.copy(
            playlists = export.playlists.filterIndexed { index, _ -> index in playlists },
            liked = if (liked) export.liked else emptyList(),
            history = if (history) export.history else emptyList(),
        )
        job = scope.launch {
            _state.value = when {
                chosen.isEmpty -> ExportImportState.Failed(ExportImportError.EMPTY)
                !network.canStream.value -> ExportImportState.Failed(ExportImportError.OFFLINE)
                else -> guarded { save(chosen) }
            }
            pending = null
            resolved.clear()
        }
    }

    private suspend fun read(uri: String): ExportImportState = guarded {
        val export = withContext(io) { read(uri.toUri()) }
        when {
            export == null -> ExportImportState.Failed(ExportImportError.NOT_AN_EXPORT)

            export.isEmpty -> ExportImportState.Failed(ExportImportError.EMPTY)

            else -> {
                pending = export
                resolved.clear()
                val choices = export.playlists.mapIndexed { index, list ->
                    PlaylistChoice(index, list.name, list.songs.size, list.suggested)
                }
                ExportImportState.Choosing(export.service, choices, export.liked.size, export.history.size)
            }
        }
    }

    private suspend fun guarded(block: suspend () -> ExportImportState): ExportImportState = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (
        // Un .zip dañado, un archivo que no es texto o un error al guardar: se avisa sin cerrar la app.
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        Faults.note(ErrorCode.PLAYLIST_IMPORT, e)
        ExportImportState.Failed(ExportImportError.UNREADABLE)
    }

    private fun read(uri: Uri): ServiceExport? {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("No se pudo abrir")
        return input.use { ServiceExportParser.read(it, name) }
    }

    /** La canción buscada una sola vez: lo que ya se vio en el contenido no se vuelve a pedir al importar. */
    private suspend fun cached(song: ExportedSong, export: ServiceExport): RemoteTrack? {
        val k = key(song)
        resolved[k]?.let { return it.orElse(null) }
        val track = resolve(song, export)
        resolved[k] = Optional.ofNullable(track)
        return track
    }

    private suspend fun save(export: ServiceExport): ExportImportState {
        val listed = (export.playlists.flatMap { it.songs } + export.liked).distinctBy(::key).take(MAX_SONGS)
        // Del historial, las más escuchadas primero: con el tope fuera quedan las que sonaron una vez hace años.
        val heard = export.history.groupBy { key(it.song) }.values
            .sortedByDescending { it.size }
            .take(MAX_HISTORY_SONGS)
            .map { it.first().song }
        val wanted = (listed + heard).distinctBy(::key)
        val found = HashMap<String, RemoteTrack>()
        var done = 0
        _state.value = ExportImportState.Matching(export.service, 0, wanted.size)
        // De a poco y en paralelo: miles de canciones no deben tardar horas, pero tampoco saturar a YouTube.
        wanted.chunked(PARALLEL).forEach { batch ->
            coroutineScope {
                batch.map { song -> async { song to cached(song, export) } }.awaitAll()
            }.forEach { (song, remote) -> remote?.let { found[key(song)] = it } }
            done += batch.size
            _state.value = ExportImportState.Matching(export.service, done, wanted.size)
        }
        if (found.isEmpty()) return ExportImportState.Failed(ExportImportError.EMPTY)

        val tracks = catalog.save(found.values.distinctBy { it.source to it.sourceId })
            .associateBy { track -> RemoteTrack.parseUri(track.uri) }
        fun trackOf(song: ExportedSong) = found[key(song)]?.let { tracks[it.source to it.sourceId] }

        var created = 0
        // Al revés: la última que se crea sale primero en Listas, y así quedan en el orden que tenían en la otra app.
        export.playlists.asReversed().forEach { list ->
            val ids = list.songs.mapNotNull(::trackOf).map { it.id }
            if (ids.isEmpty()) return@forEach
            val id = playlists.create(list.name.take(MAX_NAME))
            playlists.addTracks(id, ids, allowDuplicates = true)
            created++
        }
        val liked = export.liked.mapNotNull(::trackOf).distinctBy { it.id }
        // Las que ya tenían Me gusta se quedan en su lugar.
        library.likeAll(liked.filterNot { it.liked }.map { it.id })
        val plays = export.history.mapNotNull { play -> trackOf(play.song)?.let { ImportedPlay(it.id, play.atMs, it.durationMs) } }
        val added = history.importPlays(plays)
        return ExportImportState.Done(export.service, created, found.size, wanted.size, liked.size, added)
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
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        Faults.note(ErrorCode.PLAYLIST_IMPORT, e)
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

        /** Canciones distintas del historial (cada una con todas sus escuchas). */
        const val MAX_HISTORY_SONGS = 5_000

        /** Lo que se muestra al ver una lista antes de importarla. */
        const val MAX_PREVIEW = 200
        const val PARALLEL = 4
        const val MAX_NAME = 100
    }
}
