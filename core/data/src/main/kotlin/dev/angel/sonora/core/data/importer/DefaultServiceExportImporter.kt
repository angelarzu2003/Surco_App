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
import dev.angel.sonora.core.domain.model.PlaylistFileEntry
import dev.angel.sonora.core.domain.model.PlaylistFiles
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.ExportImportError
import dev.angel.sonora.core.domain.repository.ExportImportState
import dev.angel.sonora.core.domain.repository.ExportService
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
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Importar de otra app" ([ServiceExportParser] lee el archivo). Las canciones que ya están en la biblioteca se usan tal
 * cual; las demás se vuelven pistas en línea de YouTube: las de YouTube Music ya traen su ID (solo se completa el título
 * si falta); las de otras apps se buscan como al importar una lista por enlace. Luego se crean las listas, los favoritos
 * de la otra app pasan a "Me gusta" y el historial de YouTube Music a las escuchas (sin repetir las que ya estaban).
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

    /** Ya se están creando las listas: tarda un instante y no se corta a la mitad. */
    @Volatile private var storing = false

    /** Cada canción ya buscada (para ver el contenido y luego importar sin preguntar dos veces). null = no está. */
    private val resolved = ConcurrentHashMap<String, Optional<RemoteTrack>>()

    /** Búsquedas seguidas que no se pudieron hacer (YouTube sin contestar). Que una canción no aparezca no cuenta. */
    private val failedInARow = AtomicInteger()

    /** Alguna se quedó sin buscar (sin internet o sin respuesta): al terminar se dice que faltan. */
    private val unsearched = AtomicBoolean()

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

    override fun cancel() {
        val running = job?.takeIf { it.isActive } ?: return reset()
        if (storing) return
        scope.launch {
            running.cancelAndJoin()
            if (_state.value !is ExportImportState.Done) reset()
        }
    }

    override suspend fun preview(index: Int): List<SongPreview?> {
        val export = pending ?: return emptyList()
        val songs = export.playlists.getOrNull(index)?.songs.orEmpty().take(MAX_PREVIEW)
        return songs.chunked(PARALLEL).flatMap { batch ->
            coroutineScope { batch.map { song -> async { previewOf(song, export) } }.awaitAll() }
        }
    }

    /** Con el título en el archivo no hace falta internet: buscar 200 canciones solo para enseñarlas era un derroche. */
    private suspend fun previewOf(song: ExportedSong, export: ServiceExport): SongPreview? {
        val title = song.title
        if (title != null && song.youtubeId == null) return SongPreview(title, song.artist.orEmpty())
        return cached(song, export)?.let { SongPreview(it.title, it.artist) }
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
            _state.value = if (chosen.isEmpty) ExportImportState.Failed(ExportImportError.EMPTY) else guarded { save(chosen) }
            pending = null
            resolved.clear()
        }
    }

    private suspend fun read(uri: String): ExportImportState = guarded {
        val export = withContext(io) { read(uri.toUri(), coroutineContext) }
        when {
            export == null -> ExportImportState.Failed(ExportImportError.NOT_AN_EXPORT)

            export.isEmpty -> ExportImportState.Failed(ExportImportError.EMPTY)

            // Una lista suelta que se eligió a propósito: preguntar cuál importar sobra.
            export.service == ExportService.OTHER && export.playlists.size == 1 && export.liked.isEmpty() -> save(export)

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

    private fun read(uri: Uri, running: CoroutineContext): ServiceExport? {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: uri.lastPathSegment?.substringAfterLast(File.separatorChar)
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("No se pudo abrir")
        return input.use { ServiceExportParser.read(CancellableStream(it, running), name) }
    }

    /** Un Takeout de varios GB tarda minutos: Cancelar deja de leerlo en el acto. */
    private class CancellableStream(input: InputStream, private val running: CoroutineContext) : FilterInputStream(input) {
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            running.ensureActive()
            return super.read(buffer, offset, length)
        }
    }

    /** La canción buscada una sola vez: lo que ya se vio en el contenido no se vuelve a pedir al importar, salvo si falló. */
    private suspend fun cached(song: ExportedSong, export: ServiceExport): RemoteTrack? {
        val k = key(song)
        val known = resolved[k] ?: resolve(song, export)?.also { resolved[k] = it }
        return known?.orElse(null)
    }

    private suspend fun save(export: ServiceExport): ExportImportState {
        val listed = (export.playlists.flatMap { it.songs } + export.liked).distinctBy(::key).take(MAX_SONGS)
        // Del historial, las más escuchadas primero: con el tope fuera quedan las que sonaron una vez hace años.
        val heard = export.history.groupBy { key(it.song) }.values
            .sortedByDescending { it.size }
            .take(MAX_HISTORY_SONGS)
            .map { it.first().song }
        val wanted = (listed + heard).distinctBy(::key)
        val owned = inLibrary(wanted)
        failedInARow.set(0)
        val online = network.canStream.value
        unsearched.set(!online && owned.size < wanted.size)
        if (!online && owned.isEmpty()) return ExportImportState.Failed(ExportImportError.OFFLINE)
        // Sin internet, al menos las que ya están en el teléfono.
        val found = if (online) search(wanted.filterNot { key(it) in owned }, owned.size, wanted.size, export) else emptyMap()
        if (found.isEmpty() && owned.isEmpty()) {
            return ExportImportState.Failed(if (unsearched.get()) ExportImportError.SEARCH_FAILED else ExportImportError.EMPTY)
        }

        storing = true
        return try {
            withContext(NonCancellable) { store(export, owned, found, wanted.size) }
        } finally {
            storing = false
        }
    }

    /** Busca [songs] en línea; el avance cuenta también las [ready] que ya estaban en el teléfono, de [total]. */
    private suspend fun search(songs: List<ExportedSong>, ready: Int, total: Int, export: ServiceExport): Map<String, RemoteTrack> {
        val found = HashMap<String, RemoteTrack>()
        var done = ready
        _state.value = ExportImportState.Matching(export.service, done, total)
        // De a poco y en paralelo: miles de canciones no deben tardar horas, pero tampoco saturar a YouTube.
        for (batch in songs.chunked(PARALLEL)) {
            // Si dejó de contestar, insistir con cientos de canciones más solo alarga el bloqueo.
            if (failedInARow.get() >= GIVE_UP_AFTER) break
            coroutineScope {
                batch.map { song -> async { song to cached(song, export) } }.awaitAll()
            }.forEach { (song, remote) -> remote?.let { found[key(song)] = it } }
            done += batch.size
            _state.value = ExportImportState.Matching(export.service, done, total)
        }
        return found
    }

    /** Las que ya están en la biblioteca, por título y artista o por su archivo: suenan sin internet y con mejor calidad. */
    private suspend fun inLibrary(songs: List<ExportedSong>): Map<String, Track> {
        // Una con ID de YouTube es esa versión exacta: no se cambia por otra.
        val named = songs.filter { it.youtubeId == null && it.title != null }
        if (named.isEmpty()) return emptyMap()
        val entries = named.map { song ->
            PlaylistFileEntry(song.title.orEmpty(), song.artist.orEmpty(), song.durationMs.takeIf { it > 0 }, song.location)
        }
        val tracks = library.observeTracks(TrackFilter.All).first()
        val matches = withContext(io) { PlaylistFiles.match(entries, tracks) }
        return named.zip(matches).mapNotNull { (song, track) -> track?.let { key(song) to it } }.toMap()
    }

    private suspend fun store(
        export: ServiceExport,
        owned: Map<String, Track>,
        found: Map<String, RemoteTrack>,
        wanted: Int,
    ): ExportImportState {
        val tracks = catalog.save(found.values.distinctBy { it.source to it.sourceId })
            .associateBy { track -> RemoteTrack.parseUri(track.uri) }
        fun trackOf(song: ExportedSong) = owned[key(song)] ?: found[key(song)]?.let { tracks[it.source to it.sourceId] }

        val created = mutableListOf<PlaylistId>()
        // Al revés: la última que se crea sale primero en Listas, y así quedan en el orden que tenían en la otra app.
        export.playlists.asReversed().forEach { list ->
            val ids = list.songs.mapNotNull(::trackOf).map { it.id }
            if (ids.isEmpty()) return@forEach
            val id = playlists.create(list.name.take(MAX_NAME))
            playlists.addTracks(id, ids, allowDuplicates = true)
            created += id
        }
        val liked = export.liked.mapNotNull(::trackOf).distinctBy { it.id }
        // Las que ya tenían Me gusta se quedan en su lugar.
        library.likeAll(liked.filterNot { it.liked }.map { it.id })
        val plays = export.history.mapNotNull { play -> trackOf(play.song)?.let { ImportedPlay(it.id, play.atMs, it.durationMs) } }
        val added = history.importPlays(plays)
        return ExportImportState.Done(
            export.service,
            created.size,
            owned.size + found.size,
            wanted,
            liked.size,
            added,
            playlistId = created.singleOrNull(),
            unanswered = unsearched.get(),
        )
    }

    /**
     * La canción como pista de YouTube: con su ID (y el título que se sepa) o buscándola por título y artista. Vacío si no
     * está; null si no se pudo buscar.
     */
    private suspend fun resolve(song: ExportedSong, export: ServiceExport): Optional<RemoteTrack>? = try {
        val id = song.youtubeId
        val title = song.title
        val artist = song.artist?.takeIf { it.isNotBlank() }
        val track = when {
            id != null -> fromYouTube(id, song, export.known[id])

            // Sin artista (un M3U con solo nombres de archivo), lo que apareciera sería cualquier canción con ese nombre.
            title == null || artist == null -> null

            else -> finder.find(title, artist, song.durationMs).also { failedInARow.set(0) }
        }
        Optional.ofNullable(track)
    } catch (e: CancellationException) {
        throw e
    } catch (
        // Una canción que no se encuentra (o una búsqueda que falla) no detiene las demás.
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        Faults.note(ErrorCode.PLAYLIST_IMPORT, e)
        failedInARow.incrementAndGet()
        unsearched.set(true)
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
        const val GIVE_UP_AFTER = 12
        const val MAX_NAME = 100
    }
}
